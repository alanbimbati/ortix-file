package it.ortix.file.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.view.WindowManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import it.ortix.file.sync.ChiaveEsportata
import it.ortix.file.sync.Problema
import it.ortix.file.sync.RepositorySync
import it.ortix.file.sync.StSnapshot
import it.ortix.file.sync.StatoComune
import it.ortix.file.sync.SyncthingException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.zhanghai.android.files.BuildConfig
import me.zhanghai.android.files.R
import java.io.File
import java.io.IOException
import java.io.InputStream

/** Stato di Syncthing e guida: che cosa manca, un passo alla volta, con i pulsanti per farlo. */
class CollegaActivity : Schermata() {
    private class Domanda(
        val title: String, val text: String, val confirm: String,
        val answer: CompletableDeferred<Boolean>
    )

    private var configured by mutableStateOf(false)
    private var busy by mutableStateOf(false)
    private var message by mutableStateOf<String?>(null)
    private var note by mutableStateOf<String?>(null)
    private var question by mutableStateOf<Domanda?>(null)
    private var address by mutableStateOf(RepositorySync.DEFAULT_ADDRESS)

    @Composable
    override fun Contenuto() {
        // La chiave non deve finire in schermate o nell'elenco delle app recenti.
        // Solo le build di sviluppo si possono fotografare, per controllarne l'aspetto.
        if (!BuildConfig.DEBUG) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        val version by repository.version.collectAsState()
        val directory = remember { intent.getStringExtra(PERCORSO)?.let { File(it) } }
        val current by produceState<Quadro?>(null, version) {
            configured = repository.isConfigured
            value = leggiQuadro(this@CollegaActivity)
        }
        Pagina("Syncthing", ::finish) { padding ->
            LazyColumn(
                Modifier.padding(padding).padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item { Stato(current) }
                note?.let { item { Text(it) } }
                message?.let { item { Text(it, color = MaterialTheme.colorScheme.error) } }
                val quadro = current
                if (quadro != null) {
                    if (configured) {
                        // Con la chiave rifiutata o Syncthing reinstallato serve rifare un passo solo.
                        if (quadro.problem != null && quadro.problem != Problema.NON_RAGGIUNGIBILE) {
                            item { Chiave() }
                            item { AltriModi() }
                        }
                        item { Collegato(quadro) }
                    } else {
                        if (!quadro.installed && quadro.running != true) item { Installa() }
                        if (directory != null || quadro.folders.isEmpty()) {
                            item { Aggiungi(directory) }
                        }
                        item { Chiave() }
                        item { AltriModi() }
                    }
                }
                item { Spacer(Modifier.height(16.dp)) }
            }
        }
        question?.let { asked ->
            fun close(value: Boolean) {
                question = null
                asked.answer.complete(value)
            }
            AlertDialog(
                onDismissRequest = { close(false) }, title = { Text(asked.title) },
                text = { Text(asked.text) },
                confirmButton = { TextButton(onClick = { close(true) }) { Text(asked.confirm) } },
                dismissButton = { TextButton(onClick = { close(false) }) { Text("Annulla") } }
            )
        }
    }

    private suspend fun ask(title: String, text: String, confirm: String): Boolean {
        val answer = CompletableDeferred<Boolean>()
        question = Domanda(title, text, confirm, answer)
        return answer.await()
    }

    private fun esegui(block: suspend () -> Unit) {
        if (busy) return
        busy = true
        message = null
        note = null
        lifecycleScope.launch {
            try {
                block()
            } catch (e: SyncthingException) {
                message = when (e.problema) {
                    Problema.NON_RAGGIUNGIBILE ->
                        "${StatoComune.SPENTO.text}. Aprilo, aspetta che sia attivo e riprova."
                    Problema.CHIAVE_ERRATA ->
                        "Syncthing ha rifiutato questa chiave. Copiala di nuovo: forse è cambiata."
                    else -> e.problema.testo
                }
            } finally {
                busy = false
            }
        }
    }

    /** Vero se il collegamento è riuscito. */
    private suspend fun connect(key: String): Boolean {
        repository.connectAutomatically(address, key) { _, certificate ->
            certificate != null || ask(
                "Mandare la chiave senza HTTPS?",
                "Questo Syncthing non usa HTTPS: un'altra app del telefono potrebbe fingersi " +
                    "Syncthing e leggere la chiave.",
                "Manda la chiave"
            )
        } ?: return false
        configured = true
        note = "Collegamento riuscito. La chiave è cifrata su questo telefono."
        return true
    }

    @Composable
    private fun Stato(current: Quadro?) = CartaStato(current?.summary) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (current?.installed == true) {
                Button(onClick = { AppSyncthing.openOrFind(this@CollegaActivity) }) {
                    Text("Apri Syncthing")
                }
            }
            OutlinedButton(
                onClick = {
                    esegui {
                        repository.invalidate()
                        repository.linkedByMarker(volumi(this@CollegaActivity).map { it.root }, true)
                        avviso("Ricontrollato")
                    }
                },
                enabled = !busy
            ) { Text("Ricontrolla") }
            Spiegazione(current)
        }
    }

    @Composable
    private fun Passo(text: String) = Text("•  $text", Modifier.padding(start = 4.dp))

    @Composable
    private fun Installa() = Riquadro {
        Text("Installa Syncthing-Fork", style = MaterialTheme.typography.titleMedium)
        Text("È l'app gratuita che copia le cartelle tra i tuoi dispositivi, senza passare da un cloud.")
        Button(onClick = { AppSyncthing.openOrFind(this@CollegaActivity) }) {
            Text("Cerca Syncthing-Fork")
        }
    }

    @Composable
    private fun Aggiungi(directory: File?) = Riquadro {
        Text(
            if (directory != null) "Collega «${directory.name}»" else "Collega una cartella",
            style = MaterialTheme.typography.titleMedium
        )
        Passo("In Syncthing-Fork apri «Cartelle» e tocca +.")
        Passo("Scegli la cartella da tenere uguale sugli altri dispositivi.")
        Passo("Attiva i dispositivi con cui condividerla e salva.")
        Passo("Torna qui e tocca «Ricontrolla».")
        if (directory != null) {
            Text(
                directory.path, fontFamily = FontFamily.Monospace,
                style = MaterialTheme.typography.bodySmall
            )
            OutlinedButton(onClick = { copiaPercorso(directory) }) { Text("Copia il percorso") }
        }
    }

    @Composable
    private fun Chiave() = Riquadro {
        Text("Vedi su quali dispositivi sono i file", style = MaterialTheme.typography.titleMedium)
        Text("È facoltativo. Serve la chiave API, che ogni Syncthing crea da solo.")
        Passo("In Syncthing-Fork: Impostazioni → Opzioni di Syncthing.")
        Passo("Tocca «Chiave API»: si copia da sola.")
        Passo("Torna qui e incollala.")
        Button(
            onClick = {
                val key = testoCopiato()
                when {
                    key.isEmpty() -> message = "Non c'è niente di copiato. Tocca «Chiave API» in Syncthing-Fork."
                    // Altri appunti privati non vanno mandati a nessuno.
                    !ChiaveEsportata.looksLikeKey(key) ->
                        message = "Il testo copiato non sembra una chiave API. Non l'ho usato."
                    else -> esegui { if (connect(key)) dimenticaCopiato(key) }
                }
            },
            enabled = !busy
        ) {
            Icon(painterResource(R.drawable.ortix_incolla), null, Modifier.size(18.dp))
            Text("Incolla la chiave", Modifier.padding(start = 8.dp))
        }
        Text(
            "Senza una tua conferma l'app non cambia niente in Syncthing.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }

    @Composable
    private fun AltriModi() {
        var open by remember { mutableStateOf(false) }
        var key by remember { mutableStateOf("") }
        val picker = rememberLauncherForActivityResult(
            ActivityResultContracts.OpenDocument()
        ) { uri -> uri?.let { esegui { readExported { openUri(it) } } } }
        if (!open) {
            TextButton(onClick = { open = true }) { Text("Altri modi per collegarsi") }
            return
        }
        Riquadro {
            Text("Dalla configurazione esportata", style = MaterialTheme.typography.titleMedium)
            Text(
                "Se in Syncthing-Fork hai usato Impostazioni → Importa ed Esporta → Esporta " +
                    "Configurazione, posso prendere la chiave da lì."
            )
            OutlinedButton(
                onClick = {
                    esegui {
                        val accepted = ask(
                            "Leggere la chiave?",
                            "Dal file esportato prendo solo la chiave API. Il resto, comprese le " +
                                "chiavi private di Syncthing, non viene salvato né mostrato.",
                            "Leggi la chiave"
                        )
                        if (!accepted) return@esegui
                        @Suppress("DEPRECATION")
                        val file = File(
                            Environment.getExternalStorageDirectory(), ChiaveEsportata.DEFAULT_PATH
                        )
                        if (file.canRead()) {
                            readExported { file.inputStream() }
                        } else {
                            try {
                                picker.launch(arrayOf("application/zip", "text/xml", "application/xml"))
                            } catch (e: ActivityNotFoundException) {
                                message = "Non trovo il file esportato in ${file.path}."
                            }
                        }
                    }
                },
                enabled = !busy
            ) { Text("Usa il file esportato") }
        }
        Riquadro(Modifier.padding(top = 12.dp)) {
            Text("A mano", style = MaterialTheme.typography.titleMedium)
            OutlinedTextField(
                address, { address = it }, Modifier.fillMaxWidth(),
                label = { Text("Indirizzo") }, singleLine = true
            )
            fun submit() = esegui { if (connect(key.trim())) key = "" }
            OutlinedTextField(
                key, { key = it }, Modifier.fillMaxWidth(), label = { Text("Chiave API") },
                singleLine = true, visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(
                    autoCorrectEnabled = false, keyboardType = KeyboardType.Password,
                    imeAction = ImeAction.Done
                ),
                keyboardActions = KeyboardActions { if (key.isNotBlank()) submit() }
            )
            Button(onClick = { submit() }, enabled = !busy && key.isNotBlank()) { Text("Collega") }
        }
    }

    private fun openUri(uri: Uri): InputStream? = contentResolver.openInputStream(uri)

    private suspend fun readExported(open: () -> InputStream?) {
        val result = withContext(Dispatchers.IO) {
            try {
                open()?.use { ChiaveEsportata.read(it) }
            } catch (e: IOException) {
                null
            } catch (e: SecurityException) {
                null
            }
        }
        when (result) {
            is ChiaveEsportata.Trovata -> if (connect(result.key)) {
                note = "Collegamento riuscito. Il file esportato contiene anche le chiavi private " +
                    "di Syncthing: se non ti serve più, cancellalo."
            }
            ChiaveEsportata.Protetta ->
                message = "Il file esportato ha una password. Copia la chiave da Syncthing-Fork."
            else -> message = "In questo file non c'è una chiave API di Syncthing."
        }
    }

    @Composable
    private fun Collegato(current: Quadro) {
        val version by repository.version.collectAsState()
        val snapshot by produceState<StSnapshot?>(null, version) {
            value = try { repository.currentSnapshot() } catch (e: SyncthingException) { null }
        }
        val devices = snapshot?.let { s -> s.devices.values.filter { it.id != s.myId } }.orEmpty()
        if (devices.isNotEmpty()) {
            Sezione("Dispositivi")
            Riquadro {
                for (device in devices) {
                    Text(device.name, style = MaterialTheme.typography.bodyLarge)
                    Text(
                        when {
                            device.paused -> "In pausa"
                            device.id in snapshot!!.connected -> "Collegato adesso"
                            else -> snapshot!!.lastSeen[device.id]
                                ?.let { "Visto l'ultima volta: ${data(it)}" } ?: "Mai visto"
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
        if (current.folders.isNotEmpty()) {
            Sezione("Cartelle")
            Riquadro { current.folders.forEach { (root, sync) -> CartellaCollegata(root, sync) } }
        }
        Sezione("Collegamento")
        Riquadro {
            Text("Indirizzo: ${repository.settings.url}")
            repository.settings.certificate?.let {
                Text("Parla solo con chi ha questo certificato:", style = MaterialTheme.typography.bodyMedium)
                Text(it, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
            }
            Row {
                TextButton(onClick = {
                    repository.disconnect()
                    configured = false
                    note = "Chiave cancellata da questo telefono."
                }) { Text("Scollega e cancella la chiave") }
            }
        }
    }

    companion object {
        private const val PERCORSO = "percorso"

        fun intent(context: Context, directory: File): Intent =
            Intent(context, CollegaActivity::class.java).putExtra(PERCORSO, directory.path)
    }
}
