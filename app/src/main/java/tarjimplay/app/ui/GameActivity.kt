package tarjimplay.app.ui

import android.app.Activity
import android.graphics.Bitmap
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Base64
import android.util.Log
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import tarjimplay.app.R
import tarjimplay.app.ocr.MlKitOcrEngine
import tarjimplay.app.pipeline.Pipeline
import tarjimplay.app.remoteplay.ChiakiSession
import tarjimplay.app.settings.AppSettings
import tarjimplay.app.translate.MlKitTranslator
import tarjimplay.core.ArabicText
import tarjimplay.core.SubtitleScheduler
import tarjimplay.core.TranslationMemory

private const val TAG = "GameActivity"

class GameActivity : Activity() {

    private lateinit var surface: SurfaceView
    private lateinit var subtitleBox: LinearLayout
    private lateinit var tvSubtitle: TextView
    private lateinit var tvOcrStatus: TextView

    private var chiakiSession: ChiakiSession? = null
    private var pipeline: Pipeline? = null
    private val handler = Handler(Looper.getMainLooper())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_game)

        surface = findViewById(R.id.gameSurface)
        subtitleBox = findViewById(R.id.subtitleBox)
        tvSubtitle = findViewById(R.id.tvSubtitle)
        tvOcrStatus = findViewById(R.id.tvOcrStatus)

        findViewById<Button>(R.id.btnStop).setOnClickListener { finish() }

        val host = intent.getStringExtra(EXTRA_HOST) ?: run { finish(); return }
        val pin  = intent.getStringExtra(EXTRA_PIN) ?: ""
        val settings = AppSettings(this)

        // Decode saved registration key or start with empty (simple connect attempt)
        val registKey = runCatching {
            Base64.decode(settings.registKeyBase64, Base64.DEFAULT)
        }.getOrElse { ByteArray(16) }

        val morning = runCatching {
            Base64.decode(settings.morningBase64, Base64.DEFAULT)
        }.getOrElse { ByteArray(16) }

        // OCR + translation pipeline
        val memory = TranslationMemory()
        val scheduler = SubtitleScheduler(1200, 5000, 65, 500)
        val ocr = MlKitOcrEngine()
        val translator = MlKitTranslator(this)

        pipeline = Pipeline(
            source = TODO_placeholder_source(),   // replaced after Chiaki session starts
            ocr = ocr,
            memory = memory,
            translator = translator,
            scheduler = scheduler,
            show = { text -> showSubtitle(ArabicText.rtlSafe(text)) },
        )

        chiakiSession = ChiakiSession(
            host = host,
            registKey = registKey,
            morning = morning,
            isPs5 = true,
            onEvent = { event ->
                handler.post { handleEvent(event, pin) }
            },
            onFrame = { bitmap ->
                handleFrame(bitmap, scheduler)
            },
        )

        surface.holder.addCallback(object : SurfaceHolder.Callback {
            override fun surfaceCreated(h: SurfaceHolder) {
                chiakiSession?.start()
            }
            override fun surfaceChanged(h: SurfaceHolder, f: Int, w: Int, h2: Int) {}
            override fun surfaceDestroyed(h: SurfaceHolder) {
                chiakiSession?.stop()
            }
        })
    }

    private fun handleEvent(event: ChiakiSession.SessionEvent, pin: String) {
        when (event) {
            is ChiakiSession.Connected -> {
                tvOcrStatus.text = "متصل ✓ | OCR"
                Log.i(TAG, "Connected to PS5")
            }
            is ChiakiSession.PinRequired -> {
                if (pin.isNotEmpty()) chiakiSession?.sendPin(pin)
                tvOcrStatus.text = "يتطلب PIN"
            }
            is ChiakiSession.Disconnected -> {
                tvOcrStatus.text = "انقطع الاتصال"
                Log.w(TAG, "Disconnected: ${event.error}")
                handler.postDelayed({ finish() }, 2000)
            }
        }
    }

    private fun handleFrame(bitmap: Bitmap, scheduler: SubtitleScheduler) {
        val nowMs = System.currentTimeMillis()
        val ocr = MlKitOcrEngine()
        ocr.recognize(bitmap) { lines ->
            for (line in lines) {
                if (scheduler.offer(line, nowMs)) {
                    // show OCR hit immediately while translation is pending
                    handler.post { tvOcrStatus.text = "OCR: $line" }
                }
            }
            ocr.close()
        }
    }

    private fun showSubtitle(text: String) {
        handler.post {
            tvSubtitle.text = text
            subtitleBox.visibility = View.VISIBLE
            handler.removeCallbacksAndMessages(SUBTITLE_TOKEN)
            handler.postAtTime({
                subtitleBox.visibility = View.GONE
            }, SUBTITLE_TOKEN, android.os.SystemClock.uptimeMillis() + 4000)
        }
    }

    override fun onDestroy() {
        chiakiSession?.stop()
        pipeline?.stop()
        handler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    // Temporary placeholder — Pipeline source is wired from onFrame callback directly
    private fun TODO_placeholder_source() = object : tarjimplay.app.remoteplay.FrameSource {
        override fun start(listener: tarjimplay.app.remoteplay.FrameListener) {}
        override fun stop() {}
    }

    companion object {
        const val EXTRA_HOST = "host"
        const val EXTRA_PIN  = "pin"
        private val SUBTITLE_TOKEN = Any()
    }
}
