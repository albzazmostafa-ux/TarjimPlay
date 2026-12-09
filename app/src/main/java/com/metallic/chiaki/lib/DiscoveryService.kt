package com.metallic.chiaki.lib

import java.net.InetSocketAddress

class DiscoveryHost(
    val state: State?,
    val hostRequestPort: Short,
    val hostAddr: String?,
    val systemVersion: String?,
    val deviceDiscoveryProtocolVersion: String?,
    val hostName: String?,
    val hostType: String?,
    val hostId: String?,
    val runningAppTitleid: String?,
    val runningAppName: String?,
) {
    /** Declaration order verified from the app. */
    enum class State { UNKNOWN, READY, STANDBY }

    val isPS5: Boolean get() = hostType?.contains("PS5", ignoreCase = true) == true
}

/** Field names and types verified from the app: hostsMax, hostDropPings, pingMs (long), sendAddr. */
class DiscoveryServiceOptions(
    val hostsMax: Long,
    val hostDropPings: Long,
    val pingMs: Long,
    val sendAddr: InetSocketAddress,
)

/** Finds consoles on the local network using the native discovery service. */
class DiscoveryService(
    options: DiscoveryServiceOptions,
    private val callback: (Array<DiscoveryHost>) -> Unit,
) {
    // Written on one thread (creation) and zeroed on another (dispose()); must be @Volatile
    // so every thread sees the zero promptly instead of risking a call on a freed pointer.
    @Volatile
    private var nativePtr: Long = 0L

    init {
        val result = ChiakiNative.CreateResult()
        ChiakiNative.discoveryServiceCreate(result, options, this)
        if (result.errorCode != 0) throw CreateError(ErrorCode(result.errorCode))
        nativePtr = result.ptr
    }

    /** Called from native code by name. */
    private fun hostsUpdated(hosts: Array<DiscoveryHost>) {
        callback(hosts)
    }

    fun wakeup(host: String, registKey: Long, ps5: Boolean) {
        if (nativePtr != 0L) ChiakiNative.discoveryServiceWakeup(nativePtr, host, registKey, ps5)
    }

    fun dispose() {
        if (nativePtr != 0L) {
            ChiakiNative.discoveryServiceFree(nativePtr)
            nativePtr = 0L
        }
    }
}
