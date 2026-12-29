package it.ortix.file.ui

import android.content.Context
import android.content.Intent
import android.text.format.Formatter
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import it.ortix.file.centro.Centro
import it.ortix.file.centro.Strada
import it.ortix.file.sync.DeviceState
import it.ortix.file.sync.DeviceStatus
import it.ortix.file.sync.FileSync
import it.ortix.file.sync.SyncState
import it.ortix.file.sync.limiteConferma
import kotlinx.coroutines.delay
import java.io.File

/** Con chi è sincronizzato un file, e quanto ci si può fidare. */
class DettaglioActivity : Schermata() {
    @Composable
    override fun Contenuto() {
        val file = remember { File(intent.getStringExtra("percorso")!!) }
        val version by repository.version.collectAsState()
        val sync by produceState<FileSync?>(null, version) {
            while (true) {
                value = repository.sync(
                    file, file.isDirectory, file.length(), file.lastModified(), detail = true
                )
                // Solo mentre qualcosa si muove, per aggiornare la percentuale.
                if (value?.devices?.none { it.state == DeviceState.RECEIVING } != false) break
                delay(3_000)
            }
        }
        Pagina("Sincronizzazione", ::finish) { padding ->
            val current = sync
            LazyColumn(
                Modifier.padding(padding).padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item {
                    Text(file.name, style = MaterialTheme.typography.titleLarge)
                    Text(
                        listOfNotNull(
                            file.parent,
                            if (file.isFile) {
                                Formatter.formatShortFileSize(this@DettaglioActivity, file.length())
                            } else {
                                null
                            }
                        ).joinToString(" · "),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (current == null) {
                    item { Text("Controllo…") }
                    return@LazyColumn
                }
                item { Riassunto(current) }
                item { Azioni(file, current) }
                if (current.state == SyncState.CONFLICT) {
                    item {
                        OutlinedButton(onClick = { vai<ConflittiActivity>() }) {
                            Text("Risolvi il conflitto")
                        }
                    }
                }
                if (current.devices.isNotEmpty()) {
                    item {
                        Text(
                            "Altri dispositivi di «${current.folder?.name}»",
                            style = MaterialTheme.typography.titleMedium
                        )
                    }
                    items(current.devices, key = { it.device.id }) { Dispositivo(it, current) }
                }
                if (current.folder != null && current.devices.isNotEmpty() &&
                    current.state != SyncState.IGNORED
                ) {
                    item { Protezione(current) }
                }
            }
        }
    }

    @Composable
    private fun Riassunto(sync: FileSync) {
        val look = sync.aspetto()
        Riquadro {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Icon(
                    painterResource(look.icon), null, Modifier.size(36.dp),
                    Color(look.tint.color(isDark))
                )
                Text(look.text, style = MaterialTheme.typography.titleMedium)
            }
            if (sync.devices.isNotEmpty()) BarraDispositivi(sync)
            sync.reason?.let { Text(it) }
            if (sync.state == SyncState.COPIED) {
                Text(limiteConferma(sync.doubtfulVersion))
            }
            if (sync.directory && sync.isDoubtful) {
                Text(LEGENDA_DA_CONTROLLARE)
                // Negli altri due stati il limite è già nella spiegazione qui sopra.
                if (sync.state != SyncState.FOLDER_ALIGNED && sync.state != SyncState.LINKED) {
                    Text(limiteConferma(sync.doubtfulVersion))
                }
            }
            if (sync.state == SyncState.OUTSIDE && !sync.directory) {
                Text("Per averne una copia, mettilo in una cartella condivisa con Syncthing.")
            }
        }
    }

    /** Che cosa si può fare quando manca una conferma. */
    @Composable
    private fun Azioni(file: File, sync: FileSync) {
        val directory = if (sync.directory) file else file.parentFile
        when (sync.state) {
            SyncState.LINKED -> if (!repository.isConfigured) {
                Button(onClick = { vai<CollegaActivity>() }) { Text("Vedi su quali dispositivi") }
            }
            SyncState.UNREACHABLE -> FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (Centro(this@DettaglioActivity).strada == Strada.INTERNA) {
                    Button(onClick = { vai<CentroActivity>() }) { Text("Vedi la sincronizzazione") }
                } else {
                    Button(onClick = { AppSyncthing.openOrFind(this@DettaglioActivity) }) {
                        Text("Apri l'app esterna")
                    }
                }
                OutlinedButton(onClick = { repository.invalidate() }) { Text("Ricontrolla") }
            }
            SyncState.OUTSIDE -> if (directory != null && !sync.containsLinked) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = {
                        startActivity(CollegaActivity.intent(this@DettaglioActivity, directory))
                    }) { Text("Come collegarla") }
                    OutlinedButton(onClick = { copiaPercorso(directory) }) {
                        Text("Copia il percorso")
                    }
                }
            }
            else -> {}
        }
    }

    @Composable
    private fun Dispositivo(status: DeviceStatus, sync: FileSync) {
        val (tint, _) = status.segmento(sync)
        Riquadro {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    status.device.name, Modifier.weight(1f),
                    style = MaterialTheme.typography.titleMedium
                )
                status.percent?.takeIf { !sync.isDoubtful || it < 100 }?.let {
                    Text("$it%", style = MaterialTheme.typography.titleMedium)
                }
            }
            Text(
                status.testo(sync),
                color = if (tint == Tinta.TENUE) MaterialTheme.colorScheme.onSurfaceVariant
                else Color(tint.color(isDark))
            )
            status.confirmedAtMillis?.let {
                Text(
                    if (status.state == DeviceState.HAD_LAST_TIME) {
                        "Confermato l'ultima volta: ${data(it)}"
                    } else {
                        "Ultima conferma: ${data(it)}. Potrebbe riguardare una versione precedente."
                    },
                    style = MaterialTheme.typography.bodyMedium
                )
            }
            Text(
                when {
                    status.connected -> "Collegato adesso"
                    status.lastSeenMillis != null ->
                        "Non collegato. Visto l'ultima volta: ${data(status.lastSeenMillis)}"
                    else -> "Mai visto da questo telefono"
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }

    @Composable
    private fun Protezione(sync: FileSync) {
        val folder = sync.folder!!
        var changes by remember { mutableIntStateOf(0) }
        val settings = repository.settings
        val declared = remember(changes, sync) {
            sync.devices.filter { settings.isDeclaredProtected(folder.id, it.device.id) }
        }
        val protectedCopy = declared.any {
            it.state == DeviceState.HAS_NOW || it.state == DeviceState.HAD_LAST_TIME
        }
        Riquadro {
            Text(
                if (protectedCopy) "Copia protetta, da quanto hai indicato"
                else "Copia sincronizzata, non backup",
                style = MaterialTheme.typography.titleMedium
            )
            Text(
                "Se cancelli o rovini questo file, Syncthing ripete la stessa cosa sugli altri " +
                    "dispositivi, anche su quelli di sola ricezione. Si salva solo chi conserva " +
                    "le versioni vecchie."
            )
            Text(
                "Syncthing non dice a questo telefono se gli altri le conservano. Controllalo sul " +
                    "dispositivo, in Cartella → Modifica → Controllo versione dei file, poi segnalo qui."
            )
            HorizontalDivider()
            for (status in sync.devices) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("${status.device.name} conserva le versioni vecchie", Modifier.weight(1f))
                    Switch(
                        checked = status in declared,
                        onCheckedChange = {
                            settings.declareProtected(folder.id, status.device.id, it)
                            changes++
                        }
                    )
                }
            }
            HorizontalDivider()
            Text(
                if (folder.versioning.isEmpty()) {
                    "Su questo telefono le versioni vecchie non vengono conservate."
                } else {
                    "Su questo telefono, se un altro dispositivo cambia o cancella il file, la " +
                        "versione vecchia resta in .stversions (tipo ${folder.versioning})."
                },
                style = MaterialTheme.typography.bodyMedium
            )
        }
    }

    companion object {
        fun intent(context: Context, file: File): Intent =
            Intent(context, DettaglioActivity::class.java).putExtra("percorso", file.path)
    }
}
