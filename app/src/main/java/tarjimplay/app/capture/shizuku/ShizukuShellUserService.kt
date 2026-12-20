package tarjimplay.app.capture.shizuku

import android.graphics.BitmapFactory
import android.os.RemoteException
import java.io.File
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale

/**
 * Runs inside Shizuku's UserService process as shell (UID 2000) when Shizuku
 * was started through Wireless Debugging. It performs one capture and validates
 * the resulting PNG instead of treating a non-empty file as success.
 */
class ShizukuShellUserService : IShizukuShellService.Stub() {

    @Throws(RemoteException::class)
    override fun captureScreen(absolutePngPath: String): String {
        val prefix = "/sdcard/Pictures/TarjimPlay/"
        if (!absolutePngPath.startsWith(prefix) ||
            !absolutePngPath.endsWith(".png") ||
            absolutePngPath.contains("..")) {
            return "ERROR|stage=PATH_VALIDATION|message=Invalid output path"
        }

        return try {
            val directory = File(prefix)
            if (!directory.exists() && !directory.mkdirs()) {
                return "ERROR|stage=CREATE_DIRECTORY|message=Cannot create output directory"
            }

            val output = File(absolutePngPath)
            if (output.exists() && !output.delete()) {
                return "ERROR|stage=PREPARE_FILE|message=Cannot replace old screenshot"
            }

            val process = Runtime.getRuntime().exec(
                arrayOf("/system/bin/screencap", "-p", absolutePngPath)
            )
            val stdout = process.inputStream.bufferedReader().use { it.readText() }
            val stderr = process.errorStream.bufferedReader().use { it.readText() }
            val exitCode = process.waitFor()
            val uid = android.os.Process.myUid()

            if (exitCode != 0) {
                return "ERROR|stage=SCREENCAP|exit=$exitCode|uid=$uid|stderr=${clean(stderr)}|stdout=${clean(stdout)}"
            }
            if (!output.isFile || output.length() <= 24L) {
                return "ERROR|stage=FILE_CHECK|exit=$exitCode|exists=${output.exists()}|bytes=${output.length()}"
            }

            // Check the actual PNG signature and IHDR dimensions before decoding.
            val header = ByteArray(24)
            FileInputStream(output).use { input ->
                var offset = 0
                while (offset < header.size) {
                    val read = input.read(header, offset, header.size - offset)
                    if (read < 0) break
                    offset += read
                }
                if (offset != header.size) {
                    return "ERROR|stage=PNG_HEADER|message=PNG header is truncated"
                }
            }
            val signature = byteArrayOf(137.toByte(), 80, 78, 71, 13, 10, 26, 10)
            if (!header.copyOfRange(0, 8).contentEquals(signature)) {
                return "ERROR|stage=PNG_SIGNATURE|message=Output is not a PNG file"
            }
            val dimensions = ByteBuffer.wrap(header, 16, 8).order(ByteOrder.BIG_ENDIAN)
            val width = dimensions.int
            val height = dimensions.int
            if (width <= 0 || height <= 0 || width > 16384 || height > 16384) {
                return "ERROR|stage=PNG_DIMENSIONS|width=$width|height=$height"
            }

            val options = BitmapFactory.Options().apply { inSampleSize = 8 }
            val bitmap = BitmapFactory.decodeFile(absolutePngPath, options)
                ?: return "ERROR|stage=PNG_DECODE|message=PNG signature exists but Android could not decode image"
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

            String.format(
                Locale.US,
                "OK_CAPTURE|PNG_VALID=true|uid=%d|exit=%d|bytes=%d|width=%d|height=%d|visible_percent=%.1f|average_luminance=%.1f|path=%s",
                uid, exitCode, output.length(), width, height, sample.first, sample.second, absolutePngPath
            )
        } catch (t: Throwable) {
            "ERROR|stage=EXCEPTION|type=${t.javaClass.simpleName}|message=${clean(t.message ?: "no details")}"
        }
    }

    private fun clean(value: String): String = value.replace('|', '/').replace('\n', ' ').replace('\r', ' ').take(500)
}
