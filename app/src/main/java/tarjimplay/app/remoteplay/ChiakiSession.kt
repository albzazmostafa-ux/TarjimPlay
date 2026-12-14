package tarjimplay.app.remoteplay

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
import tarjimplay.app.AppLog
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

private const val TAG = "ChiakiSession"

/**
 * One Remote Play stream. Video is decoded by the native library onto the given Surface.
 *
 * Threading guarantees:
 * - [start] creates the native session and returns immediately after handing it to [session].
 * - [stop] is safe to call from any thread at any time, including before [start] completes.
 *   It waits at most STOP_TIMEOUT_MS for the native thread to finish, then disposes.
 * - The [onEvent] callback is invoked from a native thread; callers must post to the main
 *   thread themselves.
 */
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

    private val session = AtomicReference<Session?>(null)
    private val started = AtomicBoolean(false)
    private val stopRequested = AtomicBoolean(false)

    // Latch released when the native Session object has been created (or creation failed).
    private val sessionReady = CountDownLatch(1)

    fun start(surface: Surface) {
        if (!started.compareAndSet(false, true)) return
        Thread({
            if (stopRequested.get()) {
                sessionReady.countDown()
                return@Thread
            }
            connect(surface)
        }, "ChiakiConnect").also { it.isDaemon = true }.start()
    }

    fun sendControllerState(state: ControllerState) = session.get()?.setControllerState(state)
    fun sendLoginPin(pin: String) = session.get()?.setLoginPin(pin)

    /**
     * Stops the stream and frees native resources. Blocks the calling thread for at most
     * STOP_TIMEOUT_MS while waiting for the native playback thread to exit, then returns.
     */
    fun stop() {
        stopRequested.set(true)

        // If the connect thread is still setting up, wait for it to publish the Session.
        sessionReady.await(STOP_TIMEOUT_MS, TimeUnit.MILLISECONDS)

        val s = session.getAndSet(null) ?: return
        Thread({
            try { s.stop() } catch (e: Throwable) { AppLog.e(TAG, "stop() threw", e) }
            try {
                // join() blocks until the native playback thread exits.
                s.join()
            } catch (e: Throwable) {
                AppLog.e(TAG, "join() threw (timeout or error)", e)
            }
            try { s.dispose() } catch (e: Throwable) { AppLog.e(TAG, "dispose() threw", e) }
            AppLog.i(TAG, "session stopped and disposed")
        }, "ChiakiStop").also { it.isDaemon = true }.start()
    }

    private fun connect(surface: Surface) {
        try {
            val profile = ConnectVideoProfile(
                width = 1280,
                height = 720,
                maxFPS = 30,
                bitrate = 10000,
                // H264 is the most broadly supported codec for the actual video stream.
                // Note: this has no bearing on the separate pairing/registration handshake
                // (Regist/RegistInfo) — that step never touches ConnectVideoProfile at all, so
                // a "please update your system software" prompt seen during Link Device/pairing
                // is not something this codec choice could affect either way.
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
                        is ConnectedEvent -> {
                            AppLog.i(TAG, "connected to PS5")
                            onEvent(Connected)
                        }
                        is LoginPinRequestEvent -> {
                            AppLog.i(TAG, "PIN requested (incorrect=${event.pinIncorrect})")
                            onEvent(PinRequired(event.pinIncorrect))
                        }
                        is QuitEvent -> {
                            val reason = if (event.reason.isError)
                                event.reasonString ?: event.reason.toString()
                            else null
                            AppLog.i(TAG, "quit, reason=$reason")
                            onEvent(Disconnected(reason))
                        }
                        else -> Unit
                    }
                }
            }

            // Publish before start() so stop() can find it even if start() blocks.
            session.set(s)
            sessionReady.countDown()

            // Check again after publishing, in case stop() arrived between set() and here.
            if (stopRequested.get()) { stop(); return }

            val err = s.start()
            if (!err.isSuccess) {
                val msg = "Session start failed: " + ChiakiNative.errorCodeToString(err.value)
                AppLog.e(TAG, msg)
                session.set(null)
                s.dispose()
                onEvent(Disconnected(msg))
                return
            }
            s.setSurface(surface)
            AppLog.i(TAG, "streaming started, surface set")
        } catch (e: Throwable) {
            sessionReady.countDown()
            AppLog.e(TAG, "connect() threw", e)
            session.set(null)
            onEvent(Disconnected(e.javaClass.simpleName + ": " + e.message))
        }
    }

    companion object {
        private const val STOP_TIMEOUT_MS = 3000L
    }
}
