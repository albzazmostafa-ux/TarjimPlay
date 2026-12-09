package com.metallic.chiaki.lib

/**
 * Registration classes. Names, fields and constructor signatures match the native library
 * (read from the app's DEX and from the library's JNI lookups).
 * Reference parameters are nullable on purpose: native code may pass null.
 */
class RegistInfo(
    val target: Target,
    val host: String,
    val broadcast: Boolean,
    val psnOnlineId: String?,
    val psnAccountId: ByteArray?,
    val pin: Int,
)

class RegistHost(
    val target: Target?,
    val apSsid: String?,
    val apBssid: String?,
    val apKey: String?,
    val apName: String?,
    val serverMac: ByteArray?,
    val serverNickname: String?,
    val rpRegistKey: ByteArray?,
    val rpKeyType: Int,
    val rpKey: ByteArray?,
)

sealed class RegistEvent

object RegistEventCanceled : RegistEvent()

object RegistEventFailed : RegistEvent()

class RegistEventSuccess(val host: RegistHost) : RegistEvent()

class CreateError(val errorCode: ErrorCode) : Exception("Native create failed: ${errorCode.value}")

/** Native log sink. The native side calls log(int, String) by name and reads levelMask. */
class ChiakiLog(
    private val levelMask: Int,
    private val callback: (level: Int, text: String) -> Unit,
) {
    /** Level values verified from the app's enum constants. */
    object Level {
        const val DEBUG = 16
        const val VERBOSE = 8
        const val INFO = 4
        const val WARNING = 2
        const val ERROR = 1
        const val ALL = -1
    }

    private fun log(level: Int, text: String) {
        callback(level, text)
    }
}

/** One registration attempt with a console. Result arrives through [callback] on a native thread. */
class Regist(
    info: RegistInfo,
    log: ChiakiLog,
    private val callback: (RegistEvent) -> Unit,
) {
    // Written on one thread (creation) and zeroed on another (dispose()); must be @Volatile
    // so every thread sees the zero promptly instead of risking a call on a freed pointer.
    @Volatile
    private var nativePtr: Long = 0L

    init {
        val result = ChiakiNative.CreateResult()
        ChiakiNative.registStart(result, info, log, this)
        if (result.errorCode != 0) throw CreateError(ErrorCode(result.errorCode))
        nativePtr = result.ptr
    }

    /** Called from native code by name. */
    private fun event(event: RegistEvent) {
        callback(event)
    }

    fun stop() {
        if (nativePtr != 0L) ChiakiNative.registStop(nativePtr)
    }

    fun dispose() {
        if (nativePtr != 0L) {
            ChiakiNative.registFree(nativePtr)
            nativePtr = 0L
        }
    }
}
