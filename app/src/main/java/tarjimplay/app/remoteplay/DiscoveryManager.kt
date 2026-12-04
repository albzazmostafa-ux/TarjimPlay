package tarjimplay.app.remoteplay

import android.util.Log
import com.metallic.chiaki.lib.*
import kotlinx.coroutines.*
import java.net.InetSocketAddress

private const val TAG = "Discovery"

/** Finds PS4/PS5 consoles on the local network using Chiaki's discovery service. */
class DiscoveryManager(private val onHostsUpdated: (List<DiscoveryHost>) -> Unit) {

    private var service: DiscoveryService? = null
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())

    fun start() {
        scope.launch {
            try {
                val options = DiscoveryServiceOptions(
                    pingMs         = 500L,
                    hostsMax       = 16L,
                    hostDropPings  = 3L,
                    sendAddr       = InetSocketAddress("255.255.255.255", 987),
                )
                service = DiscoveryService(options) { hosts ->
                    Log.d(TAG, "Hosts updated: ${hosts.size}")
                    onHostsUpdated(hosts.toList())
                }
            } catch (e: Exception) {
                Log.e(TAG, "Discovery failed", e)
            }
        }
    }

    fun stop() {
        service?.dispose()
        service = null
        scope.cancel()
    }
}
