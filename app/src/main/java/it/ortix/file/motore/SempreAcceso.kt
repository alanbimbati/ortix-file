package it.ortix.file.motore

import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlarmManager
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import androidx.core.content.getSystemService

/**
 * Quello che serve perché Android non lasci spento il motore: l'esclusione dal risparmio
 * energetico, l'«avvio automatico» di certi produttori e una sveglia che lo riaccende se muore.
 * Un arresto forzato dalle impostazioni di Android ferma tutto, sveglia compresa: lì non si può niente.
 */
object SempreAcceso {
    const val VEGLIA = "it.ortix.file.VEGLIA"
    private const val OGNI = 15 * 60_000L

    private fun prefs(context: Context) = context.getSharedPreferences("ortix_motore", Context.MODE_PRIVATE)

    fun esente(context: Context): Boolean =
        context.getSystemService<PowerManager>()!!.isIgnoringBatteryOptimizations(context.packageName)

    /** La domanda diretta di Android: un tocco su «Consenti». */
    @SuppressLint("BatteryLife")
    fun chiediEsenzione(activity: Activity) = apri(
        activity,
        Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${activity.packageName}")),
        Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
    )

    /** La prima volta che la sincronizzazione è accesa la domanda arriva da sola, poi resta la riga. */
    fun primaVolta(activity: Activity) {
        if (!ImpostazioniMotore(activity).attivo || esente(activity)) return
        if (prefs(activity).getBoolean("esenzione_chiesta", false)) return
        prefs(activity).edit().putBoolean("esenzione_chiesta", true).apply()
        chiediEsenzione(activity)
    }

    /** Le pagine note dell'avvio automatico. Vuoto per TCL: non ne conosco una apribile da fuori. */
    private val pagine = mapOf(
        "xiaomi" to listOf("com.miui.securitycenter" to "com.miui.permcenter.autostart.AutoStartManagementActivity"),
        "oppo" to listOf(
            "com.coloros.safecenter" to "com.coloros.safecenter.permission.startup.StartupAppListActivity",
            "com.oppo.safe" to "com.oppo.safe.permission.startup.StartupAppListActivity"
        ),
        "realme" to listOf("com.coloros.safecenter" to "com.coloros.safecenter.permission.startup.StartupAppListActivity"),
        "vivo" to listOf("com.vivo.permissionmanager" to "com.vivo.permissionmanager.activity.BgStartUpManagerActivity"),
        "huawei" to listOf("com.huawei.systemmanager" to "com.huawei.systemmanager.startupmgr.ui.StartupNormalAppListActivity"),
        "honor" to listOf("com.huawei.systemmanager" to "com.huawei.systemmanager.startupmgr.ui.StartupNormalAppListActivity"),
        "tcl" to emptyList()
    )

    private fun produttore() = Build.MANUFACTURER.lowercase().let { if (it == "redmi" || it == "poco") "xiaomi" else it }

    val haAvvioAutomatico: Boolean get() = produttore() in pagine

    /** Android non dice se è acceso: si ricorda solo di averci portato chi usa l'app. */
    fun avvioVisto(context: Context): Boolean = prefs(context).getBoolean("avvio_visto", false)

    fun apriAvvioAutomatico(activity: Activity) {
        prefs(activity).edit().putBoolean("avvio_visto", true).apply()
        val intents = pagine[produttore()].orEmpty().map { (pacchetto, classe) ->
            Intent().setComponent(ComponentName(pacchetto, classe))
        }
        val scheda = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${activity.packageName}"))
        apri(activity, *(intents + scheda).toTypedArray())
    }

    private fun apri(activity: Activity, vararg intents: Intent) {
        for (intent in intents) {
            try {
                return activity.startActivity(intent)
            } catch (e: Exception) {
                // Pagina assente o chiusa agli altri: si prova la successiva.
            }
        }
    }

    private fun sveglia(context: Context, flags: Int): PendingIntent? = PendingIntent.getBroadcast(
        context, 0, Intent(context, AvvioReceiver::class.java).setAction(VEGLIA), flags or PendingIntent.FLAG_IMMUTABLE
    )

    /** Fra [fra] millisecondi ricontrolla. Passa anche con il telefono a riposo. */
    fun veglia(context: Context, fra: Long = OGNI) {
        context.getSystemService<AlarmManager>()!!.setAndAllowWhileIdle(
            AlarmManager.ELAPSED_REALTIME_WAKEUP, SystemClock.elapsedRealtime() + fra,
            sveglia(context, PendingIntent.FLAG_UPDATE_CURRENT)!!
        )
    }

    fun annulla(context: Context) {
        sveglia(context, PendingIntent.FLAG_NO_CREATE)?.let { context.getSystemService<AlarmManager>()!!.cancel(it) }
    }
}
