package tarjimplay.app.ui

import android.app.Activity
import android.content.Intent
import android.content.ContentValues
import android.os.Environment
import android.provider.MediaStore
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
import tarjimplay.app.HdmiCheckState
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
            text = "تحديث الفحص"
            isFocusable = true
            setOnClickListener { render() }
        }, LinearLayout.LayoutParams(dp(150), dp(48)).apply { leftMargin = dp(10) })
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
        val confirmationRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        confirmationRow.addView(Button(this).apply {
            text = "تأكيد يدوي: صورة Shizuku تعرض لعبة PS5"
            isFocusable = true
            setOnClickListener {
                HdmiCheckState.set(this@DiagnosticsActivity, "ps5_image", HdmiCheckState.PASS, "أكد المستخدم بعد فتح الصورة أنها تعرض مشهد لعبة PS5، وليس واجهة التلفاز فقط.")
                AppLog.i("Diagnostics", "User visually confirmed PS5 image")
                render()
            }
        }, LinearLayout.LayoutParams(0, dp(48), 1f))
        confirmationRow.addView(Button(this).apply {
            text = "تأكيد يدوي: صورة Shizuku لا تعرض PS5"
            isFocusable = true
            setOnClickListener {
                HdmiCheckState.set(this@DiagnosticsActivity, "ps5_image", HdmiCheckState.FAIL, "أكد المستخدم أن الصورة لا تعرض مشهد PS5؛ نحتاج مسار التقاط مختلفاً أو صلاحيات/واجهات أخرى.")
                AppLog.i("Diagnostics", "User visually confirmed PS5 image is absent")
                render()
            }
        }, LinearLayout.LayoutParams(0, dp(48), 1f).apply { leftMargin = dp(10) })
        root.addView(confirmationRow)

        setContentView(root)
        render()
    }

    override fun onResume() {
        super.onResume()
        if (::body.isInitialized) render()
    }

    /**
     * Export directly to the public Downloads collection. This avoids launching
     * ACTION_CREATE_DOCUMENT, which is unsupported on some Android TV builds
     * and produces the misleading "no app can perform this action" message.
     * It does not start, stop, or communicate with Shizuku.
     */
    private fun beginExport() {
        val version = try {
            packageManager.getPackageInfo(packageName, 0).versionName ?: "unknown"
        } catch (_: Exception) { "unknown" }
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val report = buildString {
            appendLine("TarjimPlay diagnostic report")
            appendLine("Exported: ${Date()}")
            appendLine("App version: $version")
            appendLine("Device: ${Build.MANUFACTURER} ${Build.MODEL}")
            appendLine("Android: ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
            appendLine("ABI: ${Build.SUPPORTED_ABIS.joinToString(", ")}")
            appendLine("========================================")
            appendLine("Capture test results:")
            appendLine(HdmiCheckState.summary(this@DiagnosticsActivity))
            appendLine("========================================")
            appendLine("Full application log:")
            append(AppLog.snapshot())
        }

        var uri: android.net.Uri? = null
        try {
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, "TarjimPlay_Errors_$stamp.txt")
                put(MediaStore.MediaColumns.MIME_TYPE, "text/plain")
                if (Build.VERSION.SDK_INT >= 29) {
                    put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/TarjimPlay")
                    put(MediaStore.MediaColumns.IS_PENDING, 1)
                }
            }
            uri = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: throw IllegalStateException("تعذر إنشاء ملف داخل مجلد التنزيلات")
            contentResolver.openOutputStream(uri, "wt")?.bufferedWriter(Charsets.UTF_8)?.use {
                it.write(report)
            } ?: throw IllegalStateException("تعذر فتح ملف سجل الأخطاء للكتابة")

            if (Build.VERSION.SDK_INT >= 29) {
                val done = ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }
                contentResolver.update(uri, done, null, null)
            }
            AppLog.i("Diagnostics", "Diagnostic log exported to Downloads/TarjimPlay")
            body.text = body.text.toString() +
                "\n\nتم حفظ سجل الأخطاء بنجاح في: Downloads/TarjimPlay\nاسم الملف: TarjimPlay_Errors_$stamp.txt"
        } catch (e: Exception) {
            uri?.let { try { contentResolver.delete(it, null, null) } catch (_: Exception) {} }
            AppLog.e("Diagnostics", "Could not export diagnostic log to Downloads", e)
            body.text = body.text.toString() +
                "\n\nفشل حفظ سجل الأخطاء: ${e.javaClass.simpleName}: ${e.message ?: "سبب غير معروف"}"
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
        text.append("\nملاحظة التوصيل: PlayStation 5 هو اسم العرض للمدخل الموصول فعلياً بكيبل HDMI 1 على تلفازك؛ لا نعامله كمنفذ ثانٍ.\n")
        text.append("\n================ فحص HDMI المبسّط ================\n")
        text.append(HdmiCheckState.summary(this)).append('\n')
        text.append("\n================ معلومات الجهاز ================\n")
        text.append("Registered: ").append(settings.isRegistered)
            .append("  host=").append(settings.hostIp)
            .append("  ps5=").append(settings.isPs5).append('\n')
        text.append("----------------------------------------\n")
        AppLog.recent(80).forEach { text.append(it).append('\n') }
        body.text = text.toString()
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
}
