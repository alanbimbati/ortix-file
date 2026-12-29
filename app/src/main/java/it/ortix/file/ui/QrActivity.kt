package it.ortix.file.ui

import android.Manifest
import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.util.Log
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContract
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.core.content.getSystemService
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.ReaderException
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import com.google.zxing.qrcode.QRCodeWriter
import it.ortix.file.motore.Motore
import it.ortix.file.sync.DispositivoInAttesa
import it.ortix.file.sync.IdDispositivo
import it.ortix.file.sync.SyncthingException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors

/** Aggiunge un dispositivo inquadrando il suo codice, oppure mostra quello di questo telefono. */
class QrActivity : Schermata() {
    private var found by mutableStateOf<String?>(null)

    @Composable
    override fun Contenuto() {
        if (intent.getBooleanExtra(MIO, false)) {
            Mio()
            return
        }
        val id = found
        Pagina("Aggiungi dispositivo", ::finish) { padding ->
            Column(
                Modifier.padding(padding).padding(16.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (id == null) Cerca() else Nome(id)
            }
        }
    }

    private fun prova(text: String): Boolean {
        val id = IdDispositivo.find(text) ?: return false
        found = id
        return true
    }

    @Composable
    private fun Cerca() {
        fun allowed() = checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        var granted by remember { mutableStateOf(allowed()) }
        var message by remember { mutableStateOf<String?>(null) }
        var missing by remember { mutableStateOf(false) }
        val request = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = it }
        LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { granted = allowed() }
        LaunchedEffect(Unit) { if (!granted) request.launch(Manifest.permission.CAMERA) }
        Text(
            "Sull'altro dispositivo apri Ortix, poi «Sincronizzazione» → «Il mio codice» (in Syncthing «Azioni» → " +
                "«Mostra ID»), e inquadralo."
        )
        if (granted && !missing) {
            Mirino(Modifier.fillMaxWidth().aspectRatio(1f).clipToBounds(), { missing = true }) { text ->
                if (!prova(text)) message = "Questo codice non è di un dispositivo Syncthing."
            }
        } else if (missing) {
            Text("La fotocamera non è disponibile. Puoi incollare il codice.")
        } else {
            Text("Senza fotocamera puoi incollare il codice.")
            OutlinedButton(onClick = {
                if (shouldShowRequestPermissionRationale(Manifest.permission.CAMERA)) {
                    request.launch(Manifest.permission.CAMERA)
                } else {
                    startActivity(
                        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null))
                    )
                }
            }) { Text("Consenti la fotocamera") }
        }
        OutlinedButton(onClick = {
            message = if (prova(testoCopiato())) null else "Negli appunti non c'è il codice di un dispositivo."
        }) { Text("Incolla il codice") }
        var typed by remember { mutableStateOf("") }
        OutlinedTextField(
            typed, { typed = it.take(80); message = null }, Modifier.fillMaxWidth(),
            label = { Text("Oppure scrivi il codice (ID)") }
        )
        TextButton(onClick = {
            if (!prova(typed)) message = "Il codice non è completo o ha un errore di battitura."
        }, enabled = typed.isNotBlank()) { Text("Usa questo codice") }
        message?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    }

    /** Il nome che l'altro dispositivo si è dato arriva solo dopo il collegamento: qui si sceglie. */
    @Composable
    private fun Nome(id: String) {
        var name by remember { mutableStateOf("Pc") }
        Text("Come lo chiami?", style = MaterialTheme.typography.titleMedium)
        OutlinedTextField(
            name, { name = it.take(40) }, Modifier.fillMaxWidth(), label = { Text("Nome") }, singleLine = true
        )
        Text(
            "Controlla che cominci con ${id.take(7)} anche sull'altro dispositivo.",
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Button(
            onClick = {
                setResult(Activity.RESULT_OK, Intent().putExtra(ID, id).putExtra(NOME, name.trim()))
                finish()
            },
            Modifier.fillMaxWidth(), enabled = name.isNotBlank()
        ) { Text("Aggiungi") }
        TextButton(onClick = { found = null }) { Text("Non è questo") }
    }

    @Composable
    private fun Mio() {
        // Il codice nasce alla prima accensione: chi apre la pagina in quel momento lo vede arrivare.
        val engine by Motore.stato.collectAsState()
        val id by produceState<String?>(null, engine) {
            value = withContext(Dispatchers.IO) {
                try {
                    if (repository.isConfigured) repository.currentSnapshot().myId else null
                } catch (e: SyncthingException) {
                    null
                } ?: Motore(this@QrActivity).codice
            }
        }
        Pagina("Il codice di questo telefono", ::finish) { padding ->
            Column(
                Modifier.padding(padding).padding(16.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                val code = id
                if (code == null) {
                    Text("Il codice nasce la prima volta che accendi la sincronizzazione.")
                } else {
                    val image = remember(code) { disegna(code).asImageBitmap() }
                    Image(
                        image, "Codice QR di questo telefono", Modifier.fillMaxWidth().aspectRatio(1f),
                        filterQuality = FilterQuality.None
                    )
                    Text("Inquadralo dall'altro dispositivo. Da solo non dà accesso a niente: serve anche la tua conferma qui.")
                    SelectionContainer {
                        Text(code, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
                    }
                    OutlinedButton(onClick = {
                        getSystemService<ClipboardManager>()!!.setPrimaryClip(ClipData.newPlainText("Codice", code))
                        avviso("Codice copiato")
                    }) { Text("Copia") }
                }
            }
        }
    }

    class Leggi : ActivityResultContract<Unit, DispositivoInAttesa?>() {
        override fun createIntent(context: Context, input: Unit) = Intent(context, QrActivity::class.java)

        override fun parseResult(resultCode: Int, intent: Intent?): DispositivoInAttesa? {
            val id = intent?.getStringExtra(ID)
            return if (resultCode != Activity.RESULT_OK || id == null) null
            else DispositivoInAttesa(id, intent.getStringExtra(NOME).orEmpty().ifEmpty { id.take(7) })
        }
    }

    companion object {
        private const val MIO = "mio"
        private const val ID = "id"
        private const val NOME = "nome"

        fun mio(context: Context): Intent = Intent(context, QrActivity::class.java).putExtra(MIO, true)

        private fun disegna(text: String): Bitmap {
            val matrix = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 0, 0)
            val pixels = IntArray(matrix.width * matrix.height) {
                // Sempre nero su bianco, anche col tema scuro: molti lettori vogliono così.
                if (matrix[it % matrix.width, it / matrix.width]) 0xFF000000.toInt() else 0xFFFFFFFF.toInt()
            }
            return Bitmap.createBitmap(pixels, matrix.width, matrix.height, Bitmap.Config.ARGB_8888)
        }
    }
}

/** Fotocamera e lettura del codice, tutto sul telefono. */
@Composable
private fun QrActivity.Mirino(modifier: Modifier, onMissing: () -> Unit, onText: (String) -> Unit) {
    val view = remember {
        PreviewView(this).apply { implementationMode = PreviewView.ImplementationMode.COMPATIBLE }
    }
    DisposableEffect(Unit) {
        val executor = Executors.newSingleThreadExecutor()
        val future = ProcessCameraProvider.getInstance(this@Mirino)
        var disposed = false
        future.addListener({
            if (disposed) return@addListener
            try {
                val provider = future.get()
                val selector = listOf(CameraSelector.DEFAULT_BACK_CAMERA, CameraSelector.DEFAULT_FRONT_CAMERA)
                    .firstOrNull { provider.hasCamera(it) } ?: return@addListener onMissing()
                val preview = Preview.Builder().build().apply { surfaceProvider = view.surfaceProvider }
                val analysis = ImageAnalysis.Builder()
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST).build()
                analysis.setAnalyzer(executor) { image ->
                    image.use { leggiQr(it) }?.let { text -> runOnUiThread { if (!disposed) onText(text) } }
                }
                provider.unbindAll()
                provider.bindToLifecycle(this@Mirino, selector, preview, analysis)
            } catch (e: ExecutionException) {
                Log.w("OrtixQr", "Fotocamera non disponibile", e)
                onMissing()
            } catch (e: IllegalArgumentException) {
                Log.w("OrtixQr", "Fotocamera non disponibile", e)
                onMissing()
            }
        }, ContextCompat.getMainExecutor(this@Mirino))
        onDispose {
            disposed = true
            if (future.isDone) {
                try { future.get().unbindAll() } catch (e: ExecutionException) { /* Mai partita. */ }
            }
            executor.shutdown()
        }
    }
    Box(modifier) { AndroidView({ view }, Modifier.fillMaxSize()) }
}

private fun leggiQr(image: ImageProxy): String? {
    val plane = image.planes[0]
    val bytes = ByteArray(plane.buffer.remaining()).also { plane.buffer.get(it) }
    // L'ultima riga può essere più corta delle altre.
    if (bytes.size < plane.rowStride * (image.height - 1) + image.width) return null
    val rows = bytes.size / plane.rowStride
    val source = PlanarYUVLuminanceSource(
        bytes, plane.rowStride, rows, 0, 0, image.width.coerceAtMost(plane.rowStride), rows, false
    )
    return try {
        QRCodeReader().decode(
            BinaryBitmap(HybridBinarizer(source)), mapOf(DecodeHintType.TRY_HARDER to true)
        ).text
    } catch (e: ReaderException) {
        null
    }
}
