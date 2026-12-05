package com.metallic.chiaki.lib

import android.view.Surface

/**
 * JNI facade for libchiaki-jni.so (from the PlayTranslation 1.1.5 split, armeabi-v7a).
 * Package, class names, method names and signatures must match the native exports exactly.
 * Signatures were read from the app's classes.dex (see docs/evidence/chiaki_api_from_app.txt).
 */
object ChiakiNative {

    init {
        System.loadLibrary("chiaki-jni")
    }

    /** Output holder filled by the native side (fields are set via JNI). */
    class CreateResult(var errorCode: Int = 0, var ptr: Long = 0L)

    @JvmStatic
    external fun sessionCreate(
        result: CreateResult,
        connectInfo: ConnectInfo,
        logPath: String?,
        logVerbose: Boolean,
        session: Session,
    )

    @JvmStatic external fun sessionFree(ptr: Long)
    @JvmStatic external fun sessionStart(ptr: Long): Int
    @JvmStatic external fun sessionStop(ptr: Long): Int
    @JvmStatic external fun sessionJoin(ptr: Long): Int
    @JvmStatic external fun sessionSetSurface(ptr: Long, surface: Surface?)
    @JvmStatic external fun sessionSetControllerState(ptr: Long, state: ControllerState)
    @JvmStatic external fun sessionSetLoginPin(ptr: Long, pin: String)

    @JvmStatic
    external fun registStart(
        result: CreateResult,
        info: RegistInfo,
        log: ChiakiLog,
        regist: Regist,
    )

    @JvmStatic external fun registStop(ptr: Long)
    @JvmStatic external fun registFree(ptr: Long)

    @JvmStatic
    external fun discoveryServiceCreate(
        result: CreateResult,
        options: DiscoveryServiceOptions,
        service: DiscoveryService,
    )

    @JvmStatic external fun discoveryServiceFree(ptr: Long)
    @JvmStatic external fun discoveryServiceWakeup(ptr: Long, host: String, registKey: Long, ps5: Boolean)

    @JvmStatic external fun errorCodeToString(code: Int): String
    @JvmStatic external fun quitReasonIsError(reason: Int): Boolean
    @JvmStatic external fun quitReasonToString(reason: Int): String
}
