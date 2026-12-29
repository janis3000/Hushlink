package local.monitor.hushlink.network

import java.net.Inet4Address
import java.net.NetworkInterface
import java.security.SecureRandom
import java.util.Locale

object NetworkUtils {
    private val secureRandom = SecureRandom()

    fun generatePin(): String {
        val number = secureRandom.nextInt(10_000)
        return String.format(Locale.US, "%04d", number)
    }

    /**
     * Returns the best local non-loopback IPv4 address, preferring Wi-Fi / hotspot
     * interfaces and RFC1918 private addresses.
     */
    fun getLocalIpv4Address(): String? {
        return try {
            val candidates = mutableListOf<Pair<Int, String>>()
            val interfaces = NetworkInterface.getNetworkInterfaces() ?: return null
            while (interfaces.hasMoreElements()) {
                val iface = interfaces.nextElement()
                if (!iface.isUp || iface.isLoopback || iface.isVirtual) continue
                val name = iface.name.lowercase(Locale.US)
                val addresses = iface.inetAddresses
                while (addresses.hasMoreElements()) {
                    val addr = addresses.nextElement()
                    if (addr is Inet4Address && !addr.isLoopbackAddress && !addr.isLinkLocalAddress) {
                        val host = addr.hostAddress ?: continue
                        val priority = when {
                            name.startsWith("wlan") || name.startsWith("ap") || name.startsWith("swlan") -> 0
                            name.startsWith("eth") || name.startsWith("rndis") -> 1
                            addr.isSiteLocalAddress -> 2
                            else -> 3
                        }
                        candidates += priority to host
                    }
                }
            }
            candidates.minByOrNull { it.first }?.second
        } catch (_: Exception) {
            null
        }
    }
}
