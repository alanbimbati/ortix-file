package it.ortix.file.scanner

import org.fairscan.imageprocessing.Point
import org.fairscan.imageprocessing.Quad
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException

enum class Colore { COLORE, GRIGI, BIANCO_NERO }

enum class Formato(vararg val estensioni: String) { PDF("pdf"), JPEG("jpg", "jpeg") }

val FOTO_INTERA = Quad(Point(0.0, 0.0), Point(1.0, 0.0), Point(1.0, 1.0), Point(0.0, 1.0))

data class PaginaScansione(
    val id: String,
    /** Angoli nella foto raddrizzata, da 0 a 1. */
    val quad: Quad,
    /** Falso se il bordo non è stato trovato e la pagina è la foto intera. */
    val trovato: Boolean,
    /** Gradi in senso orario: 0, 90, 180 o 270. */
    val rotazione: Int = 0,
    /** Focale divisa per la larghezza del sensore, se la fotocamera la dichiara. */
    val focale: Float? = null
)

/** Un salvataggio cominciato. [definitivi] è vuoto finché i temporanei non sono completi. */
data class SalvataggioInCorso(
    val temporanei: List<String>,
    val definitivi: List<String> = emptyList(),
    val byte: List<Long> = emptyList()
)

data class Sessione(
    val cartella: String? = null,
    val pagine: List<PaginaScansione> = emptyList(),
    val colore: Colore = Colore.COLORE,
    val formato: Formato = Formato.PDF,
    val nome: String? = null,
    val salvataggio: SalvataggioInCorso? = null
) {
    fun json(): String = JSONObject().apply {
        put("cartella", cartella)
        put("colore", colore.name)
        put("formato", formato.name)
        put("nome", nome)
        put("pagine", JSONArray(pagine.map { page ->
            JSONObject().apply {
                put("id", page.id)
                put("angoli", JSONArray(page.quad.run {
                    listOf(topLeft, topRight, bottomRight, bottomLeft).flatMap { listOf(it.x, it.y) }
                }))
                put("trovato", page.trovato)
                put("rotazione", page.rotazione)
                page.focale?.let { put("focale", it.toDouble()) }
            }
        }))
        salvataggio?.let {
            put("salvataggio", JSONObject().apply {
                put("temporanei", JSONArray(it.temporanei))
                put("definitivi", JSONArray(it.definitivi))
                put("byte", JSONArray(it.byte))
            })
        }
    }.toString()

    companion object {
        fun leggi(text: String): Sessione = JSONObject(text).run {
            Sessione(
                testo("cartella"),
                getJSONArray("pagine").let { array ->
                    List(array.length()) { pagina(array.getJSONObject(it)) }
                },
                Colore.valueOf(getString("colore")), Formato.valueOf(getString("formato")),
                testo("nome"),
                optJSONObject("salvataggio")?.run {
                    SalvataggioInCorso(
                        getJSONArray("temporanei").run { List(length()) { getString(it) } },
                        getJSONArray("definitivi").run { List(length()) { getString(it) } },
                        getJSONArray("byte").run { List(length()) { getLong(it) } }
                    )
                }
            )
        }

        private fun JSONObject.testo(key: String) = if (isNull(key)) null else getString(key)

        private fun pagina(json: JSONObject): PaginaScansione {
            val corners = json.getJSONArray("angoli")
            fun corner(index: Int) =
                Point(corners.getDouble(index * 2), corners.getDouble(index * 2 + 1))
            return PaginaScansione(
                json.getString("id"), Quad(corner(0), corner(1), corner(2), corner(3)),
                json.getBoolean("trovato"), json.getInt("rotazione"),
                if (json.has("focale")) json.getDouble("focale").toFloat() else null
            )
        }
    }
}

/**
 * Le pagine provvisorie e il loro elenco, in una cartella privata dell'app.
 *
 * L'elenco è l'unica cosa che conta: una foto non elencata è un residuo e viene cancellata.
 */
class ArchivioScansione(private val directory: File) {
    private val index = File(directory, "scansione.json")

    fun originale(page: PaginaScansione) = File(directory, "${page.id}.jpg")

    /** Il nome cambia con ciò che si vede, quindi un'anteprima vecchia non può essere mostrata. */
    fun anteprima(page: PaginaScansione, color: Colore) = File(
        directory,
        "${page.id}-${Integer.toHexString(listOf(page.quad, page.rotazione, color.name).hashCode())}.anteprima"
    )

    /** Ripristina la scansione interrotta, se c'è, e toglie i residui. */
    fun carica(): Ripresa {
        val saved = try {
            if (index.exists()) Sessione.leggi(index.readText()) else null
        } catch (e: JSONException) {
            null
        } catch (e: IllegalArgumentException) {
            null
        } catch (e: IOException) {
            null
        }
        if (saved == null) {
            svuota()
            return Ripresa(Sessione())
        }
        val done = saved.salvataggio?.let { Salvataggio.riprendi(it) }.orEmpty()
        if (done.isNotEmpty()) {
            svuota()
            return Ripresa(Sessione(), done)
        }
        val session = saved.copy(
            pagine = saved.pagine.filter { originale(it).length() > 0 }, salvataggio = null
        )
        if (session.pagine.isEmpty()) {
            svuota()
            return Ripresa(Sessione())
        }
        salva(session)
        pulisci(session)
        return Ripresa(session)
    }

    /** [salvati]: file di un salvataggio che era rimasto a metà ed è stato completato adesso. */
    class Ripresa(val sessione: Sessione, val salvati: List<File> = emptyList())

    @Synchronized
    fun salva(session: Sessione) {
        directory.mkdirs()
        val temporary = File(directory, "scansione.json.tmp")
        FileOutputStream(temporary).use {
            it.write(session.json().toByteArray())
            it.fd.sync()
        }
        if (!temporary.renameTo(index)) throw IOException("Elenco delle pagine non salvato")
    }

    /** Cancella foto e anteprime che non servono più a [session]. */
    fun pulisci(session: Sessione) {
        val keep = session.pagine.flatMapTo(hashSetOf(index.name)) {
            listOf(originale(it).name, anteprima(it, session.colore).name)
        }
        directory.listFiles()?.filter { it.name !in keep }?.forEach { it.delete() }
    }

    fun svuota() {
        // Prima l'elenco: se ci si ferma a metà, il resto è già solo un residuo.
        index.delete()
        directory.deleteRecursively()
    }
}
