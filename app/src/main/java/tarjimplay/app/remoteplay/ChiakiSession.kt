package tarjimplay.app.remoteplay

import tarjimplay.app.AppLog
import android.view.Surface
import com.metallic.chiaki.lib.ChiakiNative
import com.metallic.chiaki.lib.Codec
import com.metallic.chiaki.lib.ConnectInfo
import com.metallic.chiaki.lib.ConnectVideoProfile
import com.metallic.chiaki.lib.ConnectedEvent
import com.metallic.chiaki.lib.ControllerState
import com.metallic.chiaki.lib.Event
import com.metallic.chiaki.lib.LoginPinRequestEvent
import com.metallic.chiaki.lib.QuitEvent
import com.metallic.chiaki.lib.Session
import java.util.concurrent.atomic.AtomicBoolean

private const val TAG = "ChiakiSession"

/** One Remote Play stream. Video is decoded by the native library straight onto the given Surface. */
class ChiakiSession(
    private val host: String,
    private val registKey: ByteArray,
    private val morning: ByteArray,
    private val isPs5: Boolean,
    private val onEvent: (SessionEvent) -> Unit,
) {
    sealed class SessionEvent
    object Connected : SessionEvent()
    class Disconnected(val error: String?) : SessionEvent()
    class PinRequired(val pinIncorrect: Boolean) : SessionEvent()

    @Volatile
    private var session: Session? = null
    private val started = AtomicBoolean(false)

    fun start(surface: Surface) {
        if (!started.compareAndSet(false, true)) return
        Thread({ connect(surface) }, "ChiakiConnect").start()
    }

    fun sendControllerState(state: ControllerState) {
        session?.setControllerState(state)
    }

    fun sendLoginPin(pin: String) {
        session?.setLoginPin(pin)
    }

    /** Stops the stream and frees native resources on a background thread. */
    fun stop() {
        val s = session ?: return
        session = null
        Thread({
            s.stop()
            s.join()
            s.dispose()
        }, "ChiakiStop").start()
    }

    private fun connect(surface: Surface) {
        try {
            val profile = ConnectVideoProfile(
                width = 1280,
                height = 720,
                maxFPS = 30,
                bitrate = 10000,
                codec = Codec.CODEC_H264,
            )
            val info = ConnectInfo(
                ps5 = isPs5,
                host = host,
                registKey = registKey,
                morning = morning,
                videoProfile = profile,
            )
            val s = Session(info, null, false)
            s.eventCallback = object : Session.EventCallback {
                override fun sessionEvent(event: Event) {
                    when (event) {
                        is ConnectedEvent -> onEvent(Connected)
                        is LoginPinRequestEvent -> onEvent(PinRequired(event.pinIncorrect))
                        is QuitEvent -> {
                            val reason = if (event.reason.isError) {
                                event.reasonString ?: event.reason.toString()
                            } else {
                                null
                            }
                            onEvent(Disconnected(reason))
                        }
                        else -> Unit
                    }
                }
            }
            session = s
            val err = s.start()
            if (!err.isSuccess) {
                AppLog.e(TAG, "Session start failed: " + ChiakiNative.errorCodeToString(err.value))
                session = null
                onEvent(Disconnected("start failed: " + ChiakiNative.errorCodeToString(err.value)))
                return
            }
            s.setSurface(surface)
        } catch (e: Throwable) {
            AppLog.e(TAG, "connect failed", e)
            session = null
            onEvent(Disconnected(e.javaClass.simpleName + ": " + e.message))
        }
    }
}
