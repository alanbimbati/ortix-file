package it.ortix.file.ui

import android.text.format.Formatter
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import it.ortix.file.cestino.Cestino
import it.ortix.file.cestino.VoceCestino
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.zhanghai.android.files.R
import java.io.File
import java.io.IOException

class CestinoActivity : Schermata() {
    @Composable
    override fun Contenuto() {
        val scope = rememberCoroutineScope()
        var changes by remember { mutableIntStateOf(0) }
        var toDelete by remember { mutableStateOf<List<VoceCestino>>(emptyList()) }
        val items by produceState<List<VoceCestino>?>(null, changes) {
            value = withContext(Dispatchers.IO) {
                Cestino.list(volumi(this@CestinoActivity).map { it.root })
            }
        }
        val version by repository.version.collectAsState()
        val synced by produceState<String?>(null, version) {
            value = volumi(this@CestinoActivity)
                .firstNotNullOfOrNull { repository.folderSyncingTrash(it.root) }?.name
        }
        fun run(success: String, block: () -> Unit) {
            scope.launch {
                val error = withContext(Dispatchers.IO) {
                    try { block(); null } catch (e: IOException) { e.message ?: "Non riuscito" }
                }
                avviso(error ?: success)
                changes++
            }
        }
        val list = items.orEmpty()
        Pagina("Cestino", ::finish, actions = {
            if (list.isNotEmpty()) TextButton(onClick = { toDelete = list }) { Text("Svuota") }
        }) { padding ->
            LazyColumn(Modifier.padding(padding)) {
                item {
                    Text(
                        if (items != null && list.isEmpty()) "Il cestino è vuoto."
                        else "Il cestino non si svuota da solo. Ripristinare un file sincronizzato " +
                            "lo rimanda anche agli altri dispositivi.",
                        Modifier.padding(16.dp)
                    )
                }
                synced?.let {
                    item {
                        Riquadro(Modifier.padding(horizontal = 16.dp)) {
                            Text(DialogoElimina.syncedTrashWarning(it))
                        }
                    }
                }
                items(list, key = { it.directory.path }) { item ->
                    Riga(
                        if (item.content.isDirectory) R.drawable.directory_icon_white_24dp
                        else R.drawable.document_icon_white_24dp,
                        item.content.name,
                        "Da ${File(item.originalPath).parent ?: "posizione sconosciuta"}\n" +
                            data(item.deletedAtMillis) +
                            if (item.content.isFile) {
                                " · " + Formatter.formatShortFileSize(this@CestinoActivity, item.content.length())
                            } else {
                                ""
                            }
                    ) {
                        Row {
                            TextButton(onClick = { run("Ripristinato") { Cestino.restore(item) } }) {
                                Text("Ripristina")
                            }
                            TextButton(onClick = { toDelete = listOf(item) }) { Text("Elimina") }
                        }
                    }
                }
            }
        }
        if (toDelete.isNotEmpty()) {
            val selected = toDelete
            AlertDialog(
                onDismissRequest = { toDelete = emptyList() },
                title = { Text("Eliminare per sempre?") },
                text = {
                    Text(
                        if (selected.size == 1) "«${selected[0].content.name}» non si potrà recuperare."
                        else "${selected.size} elementi non si potranno recuperare."
                    )
                },
                confirmButton = {
                    TextButton(onClick = {
                        toDelete = emptyList()
                        run("Eliminato") { selected.forEach { Cestino.deleteForever(it) } }
                    }) { Text("Elimina") }
                },
                dismissButton = {
                    TextButton(onClick = { toDelete = emptyList() }) { Text("Annulla") }
                }
            )
        }
    }
}
