package tarjimplay.app.ui

import android.app.Activity
import android.graphics.Color
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import android.content.Intent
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
        }, LinearLayout.LayoutParams(dp(180), dp(48)).apply { leftMargin = dp(12) })
        root.addView(buttons)
        root.addView(Button(this).apply {
            text = "إعداد Shizuku / ADB"
            isFocusable = true
            setOnClickListener { startActivity(Intent(this@DiagnosticsActivity, ShizukuActivity::class.java)) }
        }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(48)).apply {
            topMargin = dp(10)
        })

        setContentView(root)
        render()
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
