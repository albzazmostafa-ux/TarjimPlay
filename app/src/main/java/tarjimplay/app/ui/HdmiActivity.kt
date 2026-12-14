package tarjimplay.app.ui

import android.app.Activity
import android.content.Context
import android.graphics.Color
import android.media.tv.TvContract
import android.media.tv.TvInputInfo
import android.media.tv.TvInputManager
import android.media.tv.TvView
import android.os.Bundle
import android.view.Gravity
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import tarjimplay.app.AppLog
import tarjimplay.app.settings.AppSettings

/** Real HDMI passthrough viewer based on GameTranslator's TvView implementation. */
class HdmiActivity : Activity() {
    private lateinit var tvView: TvView
    private lateinit var status: TextView
    private lateinit var inputs: List<TvInputInfo>
    private lateinit var settings: AppSettings

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        settings = AppSettings(this)
        val root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        tvView = TvView(this)
        tvView.setCallback(object : TvView.TvInputCallback() {
            override fun onConnectionFailed(inputId: String) = showStatus("تعذر الاتصال بمدخل HDMI")
            override fun onDisconnected(inputId: String) = showStatus("انقطع اتصال مدخل HDMI")
            override fun onVideoAvailable(inputId: String) = showStatus("تم عرض إشارة HDMI")
            override fun onVideoUnavailable(inputId: String, reason: Int) = showStatus("لا توجد إشارة فيديو على HDMI (رمز $reason)")
        })
        root.addView(tvView, FrameLayout.LayoutParams(-1, -1))

        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
            setPadding(dp(24), dp(16), dp(24), dp(16)); setBackgroundColor(0xCC050B14.toInt())
        }
        status = TextView(this).apply { text = "جارٍ فحص مداخل HDMI…"; setTextColor(Color.WHITE); textSize = 18f; gravity = Gravity.CENTER }
        panel.addView(status, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(12) })
        val controls = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        panel.addView(controls)
        controls.addView(Button(this).apply { text = "رجوع"; isFocusable = true; setOnClickListener { finish() } },
            LinearLayout.LayoutParams(dp(170), dp(50)).apply { marginEnd = dp(10) })
        val choose = Button(this).apply { text = "اختيار HDMI"; isFocusable = true; setOnClickListener { showPortChoices(root) } }
        controls.addView(choose, LinearLayout.LayoutParams(dp(210), dp(50)))
        root.addView(panel, FrameLayout.LayoutParams(-1, -2, Gravity.TOP))
        setContentView(root)

        inputs = findHdmiInputs()
        AppLog.i(TAG, "HDMI passthrough inputs=${inputs.map { it.id }}")
        if (inputs.isEmpty()) {
            showStatus("لم يعثر التلفاز على مداخل HDMI عبر نظام TV Input")
            choose.isEnabled = false
        } else {
            val savedPort = settings.hdmiPort.coerceIn(1, inputs.size)
            tune(savedPort)
        }
    }

    private fun findHdmiInputs(): List<TvInputInfo> {
        val manager = getSystemService(Context.TV_INPUT_SERVICE) as? TvInputManager ?: return emptyList()
        return manager.getTvInputList().filter { it.getType() == TvInputInfo.TYPE_HDMI && it.isPassthroughInput() }.sortedBy { it.id }
    }

    private fun tune(port: Int) {
        val manager = getSystemService(Context.TV_INPUT_SERVICE) as? TvInputManager
        if (manager == null || port !in 1..inputs.size) { showStatus("مدخل HDMI غير متاح"); return }
        val input = inputs[port - 1]
        val state = manager.getInputState(input.id)
        AppLog.i(TAG, "tune HDMI $port id=${input.id} state=$state")
        if (state != TvInputManager.INPUT_STATE_CONNECTED) { showStatus("HDMI $port غير متصل حسب نظام التلفاز"); return }
        settings.hdmiPort = port
        showStatus("جارٍ فتح HDMI $port…")
        try { tvView.tune(input.id, TvContract.buildChannelUriForPassthroughInput(input.id)) }
        catch (e: RuntimeException) { AppLog.e(TAG, "TvView.tune failed for ${input.id}", e); showStatus("فشل فتح HDMI $port: ${e.message ?: "خطأ"}") }
    }

    private fun showPortChoices(root: FrameLayout) {
        val manager = getSystemService(Context.TV_INPUT_SERVICE) as? TvInputManager ?: return
        val overlay = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER; setPadding(dp(32), dp(24), dp(32), dp(24)); setBackgroundColor(0xF2050B14.toInt()) }
        overlay.addView(TextView(this).apply { text = "اختر مدخل HDMI"; textSize = 24f; setTextColor(Color.WHITE); gravity = Gravity.CENTER },
            LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(16) })
        inputs.forEachIndexed { index, input ->
            val port = index + 1
            val connected = manager.getInputState(input.id) == TvInputManager.INPUT_STATE_CONNECTED
            overlay.addView(Button(this).apply {
                text = "HDMI $port${if (connected) " — متصل" else " — غير متصل"}"
                isFocusable = true; isEnabled = connected
                setOnClickListener { root.removeView(overlay); tune(port) }
            }, LinearLayout.LayoutParams(dp(320), dp(54)).apply { bottomMargin = dp(8) })
        }
        overlay.addView(Button(this).apply { text = "إلغاء"; isFocusable = true; setOnClickListener { root.removeView(overlay) } },
            LinearLayout.LayoutParams(dp(320), dp(50)))
        root.addView(overlay, FrameLayout.LayoutParams(-1, -1, Gravity.CENTER))
        overlay.requestFocus()
    }

    private fun showStatus(message: String) { if (::status.isInitialized) status.text = message; AppLog.i(TAG, message) }
    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()
    override fun onDestroy() { if (::tvView.isInitialized) tvView.reset(); super.onDestroy() }
    companion object { private const val TAG = "HdmiActivity" }
}
