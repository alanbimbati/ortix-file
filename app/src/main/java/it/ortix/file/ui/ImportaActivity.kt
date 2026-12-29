package it.ortix.file.ui

import android.content.ActivityNotFoundException
import android.net.Uri
import android.os.Environment
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import it.ortix.file.motore.AltriSyncthing
import it.ortix.file.motore.Esportazione
import it.ortix.file.motore.Importazione
import it.ortix.file.motore.ImpostazioniMotore
import it.ortix.file.motore.Fase
import it.ortix.file.motore.Motore
import it.ortix.file.motore.MotoreService
import it.ortix.file.sync.ChiaveEsportata
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.io.IOException
import java.io.InputStream

/** Passaggio da Syncthing-Fork o Nsync: esporta, controlla, spegni l'altra, passa. */
class ImportaActivity : Schermata() {
    private var resumes by mutableIntStateOf(0)
    private var export by mutableStateOf<Esportazione?>(null)
    private var source by mutableStateOf<File?>(null)
    private var message by mutableStateOf<String?>(null)
    private var busy by mutableStateOf(false)
    private var done by mutableStateOf(false)
    private var question by mutableStateOf<Conferma?>(null)

    override fun onResume() {
        super.onResume()
        resumes++
    }

    private fun leggi(file: File?, open: () -> InputStream?) {
        if (busy) return
        busy = true
        message = null
        lifecycleScope.launch {
            try {
                export = withContext(Dispatchers.IO) {
                    val input = open() ?: throw IOException("Il file non si apre.")
                    input.use { Importazione.leggi(it, Importazione.temporanea(this@ImportaActivity)) }
                }
                source = file
            } catch (e: IOException) {
                message = e.message
            } catch (e: SecurityException) {
                message = "Il file non si può leggere."
            } finally {
                busy = false
            }
        }
    }

    private fun passa(current: Esportazione) {
        busy = true
        message = null
        lifecycleScope.launch {
            val settings = ImpostazioniMotore(this@ImportaActivity)
            val wasActive = settings.attivo
            try {
                // Il motore interno, se era acceso, si spegne prima di cambiargli l'identità.
                settings.attivo = false
                MotoreService.aggiorna(this@ImportaActivity)
                withTimeoutOrNull(30_000) { Motore.stato.first { it.fase == Fase.SPENTO } }
                    ?: throw IOException("Il motore non si è ancora spento. Riprova.")
                val obstacle = AltriSyncthing.impedimento(this@ImportaActivity, Motore(this@ImportaActivity).porta)
                if (obstacle != null) throw IOException(obstacle)
                withContext(Dispatchers.IO) { Importazione.applica(this@ImportaActivity, current) }
                settings.importato = true
                settings.attivo = true
                MotoreService.aggiorna(this@ImportaActivity, true)
                done = true
            } catch (e: IOException) {
                message = e.message
            } finally {
                // Passaggio non riuscito: la scelta di prima resta com'era.
                if (!done && wasActive) {
                    settings.attivo = true
                    MotoreService.aggiorna(this@ImportaActivity, true)
                }
                busy = false
            }
        }
    }

    @Composable
    override fun Contenuto() {
        val obstacle by produceState<String?>("…", resumes) {
            value = AltriSyncthing.impedimento(this@ImportaActivity, Motore(this@ImportaActivity).porta)
        }
        val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
            uri?.let { leggi(null) { contentResolver.openInputStream(it) } }
        }
        Pagina("Passa a Ortix", ::finish, home = !busy) { padding ->
            LazyColumn(
                Modifier.padding(padding).padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                message?.let { item { Text(it, color = MaterialTheme.colorScheme.error) } }
                if (done) {
                    item { Fatto() }
                    return@LazyColumn
                }
                item {
                    Riquadro {
                        Text("1. Esporta dall'altra app", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "In Syncthing-Fork o Nsync: Impostazioni → Importa ed Esporta → Esporta " +
                                "Configurazione, senza password. È anche la tua copia di sicurezza."
                        )
                    }
                }
                item {
                    Riquadro {
                        Text("2. Leggi il file", style = MaterialTheme.typography.titleMedium)
                        val current = export
                        if (current != null) {
                            Text(
                                "Ho trovato " + (if (current.cartelle.size == 1) "1 cartella" else "${current.cartelle.size} cartelle") +
                                    " e " + (if (current.dispositivi == 1) "1 dispositivo:" else "${current.dispositivi} dispositivi:")
                            )
                            Text(current.cartelle.joinToString("\n") { "•  ${it.first}" })
                        }
                        OutlinedButton(onClick = {
                            @Suppress("DEPRECATION")
                            val file = File(Environment.getExternalStorageDirectory(), ChiaveEsportata.DEFAULT_PATH)
                            if (file.canRead()) {
                                leggi(file) { file.inputStream() }
                            } else {
                                try {
                                    picker.launch(arrayOf("application/zip", "application/octet-stream"))
                                } catch (e: ActivityNotFoundException) {
                                    message = "Non trovo il file esportato."
                                }
                            }
                        }, enabled = !busy) { Text(if (current == null) "Trova il file" else "Rileggi") }
                    }
                }
                if (export != null) {
                    item {
                        Riquadro {
                            Text("3. Ferma l'altra app", style = MaterialTheme.typography.titleMedium)
                            Text(
                                "Da qui in poi avrebbero la stessa identità: insieme rovinerebbero i file. " +
                                    "Tocca «Arresto forzato» nella sua pagina e non riaprirla."
                            )
                            val awake = sveglie(resumes)
                            awake.forEach { app ->
                                Button(onClick = { startActivity(AltriSyncthing.paginaApp(app.pacchetto)) }) {
                                    Text("Ferma ${app.nome}")
                                }
                            }
                            Text(if (obstacle == null) "Fatto: nessun altro Syncthing è attivo." else obstacle!!)
                        }
                    }
                    item {
                        Button(
                            onClick = {
                                val current = export!!
                                question = Conferma(
                                    "Passare a Ortix?",
                                    "Ortix prende il posto dell'altra app con le stesse cartelle e gli " +
                                        "stessi dispositivi. Quello che c'era prima qui resta come copia.",
                                    "Passa"
                                ) { passa(current) }
                            },
                            Modifier.fillMaxWidth(), enabled = obstacle == null && !busy
                        ) { Text("4. Passa a Ortix") }
                    }
                }
                item { Spacer(Modifier.height(16.dp)) }
            }
        }
        DialogoConferma(question) { question = null }
    }

    @Composable
    private fun sveglie(key: Int): List<AltriSyncthing.Altra> = remember(key) {
        AltriSyncthing.installate(this).filter { it.sveglia }
    }

    @Composable
    private fun Fatto() = Riquadro {
        Text("Fatto", style = MaterialTheme.typography.titleMedium)
        Text("Quando vedi che le cartelle si aggiornano, puoi disinstallare l'altra app. Non riaprirla.")
        source?.let { file ->
            Text("Il file esportato contiene la chiave privata di questo telefono: non lasciarlo in giro.")
            OutlinedButton(onClick = {
                question = Conferma("Eliminare il file esportato?", file.path, "Elimina") {
                    if (file.delete()) source = null else avviso("Non riesco a eliminarlo.")
                }
            }) { Text("Elimina il file esportato") }
        }
        Button(onClick = {
            vai<CentroActivity>()
            finish()
        }) { Text("Vedi lo stato") }
    }

    override fun onDestroy() {
        // Le chiavi private lette ma non usate non devono restare.
        if (isFinishing && !busy && !done) Importazione.temporanea(this).deleteRecursively()
        super.onDestroy()
    }
}
