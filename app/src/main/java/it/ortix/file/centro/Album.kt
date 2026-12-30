package it.ortix.file.centro

import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/** Gli album di Foto e Musica, formato versione 1: un album è una cartella, con una scheda facoltativa. */
object Album {
    const val SCHEDA = ".ortix-album.json"
    /** Syncthing non porta in giro i nomi che cominciano così. */
    private const val PROVVISORIO = ".syncthing.ortix-album.json.tmp"
    private const val LIMITE = 64L * 1024
    private val TIPI = mapOf("foto" to "Foto", "musica" to "Musica")
    private val ID = Regex("[a-z0-9][a-z0-9-]{0,63}")

    data class Scheda(val id: String, val tipo: String, val titolo: String)

    /** Identificativo e nome con cui l'album si condivide. */
    data class Condivisa(val id: String, val nome: String)

    fun tipo(tipo: String?): String? = tipo?.takeIf { it in TIPI }

    fun leggi(testo: String): Scheda? = try {
        val json = JSONObject(testo)
        val id = json.optString("id")
        val type = tipo(json.optString("tipo"))
        if (json.optString("formato") == "ortix-album" && json.opt("versione") == 1 &&
            ID.matches(id) && type != null
        ) {
            Scheda(id, type, json.optString("titolo"))
        } else {
            null
        }
    } catch (e: JSONException) {
        null
    }

    fun leggi(cartella: File): Scheda? {
        val file = File(cartella, SCHEDA)
        if (!file.isFile || file.length() > LIMITE) return null
        return try {
            leggi(file.readText())
        } catch (e: IOException) {
            null
        }
    }

    /** Nome semplificato più quattro caratteri a caso. */
    fun nuovoId(nome: String, casuale: String): String {
        val base = java.text.Normalizer.normalize(nome.lowercase(), java.text.Normalizer.Form.NFD)
            .replace(Regex("\\p{M}+"), "")
            .replace(Regex("[^a-z0-9]+"), "-").trim('-').take(40).trim('-').ifEmpty { "album" }
        return "$base-${casuale.lowercase().take(4)}"
    }

    /**
     * Prepara la condivisione di un album: usa la scheda se è valida, altrimenti la scrive. Una scheda
     * di un'altra versione o di un altro tipo non si tocca.
     *
     * @param usati identificativi di cartella già presi, con il loro percorso.
     */
    @Throws(IOException::class)
    fun prepara(
        cartella: File, tipo: String, titolo: String?, usati: Map<String, String>,
        casuale: () -> String, adesso: Date = Date()
    ): Condivisa {
        val proposed = titolo?.trim()?.take(100).orEmpty()
        val card = leggi(cartella)?.takeIf { it.tipo == tipo }
        val title = card?.titolo?.ifEmpty { null } ?: proposed.ifEmpty { cartella.name }
        val name = "${TIPI.getValue(tipo)} · $title"
        if (card != null) {
            val elsewhere = usati["$tipo-${card.id}"]?.takeUnless { it.equals(cartella.path, true) }
                ?: return Condivisa("$tipo-${card.id}", name)
            // La cartella di prima c'è ancora: questa è una copia, cioè un altro album.
            if (!File(elsewhere).isDirectory) {
                throw IOException(
                    "Quest'album risulta già condiviso da «${File(elsewhere).name}»: " +
                        "smetti di condividerlo lì, poi riprova."
                )
            }
        }
        val id = nuovoId(title, casuale())
        val file = File(cartella, SCHEDA)
        if (card != null || !file.exists()) scrivi(cartella, id, tipo, title, adesso)
        return Condivisa("$tipo-$id", name)
    }

    private fun scrivi(cartella: File, id: String, tipo: String, titolo: String, adesso: Date) {
        val file = File(cartella, SCHEDA)
        // I campi che non si conoscono restano.
        val json = try {
            if (file.isFile && file.length() <= LIMITE) JSONObject(file.readText()) else JSONObject()
        } catch (e: JSONException) {
            JSONObject()
        }
        val time = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.ROOT)
            .apply { timeZone = TimeZone.getTimeZone("UTC") }.format(adesso)
        json.put("formato", "ortix-album").put("versione", 1).put("id", id).put("tipo", tipo)
            .put("titolo", titolo).put("modificato", time)
        val temporary = File(cartella, PROVVISORIO)
        temporary.writeText(json.toString(2) + "\n")
        if (!temporary.renameTo(file)) {
            temporary.delete()
            throw IOException("Non riesco a scrivere la scheda dell'album")
        }
    }

    private fun tipoOfferta(id: String, etichetta: String): String? =
        TIPI.entries.firstOrNull { id.startsWith("${it.key}-") && etichetta.startsWith("${it.value} · ") }?.key

    fun album(id: String, etichetta: String): Boolean = tipoOfferta(id, etichetta) != null

    /** Dove finisce una cartella in arrivo, relativo alla memoria interna. */
    fun arrivo(id: String, etichetta: String): String {
        fun pulito(nome: String) =
            nome.replace(Regex("[/\\\\:*?\"<>|\\x00-\\x1f]"), "_").trim(' ', '.').ifEmpty { "Cartella" }
        val type = tipoOfferta(id, etichetta) ?: return "Ortix/${pulito(etichetta)}"
        val folder = TIPI.getValue(type)
        return "Ortix/$folder/${pulito(etichetta.removePrefix("$folder · "))}"
    }

    /**
     * L'album in arrivo sta dentro una cartella già condivisa: quella lo deve saltare, o viaggerebbe
     * due volte. La riga va in testa, perché in `.stignore` vale la prima che corrisponde.
     */
    @Throws(IOException::class)
    fun escludi(condivisa: File, album: File) {
        val relative = album.path.substring(condivisa.path.length).trimStart('/')
        val rule = "/" + relative.replace(Regex("[\\\\*?\\[\\]{}]")) { "\\" + it.value }
        val file = File(condivisa, ".stignore")
        val old = if (file.isFile) file.readText() else ""
        if (old.lineSequence().any { it == rule }) return
        file.writeText("$rule\n$old")
    }

    /** La fotocamera parte «solo invio»: chi riceve non cancella le foto del telefono. */
    fun fotocamera(percorso: String): Boolean = percorso.trimEnd('/').endsWith("/DCIM/Camera", true)

    /** Se [percorso] è una di quelle cartelle o ci sta dentro. */
    fun visibile(percorso: String, cartelle: Collection<String>): Boolean {
        if (percorso.split('/').any { it == "." || it == ".." }) return false
        val path = percorso.trimEnd('/') + "/"
        return cartelle.any { path.startsWith(it.trimEnd('/') + "/", ignoreCase = true) }
    }
}
