package it.ortix.file.ui

import android.content.Context
import android.content.Intent
import android.provider.MediaStore
import android.text.format.Formatter
import android.widget.ImageView
import androidx.annotation.DrawableRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import coil.dispose
import coil.load
import it.ortix.file.sync.FileSync
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import me.zhanghai.android.files.R
import java.io.File

class VoceFile(val file: File, val size: Long, val modified: Long)

enum class Categoria(
    val title: String,
    @DrawableRes val icon: Int,
    private val where: String,
    val thumbnails: Boolean = false
) {
    DOWNLOAD("Download", R.drawable.download_icon_white_24dp, "_data LIKE '%/Download/%' AND mime_type IS NOT NULL"),
    IMMAGINI("Immagini", R.drawable.image_icon_white_24dp, "media_type = 1", true),
    VIDEO("Video", R.drawable.video_icon_white_24dp, "media_type = 3", true),
    AUDIO("Audio", R.drawable.audio_icon_white_24dp, "media_type = 2"),
    DOCUMENTI(
        "Documenti", R.drawable.document_icon_white_24dp,
        "(mime_type LIKE 'text/%' OR mime_type = 'application/pdf' OR " +
            "mime_type = 'application/epub+zip' OR mime_type LIKE '%document%' OR " +
            "mime_type LIKE '%msword%' OR mime_type LIKE '%ms-excel%' OR mime_type LIKE '%sheet%' OR " +
            "mime_type LIKE '%powerpoint%' OR mime_type LIKE '%presentation%')"
    ),
    APP("App (APK)", R.drawable.ortix_telefono, "mime_type = 'application/vnd.android.package-archive'");

    private val uri get() = MediaStore.Files.getContentUri("external")

    fun totalSize(context: Context): Long = query(context).sumOf { it.size }

    @Suppress("DEPRECATION")
    fun query(context: Context): List<VoceFile> = try {
        context.contentResolver.query(
            uri, arrayOf("_data", "_size", "date_modified"), where, null, "date_modified DESC"
        )?.use {
            buildList {
                while (it.moveToNext()) {
                    val path = it.getString(0) ?: continue
                    if ("/." in path) continue
                    add(VoceFile(File(path), it.getLong(1), it.getLong(2) * 1000))
                }
            }
        }.orEmpty()
    } catch (e: SecurityException) {
        emptyList()
    }
}

class CategoriaActivity : Schermata() {
    @Composable
    override fun Contenuto() {
        val category = Categoria.valueOf(intent.getStringExtra("categoria")!!)
        val files by produceState<List<VoceFile>?>(null) {
            value = withContext(Dispatchers.IO) {
                category.query(this@CategoriaActivity).filter { it.file.exists() }
            }
        }
        Pagina(category.title, ::finish) { padding ->
            val list = files
            if (list != null && list.isEmpty()) {
                Text("Nessun file qui.", Modifier.padding(padding).padding(24.dp))
            }
            LazyColumn(Modifier.padding(padding)) {
                items(list.orEmpty(), key = { it.file.path }) { RigaFile(it.file, category) }
            }
        }
    }

    @Composable
    private fun RigaFile(file: File, category: Categoria) {
        val version by repository.version.collectAsState()
        val sync by produceState<FileSync?>(null, file, version) {
            value = repository.sync(file, false, file.length(), file.lastModified())
        }
        Row(
            Modifier.clickable { apriFile(file) }.fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            if (category.thumbnails) {
                AndroidView(
                    factory = { ImageView(it).apply { scaleType = ImageView.ScaleType.CENTER_CROP } },
                    modifier = Modifier.size(48.dp).clip(RoundedCornerShape(8.dp)),
                    update = { it.load(file) }, onReset = { it.dispose() }
                )
            } else {
                Icon(
                    painterResource(category.icon), null, Modifier.size(24.dp),
                    MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Column(Modifier.weight(1f)) {
                Text(file.name, maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
                Text(
                    listOfNotNull(
                        Formatter.formatShortFileSize(this@CategoriaActivity, file.length()),
                        data(file.lastModified()), sync?.nota()
                    ).joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Distintivo(file, sync)
        }
    }

    companion object {
        fun intent(context: Context, category: Categoria): Intent =
            Intent(context, CategoriaActivity::class.java).putExtra("categoria", category.name)
    }
}

/** Icona di stato per le schermate Compose; toccandola si apre il dettaglio. */
@Composable
fun Schermata.Distintivo(file: File, sync: FileSync?) {
    val look = sync?.takeIf { it.isWorthShowing }?.aspetto() ?: return
    Icon(
        painterResource(look.icon), look.text,
        Modifier.size(24.dp).clickable { startActivity(DettaglioActivity.intent(this, file)) },
        Color(look.tint.color(isDark))
    )
}
