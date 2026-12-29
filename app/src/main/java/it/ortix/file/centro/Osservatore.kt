package it.ortix.file.centro

import android.content.Context
import it.ortix.centro.CentroOrtix
import it.ortix.file.sync.RepositorySync
import it.ortix.file.widget.Widgets
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** Porta i cambiamenti di stato fuori dalle schermate: alle altre app e ai widget. */
object Osservatore {
    private const val CALMA = 3_000L
    private const val DOPO_UNA_RICHIESTA = 10 * 60_000L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var temporary: Job? = null

    /** Segue Syncthing finché chi chiama resta vivo. */
    suspend fun ascolta(context: Context): Unit = coroutineScope {
        val repository = RepositorySync.get(context)
        launch { repository.watch() }
        repository.version.drop(1).collectLatest {
            // Una sincronizzazione intensa cambia di continuo: basta l'ultimo stato.
            delay(CALMA)
            segnala(context)
        }
    }

    fun segnala(context: Context) {
        context.contentResolver.notifyChange(CentroOrtix.BASE, null)
        Widgets.aggiorna(context)
    }

    /** Un'altra app ha chiesto lo stato: per un po' le si dicono anche i cambiamenti. */
    @Synchronized
    fun richiesto(context: Context) {
        temporary?.cancel()
        temporary = scope.launch { withTimeoutOrNull(DOPO_UNA_RICHIESTA) { ascolta(context.applicationContext) } }
    }
}
