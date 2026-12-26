package tarjimplay.app.ui

import android.app.Activity
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Base64
import android.view.Gravity
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.View
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.metallic.chiaki.lib.ControllerState
import tarjimplay.app.AppLog
import tarjimplay.app.LogExporter
import tarjimplay.app.R
import tarjimplay.app.ocr.MlKitOcrEngine
import tarjimplay.app.pipeline.Pipeline
import tarjimplay.app.remoteplay.ChiakiSession
import tarjimplay.app.remoteplay.FrameTapper
import tarjimplay.app.remoteplay.HdmiFrameTapper
import tarjimplay.app.remoteplay.HdmiInputs
import tarjimplay.app.remoteplay.HdmiSource
import tarjimplay.app.settings.AppSettings
import tarjimplay.app.translate.MlKitTranslator
import tarjimplay.app.tts.Narrator
import tarjimplay.core.ArabicText
import tarjimplay.core.Roi
import tarjimplay.core.StableTextGate
import tarjimplay.core.SubtitleScheduler
import tarjimplay.core.TranslationMemory
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs
import kotlin.math.max

private const val TAG = "GameActivity"

/**
 * Shows the Remote Play video stream and Arabic subtitle translation on top of it.
 *
 * Lifecycle:
 *   onCreate  → creates session, pipeline and tapper (not started yet)
 *   surface created → starts session and tapper
 *   surface destroyed → calls shutdown()
 *   onStop / onDestroy → calls shutdown() (idempotent)
 *
 * shutdown() is guarded by [shutDown] so it is safe to call from multiple paths.
 */
class GameActivity : Activity() {

    private lateinit var surface: SurfaceView
    private lateinit var subtitleBox: LinearLayout
    private lateinit var tvSubtitle: TextView
    private lateinit var tvStatus: TextView

    private val mainHandler = Handler(Looper.getMainLooper())
    private val controller = ControllerState()
    private val hideSubtitle = Runnable { subtitleBox.visibility = View.GONE }

    @Volatile private var session: ChiakiSession? = null
    @Volatile private var tapper: FrameTapper? = null
    @Volatile private var pipeline: Pipeline? = null
    @Volatile private var narrator: Narrator? = null
    @Volatile private var hdmiSource: HdmiSource? = null
    @Volatile private var hdmiTapper: HdmiFrameTapper? = null

    @Volatile private var shutDown = false
    @Volatile private var hdmiMode = false
    @Volatile private var hdmiPaused = false
    private var pendingPipeline: Pipeline? = null
    @Volatile private var projectionSource: tarjimplay.app.remoteplay.MediaProjectionFrameSource? = null
    // Guards against surfaceCreated() firing twice for one Activity instance (can happen on
    // some TVs after certain system dialogs), which would otherwise start a second FrameTapper
    // and ChiakiSession while the first pair kept running unreferenced and unstoppable.
    private val surfaceLive = AtomicBoolean(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_game)

        surface = findViewById(R.id.gameSurface)
        subtitleBox = findViewById(R.id.subtitleBox)
        tvSubtitle = findViewById(R.id.tvSubtitle)
        tvStatus = findViewById(R.id.tvOcrStatus)
        findViewById<Button>(R.id.btnStop).setOnClickListener { finish() }
        // Keep the stop button from taking focus on open: otherwise pressing OK on the remote
        // (for example to approve screen capture) lands on "stop" and closes this screen.
        findViewById<android.view.View>(android.R.id.content).apply {
            isFocusable = true
            isFocusableInTouchMode = false
            requestFocus()
        }

        val settings = AppSettings(this)
        applySubtitleStyle(settings)

        if (settings.hdmiPort > 0) {
            startHdmiMode(settings)
            return
        }
        startRemotePlayMode(settings)
    }

    /** The original, unchanged path: PS5 over the network via Chiaki (Remote Play). */
    private fun startRemotePlayMode(settings: AppSettings) {
        val host = intent.getStringExtra(EXTRA_HOST).orEmpty().ifEmpty { settings.hostIp }
        if (host.isEmpty() || !settings.isRegistered) {
            AppLog.e(TAG, "no host or not registered — finishing early")
            finish()
            return
        }

        val registKey = Base64.decode(settings.registKeyBase64, Base64.DEFAULT)
        val morning   = Base64.decode(settings.morningBase64,   Base64.DEFAULT)
        val pipe = buildPipeline(settings)

        val chiaki = ChiakiSession(host, registKey, morning, settings.isPs5) { event ->
            mainHandler.post { handleEvent(event) }
        }
        session = chiaki
        AppLog.i(TAG, "session created for host=$host")
        tvStatus.setText(R.string.status_game_connecting)

        surface.holder.addCallback(object : SurfaceHolder.Callback {
            override fun surfaceCreated(holder: SurfaceHolder) {
                if (!surfaceLive.compareAndSet(false, true)) {
                    AppLog.i(TAG, "surfaceCreated() fired again while already live — ignored")
                    return
                }
                AppLog.i(TAG, "surface created — starting session and tapper")
                chiaki.start(holder.surface)
                val t = FrameTapper(surface, 500L, 1280) { bitmap ->
                    // Pipeline takes full ownership of this bitmap and always recycles it,
                    // whether it is processed, dropped, or arrives after close().
                    pipe.processFrame(bitmap, SystemClock.elapsedRealtime())
                }
                tapper = t
                t.start()
            }

            override fun surfaceChanged(h: SurfaceHolder, f: Int, w: Int, h2: Int) {}

            override fun surfaceDestroyed(holder: SurfaceHolder) {
                AppLog.i(TAG, "surface destroyed")
                surfaceLive.set(false)
                shutdown("surfaceDestroyed")
            }
        })
    }

    /**
     * The HDMI path: shows one of the TV's own built-in HDMI passthrough inputs via TvView
     * (android.media.tv — see docs/FIXES_v1.9.md for where this mechanism was confirmed from).
     * Does not touch PS5 over the network at all, so it has nothing to do with registration or
     * sign-in — a real, separate way to see the console's picture when Remote Play itself is
     * blocked, not a replacement for it.
     */
    private fun startHdmiMode(settings: AppSettings) {
        hdmiMode = true
        surface.visibility = View.GONE
        tvStatus.setText(R.string.status_hdmi_connecting)

        val pipe = buildPipeline(settings)
        var tapperStarted = false
        var retryCount = 0
        val maxRetries = 3

        // Forward reference: the status callback below needs attemptTune, which is defined after it.
        lateinit var attemptTune: () -> Unit

        val source = HdmiSource(this) { status ->
            mainHandler.post {
                handleHdmiStatus(status)
                when (status) {
                    HdmiSource.Status.PLAYING -> {
                        // Start capturing only once a picture is confirmed; starting right after
                        // tune() raced the window before it had settled (PixelCopy failures).
                        retryCount = 0
                        if (!tapperStarted) {
                            tapperStarted = true
                            hdmiTapper?.start()
                        }
                    }
                    HdmiSource.Status.INPUT_ERROR -> {
                        // This TV's HDMI input ids have been seen changing between enumerations,
                        // so a tune can fail simply because the id picked a moment ago is stale.
                        // Re-read the live list and retry a few times with a growing delay.
                        if (!shutDown && retryCount < maxRetries) {
                            retryCount++
                            AppLog.i(TAG, "HDMI input error — retry $retryCount of $maxRetries")
                            mainHandler.postDelayed({ if (!shutDown) attemptTune() }, 800L * retryCount)
                        } else if (!shutDown) {
                            AppLog.e(TAG, "HDMI input error — giving up after $maxRetries retries")
                        }
                    }
                    else -> {}
                }
            }
        }
        hdmiSource = source
        (surface.parent as? FrameLayout)?.addView(
            source.view, 0,
            FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT)
        )

        val t = HdmiFrameTapper(
            sourceView = source.view,
            window = window,
            intervalMs = 500L,
            onFrame = { bitmap ->
                sampleFrame(bitmap)
                pipe.processFrame(bitmap, SystemClock.elapsedRealtime())
            },
            onFailure = { code -> AppLog.e(TAG, "HDMI frame copy failed, code=$code") },
        )
        hdmiTapper = t

        attemptTune = {
            // Re-read the live list on every attempt. Prefer whichever input the system currently
            // reports as CONNECTED (only one physical HDMI port is in use), then the remembered
            // port number, then a console-looking label.
            val inputs = HdmiInputs.list(this)
            val connectedPort = HdmiInputs.consolePort(this)
            val choice = inputs.firstOrNull { it.port == connectedPort && connectedPort != 0 }
                ?: inputs.firstOrNull { it.port == settings.hdmiPort }
                ?: inputs.firstOrNull { HdmiInputs.looksLikeConsole(it.label) }
            if (choice == null) {
                AppLog.e(TAG, "no HDMI input available")
                tvStatus.setText(R.string.status_hdmi_not_found)
                mainHandler.postDelayed({ finish() }, 2500)
            } else {
                source.tune(choice.inputId)
                HdmiInputs.remember(this, choice.inputId)
            }
        }
        attemptTune()
        if (settings.projectionEnabled) requestProjection(pipe)
    }

    /** Asks the person to approve screen capture (Android shows the system dialog). */
    private fun requestProjection(pipe: Pipeline) {
        pendingPipeline = pipe
        val mpm = getSystemService(android.content.Context.MEDIA_PROJECTION_SERVICE)
            as android.media.projection.MediaProjectionManager
        @Suppress("DEPRECATION")
        startActivityForResult(mpm.createScreenCaptureIntent(), REQ_PROJECTION)
    }

    @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: android.content.Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQ_PROJECTION) return
        val pipe = pendingPipeline ?: return
        pendingPipeline = null
        if (resultCode != RESULT_OK || data == null) {
            AppLog.e(TAG, "screen capture was not approved")
            return
        }
        val mpm = getSystemService(android.content.Context.MEDIA_PROJECTION_SERVICE)
            as android.media.projection.MediaProjectionManager
        tarjimplay.app.remoteplay.ProjectionService.onReady = {
            val projection = mpm.getMediaProjection(resultCode, data)
            val dm = resources.displayMetrics
            val source = tarjimplay.app.remoteplay.MediaProjectionFrameSource(
                projection, dm.widthPixels, dm.heightPixels, dm.densityDpi, 500L,
            ) { bitmap -> pipe.processFrame(bitmap, SystemClock.elapsedRealtime()) }
            projectionSource = source
            source.start()
            AppLog.i(TAG, "screen capture approved and started")
        }
        tarjimplay.app.remoteplay.ProjectionService.start(this)
    }


    private var framesSeen = 0
    private var sampleSaved = false

    /** Diagnostics only: logs brightness of the first frames and saves one as a PNG in Downloads. */
    private fun sampleFrame(bitmap: android.graphics.Bitmap) {
        framesSeen++
        if (framesSeen <= 5) {
            var sum = 0L
            var nonBlack = 0
            var n = 0
            val stepX = maxOf(1, bitmap.width / 32)
            val stepY = maxOf(1, bitmap.height / 18)
            for (gy in 0 until 18) {
                for (gx in 0 until 32) {
                    val px = bitmap.getPixel(minOf(gx * stepX, bitmap.width - 1), minOf(gy * stepY, bitmap.height - 1))
                    val r = (px shr 16) and 0xFF
                    val g = (px shr 8) and 0xFF
                    val b = px and 0xFF
                    val luma = (r * 299 + g * 587 + b * 114) / 1000
                    sum += luma
                    n++
                    if (luma > 16) nonBlack++
                }
            }
            AppLog.i(TAG, "frame #$framesSeen: avg brightness=${sum / n}, non-black samples=$nonBlack/$n")
        }
        if (!sampleSaved) {
            sampleSaved = true
            try {
                AppLog.i(TAG, "sample frame saved: " + LogExporter.saveBitmapToDownloads(this, bitmap))
            } catch (e: Throwable) {
                AppLog.e(TAG, "sample frame save failed", e)
            }
        }
    }

    /** Shared by both modes: OCR → translation → subtitle (and optional narration) wiring. */
    private fun buildPipeline(settings: AppSettings): Pipeline {
        // Loading the voice model takes a moment and uses extra memory, so it is only created
        // at all when the person has turned the feature on in Settings.
        val speakTranslation: (String) -> Unit = if (settings.ttsEnabled) {
            val speed = settings.ttsSpeed
            val voice = Narrator(this).also { narrator = it }
            val speakFn: (String) -> Unit = { text -> voice.speak(text, speed) }
            speakFn
        } else {
            val noOp: (String) -> Unit = {}
            noOp
        }

        val mlTranslator = MlKitTranslator(this)
        val pipe = Pipeline(
            ocr        = MlKitOcrEngine(),
            memory     = TranslationMemory(),
            translator = mlTranslator,
            scheduler  = SubtitleScheduler(1200, 5000, 65, 500),
            roi        = if (settings.roiEnabled) Roi.SUBTITLE_DEFAULT else null,
            gate       = if (settings.stableWait) StableTextGate(2, 1500) else null,
            show       = { text ->
                // This callback arrives on the ML Kit thread; must switch to main for the UI.
                // The narrator has its own background thread, so it is called straight from here.
                speakTranslation(text)
                val safe = ArabicText.rtlSafe(text)
                mainHandler.post { showSubtitle(safe) }
            },
            onRecognized = { lines ->
                mainHandler.post { showOcrStatus(lines, mlTranslator) }
            },
        )
        pipeline = pipe
        return pipe
    }

    private fun handleHdmiStatus(status: HdmiSource.Status) {
        AppLog.i(TAG, "HDMI status: $status")
        when (status) {
            HdmiSource.Status.PLAYING -> tvStatus.setText(R.string.status_connected_short)
            HdmiSource.Status.CONNECTING -> tvStatus.setText(R.string.status_hdmi_connecting)
            HdmiSource.Status.INPUT_ERROR -> tvStatus.setText(R.string.status_hdmi_input_error)
            HdmiSource.Status.SOURCE_ERROR -> tvStatus.setText(R.string.status_hdmi_source_error)
        }
    }

    // ---- UI helpers ----

    private fun applySubtitleStyle(settings: AppSettings) {
        tvSubtitle.textSize = settings.subtitleFontSize.toFloat()
        tvSubtitle.setTextColor(settings.subtitleColor)
        val percent = if (settings.subtitleCover) 100 else settings.subtitleBgOpacity
        val alpha = percent.coerceIn(0, 100) * 255 / 100
        (subtitleBox.background.mutate() as? GradientDrawable)
            ?.setColor(Color.argb(alpha, 0, 0, 0))

        val root = subtitleBox.parent as? View ?: return
        root.post {
            val lp = subtitleBox.layoutParams as? FrameLayout.LayoutParams ?: return@post
            lp.width = root.width * settings.subtitleWidthPercent.coerceIn(30, 100) / 100
            lp.leftMargin  = 0
            lp.rightMargin = 0
            lp.gravity     = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            val position = settings.subtitleVerticalPercent.coerceIn(5, 96) / 100f
            lp.bottomMargin = (root.height * (1f - position)).toInt()
            subtitleBox.layoutParams = lp
        }
    }

    private fun handleEvent(event: ChiakiSession.SessionEvent) {
        when (event) {
            is ChiakiSession.Connected -> {
                AppLog.i(TAG, "connected")
                tvStatus.setText(R.string.status_connected_short)
            }
            is ChiakiSession.PinRequired -> {
                AppLog.i(TAG, "PIN requested")
                tvStatus.setText(R.string.status_pin_ps4)
            }
            is ChiakiSession.Disconnected -> {
                val reason = event.error
                AppLog.i(TAG, "disconnected: ${reason ?: "normal"}")
                if (reason != null) {
                    tvStatus.text = getString(R.string.status_disconnected_reason, reason)
                    // Keep the error visible; do not auto-close so the user can read it.
                } else {
                    tvStatus.setText(R.string.status_disconnected)
                    mainHandler.postDelayed({ finish() }, 1500)
                }
            }
        }
    }

    private fun showOcrStatus(lines: List<String>, translator: MlKitTranslator) {
        if (!translator.isReady) {
            tvStatus.setText(R.string.status_model_loading)
        } else if (lines.isNotEmpty()) {
            tvStatus.text = lines.first().take(60)
        }
    }

    private fun showSubtitle(text: String) {
        tvSubtitle.text = text
        subtitleBox.visibility = View.VISIBLE
        mainHandler.removeCallbacks(hideSubtitle)
        mainHandler.postDelayed(hideSubtitle, 4500)
    }

    // ---- Controller input ----

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val mask  = KEY_MAP[event.keyCode]
        val isL2  = event.keyCode == KeyEvent.KEYCODE_BUTTON_L2
        val isR2  = event.keyCode == KeyEvent.KEYCODE_BUTTON_R2
        if (mask == null && !isL2 && !isR2) return super.dispatchKeyEvent(event)

        val down = event.action == KeyEvent.ACTION_DOWN
        if (mask != null)
            controller.buttons = if (down) controller.buttons or mask else controller.buttons and mask.inv()
        if (isL2) controller.l2State = if (down) 255.toByte() else 0
        if (isR2) controller.r2State = if (down) 255.toByte() else 0
        session?.sendControllerState(controller)
        return true
    }

    override fun onGenericMotionEvent(event: MotionEvent): Boolean {
        val isJoystick = (event.source and InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK
        if (!isJoystick || event.action != MotionEvent.ACTION_MOVE) return super.onGenericMotionEvent(event)
        controller.leftX  = stick(event.getAxisValue(MotionEvent.AXIS_X))
        controller.leftY  = stick(event.getAxisValue(MotionEvent.AXIS_Y))
        controller.rightX = stick(event.getAxisValue(MotionEvent.AXIS_Z))
        controller.rightY = stick(event.getAxisValue(MotionEvent.AXIS_RZ))
        controller.l2State = trigger(max(event.getAxisValue(MotionEvent.AXIS_LTRIGGER), event.getAxisValue(MotionEvent.AXIS_BRAKE)))
        controller.r2State = trigger(max(event.getAxisValue(MotionEvent.AXIS_RTRIGGER), event.getAxisValue(MotionEvent.AXIS_GAS)))
        session?.sendControllerState(controller)
        return true
    }

    private fun stick(v: Float): Short {
        if (abs(v) < 0.12f) return 0
        return (v * 32767f).toInt().coerceIn(-32767, 32767).toShort()
    }
    private fun trigger(v: Float): Byte = (v.coerceIn(0f, 1f) * 255f).toInt().toByte()

    // ---- Lifecycle / shutdown ----

    private fun shutdown(reason: String = "unknown") {
        if (shutDown) return
        shutDown = true
        AppLog.i(TAG, "shutdown() reason=$reason")

        val t = tapper;      tapper = null
        val s = session;     session = null
        val p = pipeline;    pipeline = null
        val n = narrator;    narrator = null
        val ps = projectionSource; projectionSource = null
        val ht = hdmiTapper; hdmiTapper = null
        val hs = hdmiSource; hdmiSource = null
        mainHandler.removeCallbacksAndMessages(null)

        // TvView is a real Android View: its reset()/tune() must run on the thread that created
        // it (main), unlike the plain JNI calls below — so this one call stays here, on
        // whatever thread called shutdown() (always main, per this Activity's lifecycle
        // methods), instead of moving to the background thread with the rest.
        try { hs?.close() } catch (e: Throwable) { AppLog.e(TAG, "hdmiSource.close() threw", e) }

        // tapper.stop() and session.stop() each wait briefly (up to a few seconds combined)
        // for in-flight native/JNI work to settle before this Activity's resources are freed.
        // onStop()/onDestroy()/surfaceDestroyed() all run on the main thread, and blocking it
        // for that long risks an ANR that can look like the app froze or crashed — so the
        // actual stopping happens on a background thread instead. Order still matters: stop
        // delivering frames before stopping the session, so no frame arrives after the native
        // surface is gone.
        Thread({
            try { t?.stop() } catch (e: Throwable) { AppLog.e(TAG, "tapper.stop() threw", e) }
            try { s?.stop() } catch (e: Throwable) { AppLog.e(TAG, "session.stop() threw", e) }
            try { ht?.stop() } catch (e: Throwable) { AppLog.e(TAG, "hdmiTapper.stop() threw", e) }
            try { p?.close() } catch (e: Throwable) { AppLog.e(TAG, "pipeline.close() threw", e) }
            try { n?.close() } catch (e: Throwable) { AppLog.e(TAG, "narrator.close() threw", e) }
            try { ps?.stop() } catch (e: Throwable) { AppLog.e(TAG, "projection.stop() threw", e) }
            try { tarjimplay.app.remoteplay.ProjectionService.stop(applicationContext) } catch (e: Throwable) { AppLog.e(TAG, "service stop threw", e) }
        }, "GameShutdown").also { it.isDaemon = true }.start()
    }

    override fun onPause() {
        AppLog.i(TAG, "onPause")
        super.onPause()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        AppLog.i(TAG, "window focus=$hasFocus")
        super.onWindowFocusChanged(hasFocus)
    }

    override fun onStop() {
        if (hdmiMode && !isFinishing) {
            // HDMI mode: tuning the TV's own input can make this screen briefly stop being
            // visible. Pause the picture and keep the session alive instead of shutting it down,
            // so it is not torn down and rebuilt each time the TV switches input.
            AppLog.i(TAG, "onStop in HDMI mode — pausing, keeping session")
            hdmiPaused = true
            hdmiSource?.pause()
            super.onStop()
            return
        }
        AppLog.i(TAG, "onStop (finishing=$isFinishing)")
        shutdown("onStop")
        if (!isFinishing) finish()
        super.onStop()
    }

    override fun onResume() {
        super.onResume()
        if (hdmiMode && hdmiPaused) {
            hdmiPaused = false
            AppLog.i(TAG, "resumed in HDMI mode")
            hdmiSource?.resume()
        }
    }

    override fun onDestroy() {
        shutdown("onDestroy")
        super.onDestroy()
    }

    companion object {
        const val EXTRA_HOST = "host"
        const val REQ_PROJECTION = 77

        private val KEY_MAP = mapOf(
            KeyEvent.KEYCODE_BUTTON_A     to ControllerState.BUTTON_CROSS,
            KeyEvent.KEYCODE_DPAD_CENTER  to ControllerState.BUTTON_CROSS,
            KeyEvent.KEYCODE_BUTTON_B     to ControllerState.BUTTON_MOON,
            KeyEvent.KEYCODE_BUTTON_X     to ControllerState.BUTTON_BOX,
            KeyEvent.KEYCODE_BUTTON_Y     to ControllerState.BUTTON_PYRAMID,
            KeyEvent.KEYCODE_DPAD_LEFT    to ControllerState.BUTTON_DPAD_LEFT,
            KeyEvent.KEYCODE_DPAD_RIGHT   to ControllerState.BUTTON_DPAD_RIGHT,
            KeyEvent.KEYCODE_DPAD_UP      to ControllerState.BUTTON_DPAD_UP,
            KeyEvent.KEYCODE_DPAD_DOWN    to ControllerState.BUTTON_DPAD_DOWN,
            KeyEvent.KEYCODE_BUTTON_L1    to ControllerState.BUTTON_L1,
            KeyEvent.KEYCODE_BUTTON_R1    to ControllerState.BUTTON_R1,
            KeyEvent.KEYCODE_BUTTON_THUMBL to ControllerState.BUTTON_L3,
            KeyEvent.KEYCODE_BUTTON_THUMBR to ControllerState.BUTTON_R3,
            KeyEvent.KEYCODE_BUTTON_START  to ControllerState.BUTTON_OPTIONS,
            KeyEvent.KEYCODE_BUTTON_SELECT to ControllerState.BUTTON_SHARE,
            KeyEvent.KEYCODE_BUTTON_MODE   to ControllerState.BUTTON_PS,
        )
    }
}
