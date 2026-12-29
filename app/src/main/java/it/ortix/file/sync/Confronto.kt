package it.ortix.file.sync

/** Quale versione di un file in conflitto conviene tenere, e perché. Codice puro. */
enum class Scelta { ATTUALE, ALTRA, ENTRAMBE }

data class Consiglio(val scelta: Scelta, val motivo: String)

/** Una riga del confronto: '-' solo nell'attuale, '+' solo nell'altra, ' ' in tutte e due. */
data class RigaConfronto(val segno: Char, val testo: String)

object Confronto {
    private const val MAX_LINES = 2_000

    /** Il testo, se il contenuto lo è davvero. */
    fun testo(bytes: ByteArray): String? {
        if (bytes.any { it == 0.toByte() }) return null
        return try {
            Charsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(bytes)).toString()
        } catch (e: java.nio.charset.CharacterCodingException) {
            null
        }
    }

    /** Righe diverse in ordine; null se i testi sono troppo lunghi per confrontarli. */
    fun righe(current: String, other: String): List<RigaConfronto>? {
        val a = current.lines()
        val b = other.lines()
        if (a.size > MAX_LINES || b.size > MAX_LINES) return null
        val common = Array(a.size + 1) { IntArray(b.size + 1) }
        for (i in a.indices.reversed()) for (j in b.indices.reversed()) {
            common[i][j] = if (a[i] == b[j]) common[i + 1][j + 1] + 1
            else maxOf(common[i + 1][j], common[i][j + 1])
        }
        val result = mutableListOf<RigaConfronto>()
        var i = 0
        var j = 0
        while (i < a.size || j < b.size) {
            when {
                i < a.size && j < b.size && a[i] == b[j] -> { result += RigaConfronto(' ', a[i]); i++; j++ }
                j >= b.size || i < a.size && common[i + 1][j] >= common[i][j + 1] ->
                    result += RigaConfronto('-', a[i++])
                else -> result += RigaConfronto('+', b[j++])
            }
        }
        return result
    }

    fun consiglia(
        esisteAttuale: Boolean, uguali: Boolean, righe: List<RigaConfronto>?,
        attualeMillis: Long, altraMillis: Long
    ): Consiglio {
        if (!esisteAttuale) return Consiglio(Scelta.ALTRA, "L'attuale non c'è più: questa è l'unica rimasta.")
        if (uguali) return Consiglio(Scelta.ATTUALE, "Sono identiche: una basta.")
        if (righe != null) {
            // Le righe vuote in più o in meno non contano come contenuto perso.
            val removed = righe.count { it.segno == '-' && it.testo.isNotBlank() }
            val added = righe.count { it.segno == '+' && it.testo.isNotBlank() }
            if (removed == 0 && added > 0) {
                return Consiglio(Scelta.ALTRA, "Ha tutto quello che c'è nell'attuale, e ${quanteRighe(added)} in più.")
            }
            if (added == 0) {
                return Consiglio(Scelta.ATTUALE, "Ha tutto quello che c'è nell'altra, e ${quanteRighe(removed)} in più.")
            }
            return Consiglio(Scelta.ENTRAMBE, "Ognuna ha righe che all'altra mancano: tenendone una sola se ne perdono.")
        }
        return if (altraMillis > attualeMillis) Consiglio(Scelta.ALTRA, "È la più recente. Aprile prima di scegliere.")
        else Consiglio(Scelta.ATTUALE, "È la più recente. Aprile prima di scegliere.")
    }

    private fun quanteRighe(count: Int) = if (count == 1) "1 riga" else "$count righe"
}
