package tarjimplay.app.remoteplay

import android.graphics.Bitmap
import android.graphics.ImageFormat
import android.graphics.PixelFormat
import android.media.ImageReader
import android.os.Handler
import android.os.HandlerThread
import android.util.Log
import android.view.Surface
import com.metallic.chiaki.lib.*
import kotlinx.coroutines.*
import java.util.concurrent.atomic.AtomicBoolean

private const val TAG = "ChiakiSession"
private const val TARGET_WIDTH  = 1280
private const val TARGET_HEIGHT = 720
private const val TARGET_FPS    = 30

/** Wraps a Chiaki native session and delivers decoded-frame Bitmaps for OCR. */
class ChiakiSession(
    private val host: String,
    private val registKey: ByteArray,
    private val morning: ByteArray,
    private val isPs5: Boolean,
    private val onEvent: (SessionEvent) -> Unit,
    private val onFrame: (Bitmap) -> Unit,
) {
    sealed class SessionEvent
    object Connected : SessionEvent()
    class Disconnected(val error: String?) : SessionEvent()
    class PinRequired(val pinIncorrect: Boolean) : SessionEvent()

    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val running = AtomicBoolean(false)

    private var session: Session? = null
    private var imageReader: ImageReader? = null
    private var frameThread: HandlerThread? = null

    fun start() {
        if (!running.compareAndSet(false, true)) return
        scope.launch { connect() }
    }

    fun stop() {
        running.set(false)
        session?.stop()
        session?.dispose()
        imageReader?.close()
        frameThread?.quit()
    }

    fun sendPin(pin: String) = session?.setLoginPin(pin)

    // ------------------------------------------------------------------ internal

    private fun connect() {
        frameThread = HandlerThread("FrameCaptureThread").also { it.start() }
        val handler = Handler(frameThread!!.looper)

        // ImageReader with 2 buffers: Chiaki decodes into one while we process the other
        val reader = ImageReader.newInstance(TARGET_WIDTH, TARGET_HEIGHT, PixelFormat.RGBA_8888, 2)
        imageReader = reader

        reader.setOnImageAvailableListener({ ir ->
            val img = ir.acquireLatestImage() ?: return@setOnImageAvailableListener
            try {
                val plane = img.planes[0]
                val bmp = Bitmap.createBitmap(TARGET_WIDTH, TARGET_HEIGHT, Bitmap.Config.ARGB_8888)
                bmp.copyPixelsFromBuffer(plane.buffer)
                onFrame(bmp)
            } finally {
                img.close()
            }
        }, handler)

        val profile = ConnectVideoProfile(
            width   = TARGET_WIDTH,
            height  = TARGET_HEIGHT,
            maxFPS  = TARGET_FPS,
            bitrate = 15000,
            codec   = Codec.CODEC_H265,
        )
        val info = ConnectInfo(
            ps5          = isPs5,
            host         = host,
            morning      = morning,
            registKey    = registKey,
            videoProfile = profile,
        )

        val s = Session(info, null, false)
        session = s
        s.eventCallback = object : Session.EventCallback {
            override fun sessionEvent(event: com.metallic.chiaki.lib.Event) {
                when (event) {
                    is ConnectedEvent -> {
                        s.setSurface(reader.surface)
                        onEvent(Connected)
                    }
                    is LoginPinRequestEvent -> onEvent(PinRequired(event.pinIncorrect))
                    is QuitEvent -> {
                        val msg = if (event.reason.isError) event.reasonString else null
                        onEvent(Disconnected(msg))
                    }
                    else -> {}
                }
            }
        }

        val err = s.start()
        if (!err.isSuccess) {
            Log.e(TAG, "Session start failed: $err")
            onEvent(Disconnected("start error: $err"))
        }
    }
}
