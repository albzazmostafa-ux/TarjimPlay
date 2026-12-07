package tarjimplay.app.ui

import tarjimplay.app.AppLog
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
import tarjimplay.app.R
import tarjimplay.app.ocr.MlKitOcrEngine
import tarjimplay.app.pipeline.Pipeline
import tarjimplay.app.remoteplay.ChiakiSession
import tarjimplay.app.remoteplay.FrameTapper
import tarjimplay.app.settings.AppSettings
import tarjimplay.app.translate.MlKitTranslator
import tarjimplay.core.ArabicText
import tarjimplay.core.Roi
import tarjimplay.core.StableTextGate
import tarjimplay.core.SubtitleScheduler
import tarjimplay.core.TranslationMemory
import kotlin.math.abs
import kotlin.math.max

/** Shows the Remote Play picture, reads subtitles from it, and shows the Arabic translation on top. */
class GameActivity : Activity() {

    private lateinit var surface: SurfaceView
    private lateinit var subtitleBox: LinearLayout
    private lateinit var tvSubtitle: TextView
    private lateinit var tvStatus: TextView

    private val handler = Handler(Looper.getMainLooper())
    private val controller = ControllerState()
    private val hideSubtitle = Runnable { subtitleBox.visibility = View.GONE }

    private var session: ChiakiSession? = null
    private var tapper: FrameTapper? = null
    private var pipeline: Pipeline? = null
    private var translator: MlKitTranslator? = null
    private var shutDown = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_game)

        surface = findViewById(R.id.gameSurface)
        subtitleBox = findViewById(R.id.subtitleBox)
        tvSubtitle = findViewById(R.id.tvSubtitle)
        tvStatus = findViewById(R.id.tvOcrStatus)
        findViewById<Button>(R.id.btnStop).setOnClickListener { finish() }

        val settings = AppSettings(this)
        val host = intent.getStringExtra(EXTRA_HOST).orEmpty().ifEmpty { settings.hostIp }
        if (host.isEmpty() || !settings.isRegistered) {
            finish()
            return
        }
        applySubtitleStyle(settings)

        val registKey = Base64.decode(settings.registKeyBase64, Base64.DEFAULT)
        val morning = Base64.decode(settings.morningBase64, Base64.DEFAULT)

        val mlTranslator = MlKitTranslator(this)
        translator = mlTranslator
        val pipe = Pipeline(
            ocr = MlKitOcrEngine(),
            memory = TranslationMemory(),
            translator = mlTranslator,
            scheduler = SubtitleScheduler(1200, 5000, 65, 500),
            roi = if (settings.roiEnabled) Roi.SUBTITLE_DEFAULT else null,
            gate = if (settings.stableWait) StableTextGate(2, 1500) else null,
            show = { text -> showSubtitle(ArabicText.rtlSafe(text)) },
            onRecognized = { lines -> handler.post { showOcrStatus(lines) } },
        )
        pipeline = pipe

        val chiaki = ChiakiSession(host, registKey, morning, settings.isPs5) { event ->
            handler.post { handleEvent(event) }
        }
        session = chiaki
        tvStatus.setText(R.string.status_game_connecting)

        surface.holder.addCallback(object : SurfaceHolder.Callback {
            override fun surfaceCreated(holder: SurfaceHolder) {
                chiaki.start(holder.surface)
                if (tapper == null) {
                    val t = FrameTapper(surface, 500L, 1280) { bitmap ->
                        pipe.processFrame(bitmap, SystemClock.elapsedRealtime())
                    }
                    tapper = t
                    t.start()
                }
            }

            override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {}

            override fun surfaceDestroyed(holder: SurfaceHolder) {
                shutdown()
            }
        })
    }

    private fun applySubtitleStyle(settings: AppSettings) {
        tvSubtitle.textSize = settings.subtitleFontSize.toFloat()
        tvSubtitle.setTextColor(settings.subtitleColor)
        val percent = if (settings.subtitleCover) 100 else settings.subtitleBgOpacity
        val alpha = percent.coerceIn(0, 100) * 255 / 100
        (subtitleBox.background.mutate() as? GradientDrawable)?.setColor(Color.argb(alpha, 0, 0, 0))
        val root = subtitleBox.parent as View
        root.post {
            val lp = subtitleBox.layoutParams as FrameLayout.LayoutParams
            val widthPercent = settings.subtitleWidthPercent.coerceIn(30, 100)
            lp.width = root.width * widthPercent / 100
            lp.leftMargin = 0
            lp.rightMargin = 0
            lp.gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            // 5% = very top of the screen, 96% = very bottom.
            val position = settings.subtitleVerticalPercent.coerceIn(5, 96) / 100f
            lp.bottomMargin = (root.height * (1f - position)).toInt()
            subtitleBox.layoutParams = lp
        }
    }

    private fun handleEvent(event: ChiakiSession.SessionEvent) {
        when (event) {
            is ChiakiSession.Connected -> {
                AppLog.i("Game", "connected")
                tvStatus.setText(R.string.status_connected_short)
            }
            is ChiakiSession.PinRequired -> {
                AppLog.i("Game", "console asked for a login PIN")
                tvStatus.setText(R.string.status_pin_ps4)
            }
            is ChiakiSession.Disconnected -> {
                val reason = event.error
                AppLog.i("Game", "disconnected: " + (reason ?: "normal"))
                if (reason != null) {
                    // Keep the message on screen so it can be read (and photographed) while testing.
                    tvStatus.text = getString(R.string.status_disconnected_reason, reason)
                } else {
                    tvStatus.setText(R.string.status_disconnected)
                    handler.postDelayed({ finish() }, 1500)
                }
            }
        }
    }

    private fun showOcrStatus(lines: List<String>) {
        val model = translator
        if (model != null && !model.isReady) {
            tvStatus.setText(R.string.status_model_loading)
        } else if (lines.isNotEmpty()) {
            tvStatus.text = lines.first().take(60)
        }
    }

    private fun showSubtitle(text: String) {
        handler.post {
            tvSubtitle.text = text
            subtitleBox.visibility = View.VISIBLE
            handler.removeCallbacks(hideSubtitle)
            handler.postDelayed(hideSubtitle, 4500)
        }
    }

    // ---- Controller: TV remote and gamepad ----

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val code = event.keyCode
        val mask = KEY_MAP[code]
        val isL2 = code == KeyEvent.KEYCODE_BUTTON_L2
        val isR2 = code == KeyEvent.KEYCODE_BUTTON_R2
        if (mask == null && !isL2 && !isR2) return super.dispatchKeyEvent(event)

        val down = event.action == KeyEvent.ACTION_DOWN
        if (mask != null) {
            controller.buttons = if (down) controller.buttons or mask else controller.buttons and mask.inv()
        }
        if (isL2) controller.l2State = if (down) 255.toByte() else 0.toByte()
        if (isR2) controller.r2State = if (down) 255.toByte() else 0.toByte()
        session?.sendControllerState(controller)
        return true
    }

    override fun onGenericMotionEvent(event: MotionEvent): Boolean {
        val isJoystick = (event.source and InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK
        if (!isJoystick || event.action != MotionEvent.ACTION_MOVE) return super.onGenericMotionEvent(event)

        controller.leftX = stick(event.getAxisValue(MotionEvent.AXIS_X))
        controller.leftY = stick(event.getAxisValue(MotionEvent.AXIS_Y))
        controller.rightX = stick(event.getAxisValue(MotionEvent.AXIS_Z))
        controller.rightY = stick(event.getAxisValue(MotionEvent.AXIS_RZ))
        controller.l2State = trigger(
            max(event.getAxisValue(MotionEvent.AXIS_LTRIGGER), event.getAxisValue(MotionEvent.AXIS_BRAKE))
        )
        controller.r2State = trigger(
            max(event.getAxisValue(MotionEvent.AXIS_RTRIGGER), event.getAxisValue(MotionEvent.AXIS_GAS))
        )
        session?.sendControllerState(controller)
        return true
    }

    private fun stick(value: Float): Short {
        if (abs(value) < 0.12f) return 0
        return (value * 32767f).toInt().coerceIn(-32767, 32767).toShort()
    }

    private fun trigger(value: Float): Byte = (value.coerceIn(0f, 1f) * 255f).toInt().toByte()

    // ---- Lifecycle ----

    private fun shutdown() {
        if (shutDown) return
        shutDown = true
        tapper?.stop()
        session?.stop()
        pipeline?.close()
        handler.removeCallbacksAndMessages(null)
    }

    override fun onStop() {
        shutdown()
        if (!isFinishing) finish()
        super.onStop()
    }

    override fun onDestroy() {
        shutdown()
        super.onDestroy()
    }

    companion object {
        const val EXTRA_HOST = "host"

        private val KEY_MAP: Map<Int, Int> = mapOf(
            KeyEvent.KEYCODE_BUTTON_A to ControllerState.BUTTON_CROSS,
            KeyEvent.KEYCODE_DPAD_CENTER to ControllerState.BUTTON_CROSS,
            KeyEvent.KEYCODE_BUTTON_B to ControllerState.BUTTON_MOON,
            KeyEvent.KEYCODE_BUTTON_X to ControllerState.BUTTON_BOX,
            KeyEvent.KEYCODE_BUTTON_Y to ControllerState.BUTTON_PYRAMID,
            KeyEvent.KEYCODE_DPAD_LEFT to ControllerState.BUTTON_DPAD_LEFT,
            KeyEvent.KEYCODE_DPAD_RIGHT to ControllerState.BUTTON_DPAD_RIGHT,
            KeyEvent.KEYCODE_DPAD_UP to ControllerState.BUTTON_DPAD_UP,
            KeyEvent.KEYCODE_DPAD_DOWN to ControllerState.BUTTON_DPAD_DOWN,
            KeyEvent.KEYCODE_BUTTON_L1 to ControllerState.BUTTON_L1,
            KeyEvent.KEYCODE_BUTTON_R1 to ControllerState.BUTTON_R1,
            KeyEvent.KEYCODE_BUTTON_THUMBL to ControllerState.BUTTON_L3,
            KeyEvent.KEYCODE_BUTTON_THUMBR to ControllerState.BUTTON_R3,
            KeyEvent.KEYCODE_BUTTON_START to ControllerState.BUTTON_OPTIONS,
            KeyEvent.KEYCODE_BUTTON_SELECT to ControllerState.BUTTON_SHARE,
            KeyEvent.KEYCODE_BUTTON_MODE to ControllerState.BUTTON_PS,
        )
    }
}
