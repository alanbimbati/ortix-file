package it.ortix.file.scanner

import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Nomi dei file prodotti dallo scanner. */
object NomeScansione {
    enum class Errore { VUOTO, CARATTERI, NASCOSTO, LUNGO }

    /** Vietati nelle schede SD e su Windows, dove una cartella sincronizzata può arrivare. */
    const val VIETATI = "/\\:*?\"<>|"

    /** Il nome intero non può superare 255 byte: qui resta posto per numero ed estensione. */
    private const val MAX_BYTES = 230

    /** Per esempio «Scansione 2026-12-26 11.45». */
    fun proposto(prefix: String, date: Date): String =
        "$prefix ${SimpleDateFormat("yyyy-MM-dd HH.mm", Locale.ROOT).format(date)}"

    /** Toglie l'estensione se qualcuno la scrive a mano, così non raddoppia. */
    fun pulito(text: String, format: Formato): String {
        val name = text.trim()
        val written = format.estensioni.firstOrNull { name.endsWith(".$it", ignoreCase = true) }
        return (if (written != null) name.dropLast(written.length + 1) else name).trimEnd(' ', '.')
    }

    fun errore(name: String): Errore? = when {
        name.isBlank() -> Errore.VUOTO
        name.any { it in VIETATI || it < ' ' || it == '\u007F' } -> Errore.CARATTERI
        name.startsWith(".") -> Errore.NASCOSTO
        name.toByteArray().size > MAX_BYTES -> Errore.LUNGO
        else -> null
    }

    /** I nomi di tutti i file: uno per il PDF, uno per pagina per i JPEG. */
    fun file(name: String, format: Formato, pages: Int, attempt: Int): List<String> {
        val base = if (attempt == 1) name else "$name ($attempt)"
        val extension = format.estensioni.first()
        if (format == Formato.PDF || pages == 1) return listOf("$base.$extension")
        val digits = pages.toString().length
        return (1..pages).map { "$base-${it.toString().padStart(digits, '0')}.$extension" }
    }

    /** Il primo gruppo di nomi tutti liberi, a partire da [from]. */
    fun liberi(directory: File, name: String, format: Formato, pages: Int, from: Int = 1): Pair<Int, List<String>> =
        generateSequence(from) { it + 1 }.map { it to file(name, format, pages, it) }
            .first { (_, names) -> names.none { File(directory, it).exists() } }
}
