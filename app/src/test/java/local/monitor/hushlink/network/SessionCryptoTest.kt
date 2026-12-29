package local.monitor.hushlink.network

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SessionCryptoTest {

    private fun performHandshake(parentPin: String, babyPin: String): Pair<SessionMaterial, SessionMaterial> {
        val parentKp = SessionCrypto.generateEphemeralKeyPair()
        val babyKp = SessionCrypto.generateEphemeralKeyPair()
        val parentNonce = SessionCrypto.generateNonce()
        val babyNonce = SessionCrypto.generateNonce()

        val parentPub = SessionCrypto.decodePublicKey(parentKp.public.encoded)
        val babyPub = SessionCrypto.decodePublicKey(babyKp.public.encoded)

        val parentSecret = SessionCrypto.computeSharedSecret(parentKp.private, babyPub)
        val babySecret = SessionCrypto.computeSharedSecret(babyKp.private, parentPub)

        assertArrayEquals(parentSecret, babySecret)

        val parentMat = SessionCrypto.deriveSessionMaterial(
            sharedSecret = parentSecret,
            pin = parentPin,
            parentPubEncoded = parentKp.public.encoded,
            parentNonce = parentNonce,
            babyPubEncoded = babyKp.public.encoded,
            babyNonce = babyNonce
        )
        val babyMat = SessionCrypto.deriveSessionMaterial(
            sharedSecret = babySecret,
            pin = babyPin,
            parentPubEncoded = parentKp.public.encoded,
            parentNonce = parentNonce,
            babyPubEncoded = babyKp.public.encoded,
            babyNonce = babyNonce
        )
        return parentMat to babyMat
    }

    @Test
    fun handshakeAndBidirectionalEncryptionRoundTrip() {
        val (parentMat, babyMat) = performHandshake("4821", "4821")

        assertTrue(SessionCrypto.verifyProof(babyMat.parentProof, parentMat.parentProof))
        assertTrue(SessionCrypto.verifyProof(parentMat.babyProof, babyMat.babyProof))

        val babyCipher = SessionCipher(SessionRole.BABY, babyMat)
        val parentCipher = SessionCipher(SessionRole.PARENT, parentMat)

        // Baby -> Parent: PCM (3,200 bytes), Heartbeat (8 bytes), Goodbye (0 bytes)
        val pcm = ByteArray(3_200) { i -> ((i * 17) and 0xFF).toByte() }
        val encPcm = babyCipher.encrypt(PacketProtocol.TYPE_PCM_AUDIO, pcm)
        assertFalse(encPcm.contentEquals(pcm))
        assertArrayEquals(pcm, parentCipher.decrypt(PacketProtocol.TYPE_PCM_AUDIO, encPcm))

        val hb = PacketProtocol.heartbeatPayload(1_760_000_000_999L)
        val encHb = babyCipher.encrypt(PacketProtocol.TYPE_HEARTBEAT, hb)
        assertArrayEquals(hb, parentCipher.decrypt(PacketProtocol.TYPE_HEARTBEAT, encHb))

        val encBye = babyCipher.encrypt(PacketProtocol.TYPE_GOODBYE, PacketProtocol.goodbyePayload())
        assertArrayEquals(ByteArray(0), parentCipher.decrypt(PacketProtocol.TYPE_GOODBYE, encBye))

        // Parent -> Baby: Heartbeat & Goodbye
        val encParentHb = parentCipher.encrypt(PacketProtocol.TYPE_HEARTBEAT, hb)
        assertArrayEquals(hb, babyCipher.decrypt(PacketProtocol.TYPE_HEARTBEAT, encParentHb))

        val encParentBye = parentCipher.encrypt(PacketProtocol.TYPE_GOODBYE, PacketProtocol.goodbyePayload())
        assertArrayEquals(ByteArray(0), babyCipher.decrypt(PacketProtocol.TYPE_GOODBYE, encParentBye))
    }

    @Test
    fun wrongPinFailsMutualAuthentication() {
        val (parentMat, babyMat) = performHandshake("4821", "9999")
        assertFalse(SessionCrypto.verifyProof(babyMat.parentProof, parentMat.parentProof))
        assertFalse(SessionCrypto.verifyProof(parentMat.babyProof, babyMat.babyProof))
    }

    @Test(expected = InvalidPacketException::class)
    fun tamperedCiphertextIsRejected() {
        val (parentMat, babyMat) = performHandshake("1234", "1234")
        val babyCipher = SessionCipher(SessionRole.BABY, babyMat)
        val parentCipher = SessionCipher(SessionRole.PARENT, parentMat)

        val enc = babyCipher.encrypt(PacketProtocol.TYPE_PCM_AUDIO, ByteArray(64) { 0x42 })
        enc[enc.lastIndex] = (enc[enc.lastIndex].toInt() xor 0xFF).toByte()
        parentCipher.decrypt(PacketProtocol.TYPE_PCM_AUDIO, enc)
    }

    @Test(expected = InvalidPacketException::class)
    fun tamperedPacketTypeFailsAadVerification() {
        val (parentMat, babyMat) = performHandshake("1234", "1234")
        val babyCipher = SessionCipher(SessionRole.BABY, babyMat)
        val parentCipher = SessionCipher(SessionRole.PARENT, parentMat)

        val enc = babyCipher.encrypt(PacketProtocol.TYPE_PCM_AUDIO, ByteArray(8) { 0x01 })
        parentCipher.decrypt(PacketProtocol.TYPE_HEARTBEAT, enc)
    }

    @Test(expected = InvalidPacketException::class)
    fun replayedFrameIsRejected() {
        val (parentMat, babyMat) = performHandshake("1234", "1234")
        val babyCipher = SessionCipher(SessionRole.BABY, babyMat)
        val parentCipher = SessionCipher(SessionRole.PARENT, parentMat)

        val enc = babyCipher.encrypt(PacketProtocol.TYPE_HEARTBEAT, PacketProtocol.heartbeatPayload(123L))
        parentCipher.decrypt(PacketProtocol.TYPE_HEARTBEAT, enc)
        // Replaying the exact same encrypted packet must fail sequence check
        parentCipher.decrypt(PacketProtocol.TYPE_HEARTBEAT, enc)
    }

    @Test
    fun forwardSecrecyProducesDistinctSessionKeysForSamePin() {
        val (p1, b1) = performHandshake("4821", "4821")
        val (p2, b2) = performHandshake("4821", "4821")

        assertFalse(p1.babyToParentKey.contentEquals(p2.babyToParentKey))
        val cipher1 = SessionCipher(SessionRole.BABY, b1)
        val cipher2 = SessionCipher(SessionRole.BABY, b2)

        val plaintext = ByteArray(100) { 0x33 }
        val ct1 = cipher1.encrypt(PacketProtocol.TYPE_PCM_AUDIO, plaintext)
        val ct2 = cipher2.encrypt(PacketProtocol.TYPE_PCM_AUDIO, plaintext)
        assertFalse(ct1.contentEquals(ct2))
    }
}
