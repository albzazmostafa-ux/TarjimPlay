package tarjimplay.app.capture.shizuku

import android.graphics.BitmapFactory
import android.os.RemoteException
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

/**
 * Runs inside Shizuku's UserService process as shell (UID 2000). It tries several screencap
 * variants in order and records what each one did, so the result shows which method works on
 * this TV. A capture only counts as success when the file is a valid PNG.
 */
class ShizukuShellUserService : IShizukuShellService.Stub() {

    private class Attempt(val name: String, val exit: Int, val bytes: Long, val stderr: String, val note: String)

    @Throws(RemoteException::class)
    override fun captureScreen(absolutePngPath: String): String {
        val started = android.os.SystemClock.elapsedRealtime()
        val trace = StringBuilder()
        fun note(message: String) {
            trace.append("\n+${android.os.SystemClock.elapsedRealtime() - started}ms ").append(message)
        }
        fun result(message: String): String = message + "\n--- capture trace ---" + trace.toString()

        note("service entered uid=${android.os.Process.myUid()} pid=${android.os.Process.myPid()}")
        val binary = File("/system/bin/screencap")
        note("screencap exists=${binary.exists()} canExecute=${binary.canExecute()}")

        val prefix = "/sdcard/Pictures/TarjimPlay/"
        if (!absolutePngPath.startsWith(prefix) || !absolutePngPath.endsWith(".png") || absolutePngPath.contains("..")) {
            return result("ERROR|stage=PATH_VALIDATION|message=Invalid output path")
        }

        return try {
            val directory = File(prefix)
            if (!directory.exists() && !directory.mkdirs()) {
                return result("ERROR|stage=CREATE_DIRECTORY|message=Cannot create output directory")
            }
            val output = File(absolutePngPath)
            if (output.exists() && !output.delete()) {
                return result("ERROR|stage=PREPARE_FILE|message=Cannot replace old screenshot")
            }

            // Each variant is tried in order until one writes a file.
            val variants = listOf(
                Triple("stdout-default", listOf("/system/bin/screencap", "-p"), true),
                Triple("stdout-display0", listOf("/system/bin/screencap", "-d", "0", "-p"), true),
                Triple("direct-file", listOf("/system/bin/screencap", "-p", absolutePngPath), false),
            )
            val attempts = mutableListOf<Attempt>()
            var success = false
            for ((name, args, toStdout) in variants) {
                note("trying variant $name")
                val attempt = runVariant(name, args, toStdout, output)
                attempts.add(attempt)
                note("variant $name exit=${attempt.exit} bytes=${attempt.bytes} ${attempt.note} stderr=${clean(attempt.stderr)}")
                if (attempt.exit == 0 && output.isFile && output.length() > 24L) {
                    success = true
                    break
                }
                if (output.exists()) output.delete()
            }
            if (!success) {
                val summary = attempts.joinToString(";") { "${it.name}:exit=${it.exit}:bytes=${it.bytes}" }
                return result("ERROR|stage=SCREENCAP_ALL_FAILED|uid=${android.os.Process.myUid()}|attempts=$summary")
            }

            note("file written bytes=${output.length()}; validating PNG")
            val header = ByteArray(24)
            FileInputStream(output).use { input ->
                var offset = 0
                while (offset < header.size) {
                    val read = input.read(header, offset, header.size - offset)
                    if (read < 0) break
                    offset += read
                }
                if (offset != header.size) {
                    return result("ERROR|stage=PNG_HEADER|message=PNG header is truncated")
                }
            }
            val signature = byteArrayOf(137.toByte(), 80, 78, 71, 13, 10, 26, 10)
            if (!header.copyOfRange(0, 8).contentEquals(signature)) {
                return result("ERROR|stage=PNG_SIGNATURE|message=Output is not a PNG file")
            }
            val dimensions = ByteBuffer.wrap(header, 16, 8).order(ByteOrder.BIG_ENDIAN)
            val width = dimensions.int
            val height = dimensions.int
            if (width <= 0 || height <= 0 || width > 16384 || height > 16384) {
                return result("ERROR|stage=PNG_DIMENSIONS|width=$width|height=$height")
            }

            val options = BitmapFactory.Options().apply { inSampleSize = 8 }
            val bitmap = BitmapFactory.decodeFile(absolutePngPath, options)
                ?: return result("ERROR|stage=PNG_DECODE|message=PNG signature exists but Android could not decode image")
            val sample = try {
                var total = 0
                var visible = 0
                var luminanceSum = 0L
                val stepX = (bitmap.width / 80).coerceAtLeast(1)
                val stepY = (bitmap.height / 45).coerceAtLeast(1)
                var y = 0
                while (y < bitmap.height) {
                    var x = 0
                    while (x < bitmap.width) {
                        val color = bitmap.getPixel(x, y)
                        val r = (color shr 16) and 0xff
                        val g = (color shr 8) and 0xff
                        val b = color and 0xff
                        val luminance = (r * 299 + g * 587 + b * 114) / 1000
                        if (luminance > 16) visible++
                        luminanceSum += luminance
                        total++
                        x += stepX
                    }
                    y += stepY
                }
                val visiblePercent = if (total == 0) 0.0 else visible * 100.0 / total
                val averageLuminance = if (total == 0) 0.0 else luminanceSum.toDouble() / total
                Pair(visiblePercent, averageLuminance)
            } finally {
                bitmap.recycle()
            }

            val used = attempts.last().name
            String.format(
                Locale.US,
                "OK_CAPTURE|PNG_VALID=true|method=%s|uid=%d|bytes=%d|width=%d|height=%d|visible_percent=%.1f|average_luminance=%.1f|path=%s",
                used, android.os.Process.myUid(), output.length(), width, height, sample.first, sample.second, absolutePngPath
            )
        } catch (t: Throwable) {
            result("ERROR|stage=EXCEPTION|type=${t.javaClass.simpleName}|message=${clean(t.message ?: "no details")}") +
                "\n" + t.stackTraceToString().take(4000)
        }
    }

    /** Runs one screencap variant. If [toStdout] is true the PNG bytes are read from stdout into [output]. */
    private fun runVariant(name: String, args: List<String>, toStdout: Boolean, output: File): Attempt {
        val process = try {
            ProcessBuilder(args).start()
        } catch (t: Throwable) {
            return Attempt(name, -1, 0L, "start failed: ${t.javaClass.simpleName}: ${t.message}", "")
        }

        val stderrText = StringBuilder()
        val stderrThread = Thread {
            try {
                process.errorStream.bufferedReader().use { reader ->
                    val buffer = CharArray(1024)
                    while (true) {
                        val count = reader.read(buffer)
                        if (count < 0) break
                        synchronized(stderrText) { stderrText.append(buffer, 0, count) }
                    }
                }
            } catch (_: Throwable) {
            }
        }.apply { isDaemon = true; start() }

        val bytes = AtomicLong(0L)
        val stdoutThread: Thread? = if (toStdout) {
            Thread {
                try {
                    FileOutputStream(output).use { out ->
                        process.inputStream.use { input ->
                            val buffer = ByteArray(16 * 1024)
                            while (true) {
                                val count = input.read(buffer)
                                if (count < 0) break
                                out.write(buffer, 0, count)
                                bytes.addAndGet(count.toLong())
                            }
                        }
                    }
                } catch (_: Throwable) {
                }
            }.apply { isDaemon = true; start() }
        } else {
            try { process.inputStream.close() } catch (_: Throwable) {}
            null
        }

        val finished = process.waitFor(10, TimeUnit.SECONDS)
        if (!finished) process.destroyForcibly()
        stdoutThread?.join(2000L)
        stderrThread.join(1000L)
        val exit = if (finished) process.exitValue() else -2
        val written = if (toStdout) bytes.get() else output.length()
        val stderr = synchronized(stderrText) { stderrText.toString() }
        return Attempt(name, exit, written, stderr, if (finished) "" else "timeout")
    }

    private fun clean(value: String): String =
        value.replace('|', '/').replace('\n', ' ').replace('\r', ' ').take(500)
}
