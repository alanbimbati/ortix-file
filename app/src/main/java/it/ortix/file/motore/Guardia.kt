package it.ortix.file.motore

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import androidx.core.content.getSystemService

/**
 * La seconda via per restare accesi. Non dipende dagli avvisi di Android (riavvio, aggiornamento),
 * che alcuni telefoni non consegnano alle app «ristrette», né dalla sveglia, che un aggiornamento
 * cancella: è un lavoro periodico che Android ricorda da solo, anche dopo un aggiornamento e un riavvio.
 */
object Guardia {
    private const val LAVORO = 4_101
    private const val OGNI = 15 * 60_000L

    /** La sincronizzazione è voluta accesa, ma il servizio non c'è o si dichiara spento. */
    fun fermoMaVoluto(attivo: Boolean, servizioVivo: Boolean, fase: Fase): Boolean =
        attivo && (!servizioVivo || fase == Fase.SPENTO)

    /** Il motore non vede i file per un permesso negato: il messaggio è quello di Syncthing. */
    fun negato(errore: String?): Boolean = errore?.contains("permission denied", ignoreCase = true) == true

    fun pianifica(context: Context) {
        val scheduler = context.getSystemService<JobScheduler>() ?: return
        // Ripianificare azzererebbe l'attesa: se c'è già, resta.
        if (scheduler.allPendingJobs.any { it.id == LAVORO }) return
        scheduler.schedule(
            JobInfo.Builder(LAVORO, ComponentName(context, GuardiaJob::class.java))
                .setPeriodic(OGNI).setPersisted(true).build()
        )
    }

    fun annulla(context: Context) {
        context.getSystemService<JobScheduler>()?.cancel(LAVORO)
    }
}

/** Ogni quarto d'ora circa: se la sincronizzazione è voluta accesa, si accerta che lo sia. */
class GuardiaJob : JobService() {
    override fun onStartJob(params: JobParameters?): Boolean {
        // Le condizioni (Wi-Fi, carica, risparmio) le rispetta il servizio: qui lo si sveglia soltanto.
        if (Guardia.fermoMaVoluto(ImpostazioniMotore(this).attivo, MotoreService.vivo, Motore.stato.value.fase)) {
            MotoreService.aggiorna(applicationContext)
        }
        return false
    }

    override fun onStopJob(params: JobParameters?): Boolean = false
}
