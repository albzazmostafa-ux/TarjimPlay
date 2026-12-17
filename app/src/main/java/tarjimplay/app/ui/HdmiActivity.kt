package tarjimplay.app.ui

import android.app.Activity
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.media.tv.TvContract
import android.media.tv.TvInputInfo
import android.media.tv.TvInputManager
import android.media.tv.TvView
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import tarjimplay.app.AppLog
import tarjimplay.app.ocr.MlKitOcrEngine
import tarjimplay.app.pipeline.Pipeline
import tarjimplay.app.remoteplay.WindowFrameTapper
import tarjimplay.app.settings.AppSettings
import tarjimplay.app.translate.HybridTranslator
import tarjimplay.app.tts.Narrator
import tarjimplay.core.ArabicText
import tarjimplay.core.Roi
import tarjimplay.core.StableTextGate
import tarjimplay.core.SubtitleScheduler
import tarjimplay.core.TranslationMemory
import java.util.concurrent.atomic.AtomicBoolean

/** HDMI passthrough viewer with the same OCR → Arabic translation → subtitle/TTS pipeline as Remote Play. */
class HdmiActivity : Activity() {
    private lateinit var tvView: TvView
    private lateinit var status: TextView
    private lateinit var subtitleBox: LinearLayout
    private lateinit var subtitleText: TextView
    private lateinit var panel: LinearLayout
    private lateinit var inputs: List<TvInputInfo>
    private lateinit var settings: AppSettings

    private val mainHandler = Handler(Looper.getMainLooper())
    private val hideSubtitle = Runnable { subtitleBox.visibility = View.GONE }
    private val hidePanel = Runnable { panel.visibility = View.GONE }
    @Volatile private var tapper: WindowFrameTapper? = null
    @Volatile private var pipeline: Pipeline? = null
    @Volatile private var narrator: Narrator? = null
    private val shutDown = AtomicBoolean(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        settings = AppSettings(this)
        val root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        tvView = TvView(this)
        tvView.setCallback(object : TvView.TvInputCallback() {
            override fun onConnectionFailed(inputId: String) = showStatus("تعذر الاتصال بمدخل HDMI")
            override fun onDisconnected(inputId: String) = showStatus("انقطع اتصال مدخل HDMI")
            override fun onVideoAvailable(inputId: String) {
                showStatus("تم عرض إشارة HDMI — جارٍ تشغيل الترجمة")
                startProcessing()
                mainHandler.removeCallbacks(hidePanel)
                mainHandler.postDelayed(hidePanel, 3500L)
            }
            override fun onVideoUnavailable(inputId: String, reason: Int) =
                showStatus("لا توجد إشارة فيديو على HDMI (رمز $reason)")
        })
        root.addView(tvView, FrameLayout.LayoutParams(-1, -1))

        panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(24), dp(16), dp(24), dp(16))
            setBackgroundColor(0xCC050B14.toInt())
        }
        status = TextView(this).apply {
            text = "جارٍ فحص مداخل HDMI…"
            setTextColor(Color.WHITE); textSize = 18f; gravity = Gravity.CENTER
        }
        panel.addView(status, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(12) })
        val controls = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        panel.addView(controls)
        controls.addView(Button(this).apply {
            text = "رجوع"; isFocusable = true; setOnClickListener { finish() }
        }, LinearLayout.LayoutParams(dp(150), dp(50)).apply { marginEnd = dp(10) })
        controls.addView(Button(this).apply {
            text = "اختيار HDMI"; isFocusable = true; setOnClickListener { showPortChoices(root) }
        }, LinearLayout.LayoutParams(dp(190), dp(50)))
        root.addView(panel, FrameLayout.LayoutParams(-1, -2, Gravity.TOP))

        subtitleBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(12), dp(8), dp(12), dp(8))
            background = GradientDrawable().apply {
                setColor(if (settings.subtitleCover) Color.BLACK else Color.argb(
                    settings.subtitleBgOpacity.coerceIn(0, 100) * 255 / 100, 0, 0, 0
                ))
                cornerRadius = dp(8).toFloat()
            }
            visibility = View.GONE
        }
        subtitleText = TextView(this).apply {
            setTextColor(settings.subtitleColor)
            textSize = settings.subtitleFontSize.toFloat()
            gravity = Gravity.CENTER
            textDirection = View.TEXT_DIRECTION_RTL
            textAlignment = View.TEXT_ALIGNMENT_CENTER
            setTypeface(typeface, android.graphics.Typeface.BOLD)
        }
        subtitleBox.addView(subtitleText, LinearLayout.LayoutParams(-1, -2))
        val subtitleParams = FrameLayout.LayoutParams(
            (resources.displayMetrics.widthPixels * settings.subtitleWidthPercent.coerceIn(30, 100) / 100),
            -2, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
        ).apply { bottomMargin = dp(52) }
        root.addView(subtitleBox, subtitleParams)
        setContentView(root)

        inputs = findHdmiInputs()
        AppLog.i(TAG, "HDMI passthrough inputs=${inputs.map { it.id }}")
        if (inputs.isEmpty()) {
            showStatus("لم يعثر التلفاز على مداخل HDMI عبر نظام TV Input")
        } else {
            tune(settings.hdmiPort.coerceIn(1, inputs.size))
        }
    }

    private fun startProcessing() {
        if (shutDown.get() || pipeline != null) return
        val speak: (String) -> Unit = if (settings.ttsEnabled) {
            val speed = settings.ttsSpeed
            val voice = Narrator(this).also { narrator = it }
            val speakAction: (String) -> Unit = { text: String -> voice.speak(text, speed) }
            speakAction
        } else {
            val noSpeech: (String) -> Unit = { _ -> }
            noSpeech
        }
        val translator = HybridTranslator(this)
        val pipe = Pipeline(
            ocr = MlKitOcrEngine(),
            memory = TranslationMemory(),
            translator = translator,
            scheduler = SubtitleScheduler(1200, 5000, 65, 500),
            roi = if (settings.roiEnabled) Roi.SUBTITLE_DEFAULT else null,
            gate = if (settings.stableWait) StableTextGate(2, 1500) else null,
            show = { text ->
                speak(text)
                val safe = ArabicText.rtlSafe(text)
                mainHandler.post {
                    if (!shutDown.get()) {
                        subtitleText.text = safe
                        subtitleBox.visibility = View.VISIBLE
                        mainHandler.removeCallbacks(hideSubtitle)
                        mainHandler.postDelayed(hideSubtitle, 4500L)
                    }
                }
            },
            onRecognized = { lines ->
                mainHandler.post {
                    if (!shutDown.get() && lines.isNotEmpty()) {
                        status.text = "تم التعرف على النص — جارٍ ترجمته"
                    }
                }
            }
        )
        pipeline = pipe
        tapper = WindowFrameTapper(window, 700L, 1280) { bitmap ->
            pipe.processFrame(bitmap, SystemClock.elapsedRealtime())
        }.also { it.start() }
        AppLog.i(TAG, "HDMI OCR/translation pipeline started")
    }

    private fun findHdmiInputs(): List<TvInputInfo> {
        val manager = getSystemService(Context.TV_INPUT_SERVICE) as? TvInputManager ?: return emptyList()
        return manager.getTvInputList().filter {
            it.getType() == TvInputInfo.TYPE_HDMI && it.isPassthroughInput()
        }.sortedBy { it.id }
    }

    private fun tune(port: Int) {
        val manager = getSystemService(Context.TV_INPUT_SERVICE) as? TvInputManager
        if (manager == null || port !in 1..inputs.size) {
            showStatus("مدخل HDMI غير متاح"); return
        }
        val input = inputs[port - 1]
        val state = manager.getInputState(input.id)
        AppLog.i(TAG, "tune HDMI $port id=${input.id} state=$state")
        if (state != TvInputManager.INPUT_STATE_CONNECTED) {
            showStatus("HDMI $port غير متصل حسب نظام التلفاز"); return
        }
        settings.hdmiPort = port
        showStatus("جارٍ فتح HDMI $port…")
        try {
            tvView.tune(input.id, TvContract.buildChannelUriForPassthroughInput(input.id))
        } catch (e: RuntimeException) {
            AppLog.e(TAG, "TvView.tune failed for ${input.id}", e)
            showStatus("فشل فتح HDMI $port: ${e.message ?: "خطأ"}")
        }
    }

    private fun showPortChoices(root: FrameLayout) {
        val manager = getSystemService(Context.TV_INPUT_SERVICE) as? TvInputManager ?: return
        val overlay = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
            setPadding(dp(32), dp(24), dp(32), dp(24)); setBackgroundColor(0xF2050B14.toInt())
        }
        overlay.addView(TextView(this).apply {
            text = "اختر مدخل HDMI"; textSize = 24f; setTextColor(Color.WHITE); gravity = Gravity.CENTER
        }, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(16) })
        inputs.forEachIndexed { index, input ->
            val port = index + 1
            val connected = manager.getInputState(input.id) == TvInputManager.INPUT_STATE_CONNECTED
            overlay.addView(Button(this).apply {
                text = "HDMI $port${if (connected) " — متصل" else " — غير متصل"}"
                isFocusable = true; isEnabled = connected
                setOnClickListener {
                    root.removeView(overlay)
                    panel.visibility = View.VISIBLE
                    tune(port)
                }
            }, LinearLayout.LayoutParams(dp(320), dp(54)).apply { bottomMargin = dp(8) })
        }
        overlay.addView(Button(this).apply {
            text = "إلغاء"; isFocusable = true; setOnClickListener { root.removeView(overlay) }
        }, LinearLayout.LayoutParams(dp(320), dp(50)))
        root.addView(overlay, FrameLayout.LayoutParams(-1, -1, Gravity.CENTER))
        overlay.requestFocus()
    }

    private fun showStatus(message: String) {
        if (::status.isInitialized) status.text = message
        AppLog.i(TAG, message)
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN &&
            (event.keyCode == KeyEvent.KEYCODE_MENU || event.keyCode == KeyEvent.KEYCODE_INFO)) {
            panel.visibility = if (panel.visibility == View.VISIBLE) View.GONE else View.VISIBLE
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    private fun shutdown() {
        if (!shutDown.compareAndSet(false, true)) return
        mainHandler.removeCallbacksAndMessages(null)
        val t = tapper.also { tapper = null }
        val p = pipeline.also { pipeline = null }
        val n = narrator.also { narrator = null }
        Thread({
            try { t?.stop() } catch (e: Throwable) { AppLog.e(TAG, "HDMI tapper stop failed", e) }
            try { p?.close() } catch (e: Throwable) { AppLog.e(TAG, "HDMI pipeline close failed", e) }
            try { n?.close() } catch (e: Throwable) { AppLog.e(TAG, "HDMI narrator close failed", e) }
        }, "HdmiShutdown").also { it.isDaemon = true; it.start() }
    }

    override fun onDestroy() {
        shutdown()
        if (::tvView.isInitialized) tvView.reset()
        super.onDestroy()
    }

    companion object { private const val TAG = "HdmiActivity" }
}
