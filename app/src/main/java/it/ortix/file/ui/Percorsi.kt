package it.ortix.file.ui

private val RADICE_INTERNA = Regex("^/storage/emulated/\\d+/")

/**
 * Il percorso come lo si legge: senza la radice della memoria interna. Il numero è l'utente del
 * telefono: 0 per il principale, un altro per un secondo utente o un profilo di lavoro.
 */
internal fun breve(path: String): String = path.replaceFirst(RADICE_INTERNA, "")
