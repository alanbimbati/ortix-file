package it.ortix.file.ui

import android.content.Context
import android.content.Intent
import android.text.format.Formatter
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import me.zhanghai.android.files.R
import java.io.File

/** Che cosa occupa spazio in una cartella, dal più grande. */
class SpazioActivity : Schermata() {
    @Composable
    override fun Contenuto() {
        val root = remember { File(intent.getStringExtra("percorso")!!) }
        val entries by produceState<List<Pair<File, Long>>?>(null) {
            value = withContext(Dispatchers.IO) {
                root.listFiles().orEmpty().map { file ->
                    file to file.walkTopDown().filter { it.isFile }.sumOf { it.length() }
                }.sortedByDescending { it.second }
            }
        }
        val largest = entries?.firstOrNull()?.second ?: 0
        Pagina("Spazio: ${root.name.takeIf { it != "0" } ?: "memoria interna"}", ::finish) { padding ->
            LazyColumn(Modifier.padding(padding)) {
                if (entries == null) item { Text("Calcolo…", Modifier.padding(16.dp)) }
                items(entries.orEmpty(), key = { it.first.path }) { (file, size) ->
                    Column {
                        Riga(
                            if (file.isDirectory) R.drawable.directory_icon_white_24dp
                            else R.drawable.document_icon_white_24dp,
                            file.name, Formatter.formatShortFileSize(this@SpazioActivity, size),
                            onClick = {
                                if (file.isDirectory) startActivity(intent(this@SpazioActivity, file))
                                else apriFile(file)
                            }
                        )
                        LinearProgressIndicator(
                            progress = { if (largest > 0) size.toFloat() / largest else 0f },
                            modifier = Modifier.fillMaxWidth().padding(start = 56.dp, end = 16.dp)
                        )
                    }
                }
            }
        }
    }

    companion object {
        fun intent(context: Context, root: File): Intent =
            Intent(context, SpazioActivity::class.java).putExtra("percorso", root.path)
    }
}
