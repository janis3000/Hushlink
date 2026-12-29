package local.monitor.hushlink.network

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream

class PacketProtocolTest {

    @Test
    fun roundTripAuthRequestAndResponse() {
        val baos = ByteArrayOutputStream()
        val out = DataOutputStream(baos)

        PacketProtocol.writePacket(out, PacketProtocol.TYPE_AUTH_REQUEST, PacketProtocol.authRequestPayload("4821"))
        PacketProtocol.writePacket(out, PacketProtocol.TYPE_AUTH_RESPONSE, PacketProtocol.authResponsePayload(true))
        PacketProtocol.writePacket(out, PacketProtocol.TYPE_AUTH_RESPONSE, PacketProtocol.authResponsePayload(false))

        val input = DataInputStream(ByteArrayInputStream(baos.toByteArray()))

        val req = PacketProtocol.readPacket(input)
        assertEquals(PacketProtocol.TYPE_AUTH_REQUEST, req.type)
        assertEquals("4821", PacketProtocol.parseAuthPin(req.payload))

        val ok = PacketProtocol.readPacket(input)
        assertEquals(PacketProtocol.TYPE_AUTH_RESPONSE, ok.type)
        assertTrue(PacketProtocol.isAuthAccepted(ok.payload))

        val rejected = PacketProtocol.readPacket(input)
        assertEquals(PacketProtocol.TYPE_AUTH_RESPONSE, rejected.type)
        assertFalse(PacketProtocol.isAuthAccepted(rejected.payload))
    }

    @Test
    fun roundTripPcmAndHeartbeatStream() {
        val pcm = ByteArray(3_200) { i -> ((i * 31) and 0xFF).toByte() }
        val ts = 1_760_000_000_123L

        val baos = ByteArrayOutputStream()
        val out = DataOutputStream(baos)
        PacketProtocol.writePacket(out, PacketProtocol.TYPE_PCM_AUDIO, pcm)
        PacketProtocol.writePacket(out, PacketProtocol.TYPE_HEARTBEAT, PacketProtocol.heartbeatPayload(ts))

        val input = DataInputStream(ByteArrayInputStream(baos.toByteArray()))
        val p1 = PacketProtocol.readPacket(input)
        assertEquals(PacketProtocol.TYPE_PCM_AUDIO, p1.type)
        assertArrayEquals(pcm, p1.payload)

        val p2 = PacketProtocol.readPacket(input)
        assertEquals(PacketProtocol.TYPE_HEARTBEAT, p2.type)
        assertEquals(ts, PacketProtocol.parseHeartbeatTimestamp(p2.payload))
    }

    @Test
    fun maxPayloadBoundaryIsAccepted() {
        val maxPayload = ByteArray(PacketProtocol.MAX_PAYLOAD_SIZE) { 0x5A }
        val baos = ByteArrayOutputStream()
        val out = DataOutputStream(baos)
        PacketProtocol.writePacket(out, PacketProtocol.TYPE_PCM_AUDIO, maxPayload)

        val input = DataInputStream(ByteArrayInputStream(baos.toByteArray()))
        val read = PacketProtocol.readPacket(input)
        assertEquals(PacketProtocol.MAX_PAYLOAD_SIZE, read.payload.size)
        assertArrayEquals(maxPayload, read.payload)
    }

    @Test(expected = InvalidPacketException::class)
    fun writeOversizedPayloadIsRejected() {
        val tooBig = ByteArray(PacketProtocol.MAX_PAYLOAD_SIZE + 1)
        PacketProtocol.writePacket(DataOutputStream(ByteArrayOutputStream()), PacketProtocol.TYPE_PCM_AUDIO, tooBig)
    }

    @Test(expected = InvalidPacketException::class)
    fun readOversizedLengthHeaderIsRejectedBeforeAllocation() {
        val baos = ByteArrayOutputStream()
        val out = DataOutputStream(baos)
        out.writeByte(PacketProtocol.TYPE_PCM_AUDIO.toInt())
        out.writeInt(PacketProtocol.MAX_PAYLOAD_SIZE + 1)

        val input = DataInputStream(ByteArrayInputStream(baos.toByteArray()))
        PacketProtocol.readPacket(input)
    }

    @Test(expected = InvalidPacketException::class)
    fun readNegativeLengthHeaderIsRejected() {
        val baos = ByteArrayOutputStream()
        val out = DataOutputStream(baos)
        out.writeByte(PacketProtocol.TYPE_PCM_AUDIO.toInt())
        out.writeInt(-12)

        val input = DataInputStream(ByteArrayInputStream(baos.toByteArray()))
        PacketProtocol.readPacket(input)
    }

    @Test
    fun roundTripGoodbyePacket() {
        val baos = ByteArrayOutputStream()
        val out = DataOutputStream(baos)
        PacketProtocol.writePacket(out, PacketProtocol.TYPE_GOODBYE, PacketProtocol.goodbyePayload())

        val input = DataInputStream(ByteArrayInputStream(baos.toByteArray()))
        val packet = PacketProtocol.readPacket(input)
        assertEquals(PacketProtocol.TYPE_GOODBYE, packet.type)
        assertEquals(0, packet.payload.size)
    }

    @Test
    fun roundTripEncryptedPacketStream() {
        val pKp = SessionCrypto.generateEphemeralKeyPair()
        val bKp = SessionCrypto.generateEphemeralKeyPair()
        val pNonce = SessionCrypto.generateNonce()
        val bNonce = SessionCrypto.generateNonce()
        val secret = SessionCrypto.computeSharedSecret(pKp.private, bKp.public)
        val mat = SessionCrypto.deriveSessionMaterial(
            sharedSecret = secret,
            pin = "7391",
            parentPubEncoded = pKp.public.encoded,
            parentNonce = pNonce,
            babyPubEncoded = bKp.public.encoded,
            babyNonce = bNonce
        )
        val tx = SessionCipher(SessionRole.BABY, mat)
        val rx = SessionCipher(SessionRole.PARENT, mat)

        val baos = ByteArrayOutputStream()
        val out = DataOutputStream(baos)
        val pcm = ByteArray(3_200) { i -> ((i * 13) and 0xFF).toByte() }

        PacketProtocol.writeEncryptedPacket(out, tx, PacketProtocol.TYPE_PCM_AUDIO, pcm)
        PacketProtocol.writeEncryptedPacket(out, tx, PacketProtocol.TYPE_HEARTBEAT, PacketProtocol.heartbeatPayload(555L))
        PacketProtocol.writeEncryptedPacket(out, tx, PacketProtocol.TYPE_GOODBYE, PacketProtocol.goodbyePayload())

        val input = DataInputStream(ByteArrayInputStream(baos.toByteArray()))
        val p1 = PacketProtocol.readEncryptedPacket(input, rx)
        assertEquals(PacketProtocol.TYPE_PCM_AUDIO, p1.type)
        assertArrayEquals(pcm, p1.payload)

        val p2 = PacketProtocol.readEncryptedPacket(input, rx)
        assertEquals(PacketProtocol.TYPE_HEARTBEAT, p2.type)
        assertEquals(555L, PacketProtocol.parseHeartbeatTimestamp(p2.payload))

        val p3 = PacketProtocol.readEncryptedPacket(input, rx)
        assertEquals(PacketProtocol.TYPE_GOODBYE, p3.type)
        assertEquals(0, p3.payload.size)
    }

    @Test
    fun invalidPinAndHeartbeatPayloadsReturnNull() {
        assertNull(PacketProtocol.parseAuthPin(byteArrayOf(0x31, 0x32)))
        assertNull(PacketProtocol.parseAuthPin("12ab".toByteArray()))
        assertNull(PacketProtocol.parseHeartbeatTimestamp(byteArrayOf(1, 2, 3)))
    }
}
