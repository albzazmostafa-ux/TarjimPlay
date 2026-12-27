package tarjimplay.app

import android.content.Context
import android.util.Log
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Small log kept in memory and in a file inside the app, so the last events and any crash
 * can be read on the Diagnostics screen (one photo instead of many screenshots).
 */
object AppLog {
    private const val MAX_LINES = 300
    private const val MAX_FILE_BYTES = 200_000L

    private val lines = ArrayDeque<String>()
    private var file: File? = null
    private val clock = SimpleDateFormat("HH:mm:ss", Locale.US)

    @Synchronized
    fun init(context: Context) {
        val f = File(context.filesDir, "tarjimplay-log.txt")
        file = f
        try {
            if (f.exists()) {
                val saved = f.readLines().takeLast(MAX_LINES)
                if (f.length() > MAX_FILE_BYTES) f.writeText(saved.joinToString("\n") + "\n")
                lines.addAll(saved)
            }
        } catch (e: Exception) {
            Log.w("AppLog", "could not read old log", e)
        }
        add("I", "App", "---- start ----")
    }

    @Synchronized
    fun i(tag: String, message: String) = add("I", tag, message)

    @Synchronized
    fun e(tag: String, message: String, error: Throwable? = null) {
        val extra = if (error != null) " | " + error.javaClass.simpleName + ": " + error.message else ""
        add("E", tag, message + extra)
    }

    /** Called by the crash handler. Keeps the first lines of the stack trace on one line each. */
    @Synchronized
    fun crash(threadName: String, error: Throwable) {
        val writer = StringWriter()
        error.printStackTrace(PrintWriter(writer))
        val trace = writer.toString().lines().filter { it.isNotBlank() }.take(8)
        add("E", "CRASH", "thread=$threadName")
        trace.forEach { add("E", "CRASH", it.trim()) }
    }

    @Synchronized
    fun recent(count: Int): List<String> = lines.toList().takeLast(count)

    /** Full persisted diagnostic log for user-initiated export. */
    @Synchronized
    fun snapshot(): String {
        return try {
            val saved = file?.takeIf { it.exists() }?.readText().orEmpty()
            if (saved.isNotBlank()) saved else lines.joinToString("\n")
        } catch (e: Exception) {
            lines.joinToString("\n") + "\n[export-read-error] ${e.javaClass.simpleName}: ${e.message}"
        }
    }

    @Synchronized
    fun clear() {
        lines.clear()
        try {
            file?.writeText("")
        } catch (e: Exception) {
            Log.w("AppLog", "could not clear log file", e)
        }
    }

    private fun add(level: String, tag: String, message: String) {
        val line = clock.format(Date()) + " " + level + "/" + tag + ": " + message
        lines.addLast(line)
        while (lines.size > MAX_LINES) lines.removeFirst()
        if (level == "E") Log.e(tag, message) else Log.i(tag, message)
        try {
            file?.appendText(line + "\n")
        } catch (e: Exception) {
            Log.w("AppLog", "could not write log file", e)
        }
    }
}
