package it.ortix.file.sync

import java.io.ByteArrayInputStream
import java.security.MessageDigest
import java.security.cert.CertificateException
import java.security.cert.CertificateFactory

/** Codice di un dispositivo Syncthing: 52 caratteri base32 più 4 di controllo, in 8 gruppi da 7. */
object IdDispositivo {
    private const val ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567"
    private val PATTERN = Regex("(?<![A-Z0-9])[A-Z2-7]{7}(?:[- ]?[A-Z2-7]{7}){7}(?![A-Z0-9])")

    /** Il codice trovato in un testo o in un QR (anche `npub…:CODICE` di Nsync), o null. */
    fun find(text: String): String? =
        PATTERN.findAll(text.uppercase()).map { normalize(it.value) }.firstOrNull { isValid(it) }

    private fun normalize(text: String) =
        text.filter { it != '-' && it != ' ' }.chunked(7).joinToString("-")

    fun isValid(id: String): Boolean {
        val plain = id.replace("-", "")
        if (plain.length != 56 || plain.any { it !in ALPHABET }) return false
        return plain.chunked(14).all { it[13] == check(it.take(13)) }
    }

    /** Il codice che Syncthing ricava da `cert.pem`. */
    fun fromCertificate(pem: ByteArray): String? = try {
        val certificate = CertificateFactory.getInstance("X.509")
            .generateCertificate(ByteArrayInputStream(pem))
        fromHash(MessageDigest.getInstance("SHA-256").digest(certificate.encoded))
    } catch (e: CertificateException) {
        null
    }

    private fun fromHash(hash: ByteArray): String {
        val bits = hash.joinToString("") { (it.toInt() and 0xFF).toString(2).padStart(8, '0') }
        val text = bits.chunked(5).joinToString("") { ALPHABET[it.padEnd(5, '0').toInt(2)].toString() }
        return text.chunked(13).joinToString("") { it + check(it) }.chunked(7).joinToString("-")
    }

    /** La variante di Luhn a 32 simboli usata da Syncthing. */
    private fun check(text: String): Char {
        var factor = 1
        var sum = 0
        for (char in text) {
            val product = factor * ALPHABET.indexOf(char)
            factor = if (factor == 2) 1 else 2
            sum += product / 32 + product % 32
        }
        return ALPHABET[(32 - sum % 32) % 32]
    }
}
