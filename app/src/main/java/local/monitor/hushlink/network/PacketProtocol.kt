package local.monitor.hushlink.network

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets

class InvalidPacketException(message: String) : IOException(message)

data class Packet(val type: Byte, val payload: ByteArray) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is Packet) return false
        return type == other.type && payload.contentEquals(other.payload)
    }

    override fun hashCode(): Int {
        var result = type.toInt()
        result = 31 * result + payload.contentHashCode()
        return result
    }
}

object PacketProtocol {
    const val TYPE_AUTH_REQUEST: Byte = 0x01
    const val TYPE_AUTH_RESPONSE: Byte = 0x02
    const val TYPE_PCM_AUDIO: Byte = 0x03
    const val TYPE_HEARTBEAT: Byte = 0x04
    const val TYPE_GOODBYE: Byte = 0x05
    const val TYPE_KEY_EXCHANGE: Byte = 0x10

    const val AUTH_OK: Byte = 0x01
    const val AUTH_REJECTED: Byte = 0x00
    const val AUTH_RATE_LIMITED: Byte = 0x02

    const val HEADER_SIZE = 5
    const val MAX_PAYLOAD_SIZE = 65_536
    const val DEFAULT_PORT = 54_321
    const val HEARTBEAT_INTERVAL_MS = 1_000L
    const val PARENT_HEARTBEAT_INTERVAL_MS = 2_000L
    const val SOCKET_TIMEOUT_MS = 10_000

    fun writePacket(out: DataOutputStream, type: Byte, payload: ByteArray) {
        if (payload.size > MAX_PAYLOAD_SIZE) {
            throw InvalidPacketException(
                "Payload length ${payload.size} exceeds maximum allowed $MAX_PAYLOAD_SIZE bytes"
            )
        }
        out.writeByte(type.toInt())
        out.writeInt(payload.size)
        if (payload.isNotEmpty()) {
            out.write(payload)
        }
        out.flush()
    }

    fun readPacket(input: DataInputStream): Packet {
        val type = input.readByte()
        val length = input.readInt()
        if (length < 0 || length > MAX_PAYLOAD_SIZE) {
            throw InvalidPacketException(
                "Invalid frame payload length $length (allowed 0..$MAX_PAYLOAD_SIZE)"
            )
        }
        val payload = ByteArray(length)
        if (length > 0) {
            input.readFully(payload)
        }
        return Packet(type = type, payload = payload)
    }

    fun authRequestPayload(pin: String): ByteArray {
        require(pin.length == 4 && pin.all { it.isDigit() }) {
            "PIN must be exactly 4 ASCII digits"
        }
        return pin.toByteArray(StandardCharsets.UTF_8)
    }

    fun parseAuthPin(payload: ByteArray): String? {
        if (payload.size != 4) return null
        val pin = String(payload, StandardCharsets.UTF_8)
        return if (pin.length == 4 && pin.all { it.isDigit() }) pin else null
    }

    fun authResponsePayload(accepted: Boolean): ByteArray {
        return byteArrayOf(if (accepted) AUTH_OK else AUTH_REJECTED)
    }

    fun isAuthAccepted(payload: ByteArray): Boolean {
        return payload.size == 1 && payload[0] == AUTH_OK
    }

    fun heartbeatPayload(timestampMs: Long = System.currentTimeMillis()): ByteArray {
        return ByteBuffer.allocate(Long.SIZE_BYTES)
            .order(ByteOrder.BIG_ENDIAN)
            .putLong(timestampMs)
            .array()
    }

    fun parseHeartbeatTimestamp(payload: ByteArray): Long? {
        if (payload.size != Long.SIZE_BYTES) return null
        return ByteBuffer.wrap(payload)
            .order(ByteOrder.BIG_ENDIAN)
            .long
    }

    fun goodbyePayload(): ByteArray = ByteArray(0)

    fun keyExchangePayload(nonce: ByteArray, publicKeyEncoded: ByteArray): ByteArray {
        require(nonce.size == SessionCrypto.NONCE_SIZE) {
            "Nonce must be exactly ${SessionCrypto.NONCE_SIZE} bytes"
        }
        val out = ByteArray(nonce.size + publicKeyEncoded.size)
        nonce.copyInto(out, 0)
        publicKeyEncoded.copyInto(out, nonce.size)
        return out
    }

    fun parseKeyExchangePayload(payload: ByteArray): Pair<ByteArray, ByteArray>? {
        if (payload.size <= SessionCrypto.NONCE_SIZE) return null
        val nonce = payload.copyOfRange(0, SessionCrypto.NONCE_SIZE)
        val pubKeyEncoded = payload.copyOfRange(SessionCrypto.NONCE_SIZE, payload.size)
        return nonce to pubKeyEncoded
    }

    fun authResponseOkPayload(babyProof: ByteArray): ByteArray {
        require(babyProof.size == SessionCrypto.PROOF_SIZE) {
            "Proof must be exactly ${SessionCrypto.PROOF_SIZE} bytes"
        }
        val out = ByteArray(1 + babyProof.size)
        out[0] = AUTH_OK
        babyProof.copyInto(out, 1)
        return out
    }

    fun authResponseCode(payload: ByteArray): Byte? {
        if (payload.isEmpty()) return null
        return payload[0]
    }

    fun parseAuthResponseProof(payload: ByteArray): ByteArray? {
        if (payload.size != 1 + SessionCrypto.PROOF_SIZE || payload[0] != AUTH_OK) return null
        return payload.copyOfRange(1, payload.size)
    }

    fun writeEncryptedPacket(
        out: DataOutputStream,
        cipher: SessionCipher,
        type: Byte,
        plaintext: ByteArray
    ) {
        val encryptedPayload = cipher.encrypt(type, plaintext)
        writePacket(out, type, encryptedPayload)
    }

    fun readEncryptedPacket(input: DataInputStream, cipher: SessionCipher): Packet {
        val packet = readPacket(input)
        val plaintext = cipher.decrypt(packet.type, packet.payload)
        return Packet(type = packet.type, payload = plaintext)
    }
}
