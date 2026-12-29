package it.ortix.file.scanner

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridItemInfo
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toOffset
import androidx.compose.ui.zIndex
import it.ortix.file.ui.Pagina
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import me.zhanghai.android.files.R
import java.io.File

/** L'immagine ridotta a circa [side] punti; null finché non è pronta. */
@Composable
fun miniatura(file: File?, side: Int): ImageBitmap? {
    val image by produceState<ImageBitmap?>(null, file, side) {
        // L'immagine di prima resta finché non c'è la nuova: niente lampeggi.
        if (file != null) {
            value = withContext(Dispatchers.IO) { Elaborazione.leggi(file, side)?.asImageBitmap() } ?: value
        }
    }
    return image
}

@Composable
fun ScannerActivity.PassoPagine(back: () -> Unit) {
    val pages = model.sessione.pagine
    Pagina(
        pluralStringResource(R.plurals.scanner_pagine, pages.size, pages.size), back,
        backLabel = stringResource(R.string.scanner_indietro), home = false
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            if (pages.size > 1) {
                Text(
                    stringResource(R.string.scanner_riordina),
                    Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Griglia(pages, Modifier.weight(1f))
            SceltaColore(Modifier.padding(horizontal = 16.dp))
            Row(
                Modifier.fillMaxWidth().padding(16.dp), Arrangement.spacedBy(12.dp)
            ) {
                OutlinedButton(onClick = { model.vai(Passo.FOTOCAMERA) }, Modifier.weight(1f)) {
                    Text(stringResource(R.string.scanner_aggiungi))
                }
                Button(onClick = { model.preparaNome(); model.vai(Passo.SALVA) }, Modifier.weight(1f)) {
                    Text(stringResource(R.string.scanner_avanti))
                }
            }
        }
    }
}

@Composable
private fun ScannerActivity.Griglia(pages: List<PaginaScansione>, modifier: Modifier) {
    val state = rememberLazyGridState()
    var dragged by remember { mutableStateOf<String?>(null) }
    var finger by remember { mutableStateOf(Offset.Zero) }
    var grip by remember { mutableStateOf(Offset.Zero) }
    var scroll by remember { mutableFloatStateOf(0f) }

    fun at(point: Offset): LazyGridItemInfo? = state.layoutInfo.visibleItemsInfo.firstOrNull {
        point.x >= it.offset.x && point.x < it.offset.x + it.size.width &&
            point.y >= it.offset.y && point.y < it.offset.y + it.size.height
    }

    fun follow() {
        val current = model.sessione.pagine
        val from = current.indexOfFirst { it.id == dragged }
        val to = current.indexOfFirst { it.id == at(finger)?.key }
        if (from >= 0 && to >= 0) model.sposta(from, to)
    }

    LaunchedEffect(scroll != 0f) {
        while (scroll != 0f) {
            state.scrollBy(scroll)
            follow()
            withFrameNanos { }
        }
    }
    LazyVerticalGrid(
        GridCells.Adaptive(140.dp),
        modifier.fillMaxWidth().pointerInput(Unit) {
            val edge = 64.dp.toPx()
            fun end() {
                dragged = null
                scroll = 0f
                model.spostato()
            }
            detectDragGesturesAfterLongPress(
                onDragStart = { point ->
                    at(point)?.let {
                        dragged = it.key as String
                        finger = point
                        grip = point - it.offset.toOffset()
                    }
                },
                onDragEnd = { end() }, onDragCancel = { end() }
            ) { change, amount ->
                change.consume()
                finger += amount
                scroll = when {
                    dragged == null -> 0f
                    finger.y < edge -> -SCROLL
                    finger.y > size.height - edge -> SCROLL
                    else -> 0f
                }
                follow()
            }
        },
        state, PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        // Altrimenti un trascinamento in verticale farebbe scorrere l'elenco.
        userScrollEnabled = dragged == null
    ) {
        itemsIndexed(pages, key = { _, page -> page.id }) { index, page ->
            val moving = page.id == dragged
            Card(
                onClick = { model.vai(Passo.PAGINA, page.id) },
                (if (moving) Modifier else Modifier.animateItem()).zIndex(if (moving) 1f else 0f)
                    .graphicsLayer {
                        val info = state.layoutInfo.visibleItemsInfo.firstOrNull { it.key == page.id }
                        if (moving && info != null) {
                            val position = finger - grip - info.offset.toOffset()
                            translationX = position.x
                            translationY = position.y
                            scaleX = 1.05f
                            scaleY = 1.05f
                        }
                    }
            ) {
                Anteprima(page, 400, Modifier.fillMaxWidth().height(180.dp))
                Text(
                    stringResource(R.string.scanner_pagina, index + 1),
                    Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    style = MaterialTheme.typography.labelLarge
                )
                if (!page.trovato) {
                    Text(
                        stringResource(R.string.scanner_controlla_angoli),
                        Modifier.padding(start = 12.dp, end = 12.dp, bottom = 8.dp),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        }
    }
}

private const val SCROLL = 12f

@Composable
private fun ScannerActivity.Anteprima(page: PaginaScansione, side: Int, modifier: Modifier) {
    val image = miniatura(model.anteprime[page.id], side)
    Box(modifier.background(MaterialTheme.colorScheme.surfaceVariant), Alignment.Center) {
        if (image != null) {
            Image(image, null, Modifier.fillMaxSize().padding(8.dp), contentScale = ContentScale.Fit)
        } else {
            CircularProgressIndicator()
        }
    }
}

@Composable
private fun ScannerActivity.SceltaColore(modifier: Modifier) {
    Row(modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
        listOf(
            Colore.COLORE to R.string.scanner_colore, Colore.GRIGI to R.string.scanner_grigi,
            Colore.BIANCO_NERO to R.string.scanner_bianco_nero
        ).forEach { (color, label) ->
            FilterChip(
                model.sessione.colore == color, { model.colore(color) }, { Text(stringResource(label)) }
            )
        }
    }
}

@Composable
fun ScannerActivity.PassoPagina(back: () -> Unit) {
    val pages = model.sessione.pagine
    val page = model.pagina(model.scelta) ?: return
    val index = pages.indexOf(page)
    var deleting by rememberSaveable { mutableStateOf(false) }
    Pagina(
        stringResource(R.string.scanner_pagina_di, index + 1, pages.size), back,
        actions = {
            if (pages.size > 1) {
                Azione(R.drawable.ortix_indietro, R.string.scanner_prima, index > 0) {
                    model.sposta(index, index - 1)
                    model.spostato()
                }
                Azione(R.drawable.ortix_avanti, R.string.scanner_dopo, index < pages.lastIndex) {
                    model.sposta(index, index + 1)
                    model.spostato()
                }
            }
        }, backLabel = stringResource(R.string.scanner_indietro), home = false
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            Anteprima(page, 1200, Modifier.weight(1f).fillMaxWidth())
            Row(Modifier.fillMaxWidth().padding(8.dp)) {
                val each = Modifier.weight(1f)
                Comando(R.drawable.ortix_angoli, R.string.scanner_angoli, each) {
                    model.vai(Passo.ANGOLI, page.id)
                }
                Comando(R.drawable.ortix_ruota, R.string.scanner_ruota, each) { model.ruota(page.id) }
                Comando(R.drawable.ortix_rifai, R.string.scanner_rifai, each) {
                    model.vai(Passo.FOTOCAMERA, page.id)
                }
                Comando(R.drawable.ortix_cestino, R.string.scanner_elimina, each) { deleting = true }
            }
        }
    }
    if (deleting) {
        AlertDialog(
            onDismissRequest = { deleting = false },
            text = { Text(stringResource(R.string.scanner_elimina_domanda)) },
            confirmButton = {
                TextButton(onClick = { deleting = false; model.elimina(page.id) }) {
                    Text(stringResource(R.string.scanner_elimina))
                }
            },
            dismissButton = {
                TextButton(onClick = { deleting = false }) { Text(stringResource(R.string.scanner_annulla)) }
            }
        )
    }
}

@Composable
private fun Azione(icon: Int, label: Int, enabled: Boolean, onClick: () -> Unit) =
    IconButton(onClick, enabled = enabled) { Icon(painterResource(icon), stringResource(label)) }

@Composable
private fun Comando(icon: Int, label: Int, modifier: Modifier, onClick: () -> Unit) =
    TextButton(onClick, modifier, contentPadding = PaddingValues(4.dp, 8.dp)) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(painterResource(icon), null, Modifier.size(24.dp))
            Text(stringResource(label), maxLines = 1, style = MaterialTheme.typography.labelMedium)
        }
    }
