package it.ortix.file.scanner

import android.graphics.Bitmap
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import it.ortix.file.ui.Pagina
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import me.zhanghai.android.files.R
import org.fairscan.app.ui.screens.crop.CropEditor
import org.fairscan.app.ui.screens.crop.CropScreenState
import org.fairscan.app.ui.screens.crop.QuadSaver
import org.fairscan.imageprocessing.Quad

@Composable
fun ScannerActivity.PassoAngoli(back: () -> Unit) {
    val page = model.pagina(model.scelta) ?: return
    val quad = rememberSaveable(page.id, saver = QuadSaver) { mutableStateOf<Quad?>(page.quad) }
    val state = remember(page.id) { CropScreenState(quad) }
    val photo by produceState<Bitmap?>(null, page.id) {
        value = withContext(Dispatchers.IO) { Elaborazione.leggi(model.originale(page), 1600) }
    }
    Pagina(
        stringResource(R.string.scanner_angoli), back,
        backLabel = stringResource(R.string.scanner_indietro), home = false
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            Text(
                stringResource(R.string.scanner_angoli_aiuto),
                Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                style = MaterialTheme.typography.bodyMedium
            )
            // Il margine lascia afferrare gli angoli che toccano il bordo della foto.
            Box(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 24.dp), Alignment.Center) {
                val image = photo
                if (image == null) {
                    CircularProgressIndicator()
                } else {
                    CropEditor(state, image, stringResource(R.string.scanner_angoli_aiuto), Modifier.fillMaxSize())
                }
            }
            Row(Modifier.fillMaxWidth().padding(16.dp), Arrangement.spacedBy(12.dp)) {
                OutlinedButton(onClick = { state.updateQuad(FOTO_INTERA) }, Modifier.weight(1f)) {
                    Text(stringResource(R.string.scanner_foto_intera))
                }
                Button(
                    onClick = {
                        model.angoli(page.id, state.editableQuad ?: page.quad)
                        back()
                    }, Modifier.weight(1f)
                ) { Text(stringResource(R.string.scanner_applica)) }
            }
        }
    }
}
