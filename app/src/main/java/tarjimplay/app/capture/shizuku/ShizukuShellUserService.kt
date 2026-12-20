package tarjimplay.app.capture.shizuku

import android.os.RemoteException
import java.io.File

/**
 * Runs inside Shizuku's UserService process as shell (UID 2000) when Shizuku
 * was started through Wireless Debugging. It performs only one screencap command.
 */
class ShizukuShellUserService : IShizukuShellService.Stub() {

    @Throws(RemoteException::class)
    override fun captureScreen(absolutePngPath: String): String {
        val prefix = "/sdcard/Pictures/TarjimPlay/"
        if (!absolutePngPath.startsWith(prefix) ||
            !absolutePngPath.endsWith(".png") ||
            absolutePngPath.contains("..")) {
            return "ERROR: invalid output path"
        }

        return try {
            val directory = File(prefix)
            if (!directory.exists() && !directory.mkdirs()) {
                return "ERROR: cannot create output directory"
            }

            val process = Runtime.getRuntime().exec(
                arrayOf("/system/bin/screencap", "-p", absolutePngPath)
            )
            val stderr = process.errorStream.bufferedReader().use { it.readText() }
            val stdout = process.inputStream.bufferedReader().use { it.readText() }
            val exitCode = process.waitFor()
            val output = File(absolutePngPath)
            val uid = android.os.Process.myUid()
            if (exitCode == 0 && output.exists() && output.length() > 8) {
                "OK: uid=$uid exit=$exitCode bytes=${output.length()} path=$absolutePngPath"
            } else {
                "ERROR: exit=$exitCode exists=${output.exists()} bytes=${output.length()} stderr=$stderr stdout=$stdout"
            }
        } catch (t: Throwable) {
            "ERROR: ${t.javaClass.simpleName}: ${t.message}"
        }
    }
}
