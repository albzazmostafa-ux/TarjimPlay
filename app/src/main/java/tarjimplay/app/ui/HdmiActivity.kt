package tarjimplay.app.ui

import android.app.Activity
import android.content.Intent
import android.content.ComponentName
import android.content.ServiceConnection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.content.Context
import android.graphics.Color
import android.graphics.BitmapFactory
import android.net.Uri
import android.content.BroadcastReceiver
import android.content.IntentFilter
import androidx.core.content.ContextCompat
import android.app.AlertDialog
import android.widget.ImageView
import android.graphics.drawable.GradientDrawable
import android.media.tv.TvContract
import android.media.tv.TvInputInfo
import android.media.tv.TvInputManager
import android.media.tv.TvView
import android.os.Bundle
import android.os.IBinder
import android.content.pm.PackageManager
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
import android.media.MediaScannerConnection
import tarjimplay.app.AppLog
import tarjimplay.app.HdmiCheckState
import tarjimplay.app.capture.ProjectionCaptureService
import tarjimplay.app.capture.shizuku.IShizukuShellService
import tarjimplay.app.capture.shizuku.ShizukuShellUserService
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
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import rikka.shizuku.Shizuku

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
    private val projectionRequestCode = 7402
    private val shizukuRequestCode = 7403
    // Capture checks are independent. Shizuku never starts automatically after the image test.
    @Volatile private var unifiedTestPending = false
    private val unifiedShizukuRunnable = Runnable {
        if (unifiedTestPending && !isFinishing && !isDestroyed) {
            AppLog.i(TAG, "Unified test: proceeding to Shizuku regardless of MediaProjection result")
            showStatus("اكتمل وقت اختبار الصورة — نبدأ اختبار Shizuku الآن")
            requestShizukuTest()
        }
    }
    private val shizukuBindTimeout = Runnable {
        if (!isFinishing && !isDestroyed && shizukuRemote == null && shizukuBound) {
            AppLog.e(TAG, "Shizuku user-service connection timed out")
            shizukuBound = false
            HdmiCheckState.set(this, "shizuku", HdmiCheckState.FAIL,
                "انتهت مهلة الاتصال بخدمة Shizuku ولم تصل استجابة من UserService.")
            finishUnifiedShizukuFailure("انتهت مهلة الاتصال بخدمة Shizuku ولم تصل استجابة")
            showStatus("انتهت مهلة اتصال Shizuku؛ راجع سجل الأخطاء")
        }
    }
    private var shizukuRemote: IShizukuShellService? = null
    private var shizukuArgs: Shizuku.UserServiceArgs? = null
    private var shizukuBound = false
    private var projectionReceiverRegistered = false
    private val projectionResultReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val raw = intent?.getStringExtra(ProjectionCaptureService.EXTRA_IMAGE_URI) ?: return
            AppLog.i(TAG, "MediaProjection preview received: $raw")
            showCapturePreview(Uri.parse(raw), "projection")
        }
    }

    private val shizukuPermissionListener = Shizuku.OnRequestPermissionResultListener { requestCode, grantResult ->
        if (requestCode == shizukuRequestCode) {
            runOnUiThread {
                if (grantResult == PackageManager.PERMISSION_GRANTED) {
                    HdmiCheckState.set(this@HdmiActivity, "shizuku", HdmiCheckState.PASS, "تم منح الإذن لـ TarjimPlay.")
                    showStatus("تم منح TarjimPlay إذن Shizuku")
                    bindShizukuAndCapture()
                } else {
                    HdmiCheckState.set(this@HdmiActivity, "shizuku", HdmiCheckState.FAIL, "رفض المستخدم إذن Shizuku.")
                    showStatus("لم يتم منح إذن Shizuku")
                    if (unifiedTestPending) {
                        unifiedTestPending = false
                        HdmiCheckState.set(this, "unified_test", HdmiCheckState.FAIL,
                            "تم تشغيل المرحلة الثانية لكن المستخدم لم يمنح إذن Shizuku.")
                    }
                }
            }
        }
    }

    private val shizukuConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            if (isFinishing || isDestroyed || shutDown.get()) {
                AppLog.i(TAG, "Ignoring late Shizuku connection after Activity shutdown")
                return
            }
            val remote = IShizukuShellService.Stub.asInterface(service)
            shizukuRemote = remote
            mainHandler.removeCallbacks(shizukuBindTimeout)
            if (remote == null) {
                shizukuBound = false
                HdmiCheckState.set(this@HdmiActivity, "shizuku", HdmiCheckState.FAIL, "بدأ Shizuku لكنه لم يُرجع واجهة خدمة الالتقاط.")
                showStatus("تعذر الاتصال بخدمة اختبار Shizuku")
                finishUnifiedShizukuFailure("Shizuku user service returned a null binder")
            } else {
                HdmiCheckState.set(this@HdmiActivity, "shizuku", HdmiCheckState.PASS, "تم الاتصال بخدمة TarjimPlay عبر Shizuku.")
                showStatus("Shizuku متصل — جارٍ التقاط إطار واحد")
                captureShizukuFrame(remote)
            }
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            mainHandler.removeCallbacks(shizukuBindTimeout)
            shizukuRemote = null
            shizukuBound = false
            HdmiCheckState.set(this@HdmiActivity, "shizuku", HdmiCheckState.FAIL, "انقطع اتصال خدمة Shizuku أثناء الاختبار.")
            showStatus("انقطع اتصال خدمة Shizuku")
            finishUnifiedShizukuFailure("Shizuku user service disconnected")
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Shizuku.addRequestPermissionResultListener(shizukuPermissionListener)
        settings = AppSettings(this)
        HdmiCheckState.reset(this)
        val projectionFilter = IntentFilter(ProjectionCaptureService.ACTION_CAPTURE_COMPLETE)
        ContextCompat.registerReceiver(this, projectionResultReceiver, projectionFilter, ContextCompat.RECEIVER_NOT_EXPORTED)
        projectionReceiverRegistered = true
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
            text = "توضيح التوصيل: PlayStation 5 هو اسم المدخل نفسه الموصول بكيبل HDMI 1، وليس منفذاً آخر. اختبارات الصورة لا تشغّل الترجمة."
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
            text = "اختبار الصورة وعرضها"
            isFocusable = true
            setOnClickListener { startProjectionOnlyTest() }
        }, LinearLayout.LayoutParams(dp(250), dp(50)))
        val independentTests = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        independentTests.addView(Button(this).apply {
            text = "اختبار Shizuku فقط"
            isFocusable = true
            setOnClickListener { startShizukuOnlyTest() }
        }, LinearLayout.LayoutParams(dp(240), dp(48)).apply { marginEnd = dp(8) })
        independentTests.addView(Button(this).apply {
            text = "تشغيل الترجمة يدوياً"
            isFocusable = true
            setOnClickListener {
                if (pipeline == null) {
                    AppLog.i(TAG, "User explicitly enabled HDMI OCR/translation")
                    showStatus("تم تشغيل الترجمة يدوياً")
                    startProcessing()
                } else showStatus("الترجمة تعمل بالفعل")
            }
        }, LinearLayout.LayoutParams(dp(240), dp(48)))
        panel.addView(independentTests, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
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


    private fun requestShizukuTest() {
        mainHandler.removeCallbacks(unifiedShizukuRunnable)
        try {
            if (Shizuku.isPreV11()) {
                HdmiCheckState.set(this, "shizuku", HdmiCheckState.FAIL, "نسخة Shizuku أقدم من API v11؛ حدّث تطبيق Shizuku.")
                showStatus("إصدار Shizuku قديم؛ يلزم API v11 أو أحدث")
                finishUnifiedShizukuFailure("نسخة Shizuku أقدم من API v11")
                return
            }
            if (!Shizuku.pingBinder()) {
                HdmiCheckState.set(this, "shizuku", HdmiCheckState.FAIL, "لم يستجب Shizuku؛ شغّل الخدمة من تطبيق Shizuku ثم أعد الاختبار.")
                showStatus("Shizuku غير متصل حالياً. افتح Shizuku وتأكد أن الخدمة تعمل.")
                finishUnifiedShizukuFailure("Shizuku binder is not running")
                return
            }
            if (Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED) {
                HdmiCheckState.set(this, "shizuku", HdmiCheckState.PASS, "Shizuku يستجيب وإذن TarjimPlay ممنوح.")
                bindShizukuAndCapture()
            } else {
                HdmiCheckState.set(this, "shizuku", HdmiCheckState.WARN, "Shizuku يعمل، لكن TarjimPlay يحتاج موافقتك على الإذن.")
                showStatus("يرجى الموافقة على إذن Shizuku لـ TarjimPlay")
                Shizuku.requestPermission(shizukuRequestCode)
            }
        } catch (e: Throwable) {
            HdmiCheckState.set(this, "shizuku", HdmiCheckState.FAIL, "حدث خطأ أثناء فحص Shizuku: ${e.javaClass.simpleName}: ${e.message}")
            AppLog.e(TAG, "Shizuku availability/permission check failed", e)
            showStatus("تعذر التواصل مع Shizuku: ${e.message ?: e.javaClass.simpleName}")
            if (unifiedTestPending) {
                unifiedTestPending = false
                HdmiCheckState.set(this, "unified_test", HdmiCheckState.FAIL,
                    "وصل الاختبار إلى Shizuku لكن فشل فحص الاتصال/الصلاحية.")
            }
        }
    }

    private fun finishUnifiedShizukuFailure(reason: String) {
        if (!unifiedTestPending) return
        unifiedTestPending = false
        HdmiCheckState.set(this, "unified_test", HdmiCheckState.FAIL,
            "تم الوصول إلى اختبار Shizuku لكن لم يكتمل: $reason")
        AppLog.e(TAG, "Unified test Shizuku stage failed: $reason")
    }

    private fun bindShizukuAndCapture() {
        try {
            if (shizukuRemote != null) {
                captureShizukuFrame(shizukuRemote!!)
                return
            }
            if (shizukuBound) {
                showStatus("جارٍ الاتصال بخدمة Shizuku…")
                mainHandler.postDelayed(shizukuBindTimeout, 15000L)
                return
            }
            val args = Shizuku.UserServiceArgs(
                ComponentName(this, ShizukuShellUserService::class.java)
            ).daemon(false)
                .processNameSuffix("tarjimplay_shizuku")
                .tag("tarjimplay_hdmi_capture_test")
                .version(1)
            shizukuArgs = args
            shizukuBound = true
            Shizuku.bindUserService(args, shizukuConnection)
            showStatus("جارٍ تشغيل خدمة الالتقاط عبر Shizuku…")
            mainHandler.postDelayed(shizukuBindTimeout, 15000L)
        } catch (e: Throwable) {
            mainHandler.removeCallbacks(shizukuBindTimeout)
            shizukuBound = false
            HdmiCheckState.set(this, "shizuku", HdmiCheckState.FAIL, "فشل تشغيل خدمة Shizuku: ${e.javaClass.simpleName}: ${e.message}")
            AppLog.e(TAG, "Shizuku UserService bind failed", e)
            showStatus("فشل تشغيل خدمة Shizuku: ${e.message ?: e.javaClass.simpleName}")
            finishUnifiedShizukuFailure("Shizuku bind failed: ${e.javaClass.simpleName}")
        }
    }

    private fun captureShizukuFrame(remote: IShizukuShellService) {
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val path = "/sdcard/Pictures/TarjimPlay/shizuku_hdmi_$stamp.png"
        Thread({
            val result = try {
                remote.captureScreen(path)
            } catch (e: Throwable) {
                "ERROR: ${e.javaClass.simpleName}: ${e.message}"
            }
            runOnUiThread {
                if (isFinishing || isDestroyed || shutDown.get()) {
                    AppLog.i(TAG, "Shizuku result received after Activity shutdown; result=$result")
                    return@runOnUiThread
                }
                AppLog.i(TAG, "Shizuku screencap diagnostic result: $result")
                if (result.startsWith("OK_CAPTURE|")) {
                    HdmiCheckState.set(this, "shizuku_capture", HdmiCheckState.PASS, "تم حفظ PNG صالح من شاشة Android. لا يعني ذلك أن الصورة تحتوي على PS5؛ افتح الملف وتحقق منه بنفسك.")
                    HdmiCheckState.set(this, "ps5_image", HdmiCheckState.WARN, "يلزم فتح صورة shizuku المحفوظة والتأكد هل تظهر لعبة PS5 أم واجهة التلفاز فقط.")
                    MediaScannerConnection.scanFile(
                        this,
                        arrayOf(path),
                        arrayOf("image/png")
                    ) { scannedPath, uri ->
                        AppLog.i(TAG, "Shizuku screenshot indexed: path=$scannedPath uri=$uri")
                        if (uri != null && !isFinishing && !isDestroyed) {
                            runOnUiThread { showCapturePreview(uri, "shizuku") }
                        } else {
                            showStatus("تم حفظ صورة Shizuku لكن تعذر فتح معاينتها داخل التطبيق.")
                        }
                    }
                    showShizukuCaptureReport(result, path)
                    if (unifiedTestPending) {
                        unifiedTestPending = false
                        HdmiCheckState.set(this, "unified_test", HdmiCheckState.WARN,
                            "نُفّذ الاختباران. هذه الحالة تعني اكتمال التسلسل فقط؛ راجع نجاح/فشل projection و shizuku_capture كلٌّ على حدة.")
                        AppLog.i(TAG, "Unified test completed: both capture checks executed")
                    }
                } else {
                    HdmiCheckState.set(this, "shizuku_capture", HdmiCheckState.FAIL, "فشل فحص التقاط صورة Android. راجع تفاصيل الخطأ في السجل.")
                    AppLog.e(TAG, "Shizuku capture FAILED: $result")
                    showStatus("فشل اختبار Shizuku — اكتمل الاختبار الموحّد مع تسجيل الفشل")
                    if (unifiedTestPending) {
                        unifiedTestPending = false
                        HdmiCheckState.set(this, "unified_test", HdmiCheckState.FAIL,
                            "تم تنفيذ الاختبارين؛ فشل مسار Shizuku. راجع تفاصيله في السجل.")
                    }
                    AppLog.e(TAG, "Shizuku failure details: ${formatShizukuFailure(result)}")
                    showStatus("فشل Shizuku: ${formatShizukuFailure(result).take(220)}")
                }
            }
        }, "ShizukuScreenCapture").start()
    }


    /** Reports only facts verified by the shell service; it never equates a valid PNG with PS5 capture. */
    private fun showShizukuCaptureReport(result: String, path: String) {
        fun field(name: String): String? = Regex("(?:^|\\|)" + Regex.escape(name) + "=([^|]+)")
            .find(result)?.groupValues?.getOrNull(1)
        val width = field("width") ?: "غير معروف"
        val height = field("height") ?: "غير معروف"
        val bytes = field("bytes") ?: "غير معروف"
        val visible = field("visible_percent")?.toDoubleOrNull()
        val avg = field("average_luminance")?.toDoubleOrNull()
        val contentVerdict = when {
            visible == null -> "لم يمكن تحليل سطوع الصورة"
            visible < 2.0 -> "الصورة شبه سوداء (أقل من 2% بكسلات مضيئة)"
            visible < 10.0 -> "الصورة داكنة؛ مصدر المحتوى غير مؤكد"
            else -> "توجد تفاصيل/إضاءة في الصورة، لكن هذا لا يثبت أنها صورة PS5"
        }
        val report = buildString {
            appendLine("1) تنفيذ أمر screencap: ناجح")
            appendLine("2) التحقق من توقيع PNG: ناجح")
            appendLine("3) فك ترميز الصورة: ناجح")
            appendLine("4) أبعاد الصورة: ${width} × ${height}")
            appendLine("5) حجم الملف: $bytes بايت")
            appendLine("6) نسبة البكسلات المضيئة: ${visible?.let { String.format(Locale.US, "%.1f%%", it) } ?: "غير متاحة"}")
            appendLine("7) متوسط السطوع: ${avg?.let { String.format(Locale.US, "%.1f", it) } ?: "غير متاح"}")
            appendLine()
            appendLine("تحليل المحتوى: $contentVerdict")
            appendLine()
            appendLine("النتيجة النهائية: نجح التقاط صورة صالحة من شاشة Android.")
            appendLine("لم يتم إثبات أن الصورة تحتوي على فيديو PS5 من HDMI. يجب فتح الصورة ومراجعتها بصرياً.")
            appendLine()
            append("مسار الملف: $path")
        }
        AppLog.i(TAG, "Shizuku validation: command=PASS png=PASS decode=PASS visible=${visible ?: -1.0} ; HDMI/PS5 source=UNVERIFIED")
        AppLog.i(TAG, "Shizuku capture report:\n$report")
        showStatus("نجح حفظ صورة Shizuku؛ جارٍ عرضها هنا للتحقق من ظهور لعبة PS5.")
    }

    private fun formatShizukuFailure(result: String): String {
        val stage = Regex("(?:^|\\|)stage=([^|]+)").find(result)?.groupValues?.getOrNull(1) ?: "غير محدد"
        val details = result.replace('|', '\n')
        return "فشل الاختبار عند المرحلة: $stage\n\nالتفاصيل التقنية:\n$details\n\nلم يتم تسجيل نجاح الالتقاط. صدّر سجل الأخطاء لإرساله للتحليل."
    }

    private fun startProjectionOnlyTest() {
        if (unifiedTestPending) {
            showStatus("يوجد اختبار موحّد جارٍ؛ انتظر اكتماله أولاً")
            return
        }
        AppLog.i(TAG, "Standalone MediaProjection test started")
        HdmiCheckState.set(this, "projection", HdmiCheckState.RUNNING,
            "بدأ اختبار MediaProjection المستقل؛ لن يتم تشغيل Shizuku تلقائياً.")
        showStatus("اختبار صورة الشاشة: وافق على الطلب. سيعرض TarjimPlay الصورة هنا مباشرة؛ لن يبدأ Shizuku أو OCR أو الترجمة.")
        requestMediaProjectionTest()
    }

    private fun startShizukuOnlyTest() {
        if (unifiedTestPending) {
            showStatus("يوجد اختبار موحّد جارٍ؛ انتظر اكتماله أولاً")
            return
        }
        AppLog.i(TAG, "Standalone Shizuku test started")
        HdmiCheckState.set(this, "shizuku_capture", HdmiCheckState.RUNNING,
            "بدأ اختبار Shizuku المستقل؛ لم يتم تشغيل MediaProjection.")
        showStatus("اختبار Shizuku المستقل: جارٍ فحص الاتصال والصلاحية")
        requestShizukuTest()
    }

    /** Legacy combined diagnostic retained for compatibility; the UI no longer starts it. */
    private fun startUnifiedCaptureTest() {
        if (unifiedTestPending) {
            showStatus("الاختبار الموحّد يعمل بالفعل؛ انتظر حتى يبدأ اختبار Shizuku")
            return
        }
        unifiedTestPending = true
        mainHandler.removeCallbacks(unifiedShizukuRunnable)
        HdmiCheckState.set(this, "unified_test", HdmiCheckState.RUNNING,
            "بدأ الاختبار الموحّد: MediaProjection أولاً ثم Shizuku سواء نجح الأول أم فشل.")
        AppLog.i(TAG, "Unified test started: MediaProjection then Shizuku")
        showStatus("المرحلة 1/2: وافق على نافذة التقاط الصورة؛ سيبدأ Shizuku بعدها تلقائياً")
        requestMediaProjectionTest()
    }

    private fun continueUnifiedTestToShizuku(reason: String) {
        if (!unifiedTestPending) return
        AppLog.i(TAG, "Unified test advancing to Shizuku: $reason")
        // ProjectionCaptureService has an 8-second frame timeout. Wait slightly longer
        // so its success/failure is recorded before the independent Shizuku test starts.
        mainHandler.removeCallbacks(unifiedShizukuRunnable)
        mainHandler.postDelayed(unifiedShizukuRunnable, 9000L)
    }

    private fun requestMediaProjectionTest() {
        try {
            val manager = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            HdmiCheckState.set(this, "projection", HdmiCheckState.RUNNING, "تم طلب إذن التقاط الشاشة؛ وافق على نافذة Android لإكمال الاختبار.")
            AppLog.i(TAG, "User requested one-frame MediaProjection HDMI test")
            @Suppress("DEPRECATION")
            startActivityForResult(manager.createScreenCaptureIntent(), projectionRequestCode)
        } catch (e: Throwable) {
            AppLog.e(TAG, "Could not request MediaProjection consent", e)
            HdmiCheckState.set(this, "projection", HdmiCheckState.FAIL,
                "تعذر طلب إذن MediaProjection: ${e.javaClass.simpleName}: ${e.message}")
            showStatus("تعذر بدء اختبار الصورة. لم يبدأ Shizuku؛ شغّله من زره المستقل إذا أردت.")
        }
    }

    @Deprecated("Uses the compatible Activity result callback for older TV builds")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != projectionRequestCode) return
        if (resultCode != RESULT_OK || data == null) {
            HdmiCheckState.set(this, "projection", HdmiCheckState.FAIL, "لم تتم الموافقة على إذن التقاط الشاشة أو تم إلغاؤه.")
            AppLog.i(TAG, "MediaProjection permission denied/cancelled by user")
            showStatus("تم إلغاء اختبار الصورة. لم يبدأ Shizuku.")
            unifiedTestPending = false
            return
        }
        try {
            val serviceIntent = Intent(this, ProjectionCaptureService::class.java).apply {
                putExtra(ProjectionCaptureService.EXTRA_RESULT_CODE, resultCode)
                putExtra(ProjectionCaptureService.EXTRA_DATA, data)
            }
            if (Build.VERSION.SDK_INT >= 26) startForegroundService(serviceIntent)
            else startService(serviceIntent)
            HdmiCheckState.set(this, "projection", HdmiCheckState.RUNNING, "بدأ الاختبار؛ انتظر حتى يحفظ إطاراً واحداً أو يسجل سبب الفشل.")
            showStatus("جارٍ التقاط صورة واحدة. ستظهر معاينتها هنا تلقائياً؛ Shizuku والترجمة متوقفان.")
            unifiedTestPending = false
        } catch (e: Throwable) {
            HdmiCheckState.set(this, "projection", HdmiCheckState.FAIL, "تعذر تشغيل خدمة MediaProjection: ${e.javaClass.simpleName}: ${e.message}")
            AppLog.e(TAG, "Could not start MediaProjection test service", e)
            showStatus("تعذر تشغيل اختبار الصورة. لم يبدأ Shizuku.")
            unifiedTestPending = false
        }
    }

    private fun showCapturePreview(uri: Uri, source: String) {
        if (isFinishing || isDestroyed) return
        val key = if (source == "shizuku") "shizuku_capture" else "projection"
        val bitmap = try {
            contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) }
        } catch (e: Throwable) {
            AppLog.e(TAG, "Could not decode capture preview: $uri", e)
            null
        }
        if (bitmap == null) {
            HdmiCheckState.set(this, key, HdmiCheckState.FAIL, "تعذر فتح الصورة الملتقطة للمعاينة: $uri")
            showStatus("تعذر عرض الصورة الملتقطة؛ راجع سجل الأخطاء.")
            return
        }
        // Show the actual saved bitmap, not the live TvView or a brightness estimate.
        val dialog = android.app.Dialog(this, android.R.style.Theme_Material_NoActionBar_Fullscreen)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.BLACK)
            setPadding(dp(12), dp(8), dp(12), dp(8))
        }
        val title = TextView(this).apply {
            text = "الصورة الملتقطة فعلياً — " + (if (source == "shizuku") "Shizuku" else "MediaProjection")
            textSize = 18f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
        }
        root.addView(title, LinearLayout.LayoutParams(-1, -2))
        val image = ImageView(this).apply {
            setImageBitmap(bitmap)
            scaleType = ImageView.ScaleType.FIT_CENTER
            setBackgroundColor(Color.BLACK)
            contentDescription = "الصورة الملتقطة فعلياً"
        }
        root.addView(image, LinearLayout.LayoutParams(-1, 0, 1f))
        val buttons = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        root.addView(buttons, LinearLayout.LayoutParams(-1, -2))
        fun addChoice(label: String, action: () -> Unit) {
            buttons.addView(Button(this).apply {
                text = label
                isFocusable = true
                setOnClickListener { action(); dialog.dismiss() }
            }, LinearLayout.LayoutParams(0, -2, 1f))
        }
        addChoice("لعبة PS5") {
            HdmiCheckState.set(this, "ps5_image", HdmiCheckState.PASS, "أكد المستخدم أن الصورة تعرض لعبة PS5.")
            HdmiCheckState.set(this, key, HdmiCheckState.PASS, "تم عرض الصورة وأكد المستخدم أنها لعبة PS5.")
            AppLog.i(TAG, "User confirmed $source preview is PS5 game content")
        }
        addChoice("واجهة التطبيق") {
            HdmiCheckState.set(this, "ps5_image", HdmiCheckState.FAIL, "الصورة تعرض واجهة التطبيق أو التلفاز.")
            HdmiCheckState.set(this, key, HdmiCheckState.WARN, "تم عرض الصورة؛ ليست لعبة PS5 حسب المستخدم.")
            AppLog.i(TAG, "User identified $source preview as app/TV interface")
        }
        addChoice("إغلاق دون تحديد") { }
        dialog.setContentView(root)
        dialog.setOnDismissListener {
            image.setImageDrawable(null)
            if (!bitmap.isRecycled) bitmap.recycle()
        }
        dialog.show()
        dialog.window?.setLayout(-1, -1)
        AppLog.i(TAG, "$source fullscreen capture preview shown: uri=$uri dimensions=${bitmap.width}x${bitmap.height}")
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
     * TCL's system TV app has additional internal port-mapping APIs, but those are not
     * safe to call from an ordinary third-party application.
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
        unifiedTestPending = false
        mainHandler.removeCallbacks(shizukuBindTimeout)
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
        Shizuku.removeRequestPermissionResultListener(shizukuPermissionListener)
        if (projectionReceiverRegistered) {
            try { unregisterReceiver(projectionResultReceiver) } catch (_: Throwable) {}
            projectionReceiverRegistered = false
        }
        val args = shizukuArgs
        if (shizukuBound && args != null) {
            try { Shizuku.unbindUserService(args, shizukuConnection, true) }
            catch (e: Throwable) { AppLog.e(TAG, "Shizuku unbind failed", e) }
        }
        shizukuBound = false
        shizukuRemote = null
        if (::tvView.isInitialized) tvView.reset()
        super.onDestroy()
    }

    companion object { private const val TAG = "HdmiActivity" }
}
