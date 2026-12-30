package it.ortix.file.motore

import android.content.Context
import org.json.JSONArray

/** Scelte sul motore interno. Nessun segreto: chiave e certificato stanno altrove. */
class ImpostazioniMotore(context: Context) {
    private val prefs = context.getSharedPreferences("ortix_motore", Context.MODE_PRIVATE)

    /** Un'altra app Syncthing collegata con la sua chiave prima della 0.9.1: resta com'è finché non si passa a Ortix. */
    private val collegataFuori = !prefs.contains("attivo") &&
        context.getSharedPreferences("ortix_syncthing", Context.MODE_PRIVATE).contains("url")

    /**
     * La sincronizzazione è voluta accesa. Senza una scelta salvata lo è: Ortix è Syncthing, da solo.
     * Spenta resta solo per chi l'ha spenta, o per chi aveva già collegato un'altra app.
     */
    var attivo: Boolean
        get() = prefs.getBoolean("attivo", accesaSenzaScelta(collegataFuori))
        set(value) = prefs.edit().putBoolean("attivo", value).apply()

    /** L'identità viene dall'esportazione di un'altra app: quella non deve più ripartire. */
    var importato: Boolean
        get() = prefs.getBoolean("importato", false)
        set(value) = prefs.edit().putBoolean("importato", value).apply()

    var regole: Regole
        get() = Regole(
            prefs.getBoolean("solo_wifi", true), prefs.getBoolean("solo_in_carica", false),
            prefs.getBoolean("fermo_in_risparmio", true)
        )
        set(value) = prefs.edit().putBoolean("solo_wifi", value.soloWifi)
            .putBoolean("solo_in_carica", value.soloInCarica)
            .putBoolean("fermo_in_risparmio", value.fermoInRisparmio).apply()

    /** Piani confermati che aspettano il motore acceso. */
    @Synchronized
    fun accoda(piano: Piano) {
        val queue = coda() + piano
        prefs.edit().putString("coda", JSONArray(queue.map { it.toJson() }).toString()).commit()
    }

    @Synchronized
    fun coda(): List<Piano> {
        val array = JSONArray(prefs.getString("coda", null) ?: return emptyList())
        return List(array.length()) { Piano.fromJson(array.getJSONObject(it)) }
    }

    /** Ritira dalla coda una cartella non ancora consegnata al motore. */
    @Synchronized
    fun scarta(percorso: String) {
        val rest = coda().map { piano -> piano.copy(cartelle = piano.cartelle.filter { it.percorso != percorso }) }
        prefs.edit().putString("coda", JSONArray(rest.map { it.toJson() }).toString()).commit()
    }

    @Synchronized
    fun togli(piano: Piano) {
        val rest = coda().toMutableList().apply { remove(piano) }
        prefs.edit().putString("coda", JSONArray(rest.map { it.toJson() }).toString()).commit()
    }

    companion object {
        /** Senza una scelta salvata la sincronizzazione è accesa, tranne per chi aveva già collegato un'altra app. */
        fun accesaSenzaScelta(collegataFuori: Boolean): Boolean = !collegataFuori
    }
}
