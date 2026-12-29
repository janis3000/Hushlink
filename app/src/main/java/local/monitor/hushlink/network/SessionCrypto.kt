package local.monitor.hushlink.network

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets
import java.security.GeneralSecurityException
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.PublicKey
import java.security.SecureRandom
import java.security.spec.ECGenParameterSpec
import java.security.spec.X509EncodedKeySpec
import javax.crypto.Cipher
import javax.crypto.KeyAgreement
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

data class SessionMaterial(
    val parentProof: ByteArray,
    val babyProof: ByteArray,
    val babyToParentKey: ByteArray,
    val parentToBabyKey: ByteArray,
    val babyToParentNoncePrefix: ByteArray,
    val parentToBabyNoncePrefix: ByteArray
)

enum class SessionRole {
    BABY,
    PARENT
}

object SessionCrypto {
    const val NONCE_SIZE = 16
    const val PROOF_SIZE = 32
    const val AES_KEY_SIZE = 32
    const val GCM_IV_PREFIX_SIZE = 4
    const val GCM_IV_SIZE = 12
    const val GCM_TAG_BITS = 128
    const val GCM_TAG_BYTES = 16
    const val SEQ_HEADER_BYTES = Long.SIZE_BYTES
    const val MIN_ENCRYPTED_PAYLOAD_BYTES = SEQ_HEADER_BYTES + GCM_TAG_BYTES

    private val secureRandom = SecureRandom()
    private val TRANSCRIPT_PREFIX = "HUSHLINK-V2".toByteArray(StandardCharsets.UTF_8)
    private val INFO_AUTH_P2B = "HUSHLINK-AUTH-P2B".toByteArray(StandardCharsets.UTF_8)
    private val INFO_AUTH_B2P = "HUSHLINK-AUTH-B2P".toByteArray(StandardCharsets.UTF_8)
    private val INFO_AES_B2P = "HUSHLINK-AES-B2P".toByteArray(StandardCharsets.UTF_8)
    private val INFO_AES_P2B = "HUSHLINK-AES-P2B".toByteArray(StandardCharsets.UTF_8)
    private val INFO_IV_B2P = "HUSHLINK-IV-B2P".toByteArray(StandardCharsets.UTF_8)
    private val INFO_IV_P2B = "HUSHLINK-IV-P2B".toByteArray(StandardCharsets.UTF_8)

    fun generateEphemeralKeyPair(): KeyPair {
        val kpg = KeyPairGenerator.getInstance("EC")
        kpg.initialize(ECGenParameterSpec("secp256r1"), secureRandom)
        return kpg.generateKeyPair()
    }

    fun generateNonce(): ByteArray {
        val nonce = ByteArray(NONCE_SIZE)
        secureRandom.nextBytes(nonce)
        return nonce
    }

    fun decodePublicKey(encodedX509: ByteArray): PublicKey {
        val spec = X509EncodedKeySpec(encodedX509)
        return KeyFactory.getInstance("EC").generatePublic(spec)
    }

    fun computeSharedSecret(privateKey: PrivateKey, peerPublicKey: PublicKey): ByteArray {
        val ka = KeyAgreement.getInstance("ECDH")
        ka.init(privateKey)
        ka.doPhase(peerPublicKey, true)
        return ka.generateSecret()
    }

    fun deriveSessionMaterial(
        sharedSecret: ByteArray,
        pin: String,
        parentPubEncoded: ByteArray,
        parentNonce: ByteArray,
        babyPubEncoded: ByteArray,
        babyNonce: ByteArray
    ): SessionMaterial {
        val pinBytes = pin.toByteArray(StandardCharsets.UTF_8)
        val salt = concat(parentNonce, babyNonce)
        val ikm = concat(sharedSecret, pinBytes)
        val prk = hkdfExtract(salt, ikm)

        val transcript = MessageDigest.getInstance("SHA-256").run {
            update(TRANSCRIPT_PREFIX)
            update(lengthPrefixed(parentPubEncoded))
            update(parentNonce)
            update(lengthPrefixed(babyPubEncoded))
            update(babyNonce)
            digest()
        }

        val parentAuthKey = hkdfExpand(prk, concat(INFO_AUTH_P2B, transcript), AES_KEY_SIZE)
        val babyAuthKey = hkdfExpand(prk, concat(INFO_AUTH_B2P, transcript), AES_KEY_SIZE)

        val babyToParentKey = hkdfExpand(prk, concat(INFO_AES_B2P, transcript), AES_KEY_SIZE)
        val parentToBabyKey = hkdfExpand(prk, concat(INFO_AES_P2B, transcript), AES_KEY_SIZE)

        val babyToParentNoncePrefix = hkdfExpand(prk, concat(INFO_IV_B2P, transcript), GCM_IV_PREFIX_SIZE)
        val parentToBabyNoncePrefix = hkdfExpand(prk, concat(INFO_IV_P2B, transcript), GCM_IV_PREFIX_SIZE)

        val parentProof = hmacSha256(parentAuthKey, transcript)
        val babyProof = hmacSha256(babyAuthKey, transcript)

        return SessionMaterial(
            parentProof = parentProof,
            babyProof = babyProof,
            babyToParentKey = babyToParentKey,
            parentToBabyKey = parentToBabyKey,
            babyToParentNoncePrefix = babyToParentNoncePrefix,
            parentToBabyNoncePrefix = parentToBabyNoncePrefix
        )
    }

    fun verifyProof(expected: ByteArray, received: ByteArray): Boolean {
        if (expected.size != PROOF_SIZE || received.size != PROOF_SIZE) return false
        return MessageDigest.isEqual(expected, received)
    }

    fun hmacSha256(key: ByteArray, data: ByteArray): ByteArray {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(key, "HmacSHA256"))
        return mac.doFinal(data)
    }

    fun hkdfExtract(salt: ByteArray, ikm: ByteArray): ByteArray {
        val effectiveSalt = if (salt.isEmpty()) ByteArray(32) else salt
        return hmacSha256(effectiveSalt, ikm)
    }

    fun hkdfExpand(prk: ByteArray, info: ByteArray, length: Int): ByteArray {
        val hashLen = 32
        val iterations = (length + hashLen - 1) / hashLen
        require(iterations <= 255) { "HKDF output length too large: $length" }

        val out = ByteArrayOutputStream(length)
        var previous = ByteArray(0)
        for (i in 1..iterations) {
            val mac = Mac.getInstance("HmacSHA256")
            mac.init(SecretKeySpec(prk, "HmacSHA256"))
            mac.update(previous)
            mac.update(info)
            mac.update(i.toByte())
            previous = mac.doFinal()
            out.write(previous)
        }
        return out.toByteArray().copyOf(length)
    }

    private fun lengthPrefixed(data: ByteArray): ByteArray {
        return ByteBuffer.allocate(Int.SIZE_BYTES + data.size)
            .order(ByteOrder.BIG_ENDIAN)
            .putInt(data.size)
            .put(data)
            .array()
    }

    private fun concat(first: ByteArray, second: ByteArray): ByteArray {
        val out = ByteArray(first.size + second.size)
        first.copyInto(out, 0)
        second.copyInto(out, first.size)
        return out
    }
}

/**
 * Bidirectional AES-256-GCM cipher with per-direction keys, 4-byte derived IV prefixes,
 * monotonic 8-byte sequence numbers (strict replay/reorder protection), and AAD binding
 * each frame's packet type and sequence number.
 */
class SessionCipher(role: SessionRole, material: SessionMaterial) {
    private val txKey: SecretKeySpec
    private val rxKey: SecretKeySpec
    private val txNoncePrefix: ByteArray
    private val rxNoncePrefix: ByteArray

    private val txLock = Any()
    private val rxLock = Any()
    private val txCipher = Cipher.getInstance("AES/GCM/NoPadding")
    private val rxCipher = Cipher.getInstance("AES/GCM/NoPadding")

    private var txSeq: Long = 0L
    private var expectedRxSeq: Long = 0L

    init {
        when (role) {
            SessionRole.BABY -> {
                txKey = SecretKeySpec(material.babyToParentKey, "AES")
                txNoncePrefix = material.babyToParentNoncePrefix.copyOf()
                rxKey = SecretKeySpec(material.parentToBabyKey, "AES")
                rxNoncePrefix = material.parentToBabyNoncePrefix.copyOf()
            }

            SessionRole.PARENT -> {
                txKey = SecretKeySpec(material.parentToBabyKey, "AES")
                txNoncePrefix = material.parentToBabyNoncePrefix.copyOf()
                rxKey = SecretKeySpec(material.babyToParentKey, "AES")
                rxNoncePrefix = material.babyToParentNoncePrefix.copyOf()
            }
        }
    }

    fun encrypt(packetType: Byte, plaintext: ByteArray): ByteArray {
        synchronized(txLock) {
            val seq = txSeq++
            val iv = buildIv(txNoncePrefix, seq)
            val aad = buildAad(packetType, seq)

            txCipher.init(Cipher.ENCRYPT_MODE, txKey, GCMParameterSpec(SessionCrypto.GCM_TAG_BITS, iv))
            txCipher.updateAAD(aad)
            val ciphertext = txCipher.doFinal(plaintext)

            val output = ByteArray(SessionCrypto.SEQ_HEADER_BYTES + ciphertext.size)
            ByteBuffer.wrap(output, 0, SessionCrypto.SEQ_HEADER_BYTES)
                .order(ByteOrder.BIG_ENDIAN)
                .putLong(seq)
            ciphertext.copyInto(output, SessionCrypto.SEQ_HEADER_BYTES)
            return output
        }
    }

    fun decrypt(packetType: Byte, encryptedPayload: ByteArray): ByteArray {
        synchronized(rxLock) {
            if (encryptedPayload.size < SessionCrypto.MIN_ENCRYPTED_PAYLOAD_BYTES) {
                throw InvalidPacketException("Encrypted payload too short: ${encryptedPayload.size} bytes")
            }

            val seq = ByteBuffer.wrap(encryptedPayload, 0, SessionCrypto.SEQ_HEADER_BYTES)
                .order(ByteOrder.BIG_ENDIAN)
                .long
            if (seq != expectedRxSeq) {
                throw InvalidPacketException("Unexpected frame sequence $seq (expected $expectedRxSeq)")
            }

            val iv = buildIv(rxNoncePrefix, seq)
            val aad = buildAad(packetType, seq)
            val ciphertextLen = encryptedPayload.size - SessionCrypto.SEQ_HEADER_BYTES

            return try {
                rxCipher.init(Cipher.DECRYPT_MODE, rxKey, GCMParameterSpec(SessionCrypto.GCM_TAG_BITS, iv))
                rxCipher.updateAAD(aad)
                val plaintext = rxCipher.doFinal(
                    encryptedPayload,
                    SessionCrypto.SEQ_HEADER_BYTES,
                    ciphertextLen
                )
                expectedRxSeq++
                plaintext
            } catch (e: GeneralSecurityException) {
                throw InvalidPacketException("Frame authentication failed: ${e.javaClass.simpleName}")
            }
        }
    }

    private fun buildIv(prefix: ByteArray, seq: Long): ByteArray {
        val iv = ByteArray(SessionCrypto.GCM_IV_SIZE)
        prefix.copyInto(iv, 0, 0, SessionCrypto.GCM_IV_PREFIX_SIZE)
        ByteBuffer.wrap(iv, SessionCrypto.GCM_IV_PREFIX_SIZE, Long.SIZE_BYTES)
            .order(ByteOrder.BIG_ENDIAN)
            .putLong(seq)
        return iv
    }

    private fun buildAad(packetType: Byte, seq: Long): ByteArray {
        return ByteBuffer.allocate(1 + Long.SIZE_BYTES)
            .order(ByteOrder.BIG_ENDIAN)
            .put(packetType)
            .putLong(seq)
            .array()
    }
}
