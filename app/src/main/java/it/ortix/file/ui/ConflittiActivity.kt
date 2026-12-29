package it.ortix.file.ui

import android.text.format.Formatter
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import it.ortix.file.centro.AppOrtix
import it.ortix.file.centro.Centro
import it.ortix.file.sync.Confronto
import it.ortix.file.sync.Consiglio
import it.ortix.file.sync.RepositorySync
import it.ortix.file.sync.RigaConfronto
import it.ortix.file.sync.Scelta
import it.ortix.file.sync.StSnapshot
import it.ortix.file.sync.SyncthingException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

/** Tutti i conflitti in un elenco: confronto, un consiglio, e sempre il modo di tornare indietro. */
class ConflittiActivity : Schermata() {
    private class Dati(val conflicts: List<Conflitto>, val snapshot: StSnapshot?, val apps: Map<File, AppOrtix>)
    private class Esame(
        val advice: Consiglio, val lines: List<RigaConfronto>?, val current: ImageBitmap?, val other: ImageBitmap?
    )

    private var changes by mutableIntStateOf(0)
    private var question by mutableStateOf<Conferma?>(null)
    private var undo by mutableStateOf<Conflitto.Annullo?>(null)

    @Composable
    override fun Contenuto() {
        val data by produceState<Dati?>(null, changes) { value = withContext(Dispatchers.IO) { leggi() } }
        Pagina("Conflitti", ::finish) { padding ->
            LazyColumn(
                Modifier.padding(padding).padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                undo?.let { last ->
                    item {
                        Riquadro {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("Fatto.", Modifier.weight(1f))
                                TextButton(onClick = {
                                    undo = null
                                    prova("Tutto come prima") { last.annulla(); null }
                                }) { Text("Annulla") }
                            }
                        }
                    }
                }
                val current = data
                item {
                    Text(
                        when {
                            current == null -> "Cerco nelle cartelle sincronizzate…"
                            current.conflicts.isEmpty() -> "Nessun conflitto trovato."
                            else -> "Due dispositivi hanno cambiato lo stesso file. Scegli quale tenere: quello " +
                                "scartato va nel cestino di questo telefono."
                        }
                    )
                }
                if (current != null) {
                    items(current.conflicts, key = { it.copy.path }) { Scheda(it, current) }
                }
            }
        }
        DialogoConferma(question) { question = null }
    }

    private suspend fun leggi(): Dati {
        val snapshot = try {
            if (repository.isConfigured) repository.currentSnapshot() else null
        } catch (e: SyncthingException) {
            repository.settings.lastSnapshot
        }
        val assigned = Centro(this).assegnazioni.tutte()
        val apps = AppOrtix.installate(this)
            .mapNotNull { app -> assigned[app.pacchetto]?.let { it to app } }.toMap()
        val conflicts = (repository.linkedRoots(volumi(this).map { it.root }) + assigned.values)
            .flatMap { Conflitto.find(it) }.distinctBy { it.copy.path }
        return Dati(conflicts, snapshot, apps)
    }

    private fun prova(done: String?, action: () -> Conflitto.Annullo?) {
        lifecycleScope.launch {
            try {
                undo = withContext(Dispatchers.IO) { action() }
                done?.let { avviso(it) }
            } catch (e: IOException) {
                avviso(e.message ?: "Non riuscito")
            }
            changes++
        }
    }

    private fun esamina(conflict: Conflitto): Esame {
        val (copy, original) = conflict
        val same = original.exists() && original.length() == copy.length() && uguali(original, copy)
        val small = original.length() <= MAX_TEXT && copy.length() <= MAX_TEXT
        val lines = if (same || !original.exists() || !small) null else try {
            val current = Confronto.testo(original.readBytes())
            val other = Confronto.testo(copy.readBytes())
            if (current != null && other != null) Confronto.righe(current, other) else null
        } catch (e: IOException) {
            null
        }
        return Esame(
            Confronto.consiglia(original.exists(), same, lines, original.lastModified(), copy.lastModified()),
            lines, if (lines == null) miniatura(original) else null, if (lines == null) miniatura(copy) else null
        )
    }

    private fun uguali(first: File, second: File): Boolean = try {
        first.inputStream().buffered().use { a ->
            second.inputStream().buffered().use { b ->
                var equal = true
                while (equal) {
                    val byte = a.read()
                    equal = byte == b.read()
                    if (byte < 0) break
                }
                equal
            }
        }
    } catch (e: IOException) {
        false
    }

    private fun miniatura(file: File): ImageBitmap? {
        val options = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
        android.graphics.BitmapFactory.decodeFile(file.path, options)
        if (options.outWidth <= 0) return null
        options.inSampleSize = (maxOf(options.outWidth, options.outHeight) / 512).coerceAtLeast(1)
        options.inJustDecodeBounds = false
        return android.graphics.BitmapFactory.decodeFile(file.path, options)?.asImageBitmap()
    }

    @Composable
    private fun Scheda(conflict: Conflitto, data: Dati) {
        val device = data.snapshot?.devices?.values
            ?.firstOrNull { it.id.startsWith(conflict.info.device) }?.name ?: "un altro dispositivo"
        val owner = data.apps.entries.firstOrNull { conflict.copy.path.startsWith(it.key.path + "/") }?.value
        var here by remember { mutableStateOf(false) }
        Riquadro {
            Text(conflict.original.name, style = MaterialTheme.typography.titleMedium)
            Text(conflict.original.parent.orEmpty(), style = MaterialTheme.typography.bodySmall)
            Text(
                "Versione attuale: " +
                    if (conflict.original.exists()) describe(conflict.original) else "non c'è più"
            )
            Text("Altra versione, cambiata da $device: ${describe(conflict.copy)}")
            if (owner != null && !here) {
                // Solo l'app che ha scritto il file sa unire bene le due versioni.
                Text("È un file di ${owner.nome}: aprila, sa confrontare le due versioni meglio di qui.")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    packageManager.getLaunchIntentForPackage(owner.pacchetto)?.let { intent ->
                        Button(onClick = { startActivity(intent) }) { Text("Apri ${owner.nome}") }
                    }
                    TextButton(onClick = { here = true }) { Text("Scegli qui lo stesso") }
                }
            } else {
                Scelte(conflict, data)
            }
        }
    }

    @Composable
    private fun Scelte(conflict: Conflitto, data: Dati) {
        val exam by produceState<Esame?>(null, conflict) { value = withContext(Dispatchers.IO) { esamina(conflict) } }
        var compare by remember { mutableStateOf(false) }
        val others = data.snapshot?.let { s ->
            s.folders.firstOrNull { conflict.copy.path.startsWith(RepositorySync.folderPath(it) + "/") }
                ?.let { s.others(it) }
        }.orEmpty().joinToString { it.name }
        val spread = if (others.isEmpty()) "" else " La scelta vale anche per: $others."
        val advice = exam?.advice
        if (advice != null) {
            Text(
                "Consiglio: " + when (advice.scelta) {
                    Scelta.ATTUALE -> "tieni l'attuale. "
                    Scelta.ALTRA -> "tieni l'altra. "
                    Scelta.ENTRAMBE -> "tieni entrambe. "
                } + advice.motivo,
                style = MaterialTheme.typography.titleSmall
            )
        }
        val current = exam?.current
        val other = exam?.other
        if (current != null && other != null) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Column(Modifier.weight(1f)) { Foto(current, "Attuale") { apriFile(conflict.original) } }
                Column(Modifier.weight(1f)) { Foto(other, "Altra") { apriFile(conflict.copy) } }
            }
        }
        exam?.lines?.let { lines ->
            TextButton(onClick = { compare = !compare }) { Text(if (compare) "Nascondi le differenze" else "Vedi le differenze") }
            if (compare) Differenze(lines)
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (conflict.original.exists()) {
                TextButton(onClick = { apriFile(conflict.original) }) { Text("Apri l'attuale") }
            }
            TextButton(onClick = { apriFile(conflict.copy) }) { Text("Apri l'altra") }
            if (conflict.original.exists()) {
                Tasto("Tieni l'attuale", advice?.scelta == Scelta.ATTUALE) {
                    ask("Tieni la versione attuale. L'altra va nel cestino.$spread") { conflict.keepOriginal() }
                }
            }
            Tasto("Tieni l'altra", advice?.scelta == Scelta.ALTRA) {
                ask("Tieni l'altra versione. Quella attuale va nel cestino.$spread") { conflict.keepCopy() }
            }
            Tasto("Tieni entrambe", advice?.scelta == Scelta.ENTRAMBE) {
                ask("Tieni entrambe: l'altra versione prende un nome normale.$spread") { conflict.keepBoth() }
            }
        }
    }

    private fun ask(text: String, action: () -> Conflitto.Annullo) {
        question = Conferma("Confermi?", text, "Conferma") { prova(null, action) }
    }

    @Composable
    private fun Tasto(text: String, suggested: Boolean, onClick: () -> Unit) =
        if (suggested) Button(onClick) { Text(text) } else OutlinedButton(onClick) { Text(text) }

    @Composable
    private fun Foto(image: ImageBitmap, label: String, open: () -> Unit) {
        Image(image, label, Modifier.fillMaxWidth().aspectRatio(1f), contentScale = ContentScale.Fit)
        TextButton(onClick = open) { Text(label) }
    }

    /** Solo le righe diverse, con il segno: il colore da solo non basta. */
    @Composable
    private fun Differenze(lines: List<RigaConfronto>) = Column(Modifier.horizontalScroll(rememberScrollState())) {
        val different = lines.filter { it.segno != ' ' }
        different.take(MAX_SHOWN).forEach {
            Text(
                (if (it.segno == '-') "attuale  " else "altra    ") + it.testo,
                Modifier.background(
                    if (it.segno == '-') MaterialTheme.colorScheme.surfaceVariant
                    else MaterialTheme.colorScheme.secondaryContainer
                ).padding(horizontal = 4.dp),
                fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall, softWrap = false
            )
        }
        if (different.size > MAX_SHOWN) Text("e altre ${different.size - MAX_SHOWN} righe")
    }

    private fun describe(file: File): String =
        "${Formatter.formatFileSize(this, file.length())}, ${data(file.lastModified())}"

    private companion object {
        const val MAX_TEXT = 1_000_000L
        const val MAX_SHOWN = 40
    }
}
