package tarjimplay.app.ui

import android.app.Activity
import android.content.Context
import android.graphics.Color
import android.graphics.Bitmap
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
import android.content.Intent
import android.provider.Settings
import android.view.KeyEvent
import android.view.View
import android.widget.Button
import android.widget.ImageView
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import tarjimplay.app.AppLog
import tarjimplay.app.capture.AccessibilityCaptureService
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
    private lateinit var capturePreview: ImageView
    private lateinit var resultPanel: LinearLayout
    private lateinit var resultTitle: TextView
    private lateinit var resultDetails: TextView
    private var lastCapture: Bitmap? = null
    private var capturePending = false
    private val captureTimeout = Runnable {
        if (capturePending && !isFinishing) {
            capturePending = false
            showCaptureResult(
                "لم تصل نتيجة الالتقاط",
                "انتهت مهلة الانتظار. هذا لا يثبت أن HDMI فشل؛ قد تكون خدمة Accessibility لم تُرجع صورة.",
                Color.rgb(255, 190, 70)
            )
        }
    }
    private lateinit var inputs: List<TvInputInfo>
    private var hdmi1Input: TvInputInfo? = null
    @Volatile private var hdmi1VideoAvailable = false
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
            override fun onConnectionFailed(inputId: String) {
                if (inputId == hdmi1Input?.id) hdmi1VideoAvailable = false
                showStatus("تعذر الاتصال بمدخل HDMI")
            }
            override fun onDisconnected(inputId: String) {
                if (inputId == hdmi1Input?.id) hdmi1VideoAvailable = false
                showStatus("انقطع اتصال مدخل HDMI")
            }
            override fun onVideoAvailable(inputId: String) {
                if (inputId != hdmi1Input?.id) return
                hdmi1VideoAvailable = true
                showStatus("نظام التلفاز أكد وصول فيديو من HDMI 1 — يمكنك اختبار الالتقاط")
                mainHandler.removeCallbacks(hidePanel)
                mainHandler.postDelayed(hidePanel, 3500L)
            }
            override fun onVideoUnavailable(inputId: String, reason: Int) {
                if (inputId == hdmi1Input?.id) hdmi1VideoAvailable = false
                if (inputId == hdmi1Input?.id) showStatus("لا توجد إشارة فيديو على HDMI 1 (رمز $reason)")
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
        panel.addView(status, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(12) })
        val controls = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        panel.addView(controls)
        controls.addView(Button(this).apply {
            text = "إعدادات Accessibility"
            isFocusable = true
            setOnClickListener {
                try { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
                catch (error: Throwable) { showStatus("تعذّر فتح إعدادات إمكانية الوصول: ${error.message}") }
            }
        }, LinearLayout.LayoutParams(dp(220), dp(50)).apply { marginEnd = dp(10) })
        controls.addView(Button(this).apply {
            text = "اختبار التقاط الصورة"
            isFocusable = true
            setOnClickListener {
                if (capturePending) return@setOnClickListener
                capturePending = true
                resultPanel.visibility = View.GONE
                capturePreview.visibility = View.GONE
                panel.visibility = View.GONE
                showStatus("جارٍ التقاط صورة الشاشة… انتظر 8 ثوانٍ")
                mainHandler.removeCallbacks(captureTimeout)
                mainHandler.postDelayed(captureTimeout, 8000L)
                mainHandler.postDelayed({
                    if (!AccessibilityCaptureService.requestOneShot()) {
                        mainHandler.removeCallbacks(captureTimeout)
                        capturePending = false
                        showCaptureResult(
                            "فشل الاختبار: الخدمة غير مفعّلة",
                            "افتح إعدادات Accessibility وفعّل خدمة TarjimPlay، ثم أعد الاختبار.",
                            Color.RED
                        )
                    }
                }, 900L)
            }
        }, LinearLayout.LayoutParams(dp(220), dp(50)).apply { marginEnd = dp(10) })
        controls.addView(Button(this).apply {
            text = "رجوع"; isFocusable = true; setOnClickListener { finish() }
        }, LinearLayout.LayoutParams(dp(130), dp(50)))
        root.addView(panel, FrameLayout.LayoutParams(-1, -2, Gravity.TOP))

        capturePreview = ImageView(this).apply {
            visibility = View.GONE
            scaleType = ImageView.ScaleType.FIT_CENTER
            setBackgroundColor(0xFF050B14.toInt())
            contentDescription = "معاينة صورة الالتقاط من Accessibility"
        }
        root.addView(capturePreview, FrameLayout.LayoutParams(
            -1, -1, Gravity.CENTER
        ).apply {
            leftMargin = dp(28); rightMargin = dp(28)
            topMargin = dp(150); bottomMargin = dp(150)
        })

        resultPanel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(20), dp(14), dp(20), dp(14))
            background = GradientDrawable().apply {
                setColor(0xEE07111F.toInt())
                cornerRadius = dp(14).toFloat()
                setStroke(dp(2), 0xFF5B7595.toInt())
            }
            visibility = View.GONE
        }
        resultTitle = TextView(this).apply {
            text = "نتيجة اختبار الالتقاط"
            setTextColor(Color.WHITE); textSize = 21f
            gravity = Gravity.CENTER
        }
        resultPanel.addView(resultTitle, LinearLayout.LayoutParams(-1, -2))
        resultDetails = TextView(this).apply {
            text = ""
            setTextColor(Color.WHITE); textSize = 16f
            gravity = Gravity.CENTER
            setPadding(0, dp(8), 0, dp(10))
        }
        resultPanel.addView(resultDetails, LinearLayout.LayoutParams(-1, -2))
        resultDetails.text = "سيتم التحقق من حالة مدخل HDMI 1 وإشارة الفيديو من نظام التلفاز. لا يمكن اعتبار مجرد ظهور صورة على الشاشة دليلاً على مصدرها."
        val bottomActions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        bottomActions.addView(Button(this).apply {
            text = "إعادة الاختبار"; isFocusable = true
            setOnClickListener {
                resultPanel.visibility = View.GONE
                capturePreview.visibility = View.GONE
                panel.visibility = View.VISIBLE
                status.text = "اضغط اختبار التقاط الصورة لإعادة المحاولة"
            }
        }, LinearLayout.LayoutParams(dp(190), dp(48)).apply { marginEnd = dp(8) })
        bottomActions.addView(Button(this).apply {
            text = "إخفاء المعاينة"; isFocusable = true
            setOnClickListener {
                resultPanel.visibility = View.GONE
                capturePreview.visibility = View.GONE
                panel.visibility = View.VISIBLE
            }
        }, LinearLayout.LayoutParams(dp(170), dp(48)))
        resultPanel.addView(bottomActions, LinearLayout.LayoutParams(-1, -2).apply {
            topMargin = dp(8)
        })
        root.addView(resultPanel, FrameLayout.LayoutParams(
            -1, -2, Gravity.BOTTOM
        ).apply { leftMargin = dp(20); rightMargin = dp(20); bottomMargin = dp(16) })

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
        AccessibilityCaptureService.resultListener = { bitmap, message ->
            mainHandler.removeCallbacks(captureTimeout)
            capturePending = false
            showStatus(message)
            if (bitmap == null) {
                showCaptureResult("فشل التقاط الصورة", message, Color.RED)
            } else if (!isFinishing) {
                try {
                    lastCapture?.recycle()
                    lastCapture = bitmap
                    capturePreview.setImageBitmap(bitmap)
                    capturePreview.visibility = View.VISIBLE
                    val file = java.io.File(cacheDir, "accessibility_hdmi1_test.png")
                    file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
                    val luma = sampledLuma(bitmap)
                    AppLog.i(TAG, "Accessibility frame saved=${file.name}, size=${bitmap.width}x${bitmap.height}, meanLuma=${"%.1f".format(luma)}")
                    val input = hdmi1Input
                    val manager = getSystemService(Context.TV_INPUT_SERVICE) as? TvInputManager
                    val inputConnected = input != null &&
                        manager?.getInputState(input.id) == TvInputManager.INPUT_STATE_CONNECTED
                    val videoConfirmed = inputConnected && hdmi1VideoAvailable
                    when {
                        !inputConnected -> showCaptureResult(
                            "لم يتم إثبات اتصال HDMI 1",
                            "تم التقاط صورة للشاشة (${bitmap.width}×${bitmap.height})، لكن نظام التلفاز لا يؤكد أن مدخل HDMI 1 متصل. لا يمكن اعتماد هذه الصورة كصورة من PS5.",
                            Color.RED
                        )
                        !videoConfirmed -> showCaptureResult(
                            "HDMI 1 متصل لكن الفيديو غير مؤكد",
                            "تم التقاط صورة (${bitmap.width}×${bitmap.height})، لكن نظام التلفاز لم يؤكد توفر فيديو على HDMI 1 وقت الاختبار. النتيجة غير حاسمة.",
                            Color.rgb(255, 190, 70)
                        )
                        luma < 3.0 -> showCaptureResult(
                            "إشارة HDMI موجودة — الصورة الملتقطة سوداء",
                            "نظام التلفاز يؤكد اتصال HDMI 1 وتوفر الفيديو، لكن لقطة Accessibility شبه سوداء. واجهة الالتقاط لم تستطع قراءة صورة HDMI بشكل صالح.",
                            Color.RED
                        )
                        else -> showCaptureResult(
                            "تم تأكيد إشارة فيديو HDMI 1",
                            "نظام التلفاز يؤكد أن HDMI 1 متصل ويعرض فيديو، وتم التقاط صورة شاشة غير سوداء (${bitmap.width}×${bitmap.height}). لكن Android لا يوفر دليلاً مستقلاً بأن بكسلات لقطة Accessibility نفسها مأخوذة من طبقة HDMI؛ لذلك هذه نتيجة تأكيد للإشارة والالتقاط معاً، وليست إثباتاً بصرياً قاطعاً لمحتوى PS5.",
                            Color.rgb(255, 190, 70)
                        )
                    }
                } catch (error: Throwable) {
                    AppLog.e(TAG, "Could not display/save Accessibility screenshot", error)
                    showCaptureResult("تعذّر عرض الصورة", "وصلت نتيجة الالتقاط لكن فشل عرضها: ${error.message}", Color.RED)
                }
            }
            panel.visibility = View.VISIBLE
        }

        inputs = findHdmiInputs()
        inputs.forEach { input ->
            AppLog.i(TAG, "HDMI discovered label=${input.loadLabel(this)} id=${input.id} port=${input.hdmiDeviceInfo?.portId}")
        }
        hdmi1Input = findHdmi1Input(inputs)
        if (hdmi1Input == null) {
            showStatus("لم أستطع تحديد HDMI 1 بشكل موثوق. لن أختار أول مدخل عشوائياً؛ تحقق من اسم/رقم المنفذ في إعدادات التلفاز.")
        } else {
            settings.hdmiPort = 1
            showStatus("تم تحديد HDMI 1: ${hdmi1Input!!.loadLabel(this)}")
            tune(1)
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

    private fun showCaptureResult(title: String, details: String, accent: Int) {
        if (!::resultPanel.isInitialized || isFinishing) return
        resultTitle.text = title
        resultTitle.setTextColor(accent)
        resultDetails.text = details
        resultPanel.visibility = View.VISIBLE
        panel.visibility = View.GONE
        resultPanel.post {
            val actions = resultPanel.getChildAt(2) as? LinearLayout
            actions?.getChildAt(0)?.requestFocus()
        }
        AppLog.i(TAG, "Capture test result: $title — $details")
    }

    private fun sampledLuma(bitmap: Bitmap): Double {
        var sum = 0L
        var count = 0
        for (yi in 0 until 5) for (xi in 0 until 8) {
            val x = ((xi + 0.5) * bitmap.width / 8).toInt().coerceIn(0, bitmap.width - 1)
            val y = ((yi + 0.5) * bitmap.height / 5).toInt().coerceIn(0, bitmap.height - 1)
            val pixel = bitmap.getPixel(x, y)
            val r = (pixel shr 16) and 0xff
            val g = (pixel shr 8) and 0xff
            val b = pixel and 0xff
            sum += (299 * r + 587 * g + 114 * b) / 1000
            count++
        }
        return if (count == 0) 0.0 else sum.toDouble() / count
    }

    private fun findHdmiInputs(): List<TvInputInfo> {
        val manager = getSystemService(Context.TV_INPUT_SERVICE) as? TvInputManager ?: return emptyList()
        return manager.getTvInputList().filter {
            it.getType() == TvInputInfo.TYPE_HDMI && it.isPassthroughInput()
        }
    }

    private fun findHdmi1Input(candidates: List<TvInputInfo>): TvInputInfo? {
        // Prefer the platform HDMI port identifier. Never assume that the first sorted input is HDMI 1.
        val byPort = candidates.filter { it.hdmiDeviceInfo?.portId == 1 }
        if (byPort.size == 1) return byPort.first()
        if (byPort.size > 1) return null

        // Some TV vendors omit HdmiDeviceInfo; use only an explicit HDMI 1 label/id as fallback.
        val explicit = candidates.filter { input ->
            val label = input.loadLabel(this).toString().lowercase()
            val id = input.id.lowercase()
            Regex("(^|[^a-z0-9])hdmi[\\s_-]*1([^0-9]|$)").containsMatchIn(label) ||
                Regex("(^|[^a-z0-9])hdmi[\\s_-]*1([^0-9]|$)").containsMatchIn(id)
        }
        return explicit.singleOrNull()
    }

    private fun tune(port: Int) {
        val manager = getSystemService(Context.TV_INPUT_SERVICE) as? TvInputManager
        if (manager == null || port != 1 || inputs.isEmpty()) {
            showStatus("هذا الإصدار مخصص لمدخل HDMI 1 فقط"); return
        }
        val input = hdmi1Input
        if (input == null) {
            showStatus("تعذر تحديد HDMI 1 بشكل موثوق؛ لم يتم فتح أي مدخل")
            return
        }
        hdmi1VideoAvailable = false
        val state = manager.getInputState(input.id)
        AppLog.i(TAG, "tune locked HDMI 1 label=${input.loadLabel(this)} id=${input.id} state=$state")
        if (state != TvInputManager.INPUT_STATE_CONNECTED) {
            showStatus("HDMI 1 غير متصل حسب نظام التلفاز"); return
        }
        settings.hdmiPort = 1
        showStatus("جارٍ فتح HDMI 1…")
        try {
            tvView.tune(input.id, TvContract.buildChannelUriForPassthroughInput(input.id))
        } catch (e: RuntimeException) {
            AppLog.e(TAG, "TvView.tune failed for ${input.id}", e)
            showStatus("فشل فتح HDMI 1: ${e.message ?: "خطأ"}")
        }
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
        capturePending = false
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
        AccessibilityCaptureService.resultListener = null
        shutdown()
        if (::tvView.isInitialized) tvView.reset()
        lastCapture?.recycle()
        lastCapture = null
        super.onDestroy()
    }

    companion object { private const val TAG = "HdmiActivity" }
}
