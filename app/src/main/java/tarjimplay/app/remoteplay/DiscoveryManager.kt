package tarjimplay.app.remoteplay

import tarjimplay.app.AppLog
import com.metallic.chiaki.lib.DiscoveryHost
import com.metallic.chiaki.lib.DiscoveryService
import com.metallic.chiaki.lib.DiscoveryServiceOptions
import java.net.InetAddress
import java.net.InetSocketAddress

private const val TAG = "Discovery"
private const val PORT_PS4 = 987
private const val PORT_PS5 = 9302

/** Looks for consoles on the local network. Runs one native discovery service per console family. */
class DiscoveryManager(private val onHostsUpdated: (List<DiscoveryHost>) -> Unit) {

    private val lock = Any()
    private val services = mutableListOf<DiscoveryService>()
    private val foundByPort = HashMap<Int, List<DiscoveryHost>>()
    private var stopped = false
    private var startThread: Thread? = null

    fun start() {
        val t = Thread({
            for (port in intArrayOf(PORT_PS4, PORT_PS5)) {
                try {
                    val options = DiscoveryServiceOptions(
                        hostsMax = 16L,
                        hostDropPings = 3L,
                        pingMs = 500L,
                        sendAddr = InetSocketAddress(InetAddress.getByName("255.255.255.255"), port),
                    )
                    val service = DiscoveryService(options) { hosts -> publish(port, hosts) }
                    synchronized(lock) {
                        if (stopped) service.dispose() else services.add(service)
                    }
                } catch (e: Throwable) {
                    AppLog.e(TAG, "Discovery on port $port failed", e)
                }
            }
        }, "DiscoveryStart")
        startThread = t
        t.start()
    }

    private fun publish(port: Int, hosts: Array<DiscoveryHost>) {
        val merged = synchronized(lock) {
            foundByPort[port] = hosts.toList()
            foundByPort.values.flatten().distinctBy { it.hostAddr }
        }
        onHostsUpdated(merged)
    }

    fun stop() {
        startThread?.interrupt()
        startThread = null
        synchronized(lock) {
            stopped = true
            services.forEach { runCatching { it.dispose() } }
            services.clear()
        }
    }
}
