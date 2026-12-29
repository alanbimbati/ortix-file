package it.ortix.file.ui

import android.content.Context
import android.content.Intent
import android.text.format.Formatter
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import it.ortix.file.sync.FileConservato
import it.ortix.file.sync.StFolder
import kotlinx.coroutines.launch
import me.zhanghai.android.files.R
import java.io.IOException

/** Le versioni che un altro dispositivo ha cambiato o eliminato, da rimettere al loro posto. */
class VersioniActivity : Schermata() {
    private var changes by mutableIntStateOf(0)

    @Composable
    override fun Contenuto() {
        val folder = remember { intent.getStringExtra(ID)!! }
        var error by remember { mutableStateOf(false) }
        var question by remember { mutableStateOf<Conferma?>(null) }
        val files by produceState<List<FileConservato>?>(null, changes) {
            value = try {
                repository.read { it.versions(folder) }.also { error = false }
            } catch (e: IOException) {
                error = true
                null
            }
        }
        Pagina("File conservati", ::finish) { padding ->
            LazyColumn(Modifier.padding(padding)) {
                item {
                    Text(
                        when {
                            error -> "La sincronizzazione non risponde: accendila per vedere i file conservati."
                            files == null -> "Cerco…"
                            files!!.isEmpty() -> "Niente da recuperare in «${intent.getStringExtra(NOME)}»."
                            else -> "Cambiati o eliminati da un altro dispositivo in «${intent.getStringExtra(NOME)}»."
                        },
                        Modifier.padding(16.dp)
                    )
                }
                items(files.orEmpty()) { file ->
                    Riga(
                        R.drawable.ortix_ultimo_noto, file.nome,
                        "${data(file.quandoMillis)}, ${Formatter.formatFileSize(this@VersioniActivity, file.dimensione)}",
                        trailing = {
                            TextButton(onClick = {
                                question = Conferma(
                                    "Recuperare «${file.nome.substringAfterLast('/')}»?",
                                    "Torna al suo posto qui e sugli altri dispositivi. Se adesso c'è un'altra " +
                                        "versione, viene conservata.", "Recupera"
                                ) { recupera(folder, file) }
                            }) { Text("Recupera") }
                        }
                    )
                }
            }
        }
        DialogoConferma(question) { question = null }
    }

    private fun recupera(folder: String, file: FileConservato) {
        lifecycleScope.launch {
            try {
                repository.commands { it.restore(folder, file) }
                avviso("Recuperato")
            } catch (e: IOException) {
                avviso("Non recuperato: ${e.message}")
            }
            changes++
        }
    }

    companion object {
        private const val ID = "id"
        private const val NOME = "nome"

        fun intent(context: Context, folder: StFolder): Intent = Intent(context, VersioniActivity::class.java)
            .putExtra(ID, folder.id).putExtra(NOME, folder.name)
    }
}
