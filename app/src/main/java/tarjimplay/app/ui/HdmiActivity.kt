package tarjimplay.app.ui

import android.app.Activity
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
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import tarjimplay.app.AppLog
import tarjimplay.app.R
import tarjimplay.app.ocr.MlKitOcrEngine
import tarjimplay.app.pipeline.Pipeline
import tarjimplay.app.remoteplay.HdmiFrameTapper
import tarjimplay.app.settings.AppSettings
import tarjimplay.app.translate.MlKitTranslator
import tarjimplay.app.tts.Narrator
import tarjimplay.core.ArabicText
import tarjimplay.core.Roi
import tarjimplay.core.StableTextGate
import tarjimplay.core.SubtitleScheduler
import tarjimplay.core.TranslationMemory
import java.util.concurrent.atomic.AtomicBoolean

private const val TAG = "HdmiActivity"

/**
 * Native Android TV HDMI mode based on GameTranslator's original TvInputManager + TvView path.
 * It is independent of Chiaki/Remote Play and never reads or writes PSN registration fields.
 */
class HdmiActivity : Activity() {

    private lateinit var tvView: TvView
    private lateinit var subtitleBox: LinearLayout
    private lateinit var subtitleText: TextView
    private lateinit var statusText: TextView
    private lateinit var sourceControls: LinearLayout
    private lateinit var stopButton: Button
    private lateinit var settings: AppSettings

    private val main = Handler(Looper.getMainLooper())
    private val stopped = AtomicBoolean(false)
    private val videoReady = AtomicBoolean(false)

    @Volatile private var tapper: HdmiFrameTapper? = null
    @Volatile private var pipeline: Pipeline? = null
    @Volatile private var narrator: Narrator? = null
    private var inputs: List<TvInputInfo> = emptyList()
    private var selectedPort = 0

    private val hideSubtitle = Runnable { subtitleBox.visibility = View.GONE }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        window.decorView.systemUiVisibility =
            View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY

        settings = AppSettings(this)
        if (!settings.hdmiFeatureEnabled) {
            finish()
            return
        }

        buildInterface()
        applySubtitleStyle()
        createPipeline()
        inputs = hdmiInputs()
        buildSourceButtons()

        if (inputs.isEmpty()) {
            statusText.setText(R.string.hdmi_no_inputs)
        } else {
            val saved = settings.hdmiPort
            if (saved in 1..inputs.size) {
                selectPort(saved)
            } else {
                autoSelectPort()
            }
        }

    }

    private fun buildInterface() {
        val root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        tvView = TvView(this).apply {
            setCallback(object : TvView.TvInputCallback() {
                override fun onConnectionFailed(inputId: String) {
                    videoReady.set(false)
                    statusText.setText(R.string.hdmi_video_unavailable)
                    stopTapper()
                }

                override fun onDisconnected(inputId: String) {
                    videoReady.set(false)
                    statusText.setText(R.string.hdmi_video_unavailable)
                    stopTapper()
                }

                override fun onVideoAvailable(inputId: String) {
                    videoReady.set(true)
                    statusText.setText(R.string.hdmi_video_ready)
                    startTapper()
                }

                override fun onVideoUnavailable(inputId: String, reason: Int) {
                    videoReady.set(false)
                    statusText.setText(R.string.hdmi_video_unavailable)
                    stopTapper()
                }
            })
        }
        root.addView(tvView, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT
        ))

        sourceControls = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(8), dp(12), dp(8))
            background = GradientDrawable().apply {
                setColor(0x99050B14.toInt())
                cornerRadius = dp(10).toFloat()
            }
        }
        val controlsLp = FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT,
            Gravity.TOP or Gravity.START
        ).apply { setMargins(dp(18), dp(18), dp(18), 0) }
        root.addView(sourceControls, controlsLp)

        statusText = TextView(this).apply {
            setTextColor(Color.WHITE)
            textSize = 16f
            setPadding(dp(12), dp(8), dp(12), dp(8))
            background = GradientDrawable().apply {
                setColor(0x99050B14.toInt())
                cornerRadius = dp(8).toFloat()
            }
            text = getString(R.string.hdmi_video_loading)
        }
        root.addView(statusText, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT,
            Gravity.TOP or Gravity.END
        ).apply { setMargins(dp(18), dp(18), dp(18), 0) })

        subtitleBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(12), dp(8), dp(12), dp(8))
            background = GradientDrawable().apply { setColor(0xA6000000.toInt()) }
            visibility = View.GONE
        }
        subtitleText = TextView(this).apply {
            setTextColor(Color.WHITE)
            textSize = 24f
            setTypeface(null, android.graphics.Typeface.BOLD)
            gravity = Gravity.CENTER
            textDirection = View.TEXT_DIRECTION_RTL
            textAlignment = View.TEXT_ALIGNMENT_CENTER
            setLineSpacing(0f, 1.3f)
        }
        subtitleBox.addView(subtitleText, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ))
        root.addView(subtitleBox, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT,
            Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
        ).apply { leftMargin = dp(60); rightMargin = dp(60); bottomMargin = dp(40) })

        stopButton = Button(this).apply {
            text = getString(R.string.btn_stop)
            isFocusable = true
            setOnClickListener { finish() }
        }
        root.addView(stopButton, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT, dp(44), Gravity.BOTTOM or Gravity.END
        ).apply { setMargins(0, 0, dp(18), dp(12)) })

        setContentView(root)
    }

    private fun createPipeline() {
        val speak: (String) -> Unit = if (settings.ttsEnabled) {
            val voice = Narrator(this).also { narrator = it }
            val speed = settings.ttsSpeed
            { text -> voice.speak(text, speed) }
        } else {
            {}
        }

        val translator = MlKitTranslator(this)
        pipeline = Pipeline(
            ocr = MlKitOcrEngine(),
            memory = TranslationMemory(),
            translator = translator,
            scheduler = SubtitleScheduler(1200, 5000, 65, 500),
            roi = if (settings.roiEnabled) Roi.SUBTITLE_DEFAULT else null,
            gate = if (settings.stableWait) StableTextGate(2, 1500) else null,
            show = { translated ->
                speak(translated)
                val safe = ArabicText.rtlSafe(translated)
                main.post { showSubtitle(safe) }
            },
            onRecognized = { lines ->
                main.post {
                    if (lines.isNotEmpty() && !isFinishing) {
                        // Keep the HDMI connection status visible; OCR text is logged only.
                        AppLog.i(TAG, "OCR recognized ${lines.size} line(s)")
                    }
                }
            },
        )
    }

    private fun hdmiInputs(): List<TvInputInfo> {
        val manager = getSystemService(TV_INPUT_SERVICE) as? TvInputManager ?: return emptyList()
        return manager.tvInputList
            .filter { it.type == TvInputInfo.TYPE_HDMI && it.isPassthroughInput }
            .sortedBy { it.id }
    }

    private fun buildSourceButtons() {
        sourceControls.removeAllViews()
        sourceControls.addView(TextView(this).apply {
            text = getString(R.string.hdmi_title)
            setTextColor(Color.WHITE)
            textSize = 16f
            setPadding(dp(4), 0, dp(8), 0)
        })
        inputs.forEachIndexed { index, _ ->
            val port = index + 1
            sourceControls.addView(Button(this).apply {
                text = getString(R.string.hdmi_port_label, port)
                isFocusable = true
                setOnClickListener { selectPort(port) }
            }, LinearLayout.LayoutParams(dp(104), dp(44)).apply {
                setMargins(dp(3), 0, dp(3), 0)
            })
        }
        sourceControls.addView(Button(this).apply {
            text = getString(R.string.hdmi_auto)
            isFocusable = true
            setOnClickListener { autoSelectPort() }
        }, LinearLayout.LayoutParams(dp(210), dp(44)).apply {
            setMargins(dp(6), 0, dp(3), 0)
        })
    }

    private fun autoSelectPort() {
        val manager = getSystemService(TV_INPUT_SERVICE) as? TvInputManager
        if (manager == null) {
            statusText.setText(R.string.hdmi_no_inputs)
            return
        }
        val connected = inputs.mapIndexedNotNull { index, input ->
            if (manager.getInputState(input.id) == TvInputManager.INPUT_STATE_CONNECTED) index + 1 else null
        }
        if (connected.size == 1) {
            selectPort(connected.first())
        } else {
            statusText.setText(R.string.hdmi_auto_not_found)
        }
    }

    private fun selectPort(port: Int) {
        val input = inputs.getOrNull(port - 1)
        if (input == null) {
            statusText.setText(R.string.hdmi_no_inputs)
            return
        }
        stopTapper()
        videoReady.set(false)
        selectedPort = port
        settings.hdmiPort = port
        statusText.setText(R.string.hdmi_video_loading)
        try {
            tvView.tune(input.id, TvContract.buildChannelUriForPassthroughInput(input.id))
            AppLog.i(TAG, "tuned HDMI port=$port inputId=${input.id}")
        } catch (e: Throwable) {
            AppLog.e(TAG, "TvView.tune failed for HDMI $port", e)
            statusText.setText(R.string.hdmi_video_unavailable)
        }
    }

    private fun startTapper() {
        if (stopped.get() || tapper != null || pipeline == null) return
        val hidden = listOf(sourceControls, statusText, subtitleBox, stopButton)
        val sampler = HdmiFrameTapper(
            activity = this,
            sourceView = tvView,
            viewsHiddenDuringCopy = hidden,
            intervalMs = 650L,
            outputWidth = 1280,
            onCopyError = {
                if (!isFinishing) statusText.setText(R.string.hdmi_frame_copy_failed)
            },
        ) { bitmap ->
            // Pipeline takes ownership and recycles every submitted bitmap.
            pipeline?.processFrame(bitmap, SystemClock.elapsedRealtime())
                ?: if (!bitmap.isRecycled) bitmap.recycle()
        }
        tapper = sampler
        sampler.start()
        AppLog.i(TAG, "HDMI frame sampling started for port=$selectedPort")
    }

    private fun stopTapper() {
        val current = tapper
        tapper = null
        if (current != null) {
            current.cancel()
            Thread({ current.stop() }, "HdmiTapperStop").start()
        }
    }

    private fun showSubtitle(text: String) {
        if (stopped.get()) return
        subtitleText.text = text
        subtitleBox.visibility = View.VISIBLE
        main.removeCallbacks(hideSubtitle)
        main.postDelayed(hideSubtitle, 4500)
    }

    private fun applySubtitleStyle() {
        subtitleText.textSize = settings.subtitleFontSize.toFloat()
        subtitleText.setTextColor(settings.subtitleColor)
        val alphaPercent = if (settings.subtitleCover) 100 else settings.subtitleBgOpacity
        val alpha = alphaPercent.coerceIn(0, 100) * 255 / 100
        (subtitleBox.background.mutate() as? GradientDrawable)
            ?.setColor(Color.argb(alpha, 0, 0, 0))
        subtitleBox.post {
            val root = subtitleBox.parent as? View ?: return@post
            val lp = subtitleBox.layoutParams as? FrameLayout.LayoutParams ?: return@post
            lp.width = root.width * settings.subtitleWidthPercent.coerceIn(30, 100) / 100
            val position = settings.subtitleVerticalPercent.coerceIn(5, 96) / 100f
            lp.gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            lp.bottomMargin = (root.height * (1f - position)).toInt()
            subtitleBox.layoutParams = lp
        }
    }

    override fun onStop() {
        shutdown()
        super.onStop()
    }

    override fun onDestroy() {
        shutdown()
        try { tvView.reset() } catch (_: Throwable) {}
        super.onDestroy()
    }

    private fun shutdown() {
        if (!stopped.compareAndSet(false, true)) return
        main.removeCallbacksAndMessages(null)
        val sampler = tapper
        tapper = null
        sampler?.cancel()
        val pipe = pipeline
        pipeline = null
        val voice = narrator
        narrator = null
        Thread({
            try { sampler?.stop() } catch (e: Throwable) { AppLog.e(TAG, "tapper stop failed", e) }
            try { pipe?.close() } catch (e: Throwable) { AppLog.e(TAG, "pipeline close failed", e) }
            try { voice?.close() } catch (e: Throwable) { AppLog.e(TAG, "narrator close failed", e) }
        }, "HdmiShutdown").also { it.isDaemon = true; it.start() }
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
}
