package it.ortix.file.scanner

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import it.ortix.file.ui.Pagina
import it.ortix.file.ui.Sezione
import it.ortix.file.ui.avviso
import java8.nio.file.Paths
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import me.zhanghai.android.files.R
import me.zhanghai.android.files.filelist.FileListActivity
import me.zhanghai.android.files.provider.linux.isLinuxPath
import java.io.File

@Composable
fun ScannerActivity.PassoSalva(back: () -> Unit) {
    val session = model.sessione
    val work = model.lavoro
    val free = work == null
    val folder = File(session.cartella!!)
    val typed = session.nome.orEmpty()
    val name = NomeScansione.pulito(typed, session.formato)
    val error = NomeScansione.errore(name)
    val pages = session.pagine.size
    val final by produceState<Pair<Int, List<String>>?>(null, name, session.formato, folder, error) {
        value = if (error != null) null else withContext(Dispatchers.IO) {
            NomeScansione.liberi(folder, name, session.formato, pages)
        }
    }
    val warning by produceState<String?>(null, folder, final) {
        final?.let { value = avvisoSincronizzazione(folder, it.second.first()) }
    }
    val picker = rememberLauncherForActivityResult(FileListActivity.OpenDirectoryContract()) { path ->
        if (path != null) {
            if (path.isLinuxPath && path.toFile().canWrite()) model.cartella(path.toString())
            else avviso(getString(R.string.scanner_cartella_non_scrivibile))
        }
    }
    Pagina(
        stringResource(R.string.scanner_salva_titolo), back,
        backLabel = stringResource(R.string.scanner_indietro), home = false
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            Column(
                Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp),
                Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    typed, model::nome, Modifier.fillMaxWidth(), enabled = free, singleLine = true,
                    label = { Text(stringResource(R.string.scanner_campo_nome)) },
                    isError = error != null,
                    keyboardOptions = KeyboardOptions(KeyboardCapitalization.Sentences),
                    supportingText = {
                        Text(
                            when (error) {
                                NomeScansione.Errore.VUOTO -> stringResource(R.string.scanner_nome_vuoto)
                                NomeScansione.Errore.CARATTERI ->
                                    stringResource(R.string.scanner_nome_caratteri, NomeScansione.VIETATI)
                                NomeScansione.Errore.NASCOSTO -> stringResource(R.string.scanner_nome_nascosto)
                                NomeScansione.Errore.LUNGO -> stringResource(R.string.scanner_nome_lungo)
                                null -> final?.let { (attempt, names) ->
                                    when {
                                        attempt > 1 -> stringResource(R.string.scanner_nome_occupato, names.first())
                                        names.size > 1 ->
                                            stringResource(R.string.scanner_nome_finali, names.first(), names.last())
                                        else -> stringResource(R.string.scanner_nome_finale, names.first())
                                    }
                                }.orEmpty()
                            }
                        )
                    }
                )
                Sezione(stringResource(R.string.scanner_formato))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Formato.entries.forEach {
                        FilterChip(session.formato == it, { model.formato(it) }, { Text(it.name) }, enabled = free)
                    }
                }
                Sezione(stringResource(R.string.scanner_cartella))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        painterResource(R.drawable.directory_icon_white_24dp), null, Modifier.size(24.dp),
                        MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(folder.path, Modifier.weight(1f).padding(horizontal = 12.dp))
                    TextButton(onClick = { picker.launch(Paths.get(folder.path)) }, enabled = free) {
                        Text(stringResource(R.string.scanner_cambia))
                    }
                }
                warning?.let {
                    Row(
                        Modifier.padding(top = 4.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically
                    ) {
                        Icon(
                            painterResource(R.drawable.ortix_collegata), null, Modifier.size(24.dp),
                            MaterialTheme.colorScheme.primary
                        )
                        Text(it)
                    }
                }
            }
            if (work != null) {
                val done = work as? Lavoro.Salva
                LinearProgressIndicator(
                    { if (done == null) 0f else done.done.toFloat() / done.total },
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp)
                )
                Text(testo(work), Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
            }
            Button(
                onClick = {
                    if (haAccesso()) {
                        model.salva(name)
                    } else {
                        avviso(getString(R.string.scanner_accesso_file))
                        apriPaginaIniziale()
                    }
                },
                Modifier.fillMaxWidth().padding(16.dp),
                enabled = free && error == null
            ) { Text(stringResource(R.string.scanner_salva)) }
        }
    }
}
