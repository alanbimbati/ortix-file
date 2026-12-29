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

    /** Perché il motore interno non può partire, o null. */
    suspend fun impedimento(context: Context, portaInterna: Int?): String? {
        installate(context).firstOrNull { it.sveglia }?.let {
            return "${it.nome} è ancora attiva su questo telefono. Due app non possono tenere " +
                "uguali le stesse cartelle: fermala con «Arresto forzato»."
        }
        if (risponde(portaInterna)) {
            return "Su questo telefono risponde già un altro Syncthing. Spegnilo prima di accendere questo."
        }
        return null
    }

    fun paginaApp(packageName: String): Intent = Intent(
        Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")
    ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
}
