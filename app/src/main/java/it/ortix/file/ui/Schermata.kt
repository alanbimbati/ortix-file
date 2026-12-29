package it.ortix.file.ui

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.annotation.DrawableRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import it.ortix.file.motore.MotoreService
import it.ortix.file.sync.FileSync
import it.ortix.file.sync.RepositorySync
import java8.nio.file.Paths
import kotlinx.coroutines.launch
import me.zhanghai.android.files.R
import me.zhanghai.android.files.app.AppActivity
import me.zhanghai.android.files.file.MimeType
import me.zhanghai.android.files.file.guessFromPath
import me.zhanghai.android.files.filelist.FileListActivity
import me.zhanghai.android.files.filelist.OpenFileActivity
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.util.valueCompat
import java.io.File

/** Base delle schermate nuove. Osserva Syncthing solo mentre è in primo piano. */
abstract class Schermata : AppActivity() {
    protected val repository by lazy { RepositorySync.get(this) }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.RESUMED) { repository.watch() }
        }
        setContent { TemaOrtix { Contenuto() } }
    }

    override fun onResume() {
        super.onResume()
        // Il permesso ai file può essere arrivato mentre si era altrove.
        MotoreService.primoPiano(this)
    }

    @Composable
    protected abstract fun Contenuto()
}

@Composable
fun TemaOrtix(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val context = LocalContext.current
    val scheme = when {
        Build.VERSION.SDK_INT >= 31 && Settings.COLORI_TELEFONO.valueCompat ->
            if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        dark -> OrtixScuro
        else -> OrtixChiaro
    }
    MaterialTheme(colorScheme = scheme, content = content)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Pagina(
    title: String,
    onBack: (() -> Unit)?,
    actions: @Composable () -> Unit = {},
    backLabel: String = "Indietro",
    /** Falso dove uscire a metà farebbe danno. */
    home: Boolean = true,
    content: @Composable (PaddingValues) -> Unit
) {
    Scaffold(
        // La tastiera non deve coprire i pulsanti.
        modifier = Modifier.imePadding(),
        topBar = {
            TopAppBar(
                title = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = {
                    if (onBack != null) {
                        IconButton(onClick = onBack) {
                            Icon(painterResource(R.drawable.ortix_indietro), backLabel)
                        }
                    }
                },
                actions = {
                    actions()
                    // Dalla pagina iniziale non serve: è l'unica senza «indietro».
                    if (home && onBack != null) {
                        val context = LocalContext.current
                        IconButton(onClick = {
                            context.startActivity(
                                Intent(context, HomeActivity::class.java)
                                    // Anche da una schermata aperta da un'altra app si torna in quella di Ortix.
                                    .addFlags(
                                        Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or
                                            Intent.FLAG_ACTIVITY_SINGLE_TOP
                                    )
                            )
                        }) { Icon(painterResource(R.drawable.ortix_casa), "Home") }
                    }
                }
            )
        },
        content = content
    )
}

@Composable
fun Riquadro(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val outer = modifier.fillMaxWidth()
    val colors = CardDefaults.cardColors(
        containerColor = MaterialTheme.colorScheme.surfaceContainer
    )
    val inner: @Composable ColumnScope.() -> Unit = {
        Column(
            Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp),
            content = content
        )
    }
    if (onClick != null) {
        Card(onClick = onClick, modifier = outer, colors = colors, content = inner)
    } else {
        Card(modifier = outer, colors = colors, content = inner)
    }
}

@Composable
fun Riga(
    @DrawableRes icon: Int,
    title: String,
    subtitle: String? = null,
    tint: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    onClick: (() -> Unit)? = null,
    trailing: @Composable () -> Unit = {}
) {
    Row(
        (if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Icon(painterResource(icon), null, Modifier.size(24.dp), tint)
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (subtitle != null) {
                Text(
                    subtitle, style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        trailing()
    }
}

/** La stessa barra dell'elenco, in grande. */
@Composable
fun BarraDispositivi(sync: FileSync, modifier: Modifier = Modifier) {
    val dark = isSystemInDarkTheme()
    Canvas(modifier.fillMaxWidth().height(10.dp)) {
        val count = sync.devices.size
        if (count == 0) return@Canvas
        val space = 4.dp.toPx()
        val width = (size.width - space * (count - 1)) / count
        val radius = CornerRadius(size.height / 2)
        sync.devices.forEachIndexed { index, device ->
            val (tint, fill) = device.segmento(sync)
            val offset = Offset(index * (width + space), 0f)
            drawRoundRect(
                Color(Tinta.TENUE.color(dark)), offset, Size(width, size.height), radius
            )
            if (tint != Tinta.TENUE) {
                drawRoundRect(
                    Color(tint.color(dark)), offset, Size(width * fill, size.height), radius
                )
            }
        }
    }
}

fun Context.apriFile(file: File) {
    val path = Paths.get(file.path)
    startActivity(OpenFileActivity.createIntent(path, MimeType.guessFromPath(file.path)))
}

fun Context.apriCartella(file: File) {
    startActivity(FileListActivity.createViewIntent(Paths.get(file.path)))
}

fun Context.avviso(text: String) = Toast.makeText(this, text, Toast.LENGTH_LONG).show()

inline fun <reified T> Context.vai() = startActivity(Intent(this, T::class.java))
