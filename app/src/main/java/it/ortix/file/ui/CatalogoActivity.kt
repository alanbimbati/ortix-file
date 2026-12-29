package it.ortix.file.ui

import android.app.Application
import android.net.Uri
import android.text.format.Formatter
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import it.ortix.file.catalogo.Catalogo
import it.ortix.file.catalogo.Pacchetti
import it.ortix.file.centro.AppOrtix
import it.ortix.file.centro.Centro
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

/** Lo scaricamento di un'app, che continua anche se la schermata viene ridisegnata. */
sealed interface Scaricamento {
    data class InCorso(val parte: Float) : Scaricamento
    data class Pronto(val apk: File) : Scaricamento
    data class Fallito(val messaggio: String) : Scaricamento
}

class ScaricamentiModel(application: Application) : AndroidViewModel(application) {
    val stati = mutableStateMapOf<String, Scaricamento>()
    private val lavori = mutableMapOf<String, Job>()
    private val cache = File(application.cacheDir, "catalogo")

    fun scarica(cartella: File, voce: Catalogo.Voce) {
        val pacchetto = voce.app.pacchetto
        val precedente = lavori[pacchetto]
        stati[pacchetto] = Scaricamento.InCorso(0f)
        lavori[pacchetto] = viewModelScope.launch {
            // Prima finisce di pulire quello annullato, che usa lo stesso file.
            precedente?.cancelAndJoin()
            stati[pacchetto] = try {
                val apk = withContext(Dispatchers.IO) {
                    cache.mkdirs()
                    val apk = File(cache, "$pacchetto.apk")
                    apk.delete()
                    if (cache.usableSpace < voce.dimensione + MARGINE) {
                        throw Catalogo.Errore("Non c'è abbastanza spazio sul telefono.")
                    }
                    var mostrata = 0
                    Catalogo.scarica(File(cartella, voce.file), apk, voce) { copiati ->
                        ensureActive()
                        val percento = (copiati * 100 / voce.dimensione).toInt()
                        if (percento > mostrata) {
                            mostrata = percento
                            // Figlio di questo lavoro: dopo «Annulla» non riscrive più lo stato.
                            launch(Dispatchers.Main) {
                                stati[pacchetto] = Scaricamento.InCorso(percento / 100f)
                            }
                        }
                    }
                    controlla(voce, apk)
                    apk
                }
                Scaricamento.Pronto(apk)
            } catch (e: CancellationException) {
                throw e
            } catch (e: IOException) {
                Scaricamento.Fallito(
                    (e as? Catalogo.Errore)?.message ?: "Lettura interrotta: ${e.message ?: "errore"}"
                )
            }
        }
    }

    fun annulla(pacchetto: String) {
        lavori[pacchetto]?.cancel()
        stati.remove(pacchetto)
    }

    /** Toglie errori e copie che non servono più. */
    fun dimentica(pacchetto: String) {
        if (stati[pacchetto] is Scaricamento.InCorso) return
        stati.remove(pacchetto)
        File(cache, "$pacchetto.apk").delete()
    }

    fun ricarica() {
        stati.filterValues { it is Scaricamento.Fallito }.keys.toList().forEach(stati::remove)
    }

    /** Ricontrolla il file appena prima di consegnarlo all'installer. */
    fun controlla(voce: Catalogo.Voce, apk: File) {
        val context = getApplication<Application>()
        try {
            Catalogo.controlla(
                voce, Pacchetti.apk(context, apk), Pacchetti.installato(context, voce.app.pacchetto)
            )
        } catch (e: Catalogo.Errore) {
            apk.delete()
            throw e
        }
    }

    private companion object {
        const val MARGINE = 100L * 1024 * 1024
    }
}

/** La scheda «App Ortix»: le app del catalogo privato, da scaricare e aggiornare. */
class CatalogoActivity : Schermata() {
    private val model: ScaricamentiModel by viewModels()
    private var changes by mutableIntStateOf(0)

    private class Dati(
        val cartella: File?, val righe: List<Pair<Catalogo.Voce, Catalogo.Pacchetto?>>,
        val ignorate: Int, val errore: String?
    )

    override fun onResume() {
        super.onResume()
        changes++
    }

    private fun leggi(): Dati {
        val cartella = Pacchetti.cartella(this) ?: return Dati(null, emptyList(), 0, null)
        return try {
            val elenco = Catalogo.apri(cartella, AppOrtix.elenco(this).filter { it.proposta })
            val righe = elenco.voci.map { it to Pacchetti.installato(this, it.app.pacchetto) }
            Dati(cartella, righe, elenco.ignorate, null)
        } catch (e: IOException) {
            Dati(cartella, emptyList(), 0, (e as? Catalogo.Errore)?.message ?: "Non riesco a leggere la cartella.")
        }
    }

    @Composable
    override fun Contenuto() {
        val data by produceState<Dati?>(null, changes) {
            value = withContext(Dispatchers.IO) { leggi() }.also { dati ->
                dati.righe.filter { (voce, installata) ->
                    Catalogo.stato(voce, installata) == Catalogo.Stato.AGGIORNATA
                }.forEach { model.dimentica(it.first.app.pacchetto) }
            }
        }
        val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri: Uri? ->
            val directory = uri?.let { Centro.percorso(this, it) }
            if (directory != null) {
                Pacchetti.scegli(this, directory)
                model.stati.keys.toList().forEach(model::annulla)
                changes++
            } else if (uri != null) {
                avviso("Scegli una cartella di questo telefono.")
            }
        }
        Pagina("App Ortix", ::finish, actions = {
            TextButton(onClick = {
                model.ricarica()
                changes++
            }) { Text("Ricarica") }
        }) { padding ->
            LazyColumn(
                Modifier.padding(padding).padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (!haAccessoAiFile()) {
                    item { ServeAccesso { changes++ } }
                    return@LazyColumn
                }
                val current = data ?: return@LazyColumn
                item {
                    Riquadro {
                        Text(
                            current.cartella?.let { "Catalogo in ${breve(it)}" }
                                ?: "Scegli la cartella con il catalogo privato: contiene ${Catalogo.NOME_FILE} e gli APK."
                        )
                        TextButton(onClick = { picker.launch(null) }) {
                            Text(if (current.cartella == null) "Scegli cartella" else "Cambia cartella")
                        }
                        current.errore?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                        if (current.ignorate > 0) {
                            Text("Voci di app che questo Ortix non conosce: ${current.ignorate}")
                        }
                    }
                }
                items(current.righe, key = { it.first.app.pacchetto }) { (voce, installata) ->
                    Gruppo { VoceApp(current.cartella!!, voce, installata) }
                }
                item { Spacer(Modifier.height(16.dp)) }
            }
        }
    }

    @Composable
    private fun VoceApp(cartella: File, voce: Catalogo.Voce, installata: Catalogo.Pacchetto?) {
        val stato = Catalogo.stato(voce, installata)
        val scaricamento = model.stati[voce.app.pacchetto]
        Row(Modifier.padding(12.dp), Arrangement.spacedBy(12.dp), Alignment.Top) {
            if (installata != null) IconaApp(this@CatalogoActivity, voce.app.pacchetto)
            Column(Modifier.weight(1f)) {
                Text(voce.app.nome, style = MaterialTheme.typography.bodyLarge)
                Text(
                    "Versione ${voce.versione} · ${Formatter.formatShortFileSize(this@CatalogoActivity, voce.dimensione)}",
                    style = MaterialTheme.typography.bodyMedium
                )
                when (stato) {
                    Catalogo.Stato.AGGIORNATA -> Text("Aggiornata")
                    Catalogo.Stato.FIRMA_DIVERSA ->
                        Text(Catalogo.FIRMA_DIVERSA, color = MaterialTheme.colorScheme.error)
                    else -> {
                        val azione = if (stato == Catalogo.Stato.NUOVA) "Scarica" else "Aggiorna"
                        when (scaricamento) {
                            null -> Button(onClick = { model.scarica(cartella, voce) }) { Text(azione) }
                            is Scaricamento.InCorso -> {
                                LinearProgressIndicator(
                                    progress = { scaricamento.parte }, modifier = Modifier.fillMaxWidth()
                                )
                                TextButton(onClick = { model.annulla(voce.app.pacchetto) }) { Text("Annulla") }
                            }
                            is Scaricamento.Fallito -> {
                                Text(scaricamento.messaggio, color = MaterialTheme.colorScheme.error)
                                Button(onClick = { model.scarica(cartella, voce) }) { Text("Riprova") }
                            }
                            is Scaricamento.Pronto -> {
                                Text("Scaricata e controllata. La conferma è di Android.")
                                Button(onClick = { installa(cartella, voce, scaricamento.apk) }) { Text("Installa") }
                            }
                        }
                    }
                }
            }
        }
    }

    private fun installa(cartella: File, voce: Catalogo.Voce, apk: File) {
        try {
            model.controlla(voce, apk)
        } catch (e: Catalogo.Errore) {
            // La cache può essere stata svuotata, o il catalogo cambiato: si riparte dalla copia.
            model.scarica(cartella, voce)
            return
        }
        startActivity(Pacchetti.installer(apk))
    }
}
