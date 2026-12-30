package it.ortix.file.motore

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import android.os.BatteryManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.core.content.getSystemService
import it.ortix.file.centro.Osservatore
import it.ortix.file.sync.RepositorySync
import it.ortix.file.ui.CentroActivity
import it.ortix.file.ui.haAccessoAiFile
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import me.zhanghai.android.files.R
import java.io.IOException

/**
 * Tiene acceso il motore quando è permesso: scelta di chi usa l'app, rete, carica, risparmio e
 * nessun altro Syncthing con la stessa identità. Ogni cambiamento passa da [controlla], uno alla volta.
 */
class MotoreService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val signals = Channel<Unit>(Channel.CONFLATED)
    private val settings by lazy { ImpostazioniMotore(this) }
    private val motore by lazy { Motore(this) }
    private var listening: Job? = null
    private var multicast: WifiManager.MulticastLock? = null
    private var failures = 0
    private var retryAt = 0L
    /** Si è tornati in primo piano: vale la pena guardare se ci sono cartelle ferme per permesso negato. */
    @Volatile private var guardaPermesso = false
    private var riaccesoPerPermesso = 0L

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            signals.trySend(Unit)
        }
    }
    private val network = object : ConnectivityManager.NetworkCallback() {
        override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
            signals.trySend(Unit)
        }
        override fun onLost(network: Network) {
            signals.trySend(Unit)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        vivo = true
        if (Build.VERSION.SDK_INT >= 26) {
            getSystemService<NotificationManager>()!!.createNotificationChannel(
                NotificationChannel(CANALE, "Sincronizzazione", NotificationManager.IMPORTANCE_LOW)
                    .apply { setShowBadge(false) }
            )
        }
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_POWER_CONNECTED)
            addAction(Intent.ACTION_POWER_DISCONNECTED)
            addAction(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED)
        }
        ContextCompat.registerReceiver(this, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        getSystemService<ConnectivityManager>()!!.registerDefaultNetworkCallback(network)
        scope.launch {
            while (true) {
                controlla()
                // Anche senza segnali: l'app da cui viene l'identità può essersi risvegliata.
                withTimeoutOrNull(if (motore.acceso) 60_000L else 30_000L) { signals.receive() }
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        try {
            ServiceCompat.startForeground(
                this, NOTIFICA, notification(Motore.stato.value),
                if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0
            )
        } catch (e: IllegalStateException) {
            // Da Android 12 non sempre si può tornare in primo piano da soli: si riprova all'apertura.
            Log.w(TAG, "Servizio non avviabile adesso", e)
            if (settings.attivo) SempreAcceso.veglia(this, 60_000)
            stopSelf()
            return START_NOT_STICKY
        }
        if (intent?.action == ACTION_RIPROVA) {
            failures = 0
            retryAt = 0
        }
        if (intent?.action == ACTION_PRIMO_PIANO) guardaPermesso = true
        signals.trySend(Unit)
        if (settings.attivo) SempreAcceso.veglia(this)
        return START_STICKY
    }

    /** Tolta dalle app recenti: alcuni telefoni chiudono anche il servizio, la sveglia lo riapre. */
    override fun onTaskRemoved(rootIntent: Intent?) {
        if (settings.attivo) SempreAcceso.veglia(this, 5_000)
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        vivo = false
        unregisterReceiver(receiver)
        getSystemService<ConnectivityManager>()!!.unregisterNetworkCallback(network)
        scope.cancel()
        multicast?.release()
        multicast = null
        // Il sistema può chiudere il servizio in qualsiasi momento: il motore non deve restare solo.
        val engine = motore
        Thread { engine.ferma() }.start()
        if (Motore.stato.value.fase != Fase.ERRORE) publish(Fase.SPENTO)
        super.onDestroy()
    }

    private suspend fun controlla() {
        try {
            if (!settings.attivo) {
                spegni()
                publish(Fase.SPENTO)
                ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
                stopSelf()
                return
            }
            val code = motore.uscita()
            if (code != null) {
                spegni()
                // 3 è il riavvio chiesto dall'interfaccia web, 0 lo spegnimento da lì.
                if (code != 3 && code != 0) fallito("Il motore si è chiuso da solo (codice $code).")
            }
            AltriSyncthing.impedimento(this, motore.porta, settings.importato)?.let {
                spegni()
                return publish(Fase.BLOCCATO, it)
            }
            motivoAttesa(settings.regole, situazione(this), haAccessoAiFile())?.let {
                spegni()
                return publish(Fase.ATTESA, it)
            }
            // Una conferma data a motore acceso vale subito.
            if (motore.acceso) {
                if (!daRiaccenderePerPermesso()) return applicaCoda(RepositorySync.get(this))
                Log.i(TAG, "Cartelle ferme per permesso negato, ma ora il permesso c'è: il motore riparte")
                riaccesoPerPermesso = System.currentTimeMillis()
                spegni()
            }
            if (System.currentTimeMillis() < retryAt) return
            publish(Fase.AVVIO, "Si accende…")
            motore.avvia()
            avviato()
        } catch (e: IOException) {
            Log.w(TAG, "Motore non avviato", e)
            spegni()
            fallito(e.message ?: "Il motore non parte.")
        }
    }

    /**
     * Il motore è un processo a parte: un permesso dato mentre gira può non raggiungerlo, e le cartelle
     * restano ferme con «permission denied». Si guarda solo al ritorno in primo piano.
     */
    private suspend fun daRiaccenderePerPermesso(): Boolean {
        val look = guardaPermesso
        guardaPermesso = false
        // Una cartella negata per un altro motivo (una scheda SD, per esempio) non deve far ripartire di continuo.
        if (!look || System.currentTimeMillis() - riaccesoPerPermesso < RIPOSO_PERMESSO) return false
        val denied = try {
            RepositorySync.get(this).read { commands -> commands.folderErrors().any(Guardia::negato) }
        } catch (e: IOException) {
            false
        }
        return denied
    }

    private suspend fun avviato() {
        val repository = RepositorySync.get(this)
        val (url, key, certificate) = motore.collegamento()
        repository.connect(url, certificate, key)
        failures = 0
        acceso = motore
        multicast = getSystemService<WifiManager>()?.createMulticastLock("ortix-syncthing")?.apply {
            setReferenceCounted(false)
            acquire()
        }
        publish(Fase.ACCESO)
        applicaCoda(repository)
        listening = scope.launch { Osservatore.ascolta(this@MotoreService) }
    }

    private suspend fun applicaCoda(repository: RepositorySync) {
        for (piano in settings.coda()) {
            try {
                repository.commands { piano.applica(it) }
                settings.togli(piano)
            } catch (e: IOException) {
                // Resta in coda: si riprova alla prossima accensione.
                Log.w(TAG, "Piano non applicato", e)
            }
        }
    }

    private fun spegni() {
        acceso = null
        listening?.cancel()
        listening = null
        multicast?.release()
        multicast = null
        motore.ferma()
    }

    private fun fallito(reason: String) {
        failures++
        val wait = ATTESE.getOrElse(failures - 1) { ATTESE.last() }
        retryAt = System.currentTimeMillis() + wait
        publish(Fase.ERRORE, reason)
    }

    private fun publish(fase: Fase, text: String = "") {
        val current = Motore.stato.value
        if (current.fase == fase && current.testo == text) return
        val state = StatoMotore(fase, text)
        Motore.stato.value = state
        if (fase != Fase.SPENTO) {
            getSystemService<NotificationManager>()!!.notify(NOTIFICA, notification(state))
        }
        // Le conferme lette finché era acceso non valgono più.
        RepositorySync.get(this).invalidate()
        Osservatore.segnala(this)
    }

    private fun notification(state: StatoMotore): Notification {
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, CentroActivity::class.java), PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CANALE)
            .setSmallIcon(R.drawable.ortix_collegata).setOngoing(true).setOnlyAlertOnce(true)
            .setContentTitle(titolo(state.fase)).setContentText(state.testo.ifEmpty { null })
            .setContentIntent(open).setShowWhen(false)
            .setColor(ContextCompat.getColor(this, R.color.ortix_primary))
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE).build()
    }

    companion object {
        private const val TAG = "OrtixMotore"
        private const val CANALE = "sincronizzazione"
        private const val NOTIFICA = 4_100
        private const val ACTION_RIPROVA = "it.ortix.file.RIPROVA"
        private const val ACTION_PRIMO_PIANO = "it.ortix.file.PRIMO_PIANO"
        private const val RIPOSO_PERMESSO = 60_000L
        private val ATTESE = listOf(5_000L, 30_000L, 120_000L, 600_000L)

        @Volatile private var acceso: Motore? = null

        /** Il servizio esiste in questo processo. */
        @Volatile var vivo = false
            private set

        /** Null se il motore non gira. */
        fun consumo(): Consumo? = acceso?.consumo()

        fun titolo(fase: Fase): String = when (fase) {
            Fase.SPENTO -> "Sincronizzazione spenta"
            Fase.ATTESA -> "Sincronizzazione in attesa"
            Fase.BLOCCATO -> "Sincronizzazione ferma"
            Fase.AVVIO -> "La sincronizzazione si accende"
            Fase.ACCESO -> "Sincronizzazione attiva"
            Fase.ERRORE -> "Problema con la sincronizzazione"
        }

        /** Da chiamare dopo ogni cambio di scelta: accende, spegne o ricontrolla. */
        fun aggiorna(context: Context, retry: Boolean = false) {
            val settings = ImpostazioniMotore(context)
            // La sveglia si mette prima: se ora Android rifiuta l'avvio, si riprova più tardi.
            if (settings.attivo) SempreAcceso.veglia(context) else SempreAcceso.annulla(context)
            if (settings.attivo) Guardia.pianifica(context) else Guardia.annulla(context)
            if (!settings.attivo && Motore.stato.value.fase == Fase.SPENTO) return
            val intent = Intent(context, MotoreService::class.java)
            if (retry) intent.action = ACTION_RIPROVA
            try {
                ContextCompat.startForegroundService(context, intent)
            } catch (e: IllegalStateException) {
                Log.w(TAG, "Avvio rimandato alla prossima apertura", e)
            }
        }

        /**
         * Una schermata di Ortix è tornata in primo piano: se il permesso ai file è stato dato nel
         * frattempo, il motore riparte e le cartelle ferme riprendono senza chiudere l'app.
         */
        fun primoPiano(context: Context) {
            if (!vivo || !ImpostazioniMotore(context).attivo) return
            try {
                context.startService(Intent(context, MotoreService::class.java).setAction(ACTION_PRIMO_PIANO))
            } catch (e: IllegalStateException) {
                Log.w(TAG, "Controllo del permesso rimandato", e)
            }
        }

        fun situazione(context: Context): Situazione {
            val connectivity = context.getSystemService<ConnectivityManager>()!!
            val capabilities = connectivity.getNetworkCapabilities(connectivity.activeNetwork)
            val battery = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            return Situazione(
                capabilities != null,
                capabilities?.let {
                    it.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                        it.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
                } == true,
                (battery?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0) != 0,
                context.getSystemService<PowerManager>()!!.isPowerSaveMode
            )
        }
    }
}

/** Dopo un riavvio del telefono, un aggiornamento dell'app e a ogni sveglia. */
class AvvioReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED &&
            intent.action != Intent.ACTION_MY_PACKAGE_REPLACED &&
            intent.action != SempreAcceso.VEGLIA
        ) return
        MotoreService.aggiorna(context)
    }
}
