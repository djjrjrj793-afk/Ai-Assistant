package com.jarvis.assistant.pc

import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket
import java.security.SecureRandom
import java.util.Base64
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Wire format shared with desktop-companion/jarvis_companion.py:
 *   frame   = u32 big-endian length || nonce(12) || AES-256-GCM(ciphertext || tag)
 *   key     = HKDF-SHA256(secret, salt = 32 zero bytes, info = "jarvis-pc-v1 aes-256-gcm key")
 *   AAD     = "jarvis-pc-v1|C" (phone -> PC) or "jarvis-pc-v1|S" (PC -> phone)
 */
object PcCrypto {
    private const val INFO = "jarvis-pc-v1 aes-256-gcm key"
    private const val NONCE_LEN = 12
    const val MAX_FRAME = 64 * 1024
    private val random = SecureRandom()

    /** Parses the 43-character pairing secret shown by the companion; null if it is not 32 bytes of base64url. */
    fun parseSecret(text: String): ByteArray? {
        val t = text.trim().replace(Regex("\\s"), "")
        if (t.isEmpty()) return null
        return try {
            Base64.getUrlDecoder().decode(t).takeIf { it.size == 32 }
        } catch (_: IllegalArgumentException) { null }
    }

    fun deriveKey(secret: ByteArray): ByteArray {
        val prk = hmac(ByteArray(32), secret)
        return hmac(prk, INFO.toByteArray(Charsets.UTF_8) + byteArrayOf(1))
    }

    fun encrypt(key: ByteArray, plaintext: ByteArray, direction: Char, nonce: ByteArray = ByteArray(NONCE_LEN).also { random.nextBytes(it) }): ByteArray {
        require(nonce.size == NONCE_LEN)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, nonce))
        cipher.updateAAD(aad(direction))
        return nonce + cipher.doFinal(plaintext)
    }

    /** Returns the plaintext, or null if the frame is malformed, tampered with, or from the wrong direction/secret. */
    fun decrypt(key: ByteArray, frame: ByteArray, direction: Char): ByteArray? {
        if (frame.size < NONCE_LEN + 16) return null
        return try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, frame.copyOfRange(0, NONCE_LEN)))
            cipher.updateAAD(aad(direction))
            cipher.doFinal(frame, NONCE_LEN, frame.size - NONCE_LEN)
        } catch (_: Exception) { null }
    }

    private fun aad(direction: Char) = "jarvis-pc-v1|$direction".toByteArray(Charsets.UTF_8)

    private fun hmac(key: ByteArray, data: ByteArray): ByteArray =
        Mac.getInstance("HmacSHA256").also { it.init(SecretKeySpec(key, "HmacSHA256")) }.doFinal(data)
}

object PcEndpoint {
    private val HOST = Regex("^[A-Za-z0-9]([A-Za-z0-9._-]{0,251}[A-Za-z0-9])?$")

    /** Returns an error message, or null if host/port look valid. */
    fun validate(host: String, port: Int): String? = when {
        !HOST.matches(host.trim()) -> "Enter the PC's IP address or hostname (letters, digits, dots, dashes)."
        port !in 1024..65535 -> "Port must be between 1024 and 65535."
        else -> null
    }
}

data class PcResponse(val ok: Boolean, val status: String, val message: String, val data: JSONObject = JSONObject())

/** Blocking client for one request/response exchange. Call from a background thread / Dispatchers.IO. */
class PcLinkClient(
    private val host: String,
    private val port: Int,
    private val key: ByteArray,
    private val connectTimeoutMs: Int = 4_000,
    private val readTimeoutMs: Int = 8_000,
    private val clock: () -> Long = System::currentTimeMillis
) {
    fun request(action: String, args: JSONObject = JSONObject()): PcResponse {
        val id = UUID.randomUUID().toString()
        val body = JSONObject()
            .put("v", 1).put("id", id).put("ts", clock()).put("action", action).put("args", args)
        return try {
            Socket().use { socket ->
                socket.connect(InetSocketAddress(host.trim(), port), connectTimeoutMs)
                socket.soTimeout = readTimeoutMs
                val frame = PcCrypto.encrypt(key, body.toString().toByteArray(Charsets.UTF_8), 'C')
                val out = socket.getOutputStream()
                out.write(java.nio.ByteBuffer.allocate(4).putInt(frame.size).array())
                out.write(frame)
                out.flush()

                val input = DataInputStream(socket.getInputStream())
                val length = input.readInt()
                if (length < 28 || length > PcCrypto.MAX_FRAME) {
                    return PcResponse(false, "BAD_RESPONSE", "The PC sent an invalid reply.")
                }
                val buf = ByteArray(length)
                input.readFully(buf)
                val plain = PcCrypto.decrypt(key, buf, 'S')
                    ?: return PcResponse(false, "AUTH_FAILED", "The PC's reply could not be verified. Check the pairing secret.")
                val json = JSONObject(String(plain, Charsets.UTF_8))
                if (json.optString("id") != id) {
                    return PcResponse(false, "BAD_RESPONSE", "The PC's reply did not match the request.")
                }
                PcResponse(json.optBoolean("ok", false), json.optString("status", "UNKNOWN"),
                    json.optString("message", ""), json.optJSONObject("data") ?: JSONObject())
            }
        } catch (_: java.net.SocketTimeoutException) {
            PcResponse(false, "TIMEOUT", "The PC did not answer in time.")
        } catch (_: java.io.EOFException) {
            PcResponse(false, "AUTH_FAILED", "The PC closed the connection without replying. Wrong pairing secret, or it is not a JARVIS companion.")
        } catch (e: IOException) {
            PcResponse(false, "UNREACHABLE", "Could not reach the PC (${e.javaClass.simpleName}). Check Wi-Fi, address, port and that the companion is running.")
        } catch (e: Exception) {
            PcResponse(false, "FAILED", "PC request failed: ${e.javaClass.simpleName}")
        }
    }
}
