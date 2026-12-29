package local.monitor.hushlink.network

import local.monitor.hushlink.model.DiscoveredBabyUnit
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface
import java.nio.charset.StandardCharsets

object LanDiscoveryProtocol {
    const val DISCOVERY_UDP_PORT = 54_322
    const val PROBE_MESSAGE = "HUSHLINK_DISCOVER_V1"
    const val RESPONSE_PREFIX = "HUSHLINK_HERE_V1|"

    fun probeBytes(): ByteArray = PROBE_MESSAGE.toByteArray(StandardCharsets.UTF_8)

    fun isProbeMessage(data: ByteArray, length: Int): Boolean {
        if (length <= 0 || length > 256) return false
        val msg = String(data, 0, length, StandardCharsets.UTF_8).trim()
        return msg == PROBE_MESSAGE
    }

    fun buildResponse(tcpPort: Int, serviceName: String): ByteArray {
        val sanitizedName = serviceName.replace("|", " ").trim().ifBlank { "Hushlink Baby Unit" }
        return "$RESPONSE_PREFIX$tcpPort|$sanitizedName".toByteArray(StandardCharsets.UTF_8)
    }

    fun parseResponse(data: ByteArray, length: Int, senderHost: String): DiscoveredBabyUnit? {
        if (length <= 0 || length > 512) return null
        val host = senderHost.trim()
        if (host.isBlank()) return null

        val msg = String(data, 0, length, StandardCharsets.UTF_8).trim()
        if (!msg.startsWith(RESPONSE_PREFIX)) return null

        val remainder = msg.removePrefix(RESPONSE_PREFIX)
        val sepIndex = remainder.indexOf('|')
        if (sepIndex <= 0) return null

        val port = remainder.substring(0, sepIndex).toIntOrNull() ?: return null
        if (port !in 1..65_535) return null

        val serviceName = remainder.substring(sepIndex + 1).trim()
        if (serviceName.isBlank()) return null

        return DiscoveredBabyUnit(
            serviceName = serviceName,
            host = host,
            port = port
        )
    }

    fun getLanBroadcastAddresses(): List<InetAddress> {
        val addresses = LinkedHashSet<InetAddress>()
        try {
            val interfaces = NetworkInterface.getNetworkInterfaces()
            while (interfaces != null && interfaces.hasMoreElements()) {
                val iface = interfaces.nextElement()
                if (!iface.isUp || iface.isLoopback || iface.isVirtual) continue
                for (ifaceAddr in iface.interfaceAddresses) {
                    val broadcast = ifaceAddr.broadcast
                    if (broadcast is Inet4Address && !broadcast.isLoopbackAddress) {
                        addresses.add(broadcast)
                    }
                }
            }
        } catch (_: Exception) {
        }
        try {
            addresses.add(InetAddress.getByName("255.255.255.255"))
        } catch (_: Exception) {
        }
        return addresses.toList()
    }
}
