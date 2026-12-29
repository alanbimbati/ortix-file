package it.ortix.file.ui

import android.content.Context
import android.content.Intent
import android.os.Environment
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import it.ortix.file.centro.Centro
import it.ortix.file.centro.Osservatore
import it.ortix.file.centro.Sovrapposizione
import it.ortix.file.centro.Strada
import it.ortix.file.motore.Fase
import it.ortix.file.motore.Motore
import it.ortix.file.motore.Piano
import it.ortix.file.sync.DispositivoInAttesa
import it.ortix.file.sync.RepositorySync
import it.ortix.file.sync.StDevice
import it.ortix.file.sync.StFolder
import it.ortix.file.sync.StSnapshot
import it.ortix.file.sync.SyncthingException
import kotlinx.coroutines.launch
import me.zhanghai.android.files.R
import java.io.File
import java.io.IOException

/** Con che cosa si parla e quali cartelle ha ciascuno. Null se adesso non si può leggere. */
@Composable
private fun Schermata.fotografia(changes: Int): StSnapshot? {
    val version by RepositorySync.get(this).version.collectAsState()
    val engine by Motore.stato.collectAsState()
    val snapshot by produceState<StSnapshot?>(null, version, engine, changes) {
        val off = Centro(this@fotografia).strada == Strada.INTERNA && engine.fase != Fase.ACCESO
        value = if (!RepositorySync.get(this@fotografia).isConfigured || off) null
        else try { RepositorySync.get(this@fotografia).currentSnapshot() } catch (e: SyncthingException) { null }
    }
    return snapshot
}

private fun percorso(folder: StFolder) = breve(RepositorySync.folderPath(folder))

private fun Context.stato(snapshot: StSnapshot, device: StDevice): String = when {
    device.paused -> "In pausa"
    device.id in snapshot.connected -> "Collegato adesso"
    else -> snapshot.lastSeen[device.id]?.let { "Visto: ${data(it)}" } ?: "Mai collegato: accettalo anche di là"
}

private fun StSnapshot.cartelle(device: String): List<StFolder> =
    folders.filter { device in it.deviceIds }.sortedBy { it.name.lowercase() }

/** Tutti i dispositivi con le cartelle esatte di ciascuno, e il modo di aggiungerne uno. */
@Composable
fun Schermata.Dispositivi(changes: Int) {
    val snapshot = fotografia(changes)
    val scan = rememberLauncherForActivityResult(QrActivity.Leggi()) { result ->
        result?.let { device ->
            lifecycleScope.launch {
                try {
                    Centro(this@Dispositivi).applica(Piano(listOf(device), emptyList()))
                    RepositorySync.get(this@Dispositivi).invalidate()
                    avviso("Aggiunto. Accettalo anche sull'altro dispositivo.")
                } catch (e: IOException) {
                    avviso("Non riuscito: ${e.message}")
                }
            }
        }
    }
    Column {
        Sezione("Dispositivi")
        Gruppo {
            if (snapshot == null) {
                Text(
                    "Con la sincronizzazione accesa qui compaiono i dispositivi e le loro cartelle.",
                    Modifier.padding(16.dp)
                )
            }
            snapshot?.devices?.values.orEmpty().filter { it.id != snapshot?.myId }.forEach { device ->
                val folders = snapshot!!.cartelle(device.id)
                Riga(
                    R.drawable.ortix_telefono, device.name,
                    stato(snapshot, device) + "\n" + if (folders.isEmpty()) "Nessuna cartella"
                    else folders.joinToString("\n") { percorso(it) },
                    onClick = { startActivity(DispositivoActivity.intent(this@Dispositivi, device.id)) },
                    trailing = { Freccia() }
                )
            }
            // Senza niente da leggere non si aggiunge: accenderebbe un motore che nessuno ha scelto.
            if (snapshot != null) {
                TextButton(onClick = { scan.launch(Unit) }) { Text("Aggiungi dispositivo") }
            }
            TextButton(onClick = { startActivity(QrActivity.mio(this@Dispositivi)) }) { Text("Il mio codice") }
        }
    }
}

/** Un dispositivo: le sue cartelle, da aggiungere o togliere una alla volta, sempre con conferma. */
class DispositivoActivity : Schermata() {
    private val centro by lazy { Centro(this) }
    private var changes by mutableIntStateOf(0)
    private var question by mutableStateOf<Conferma?>(null)
    private var busy by mutableStateOf(false)

    override fun onResume() {
        super.onResume()
        changes++
    }

    private fun esegui(done: String, block: suspend () -> Unit) {
        if (busy) return
        busy = true
        lifecycleScope.launch {
            try {
                block()
                avviso(done)
            } catch (e: IOException) {
                avviso((e as? SyncthingException)?.problema?.testo ?: "Non riuscito: ${e.message}")
            }
            repository.invalidate()
            changes++
            busy = false
        }
    }

    @Composable
    override fun Contenuto() {
        val id = intent.getStringExtra(ID).orEmpty()
        val snapshot = fotografia(changes)
        val device = snapshot?.devices?.get(id)
        var renaming by remember { mutableStateOf(false) }
        // Le principali non ancora condivise con nessuno.
        @Suppress("DEPRECATION")
        val nuove by produceState(emptyList<Pair<Voce, File>>(), snapshot) {
            value = listOf(Voce.FOTO, Voce.MUSICA, Voce.DOCUMENTI, Voce.VIDEO)
                .map { it to Environment.getExternalStoragePublicDirectory(it.cartelle.single().first) }
                .filter { (_, directory) ->
                    directory.isDirectory && centro.condivisione(directory).let {
                        it.id == null && it.rapporto == Sovrapposizione.Nessuna
                    }
                }
        }
        Pagina(device?.name ?: "Dispositivo", ::finish) { padding ->
            LazyColumn(
                Modifier.padding(padding).padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (snapshot == null || device == null) {
                    item { Text("Adesso non riesco a leggere questo dispositivo: accendi la sincronizzazione.") }
                    return@LazyColumn
                }
                val mine = snapshot.cartelle(id)
                item {
                    Riquadro {
                        Text(stato(snapshot, device))
                        Text("Codice che comincia con ${id.take(7)}", style = MaterialTheme.typography.bodyMedium)
                    }
                }
                item {
                    Sezione("Cartelle condivise con ${device.name}")
                    Gruppo {
                        if (mine.isEmpty()) Text("Nessuna", Modifier.padding(16.dp))
                        mine.forEach { folder ->
                            val directory = File(RepositorySync.folderPath(folder))
                            val state by produceState("…", snapshot) { value = centro.codice(directory).second }
                            val last = folder.deviceIds.none { it != id && it != snapshot.myId }
                            Riga(R.drawable.directory_icon_white_24dp, percorso(folder), state, trailing = {
                                TextButton(enabled = !busy, onClick = {
                                    question = Conferma(
                                        "Togliere «${folder.name}» a ${device.name}?",
                                        "I file restano qui e sull'altro dispositivo, ma non si aggiornano più." +
                                            if (last) " È l'unico: la cartella non sarà più condivisa." else "",
                                        "Togli"
                                    ) {
                                        esegui("Cartella tolta") {
                                            repository.commands { it.unshare(folder.id, id, snapshot.myId) }
                                            Osservatore.segnala(this@DispositivoActivity)
                                        }
                                    }
                                }) { Text("Togli") }
                            })
                        }
                    }
                }
                val others = snapshot.folders.filter { id !in it.deviceIds }
                    .map { it.name to File(RepositorySync.folderPath(it)) }
                val available = others + nuove.map { (voce, directory) ->
                    "${voce.titolo} di ${Motore.nomeTelefono(this@DispositivoActivity)}" to directory
                }
                if (available.isNotEmpty()) item {
                    Sezione("Aggiungi una cartella")
                    Gruppo {
                        available.forEach { (name, directory) ->
                            val shown = breve(directory)
                            Riga(R.drawable.directory_icon_white_24dp, shown, onClick = {
                                question = Conferma(
                                    "Condividere «$shown» con ${device.name}?",
                                    "Resterà uguale sui due dispositivi: quello che elimini qui sparisce anche di là.",
                                    "Condividi"
                                ) {
                                    esegui("Condivisa. Accettala anche sull'altro dispositivo.") {
                                        val soloInvio = Voce.entries.any { voce ->
                                            voce.soloInvio && voce.cartelle.any {
                                                Environment.getExternalStoragePublicDirectory(it.first) == directory
                                            }
                                        }
                                        centro.condividi(
                                            centro.condivisione(directory), name, soloInvio,
                                            listOf(DispositivoInAttesa(id, device.name))
                                        )
                                    }
                                }
                            })
                        }
                    }
                }
                item {
                    OutlinedButton(onClick = { renaming = true }, Modifier.fillMaxWidth()) {
                        Text("Rinomina o togli dispositivo")
                    }
                }
            }
        }
        DialogoConferma(question) { question = null }
        if (renaming && device != null) {
            var name by remember { mutableStateOf(device.name) }
            AlertDialog(
                onDismissRequest = { renaming = false }, title = { Text("Dispositivo") },
                text = { OutlinedTextField(name, { name = it.take(40) }, label = { Text("Nome") }, singleLine = true) },
                confirmButton = {
                    TextButton(onClick = {
                        renaming = false
                        esegui("Salvato") { repository.commands { it.rename(id, name.trim()) } }
                    }, enabled = name.isNotBlank()) { Text("Salva") }
                },
                dismissButton = {
                    TextButton(onClick = {
                        renaming = false
                        question = Conferma(
                            "Togliere ${device.name}?",
                            "Non riceverà più niente da questo telefono. I file che ha già restano lì.", "Togli"
                        ) {
                            esegui("Tolto") {
                                repository.commands { it.removeDevice(id) }
                                finish()
                            }
                        }
                    }) { Text("Togli") }
                }
            )
        }
    }

    companion object {
        private const val ID = "id"

        fun intent(context: Context, id: String): Intent =
            Intent(context, DispositivoActivity::class.java).putExtra(ID, id)
    }
}
