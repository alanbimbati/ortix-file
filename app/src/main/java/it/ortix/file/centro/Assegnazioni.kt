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

    fun togli(pacchetto: String) {
        prefs.edit().remove(PREFISSO + pacchetto).commit()
    }

    fun tutte(): Map<String, File> = prefs.all.filterKeys { it.startsWith(PREFISSO) }
        .map { (key, value) -> key.removePrefix(PREFISSO) to File(value as String) }.toMap()

    private companion object {
        const val PREFISSO = "cartella."
    }
}
