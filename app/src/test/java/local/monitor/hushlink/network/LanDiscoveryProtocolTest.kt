package local.monitor.hushlink.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LanDiscoveryProtocolTest {

    @Test
    fun probeDetectionMatchesExactHeader() {
        val probe = LanDiscoveryProtocol.probeBytes()
        assertTrue(LanDiscoveryProtocol.isProbeMessage(probe, probe.size))
        val bad = "WRONG_HEADER".toByteArray()
        assertFalse(LanDiscoveryProtocol.isProbeMessage(bad, bad.size))
    }

    @Test
    fun buildAndParseResponseRoundTrip() {
        val bytes = LanDiscoveryProtocol.buildResponse(54_321, "Hushlink - Pixel 9")
        val unit = LanDiscoveryProtocol.parseResponse(bytes, bytes.size, "192.168.1.42")
        assertNotNull(unit)
        assertEquals("Hushlink - Pixel 9", unit!!.serviceName)
        assertEquals("192.168.1.42", unit.host)
        assertEquals(54_321, unit.port)
    }

    @Test
    fun sanitizesPipeCharactersInDeviceName() {
        val bytes = LanDiscoveryProtocol.buildResponse(54_321, "Hushlink | Phone")
        val unit = LanDiscoveryProtocol.parseResponse(bytes, bytes.size, "192.168.1.50")
        assertNotNull(unit)
        assertEquals("Hushlink   Phone", unit!!.serviceName)
    }

    @Test
    fun rejectsMalformedOrOutOfRangeResponses() {
        val badPrefix = "HELLO|54321|Baby".toByteArray()
        assertNull(LanDiscoveryProtocol.parseResponse(badPrefix, badPrefix.size, "192.168.1.2"))

        val badPort = "HUSHLINK_HERE_V1|99999|Baby".toByteArray()
        assertNull(LanDiscoveryProtocol.parseResponse(badPort, badPort.size, "192.168.1.2"))

        val emptyName = "HUSHLINK_HERE_V1|54321|   ".toByteArray()
        assertNull(LanDiscoveryProtocol.parseResponse(emptyName, emptyName.size, "192.168.1.2"))
    }
}
