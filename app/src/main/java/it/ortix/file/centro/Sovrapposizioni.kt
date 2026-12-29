package it.ortix.file.centro

/** Una cartella che un Syncthing tiene già uguale, o che ne ha il segnale. */
data class CartellaNota(val nome: String, val percorso: String)

/** Rapporto tra una cartella da condividere e quelle che ci sono già. Codice puro. */
sealed class Sovrapposizione {
    data object Nessuna : Sovrapposizione()
    /** È già condivisa, proprio lei. */
    data class Uguale(val nota: CartellaNota) : Sovrapposizione()
    /** Sta dentro una già condivisa: i suoi file viaggiano già. */
    data class Dentro(val nota: CartellaNota) : Sovrapposizione()
    /** Ne contiene altre già condivise. */
    data class Contiene(val note: List<CartellaNota>) : Sovrapposizione()

    companion object {
        fun di(percorso: String, note: List<CartellaNota>): Sovrapposizione {
            // La memoria condivisa di Android non distingue le maiuscole.
            val path = percorso.trimEnd('/').lowercase()
            fun CartellaNota.key() = this.percorso.trimEnd('/').lowercase()
            note.firstOrNull { it.key() == path }?.let { return Uguale(it) }
            note.filter { path.startsWith(it.key() + "/") }.maxByOrNull { it.percorso.length }
                ?.let { return Dentro(it) }
            val inside = note.filter { it.key().startsWith("$path/") }
            return if (inside.isEmpty()) Nessuna else Contiene(inside)
        }
    }
}

/** La cartella di un'app che si incrocia con [percorso], esclusa quella di [pacchetto]. Codice puro. */
fun occupata(percorso: String, pacchetto: String, assegnate: Map<String, String>): String? {
    val note = assegnate.filterKeys { it != pacchetto }.map { (owner, path) -> CartellaNota(owner, path) }
    return when (val overlap = Sovrapposizione.di(percorso, note)) {
        Sovrapposizione.Nessuna -> null
        is Sovrapposizione.Uguale -> overlap.nota.nome
        is Sovrapposizione.Dentro -> overlap.nota.nome
        is Sovrapposizione.Contiene -> overlap.note.first().nome
    }
}

/**
 * Se un'app può proporre [percorso] come sua cartella: dentro un volume, non la radice e non la
 * zona privata di Android.
 */
fun proponibile(percorso: String, radici: List<String>): Boolean {
    if (percorso.split('/').any { it == "." || it == ".." }) return false
    val root = radici.map { it.trimEnd('/') + "/" }.firstOrNull { percorso.startsWith(it) } ?: return false
    val relative = percorso.removePrefix(root).trim('/')
    return relative.isNotEmpty() && !relative.substringBefore('/').equals("Android", true)
}
