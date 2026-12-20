package tarjimplay.app.ui

import android.app.Activity
import android.content.Intent
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import android.graphics.Color
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import tarjimplay.app.AppLog
import tarjimplay.app.R
import tarjimplay.app.settings.AppSettings

/** One screen with everything needed to understand a problem: device, state, and the latest log lines. */
class DiagnosticsActivity : Activity() {

    private lateinit var body: TextView
    private val exportRequestCode = 7314
    private var pendingExportText: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#050B14"))
            setPadding(dp(24), dp(16), dp(24), dp(16))
        }

        body = TextView(this).apply {
            setTextColor(Color.parseColor("#DDE6F0"))
            textSize = 11f
            typeface = Typeface.MONOSPACE
            isFocusable = true
        }
        root.addView(ScrollView(this).apply { addView(body) }, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f
        ))

        val buttons = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        buttons.addView(Button(this).apply {
            text = getString(R.string.btn_back)
            isFocusable = true
            setOnClickListener { finish() }
        }, LinearLayout.LayoutParams(dp(180), dp(48)))
        buttons.addView(Button(this).apply {
            text = getString(R.string.btn_clear_log)
            isFocusable = true
            setOnClickListener {
                AppLog.clear()
                render()
            }
        }, LinearLayout.LayoutParams(dp(160), dp(48)).apply { leftMargin = dp(10) })
        buttons.addView(Button(this).apply {
            text = getString(R.string.btn_export_log)
            isFocusable = true
            setOnClickListener { beginExport() }
        }, LinearLayout.LayoutParams(dp(210), dp(48)).apply { leftMargin = dp(10) })
        root.addView(buttons)

        setContentView(root)
        render()
    }

    private fun beginExport() {
        val version = try {
            packageManager.getPackageInfo(packageName, 0).versionName ?: "unknown"
        } catch (_: Exception) { "unknown" }
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val header = buildString {
            appendLine("TarjimPlay diagnostic report")
            appendLine("Exported: ${Date()}")
            appendLine("App version: $version")
            appendLine("Device: ${Build.MANUFACTURER} ${Build.MODEL}")
            appendLine("Android: ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
            appendLine("ABI: ${Build.SUPPORTED_ABIS.joinToString(", ")}")
            appendLine("========================================")
        }
        pendingExportText = header + AppLog.snapshot()
        val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "text/plain"
            putExtra(Intent.EXTRA_TITLE, "TarjimPlay_Errors_$stamp.txt")
        }
        try {
            startActivityForResult(intent, exportRequestCode)
        } catch (e: Exception) {
            AppLog.e("Diagnostics", "Could not open document picker", e)
            pendingExportText = null
            body.text = body.text.toString() + "\n\nExport failed: ${e.message}"
        }
    }

    @Deprecated("Deprecated by Android, retained for compatibility with Android TV file pickers")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != exportRequestCode) return
        val text = pendingExportText
        pendingExportText = null
        if (resultCode != RESULT_OK || data?.data == null || text == null) {
            body.text = body.text.toString() + "\n\nExport cancelled."
            return
        }
        try {
            contentResolver.openOutputStream(data.data!!, "wt")?.bufferedWriter(Charsets.UTF_8)?.use { it.write(text) }
                ?: throw IllegalStateException("Could not open selected file")
            body.text = body.text.toString() + "\n\n${getString(R.string.log_export_success)}"
            AppLog.i("Diagnostics", "Diagnostic log exported")
        } catch (e: Exception) {
            AppLog.e("Diagnostics", "Could not write exported log", e)
            body.text = body.text.toString() + "\n\nExport failed: ${e.javaClass.simpleName}: ${e.message}"
        }
    }

    private fun render() {
        val settings = AppSettings(this)
        val version = try {
            packageManager.getPackageInfo(packageName, 0).versionName
        } catch (e: Exception) {
            "?"
        }
        val nativeStatus = try {
            Class.forName("com.metallic.chiaki.lib.ChiakiNative")
            "OK"
        } catch (e: Throwable) {
            "FAILED: " + e.javaClass.simpleName + " " + e.message
        }

        val text = StringBuilder()
        text.append("TarjimPlay ").append(version).append('\n')
        text.append("Device: ").append(Build.MANUFACTURER).append(' ').append(Build.MODEL).append('\n')
        text.append("Android ").append(Build.VERSION.RELEASE).append(" (API ").append(Build.VERSION.SDK_INT).append(")\n")
        text.append("ABI: ").append(Build.SUPPORTED_ABIS.joinToString(",")).append('\n')
        text.append("Native library: ").append(nativeStatus).append('\n')
        text.append("Registered: ").append(settings.isRegistered)
            .append("  host=").append(settings.hostIp)
            .append("  ps5=").append(settings.isPs5).append('\n')
        text.append("----------------------------------------\n")
        AppLog.recent(80).forEach { text.append(it).append('\n') }
        body.text = text.toString()
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
}
