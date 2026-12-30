package it.ortix.file.centro

import android.content.Context
import java.io.File

/** Quale cartella spetta a quale app. */
class Assegnazioni(context: Context) {
    private val prefs = context.getSharedPreferences("ortix_centro", Context.MODE_PRIVATE)

    fun cartella(pacchetto: String): File? = prefs.getString(PREFISSO + pacchetto, null)?.let { File(it) }

    fun assegna(pacchetto: String, directory: File) {
        prefs.edit().putString(PREFISSO + pacchetto, directory.path).commit()
    }

    /** Toglie tutto ciò che quell'app può vedere. */
    fun togli(pacchetto: String) {
        prefs.edit().remove(PREFISSO + pacchetto).remove(SEGUITE + pacchetto).commit()
    }

    /** Cartelle che l'app ha fatto condividere (o ha chiesto di vedere), confermate in Ortix. */
    fun seguite(pacchetto: String): Set<String> = prefs.getStringSet(SEGUITE + pacchetto, null).orEmpty().toSet()

    fun segui(pacchetto: String, directory: File) {
        prefs.edit().putStringSet(SEGUITE + pacchetto, seguite(pacchetto) + directory.path).commit()
    }

    fun tutte(): Map<String, File> = prefs.all.filterKeys { it.startsWith(PREFISSO) }
        .map { (key, value) -> key.removePrefix(PREFISSO) to File(value as String) }.toMap()

    private companion object {
        const val PREFISSO = "cartella."
        const val SEGUITE = "seguite."
    }
}
