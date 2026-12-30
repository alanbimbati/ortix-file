package it.ortix.file.motore

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import it.ortix.file.sync.ClienteSyncthing
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException

/** Gli altri Syncthing del telefono. Due motori sulle stesse cartelle fanno danni: qui si evita. */
object AltriSyncthing {
    /** Le app conosciute. Nsync è un fork di Syncthing-Fork con un motore proprio. */
    val NOMI = linkedMapOf(
        "com.github.catfriend1.syncthingfork" to "Syncthing-Fork",
        "com.github.catfriend1.syncthingandroid" to "Syncthing-Fork",
        "com.nutomic.syncthingandroid" to "Syncthing",
        "app.nsync" to "Nsync"
    )
    val PORTE = listOf(8384, 8385)

    data class Altra(
        val pacchetto: String,
        val nome: String,
        /** Falso se è disattivata o fermata con «Arresto forzato»: non riparte finché non la si apre. */
        val sveglia: Boolean
    )

    fun installate(context: Context): List<Altra> = NOMI.mapNotNull { (name, label) ->
        val info = try {
            context.packageManager.getApplicationInfo(name, 0)
        } catch (e: PackageManager.NameNotFoundException) {
            return@mapNotNull null
        }
        Altra(name, label, info.enabled && info.flags and ApplicationInfo.FLAG_STOPPED == 0)
    }

    /** Vero se su questo telefono risponde un Syncthing che non è quello interno. */
    suspend fun risponde(portaInterna: Int?): Boolean = withContext(Dispatchers.IO) {
        PORTE.filter { it != portaInterna }.any { port ->
            ClienteSyncthing.candidates("127.0.0.1:$port").any { url ->
                try {
                    ClienteSyncthing(url, "", null).health()
                    true
                } catch (e: IOException) {
                    false
                } catch (e: org.json.JSONException) {
                    false
                }
            }
        }
    }

    /**
     * Perché non si può importare adesso, o null: mentre si prende l'identità di un'altra app,
     * quella deve essere ferma.
     */
    suspend fun attivo(context: Context, portaInterna: Int?): String? {
        installate(context).firstOrNull { it.sveglia }?.let {
            return "${it.nome} è ancora attiva su questo telefono. Per il passaggio va fermata: " +
                "tocca «Arresto forzato» nella sua scheda."
        }
        if (risponde(portaInterna)) {
            return "Su questo telefono risponde già un altro Syncthing. Spegnilo prima di passare."
        }
        return null
    }

    /**
     * Perché il motore interno non può partire, o null. Un'altra app installata non basta: lo ferma
     * solo chi è sveglio con la stessa identità, cioè l'app da cui Ortix l'ha importata. Codice puro.
     */
    fun doppione(importato: Boolean, altre: List<Altra>, risponde: Boolean): String? {
        if (!importato) return null
        altre.firstOrNull { it.sveglia }?.let {
            return "${it.nome} è di nuovo attiva con la stessa identità di Ortix: insieme " +
                "rovinerebbero i file. Disinstallala: Ortix riparte da solo."
        }
        return if (risponde) {
            "Su questo telefono risponde un altro Syncthing con la stessa identità di Ortix. " +
                "Toglilo: Ortix riparte da solo."
        } else {
            null
        }
    }

    suspend fun impedimento(context: Context, portaInterna: Int?, importato: Boolean): String? =
        if (importato) doppione(true, installate(context), risponde(portaInterna)) else null

    /** Da dire quando Ortix sincronizza e un'altra app Syncthing è ancora installata, o null. Codice puro. */
    fun avviso(altre: List<Altra>): String? = altre.firstOrNull()?.let {
        "Su questo telefono c'è anche ${it.nome}. Ortix sincronizza già da solo: due Syncthing sulle " +
            "stesse cartelle creano copie in conflitto. Se le tue cartelle sono ancora lì, prima portale " +
            "in Ortix; poi disinstallala."
    }

    /** La scheda di Android dell'app, da cui la si ferma o la si disinstalla. Non apre l'app. */
    fun paginaApp(packageName: String): Intent = Intent(
        Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")
    ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
}
