package com.metallic.chiaki.lib

import android.view.Surface

/**
 * One Remote Play session to a PS4/PS5.
 * The native side calls the private event* methods below by name, so keep their names and signatures.
 */
class Session(
    private val connectInfo: ConnectInfo,
    private val logPath: String?,
    private val logVerbose: Boolean,
) {
    interface EventCallback {
        fun sessionEvent(event: Event)
    }

    var eventCallback: EventCallback? = null

    // Written on one thread (creation) and zeroed on another (dispose()); must be @Volatile
    // so every thread sees the zero promptly instead of risking a call on a freed pointer.
    @Volatile
    private var nativePtr: Long = 0L

    /** Creates the native session and starts the connection. */
    fun start(): ErrorCode {
        val result = ChiakiNative.CreateResult()
        ChiakiNative.sessionCreate(result, connectInfo, logPath, logVerbose, this)
        if (result.errorCode != 0) return ErrorCode(result.errorCode)
        nativePtr = result.ptr
        return ErrorCode(ChiakiNative.sessionStart(nativePtr))
    }

    fun stop(): ErrorCode {
        if (nativePtr == 0L) return ErrorCode(-1)
        return ErrorCode(ChiakiNative.sessionStop(nativePtr))
    }

    /** Blocks until the native session thread ends. Call from a background thread, after stop(). */
    fun join(): ErrorCode {
        if (nativePtr == 0L) return ErrorCode(-1)
        return ErrorCode(ChiakiNative.sessionJoin(nativePtr))
    }

    fun setSurface(surface: Surface?) {
        if (nativePtr != 0L) ChiakiNative.sessionSetSurface(nativePtr, surface)
    }

    fun setControllerState(state: ControllerState) {
        if (nativePtr != 0L) ChiakiNative.sessionSetControllerState(nativePtr, state)
    }

    fun setLoginPin(pin: String) {
        if (nativePtr != 0L) ChiakiNative.sessionSetLoginPin(nativePtr, pin)
    }

    fun dispose() {
        if (nativePtr != 0L) {
            ChiakiNative.sessionFree(nativePtr)
            nativePtr = 0L
        }
    }

    // ---- Called from native code by name ----

    private fun event(event: Event) {
        eventCallback?.sessionEvent(event)
    }

    private fun eventConnected() {
        event(ConnectedEvent)
    }

    private fun eventLoginPinRequest(pinIncorrect: Boolean) {
        event(LoginPinRequestEvent(pinIncorrect))
    }

    private fun eventQuit(reason: Int, reasonString: String?) {
        event(QuitEvent(QuitReason(reason), reasonString))
    }

    private fun eventRumble(left: Int, right: Int) {
        event(RumbleEvent(left.toByte(), right.toByte()))
    }
}
