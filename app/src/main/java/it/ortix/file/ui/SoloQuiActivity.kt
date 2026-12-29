package it.ortix.file.ui

import android.text.format.Formatter
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import it.ortix.file.cestino.Cestino
import it.ortix.file.sync.FileSync
import it.ortix.file.sync.RepositorySync
import it.ortix.file.sync.SyncState
import it.ortix.file.sync.SyncthingException
import it.ortix.file.sync.limiteConferma
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** Controlla uno per uno i file delle cartelle sincronizzate e mostra quelli senza copie. */
class SoloQuiActivity : Schermata() {
    @Composable
    override fun Contenuto() {
        val scope = rememberCoroutineScope()
        val found = remember { mutableStateListOf<Pair<File, FileSync>>() }
        var job by remember { mutableStateOf<Job?>(null) }
        var checked by remember { mutableIntStateOf(0) }
        var unknown by remember { mutableIntStateOf(0) }
        var total by remember { mutableIntStateOf(0) }
        var message by remember { mutableStateOf<String?>(null) }
        var doubtful by remember { mutableStateOf<String?>(null) }
        var outside by remember { mutableStateOf<List<File>>(emptyList()) }

        fun start() {
            found.clear(); checked = 0; unknown = 0; total = 0; message = null
            job = scope.launch {
                try {
                    val snapshot = repository.currentSnapshot()
                    doubtful = snapshot.doubtfulVersion
                    val roots = snapshot.folders.map { File(RepositorySync.folderPath(it)) }
                    outside = withContext(Dispatchers.IO) { topLevelOutside(roots) }
                    val files = withContext(Dispatchers.IO) {
                        roots.flatMap { root ->
                            root.walkTopDown()
                                .onEnter { it.name !in SKIPPED }
                                .filter { it.isFile && !it.name.startsWith(".syncthing.") && it.name != ".stignore" }
                                .toList()
                        }.distinctBy { it.path }
                    }
                    total = files.size
                    for (chunk in files.chunked(60)) {
                        val results = coroutineScope {
                            chunk.map { file ->
                                async {
                                    file to repository.sync(file, false, file.length(), file.lastModified())
                                }
                            }.awaitAll()
                        }
                        found += results.filter { it.second.hasNoCopy }
                        unknown += results.count {
                            it.second.state == SyncState.UNKNOWN ||
                                it.second.state == SyncState.UNREACHABLE
                        }
                        checked += chunk.size
                    }
                } catch (e: SyncthingException) {
                    message = e.problema.testo
                } finally {
                    job = null
                }
            }
        }

        Pagina("Solo su questo telefono", ::finish) { padding ->
            LazyColumn(Modifier.padding(padding), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                item {
                    Riquadro(Modifier.padding(horizontal = 16.dp)) {
                        Text(
                            "Controlla ogni file delle cartelle di Syncthing e mostra quelli che " +
                                "nessun altro dispositivo risulta avere. Con molte migliaia di file " +
                                "può servire qualche minuto."
                        )
                        if (job != null) {
                            LinearProgressIndicator(
                                progress = { if (total > 0) checked.toFloat() / total else 0f },
                                modifier = Modifier.fillMaxWidth()
                            )
                            OutlinedButton(onClick = { job?.cancel() }) { Text("Ferma") }
                        } else {
                            Button(onClick = { start() }) { Text("Avvia il controllo") }
                        }
                        message?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                        if (total > 0) {
                            Text(
                                "Controllati $checked di $total. Senza copie: ${found.size}. " +
                                    "Stato sconosciuto: $unknown."
                            )
                            if (doubtful != null) {
                                Text(
                                    "L'elenco può essere incompleto. " + limiteConferma(doubtful),
                                    color = MaterialTheme.colorScheme.error
                                )
                            }
                        }
                    }
                }
                if (outside.isNotEmpty()) {
                    item {
                        Riquadro(Modifier.padding(16.dp)) {
                            Text(
                                "Fuori da Syncthing, quindi senza copie",
                                style = MaterialTheme.typography.titleMedium
                            )
                            Text(outside.joinToString { it.name })
                        }
                    }
                }
                items(found, key = { it.first.path }) { (file, sync) ->
                    val look = sync.aspetto()
                    Riga(
                        look.icon, file.name,
                        look.text + " · " + Formatter.formatShortFileSize(this@SoloQuiActivity, file.length()) +
                            "\n" + file.parent,
                        Color(look.tint.color(isDark)),
                        onClick = { startActivity(DettaglioActivity.intent(this@SoloQuiActivity, file)) }
                    )
                }
            }
        }
    }

    /** Cartelle di primo livello con contenuto, che non toccano nessuna cartella di Syncthing. */
    private fun topLevelOutside(roots: List<File>): List<File> =
        volumi(this).flatMap { it.root.listFiles().orEmpty().toList() }
            .filter { it.isDirectory && !it.name.startsWith(".") && it.name != "Android" }
            .filter { dir ->
                roots.none { it.path == dir.path || it.path.startsWith(dir.path + "/") || dir.path.startsWith(it.path + "/") }
            }
            .filter { !it.list().isNullOrEmpty() }.sortedBy { it.name.lowercase() }

    private companion object {
        val SKIPPED = setOf(".stfolder", ".stversions", Cestino.DIRECTORY_NAME)
    }
}
