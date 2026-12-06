package app.examlock

import java.nio.ByteBuffer
import java.security.MessageDigest
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/** Kode 6 digit yang berganti tiap 30 detik (TOTP, RFC 6238 - sama dengan Google Authenticator). */
object Totp {
    private const val STEP_MS = 30_000L

    fun code(secretBase32: String, timeMs: Long = System.currentTimeMillis()): String {
        val key = decodeBase32(secretBase32)
        val msg = ByteBuffer.allocate(8).putLong(timeMs / STEP_MS).array()
        val mac = Mac.getInstance("HmacSHA1")
        mac.init(SecretKeySpec(key, "HmacSHA1"))
        val h = mac.doFinal(msg)
        val o = h[h.size - 1].toInt() and 0x0f
        val bin = ((h[o].toInt() and 0x7f) shl 24) or
            ((h[o + 1].toInt() and 0xff) shl 16) or
            ((h[o + 2].toInt() and 0xff) shl 8) or
            (h[o + 3].toInt() and 0xff)
        return (bin % 1_000_000).toString().padStart(6, '0')
    }

    /** Menerima kode saat ini serta 1 langkah sebelum/sesudahnya (toleransi jam beda +-30 dtk). */
    fun verify(secretBase32: String, input: String, nowMs: Long = System.currentTimeMillis()): Boolean {
        val t = input.trim()
        if (t.length != 6 || !t.all { it.isDigit() }) return false
        var ok = false
        for (d in -1..1) {
            if (MessageDigest.isEqual(code(secretBase32, nowMs + d * STEP_MS).toByteArray(), t.toByteArray())) ok = true
        }
        return ok
    }

    private fun decodeBase32(s: String): ByteArray {
        val alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567"
        val clean = s.uppercase().filter { it != ' ' && it != '=' && it != '-' }
        val out = java.io.ByteArrayOutputStream()
        var buffer = 0
        var bits = 0
        for (c in clean) {
            val v = alphabet.indexOf(c)
            require(v >= 0) { "Rahasia kode tidak valid" }
            buffer = (buffer shl 5) or v
            bits += 5
            if (bits >= 8) {
                out.write((buffer shr (bits - 8)) and 0xff)
                bits -= 8
            }
        }
        return out.toByteArray()
    }
}
