package it.ortix.file.scanner

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Badge
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import it.ortix.file.ui.Pagina
import me.zhanghai.android.files.R

@Composable
fun ScannerActivity.PassoFotocamera(back: () -> Unit) {
    fun allowed() =
        checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED

    var granted by remember { mutableStateOf(allowed()) }
    var asked by rememberSaveable { mutableStateOf(false) }
    val request = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        granted = it
    }
    // Il permesso può cambiare nelle Impostazioni mentre l'app è dietro.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { granted = allowed() }
    LaunchedEffect(Unit) {
        if (!granted && !asked && !model.ripresa) {
            asked = true
            request.launch(Manifest.permission.CAMERA)
        }
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) {
        model.importa(it)
    }
    val import = { picker.launch(arrayOf("image/*")) }
    val replaced = model.sessione.pagine.indexOfFirst { it.id == model.scelta }
    val title = if (replaced >= 0) stringResource(R.string.scanner_rifai_titolo, replaced + 1)
    else stringResource(R.string.scanner_titolo)
    val ready = granted && camera.stato != StatoFotocamera.ASSENTE

    Pagina(title, back, {
        if (ready && camera.haLuce) {
            IconButton(onClick = { camera.cambiaLuce() }) {
                Icon(
                    painterResource(R.drawable.ortix_luce),
                    stringResource(if (camera.luce) R.string.scanner_luce_spegni else R.string.scanner_luce_accendi),
                    tint = if (camera.luce) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }, stringResource(R.string.scanner_indietro), home = false) { padding ->
        BoxWithConstraints(Modifier.padding(padding).fillMaxSize()) {
            val wide = maxWidth > maxHeight
            val main: @Composable (Modifier) -> Unit = { modifier ->
                if (ready) {
                    Inquadratura(wide, modifier)
                } else {
                    SenzaFotocamera(
                        granted, modifier, import,
                        allow = {
                            if (shouldShowRequestPermissionRationale(Manifest.permission.CAMERA)) {
                                request.launch(Manifest.permission.CAMERA)
                            } else {
                                startActivity(
                                    Intent(
                                        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                        Uri.fromParts("package", packageName, null)
                                    )
                                )
                            }
                        }
                    )
                }
            }
            if (wide) {
                Row(Modifier.fillMaxSize()) {
                    main(Modifier.weight(1f).fillMaxHeight())
                    Column(
                        Modifier.fillMaxHeight().padding(16.dp),
                        Arrangement.SpaceEvenly, Alignment.CenterHorizontally
                    ) { Comandi(ready, import) }
                }
            } else {
                Column(Modifier.fillMaxSize()) {
                    main(Modifier.weight(1f).fillMaxWidth())
                    Row(
                        Modifier.fillMaxWidth().padding(16.dp),
                        Arrangement.SpaceEvenly, Alignment.CenterVertically
                    ) { Comandi(ready, import) }
                }
            }
        }
    }
}

@Composable
private fun ScannerActivity.Inquadratura(wide: Boolean, modifier: Modifier) {
    val working = model.lavoro
    Box(modifier, Alignment.Center) {
        AnteprimaFotocamera(
            camera, model::analizza, { model.bordo },
            Modifier.aspectRatio(if (wide) 4f / 3 else 3f / 4, matchHeightConstraintsFirst = wide)
        )
        val text = when (working) {
            null -> stringResource(
                if (model.bordo != null) R.string.scanner_bordo_visto else R.string.scanner_inquadra
            )
            else -> testo(working)
        }
        Row(
            Modifier.align(Alignment.BottomCenter).padding(12.dp)
                .background(Color.Black.copy(alpha = 0.6f), RoundedCornerShape(20.dp))
                .padding(horizontal = 16.dp, vertical = 8.dp)
                .semantics { liveRegion = LiveRegionMode.Polite },
            Arrangement.spacedBy(8.dp), Alignment.CenterVertically
        ) {
            if (working != null) {
                CircularProgressIndicator(Modifier.size(16.dp), Color.White, 2.dp)
            }
            Text(text, color = Color.White, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
fun testo(work: Lavoro): String = when (work) {
    Lavoro.Scatto -> stringResource(R.string.scanner_elaboro)
    is Lavoro.Importa -> stringResource(R.string.scanner_importo, work.done + 1, work.total)
    is Lavoro.Salva -> stringResource(R.string.scanner_salvo, work.done + 1, work.total)
}

/** Importa, scatta, pagine già fatte. */
@Composable
private fun ScannerActivity.Comandi(ready: Boolean, import: () -> Unit) {
    val free = model.lavoro == null
    IconButton(onClick = import, Modifier.size(64.dp), enabled = free) {
        Icon(
            painterResource(R.drawable.ortix_foto), stringResource(R.string.scanner_importa),
            Modifier.size(28.dp)
        )
    }
    val shoot = stringResource(R.string.scanner_scatta)
    val canShoot = ready && free && camera.stato == StatoFotocamera.PRONTA
    val color = MaterialTheme.colorScheme.primary.copy(alpha = if (canShoot) 1f else 0.38f)
    Box(
        Modifier.size(76.dp).border(4.dp, color, CircleShape).padding(8.dp).clip(CircleShape)
            .background(color)
            .clickable(enabled = canShoot) {
                if (model.iniziaScatto()) camera.scatta(this, model::scattata)
            }
            .semantics { contentDescription = shoot }
    )
    val pages = model.sessione.pagine
    if (pages.isEmpty() || model.scelta != null) {
        Box(Modifier.size(64.dp))
    } else {
        val label = pluralStringResource(R.plurals.scanner_pagine, pages.size, pages.size)
        val image = miniatura(model.anteprime[pages.last().id], 160)
        Box(
            Modifier.size(64.dp).clickable(enabled = free) { model.vai(Passo.PAGINE) }
                .semantics { contentDescription = label },
            Alignment.Center
        ) {
            val frame = Modifier.size(52.dp).clip(RoundedCornerShape(8.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant)
            if (image != null) {
                Image(image, null, frame, contentScale = ContentScale.Crop)
            } else {
                Box(frame)
            }
            Badge(Modifier.align(Alignment.TopEnd), MaterialTheme.colorScheme.primary) {
                Text(pages.size.toString())
            }
        }
    }
}

@Composable
private fun ScannerActivity.SenzaFotocamera(
    granted: Boolean, modifier: Modifier, import: () -> Unit, allow: () -> Unit
) {
    val working = model.lavoro
    Column(
        modifier.verticalScroll(rememberScrollState()).padding(24.dp),
        Arrangement.spacedBy(16.dp, Alignment.CenterVertically), Alignment.CenterHorizontally
    ) {
        if (working != null) {
            CircularProgressIndicator()
            Text(testo(working))
            return@Column
        }
        Icon(
            painterResource(R.drawable.ortix_scansiona), null, Modifier.size(48.dp),
            MaterialTheme.colorScheme.primary
        )
        Text(
            stringResource(if (granted) R.string.scanner_assente_titolo else R.string.scanner_permesso_titolo),
            style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center
        )
        Text(
            stringResource(if (granted) R.string.scanner_assente_testo else R.string.scanner_permesso_testo),
            Modifier.widthIn(max = 480.dp), textAlign = TextAlign.Center
        )
        Button(onClick = import) { Text(stringResource(R.string.scanner_importa)) }
        if (!granted) {
            OutlinedButton(onClick = allow) { Text(stringResource(R.string.scanner_permesso_consenti)) }
        }
    }
}
