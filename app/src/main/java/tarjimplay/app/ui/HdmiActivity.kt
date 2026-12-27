package tarjimplay.app.ui

import android.app.Activity
import android.content.Context
import android.content.Intent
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
import tarjimplay.app.HdmiCheckState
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

/** HDMI passthrough viewer with the OCR → Arabic translation → subtitle/TTS pipeline. */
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
        HdmiCheckState.reset(this)
        val root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        tvView = TvView(this)
        tvView.setCallback(object : TvView.TvInputCallback() {
            override fun onConnectionFailed(inputId: String) {
                HdmiCheckState.set(this@HdmiActivity, "video", HdmiCheckState.FAIL, "فشل TvView في الاتصال بالمدخل: $inputId")
                showStatus("تعذر الاتصال بمدخل HDMI")
            }
            override fun onDisconnected(inputId: String) {
                HdmiCheckState.set(this@HdmiActivity, "video", HdmiCheckState.FAIL, "انقطع اتصال المدخل: $inputId")
                showStatus("انقطع اتصال مدخل HDMI")
            }
            override fun onVideoAvailable(inputId: String) {
                HdmiCheckState.set(this@HdmiActivity, "video", HdmiCheckState.PASS, "أبلغ TvView عن توفر فيديو للمدخل $inputId؛ هذا لا يؤكد بعد أن بكسلات PS5 قابلة للالتقاط.")
                showStatus("وصل فيديو إلى نافذة التلفاز. الالتقاط والترجمة لم يبدآ؛ شغّل الترجمة يدوياً عند الحاجة.")
                AppLog.i(TAG, "TvView video available; translation remains OFF until user presses the translation button")
            }
            override fun onVideoUnavailable(inputId: String, reason: Int) {
                HdmiCheckState.set(this@HdmiActivity, "video", HdmiCheckState.FAIL, "TvView لا يرى فيديو على $inputId؛ رمز الحالة: $reason")
                showStatus("لا توجد إشارة فيديو على HDMI (رمز $reason)")
            }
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
        panel.addView(status, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) })
        val inputExplanation = TextView(this).apply {
            text = "توضيح التوصيل: PlayStation 5 هو اسم المدخل نفسه الموصول بكيبل HDMI 1، وليس منفذاً آخر."
            setTextColor(0xFFE5C07B.toInt())
            textSize = 14f
            gravity = Gravity.CENTER
        }
        panel.addView(inputExplanation, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(12) })
        val controls = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        panel.addView(controls)
        controls.addView(Button(this).apply {
            text = "رجوع"; isFocusable = true; setOnClickListener { finish() }
        }, LinearLayout.LayoutParams(dp(150), dp(50)).apply { marginEnd = dp(10) })
        controls.addView(Button(this).apply {
            text = "تشغيل الترجمة يدوياً"
            isFocusable = true
            setOnClickListener {
                if (pipeline == null) {
                    AppLog.i(TAG, "User explicitly enabled HDMI OCR/translation")
                    showStatus("تم تشغيل الترجمة يدوياً")
                    startProcessing()
                } else showStatus("الترجمة تعمل بالفعل")
            }
        }, LinearLayout.LayoutParams(dp(250), dp(50)))
        val reportButton = Button(this).apply {
            text = "عرض تقرير الفحص خطوة بخطوة"
            isFocusable = true
            setOnClickListener { startActivity(Intent(this@HdmiActivity, DiagnosticsActivity::class.java)) }
        }
        panel.addView(reportButton, LinearLayout.LayoutParams(dp(300), dp(48)).apply { topMargin = dp(10) })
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

        // Prefer TCL's friendly PS5 label. On this user's TV it aliases the same physical HDMI 1 socket.
        // If TCL omits the friendly label, use the explicit HDMI 1 label as the same source.
        inputs = findHdmiInputs()
        inputs.forEach { input ->
            AppLog.i(TAG, "HDMI discovered label=${input.loadLabel(this)} id=${input.id}")
        }
        if (inputs.isEmpty()) {
            HdmiCheckState.set(this, "tv_service", HdmiCheckState.FAIL, "لم يُرجع نظام Android TV أي مدخل HDMI من نوع passthrough.")
            HdmiCheckState.set(this, "hdmi1", HdmiCheckState.FAIL, "لم يعثر التطبيق على أي مدخل HDMI.")
            showStatus("لم يعثر التلفاز على مداخل HDMI عبر نظام TV Input")
        } else {
            HdmiCheckState.set(this, "tv_service", HdmiCheckState.PASS, "خدمة TV Input تعمل وأعادت ${inputs.size} مدخل/مداخل HDMI.")
            val ps5Inputs = inputs.filter { input ->
                val label = input.loadLabel(this).toString()
                label.contains("PlayStation", true) || label.contains("PS5", true)
            }
            val selected = when {
                ps5Inputs.size == 1 -> ps5Inputs.single()
                ps5Inputs.size > 1 -> null
                else -> findInputForPort(1)
            }
            if (selected == null) {
                val labels = inputs.joinToString { "${it.loadLabel(this)} (${it.id})" }
                HdmiCheckState.set(this, "hdmi1", HdmiCheckState.WARN,
                    "ظهرت مداخل HDMI لكن تعذر اختيار مدخل PS5 بشكل فريد. المداخل: $labels")
                showStatus("اختر مدخل PS5 من إعدادات التلفاز؛ لم يتم اختيار HDMI عشوائياً")
            } else {
                val label = selected.loadLabel(this).toString()
                val reason = if (ps5Inputs.size == 1) "PS5_FRIENDLY_LABEL_FOR_PHYSICAL_HDMI1" else "PHYSICAL_HDMI1"
                AppLog.i(TAG, "Auto-selected TV input label=$label id=${selected.id} reason=$reason physicalPort=HDMI1 alias=PlayStation5")
                HdmiCheckState.set(this, "hdmi1", HdmiCheckState.PASS,
                    "تم اختيار مدخل PS5 المتصل فعلياً بكيبل HDMI 1. قد تعرض TCL الاسم PlayStation 5؛ الاسمان يشيران إلى التوصيل نفسه وليس إلى مدخلين مختلفين.")
                tuneInput(selected)
            }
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
                AppLog.i(TAG, "Translation result delivered to subtitle overlay: chars=${text.length}")
                HdmiCheckState.set(this@HdmiActivity, "translation", HdmiCheckState.PASS,
                    "وصلت نتيجة ترجمة إلى طبقة الترجمة (${text.length} حرفاً).")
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
                        HdmiCheckState.set(this@HdmiActivity, "pipeline", HdmiCheckState.PASS, "اكتشف OCR نصاً على الإطار. تأكد أن النص من اللعبة وليس من واجهة التلفاز.")
                        status.text = "تم اكتشاف النص: ${lines.first().take(70)} — جارٍ طلب الترجمة"
                        AppLog.i(TAG, "OCR recognized lines=${lines.size}; first=${lines.first().take(180)}")
                    }
                }
            },
            onTranslationFailed = { source ->
                mainHandler.post {
                    if (!shutDown.get()) {
                        HdmiCheckState.set(this@HdmiActivity, "translation", HdmiCheckState.FAIL,
                            "تم التعرف على النص لكن لم تصل ترجمة صالحة. النص: ${source.take(100)}. راجع أخطاء HybridTranslator/Translator في السجل.")
                        showStatus("تم اكتشاف النص لكن تعذرت ترجمته؛ راجع الاتصال/سجل الترجمة")
                    }
                }
            }
        )
        pipeline = pipe
        HdmiCheckState.set(this, "pipeline", HdmiCheckState.WARN, "بدأ مسار OCR والترجمة، لكن نجاحه الفعلي يتطلب أن يحتوي الإطار الملتقط على نص اللعبة.")
        tapper = WindowFrameTapper(
            window = window,
            intervalMs = 700L,
            outputWidth = 1280,
            onFrame = { bitmap ->
                pipe.processFrame(bitmap, SystemClock.elapsedRealtime())
            },
            onCaptureStatus = { result, detail ->
                val state = when (result) {
                    "PASS" -> HdmiCheckState.PASS
                    "WARN" -> HdmiCheckState.WARN
                    else -> HdmiCheckState.FAIL
                }
                HdmiCheckState.set(this@HdmiActivity, "pixelcopy", state, detail)
                AppLog.i(TAG, "PixelCopy capture path status=$result detail=$detail")
            }
        ).also { it.start() }
        AppLog.i(TAG, "HDMI OCR/translation pipeline started")
    }

    private fun findHdmiInputs(): List<TvInputInfo> {
        val manager = getSystemService(Context.TV_INPUT_SERVICE) as? TvInputManager
        if (manager == null) {
            AppLog.e(TAG, "TV_INPUT_SERVICE is unavailable")
            HdmiCheckState.set(this, "tv_service", HdmiCheckState.FAIL, "خدمة TV_INPUT_SERVICE غير متاحة على هذا النظام.")
            return emptyList()
        }
        val found = manager.getTvInputList().filter {
            it.getType() == TvInputInfo.TYPE_HDMI && it.isPassthroughInput()
        }
        found.forEach { input ->
            val label = input.loadLabel(this).toString()
            val state = manager.getInputState(input.id)
            AppLog.i(TAG, "HDMI input discovered label=$label id=${input.id} state=$state")
        }
        return found.sortedBy { it.loadLabel(this).toString().lowercase() }
    }

    /**
     * Resolve the requested HDMI port only when the Android TV input label explicitly
     * identifies that port. Never assume the alphabetically first input is HDMI 1.
     */
    private fun findInputForPort(port: Int): TvInputInfo? {
        val wanted = Regex("(?i)HDMI[\\s_-]*" + Regex.escape(port.toString()) + "(?![0-9])")
        val matches = inputs.filter { input ->
            wanted.containsMatchIn(input.loadLabel(this).toString())
        }
        if (matches.size > 1) {
            AppLog.e(TAG, "Ambiguous HDMI port mapping for port=$port matches=" +
                matches.joinToString { "${it.loadLabel(this)}:${it.id}" })
            return null
        }
        return matches.singleOrNull()
    }

    private fun tuneInput(input: TvInputInfo) {
        val manager = getSystemService(Context.TV_INPUT_SERVICE) as? TvInputManager
        if (manager == null) {
            HdmiCheckState.set(this, "hdmi1", HdmiCheckState.FAIL, "تعذر الوصول إلى خدمة التلفاز.")
            showStatus("خدمة مداخل التلفاز غير متاحة")
            return
        }
        val label = input.loadLabel(this).toString()
        // On this TCL, the friendly label "PlayStation 5" is the same physical socket as HDMI 1.
        settings.hdmiPort = if (label.contains("PlayStation", true) || label.contains("PS5", true)) {
            1
        } else {
            Regex("(?i)HDMI[\\s_-]*(\\d+)").find(label)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: settings.hdmiPort
        }
        val state = manager.getInputState(input.id)
        AppLog.i(TAG, "tune selected input label=$label id=${input.id} state=$state physicalPort=HDMI ${settings.hdmiPort}")
        if (state != TvInputManager.INPUT_STATE_CONNECTED) {
            HdmiCheckState.set(this, "hdmi1", HdmiCheckState.WARN,
                "اسم المدخل المختار $label، والكيبل الفعلي HDMI ${settings.hdmiPort}. حالة Android TV الحالية state=$state غير مؤكدة؛ هذا لا يعني وجود منفذ ثانٍ.")
            showStatus("المدخل نفسه: كيبل HDMI ${settings.hdmiPort} — اسم العرض: $label. حالة النظام غير مؤكدة.")
            // Still attempt tune: some TV vendors report stale/ambiguous input state values.
        } else {
            HdmiCheckState.set(this, "hdmi1", HdmiCheckState.PASS,
                "تم تحديد $label؛ وهو الاسم الذي تعرضه TCL للمدخل الموصول بكيبل HDMI ${settings.hdmiPort}.")
        }
        showStatus("جارٍ فتح المدخل نفسه: كيبل HDMI ${settings.hdmiPort} (اسم الشاشة: $label)…")
        try {
            tvView.tune(input.id, TvContract.buildChannelUriForPassthroughInput(input.id))
            HdmiCheckState.set(this, "video", HdmiCheckState.RUNNING,
                "أُرسل طلب فتح $label (id=${input.id}) إلى TvView؛ ننتظر onVideoAvailable.")
        } catch (e: RuntimeException) {
            HdmiCheckState.set(this, "video", HdmiCheckState.FAIL, "فشل TvView.tune للمدخل $label: ${e.message ?: "خطأ"}")
            AppLog.e(TAG, "TvView.tune failed for $label (${input.id})", e)
            showStatus("فشل فتح $label: ${e.message ?: "خطأ"}")
        }
    }

    private fun showStatus(message: String) {
        if (isFinishing || isDestroyed) {
            AppLog.i(TAG, "Status update ignored after Activity shutdown: $message")
            return
        }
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
