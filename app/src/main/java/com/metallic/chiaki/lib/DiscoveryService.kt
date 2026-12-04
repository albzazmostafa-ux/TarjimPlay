package com.metallic.chiaki.lib

import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetSocketAddress
import java.net.SocketTimeoutException

data class DiscoveryHost(
    val hostIp: String?,
    val apName: String?,
    val state: String?,
    val runningGameTitle: String? = null,
)

data class DiscoveryServiceOptions(
    val pingMs: Long,
    val hostsMax: Long,
    val hostDropPings: Long,
    val sendAddr: InetSocketAddress,
)

/**
 * Discovers PS4/PS5 consoles on the LAN via UDP broadcast on port 987.
 * This is a pure-Kotlin implementation of chiaki's discovery protocol.
 */
class DiscoveryService(
    private val options: DiscoveryServiceOptions,
    private val onHostsUpdated: (Array<DiscoveryHost>) -> Unit,
) {
    private var running = true
    private val seen = mutableMapOf<String, DiscoveryHost>()

    private val thread = Thread {
        try { discoverLoop() }
        catch (_: InterruptedException) {}
    }.also { it.isDaemon = true; it.start() }

    private fun discoverLoop() {
        val socket = DatagramSocket().apply {
            broadcast = true
            soTimeout = options.pingMs.toInt().coerceAtLeast(500)
        }
        val payload = "SRCH * HTTP/1.1\r\ndevice-discovery-protocol-version:00030010\r\n".toByteArray()
        val bcast = InetSocketAddress("255.255.255.255", 987)

        while (running) {
            try {
                socket.send(DatagramPacket(payload, payload.size, bcast))
                val buf = ByteArray(512)
                val pkt = DatagramPacket(buf, buf.size)
                socket.receive(pkt)
                val resp = String(buf, 0, pkt.length)
                if ("HTTP" in resp) {
                    val ip = pkt.address.hostAddress ?: continue
                    val name = Regex("apname:(.*)\r").find(resp)?.groupValues?.get(1)?.trim()
                    val state = Regex("status-code:(.*)\r").find(resp)?.groupValues?.get(1)?.trim()
                    seen[ip] = DiscoveryHost(ip, name, state)
                    onHostsUpdated(seen.values.toTypedArray())
                }
            } catch (_: SocketTimeoutException) {}
            catch (e: Exception) { if (!running) break }
            Thread.sleep(options.pingMs)
        }
        socket.close()
    }

    fun dispose() { running = false; thread.interrupt() }
}
