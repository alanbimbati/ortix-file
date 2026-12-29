package it.ortix.file.centro

import android.content.Context
import android.content.pm.PackageManager
import it.ortix.centro.CentroOrtix
import me.zhanghai.android.files.BuildConfig
import org.json.JSONObject

/** Un'app a cui il centro risponde, riconosciuta dal pacchetto e dal suo certificato. */
data class AppOrtix(
    val pacchetto: String,
    val nome: String,
    /** Nome della cartella proposta; vuoto se l'app non ha file da tenere uguali. */
    val cartella: String,
    val impronte: Set<String>,
    /** Falso per le app che non sono Ortix: restano riconosciute, ma non si offrono a chi non le ha già collegate. */
    val proposta: Boolean = true
) {
    companion object {
        @Volatile private var loaded: List<AppOrtix>? = null

        /** L'elenco è dentro l'app firmata: nessuno può aggiungersi da solo. */
        fun elenco(context: Context): List<AppOrtix> = loaded ?: leggi(
            context.assets.open("app_ortix.json").bufferedReader().use { it.readText() }
        ).let { it + prova() }.also { loaded = it }

        /** Solo nelle build di prova, che ricevono l'impronta con -PortixProve; vuoto nella consegna. */
        private fun prova(): List<AppOrtix> = if (BuildConfig.IMPRONTA_PROVA.isEmpty()) {
            emptyList()
        } else {
            listOf(AppOrtix("it.ortix.prova", "App di prova", "Prova", setOf(BuildConfig.IMPRONTA_PROVA)))
        }

        fun leggi(text: String): List<AppOrtix> {
            val array = JSONObject(text).getJSONArray("app")
            return List(array.length()) { array.getJSONObject(it) }.map { json ->
                val prints = json.getJSONArray("impronte")
                AppOrtix(
                    json.getString("pacchetto"), json.getString("nome"), json.getString("cartella"),
                    List(prints.length()) { prints.getString(it).lowercase() }.toSet(),
                    json.optBoolean("proposta", true)
                )
            }
        }

        /** Le app che hanno una riga tra le cartelle: quelle proposte e quelle che una cartella l'hanno già. */
        fun conCartella(apps: List<AppOrtix>, assegnata: (String) -> Boolean): List<AppOrtix> =
            apps.filter { it.cartella.isNotEmpty() && (it.proposta || assegnata(it.pacchetto)) }

        /** Le app riconosciute presenti sul telefono, con la firma giusta. */
        fun installate(context: Context): List<AppOrtix> =
            elenco(context).filter { Firme.autentica(it, CentroOrtix.impronta(context, it.pacchetto)) }
    }
}

/** Chi può parlare con il centro. */
object Firme {
    fun autentica(app: AppOrtix, impronta: String?): Boolean = impronta != null && impronta in app.impronte

    /** Codice puro: [impronta] dice con che certificato è firmato un pacchetto installato. */
    fun riconosci(
        apps: List<AppOrtix>, pacchetto: String?, pacchettiDelChiamante: List<String>,
        impronta: (String) -> String?
    ): AppOrtix? {
        if (pacchetto == null || pacchetto !in pacchettiDelChiamante) return null
        val app = apps.firstOrNull { it.pacchetto == pacchetto } ?: return null
        return app.takeIf { autentica(it, impronta(pacchetto)) }
    }

    /** @param uid chi chiama davvero, secondo il sistema. */
    fun riconosci(context: Context, pacchetto: String?, uid: Int): AppOrtix? = riconosci(
        AppOrtix.elenco(context), pacchetto,
        context.packageManager.getPackagesForUid(uid)?.toList().orEmpty()
    ) { CentroOrtix.impronta(context, it) }

    fun icona(context: Context, pacchetto: String) = try {
        context.packageManager.getApplicationIcon(pacchetto)
    } catch (e: PackageManager.NameNotFoundException) {
        null
    }
}
