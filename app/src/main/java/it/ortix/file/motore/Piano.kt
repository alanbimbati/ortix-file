package it.ortix.file.motore

import it.ortix.file.sync.CartellaDaCreare
import it.ortix.file.sync.ComandiSyncthing
import it.ortix.file.sync.DispositivoInAttesa
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException

/** Ciò che è stato confermato: dispositivi da aggiungere e cartelle da tenere uguali. */
data class Piano(val dispositivi: List<DispositivoInAttesa>, val cartelle: List<CartellaDaCreare>) {
    fun toJson(): JSONObject = JSONObject()
        .put("dispositivi", JSONArray(dispositivi.map { JSONObject().put("id", it.id).put("nome", it.nome) }))
        .put("cartelle", JSONArray(cartelle.map {
            JSONObject().put("id", it.id).put("nome", it.nome).put("percorso", it.percorso)
                .put("soloInvio", it.soloInvio).put("dispositivi", JSONArray(it.dispositivi))
                .put("soloRicezione", it.soloRicezione)
        }))

    /** Ripetibile: ciò che c'è già resta com'è. */
    @Throws(IOException::class)
    fun applica(commands: ComandiSyncthing) {
        cartelle.forEach { prepara(File(it.percorso)) }
        dispositivi.forEach { commands.addDevice(it.id, it.nome) }
        cartelle.forEach { commands.addFolder(it) }
    }

    companion object {
        /** File di servizio di Android: provvisori, cestinati e miniature non vanno sugli altri. */
        val IGNORATI = listOf(".thumbnails", ".pending-*", ".trashed-*", ".OrtixCestino")

        /** Crea la cartella se manca e, se non ci sono già regole, esclude i file di servizio. */
        @Throws(IOException::class)
        fun prepara(directory: File) {
            if (!directory.isDirectory && !directory.mkdirs()) {
                throw IOException("Non riesco a creare «${directory.name}»")
            }
            val rules = File(directory, ".stignore")
            if (!rules.exists()) rules.writeText(REGOLE)
        }

        private val REGOLE = "// Creato da Ortix\n" + IGNORATI.joinToString("\n") + "\n"

        /**
         * Quando si smette di condividere: le regole scritte da [prepara] se ne vanno, così nella cartella
         * resta solo quello che c'era. Se qualcuno le ha cambiate restano.
         */
        fun ripulisci(directory: File) {
            val rules = File(directory, ".stignore")
            try {
                if (rules.isFile && rules.readText() == REGOLE) rules.delete()
            } catch (e: IOException) {
                // Non si legge: resta com'è.
            }
        }

        fun fromJson(json: JSONObject): Piano {
            val devices = json.getJSONArray("dispositivi")
            val folders = json.getJSONArray("cartelle")
            return Piano(
                List(devices.length()) { devices.getJSONObject(it) }
                    .map { DispositivoInAttesa(it.getString("id"), it.getString("nome")) },
                List(folders.length()) { folders.getJSONObject(it) }.map { f ->
                    val ids = f.getJSONArray("dispositivi")
                    CartellaDaCreare(
                        f.getString("id"), f.getString("nome"), f.getString("percorso"),
                        f.getBoolean("soloInvio"), List(ids.length()) { ids.getString(it) },
                        // Le code scritte prima della 0.9.2 non lo hanno.
                        f.optBoolean("soloRicezione", false)
                    )
                }
            )
        }
    }
}
