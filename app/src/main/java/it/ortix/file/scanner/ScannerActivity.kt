package it.ortix.file.scanner

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import it.ortix.file.sync.RepositorySync
import it.ortix.file.ui.HomeActivity
import it.ortix.file.ui.Schermata
import it.ortix.file.ui.apriCartella
import it.ortix.file.ui.avviso
import it.ortix.file.ui.vai
import kotlinx.coroutines.withTimeoutOrNull
import me.zhanghai.android.files.R
import java.io.File

/** Lo scanner di documenti. Senza [CARTELLA], come dalla scorciatoia, usa l'ultima cartella scelta. */
class ScannerActivity : Schermata() {
    val model by viewModels<ScannerModel>()
    val camera = Fotocamera()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!Elaborazione.disponibile) {
            avviso(getString(R.string.scanner_non_disponibile))
            finish()
            return
        }
        model.apri(intent.getStringExtra(CARTELLA))
    }

    @Composable
    override fun Contenuto() {
        if (!Elaborazione.disponibile) return
        model.avviso?.let {
            LaunchedEffect(it) {
                Toast.makeText(this@ScannerActivity, it, Toast.LENGTH_LONG).show()
                model.avviso = null
            }
        }
        model.salvati?.let { files ->
            LaunchedEffect(files) { concludi(files) }
        }
        if (!model.pronto || model.salvati != null) {
            Box(Modifier.fillMaxSize(), Alignment.Center) { CircularProgressIndicator() }
            return
        }
        var leaving by rememberSaveable { mutableStateOf(false) }
        val back = {
            when {
                model.lavoro != null -> {}
                model.passo == Passo.FOTOCAMERA && model.scelta != null ->
                    model.vai(Passo.PAGINA, model.scelta)
                model.passo == Passo.FOTOCAMERA && model.sessione.pagine.isEmpty() -> finish()
                model.passo == Passo.PAGINE -> leaving = true
                model.passo == Passo.ANGOLI -> model.vai(Passo.PAGINA, model.scelta)
                else -> model.vai(Passo.PAGINE)
            }
        }
        BackHandler { back() }
        when (model.passo) {
            Passo.FOTOCAMERA -> PassoFotocamera(back)
            Passo.PAGINE -> PassoPagine(back)
            Passo.PAGINA -> PassoPagina(back)
            Passo.ANGOLI -> PassoAngoli(back)
            Passo.SALVA -> PassoSalva(back)
        }
        if (leaving) {
            AlertDialog(
                onDismissRequest = { leaving = false },
                title = { Text(stringResource(R.string.scanner_esci_domanda)) },
                text = { Text(stringResource(R.string.scanner_esci_testo)) },
                confirmButton = {
                    TextButton(onClick = { finish() }) { Text(stringResource(R.string.scanner_tieni)) }
                },
                dismissButton = {
                    TextButton(onClick = { leaving = false; model.scarta { finish() } }) {
                        Text(stringResource(R.string.scanner_scarta))
                    }
                }
            )
        }
        if (model.ripresa) {
            val count = model.sessione.pagine.size
            AlertDialog(
                onDismissRequest = { model.ripresaVista() },
                title = { Text(stringResource(R.string.scanner_ripresa_domanda)) },
                text = { Text(pluralStringResource(R.plurals.scanner_ripresa_testo, count, count)) },
                confirmButton = {
                    TextButton(onClick = { model.ripresaVista() }) {
                        Text(stringResource(R.string.scanner_riprendi))
                    }
                },
                dismissButton = {
                    TextButton(onClick = { model.ripresaVista(); model.scarta() }) {
                        Text(stringResource(R.string.scanner_scarta))
                    }
                }
            )
        }
    }

    private fun concludi(files: List<File>) {
        avviso(
            if (files.size == 1) getString(R.string.scanner_salvato, files.first().name)
            else resources.getQuantityString(R.plurals.scanner_salvati, files.size, files.size)
        )
        val folder = files.first().parentFile!!
        // Dall'elenco si torna all'elenco, che si aggiorna da solo.
        if (intent.getStringExtra(CARTELLA) != folder.path) apriCartella(folder)
        finish()
    }

    /** La riga da leggere prima di salvare, o null se la cartella non è sincronizzata. */
    suspend fun avvisoSincronizzazione(folder: File, name: String): String? {
        val result = withTimeoutOrNull(8_000) {
            RepositorySync.get(this@ScannerActivity).consequences(listOf(File(folder, name)))
        } ?: return getString(R.string.scanner_sync_collegata)
        return when {
            result.devices.isNotEmpty() ->
                getString(R.string.scanner_sync_dispositivi, result.devices.joinToString { it.name })
            result.linkedOnly.isNotEmpty() -> getString(R.string.scanner_sync_collegata)
            result.localOnlyFolders.isNotEmpty() -> getString(R.string.scanner_sync_solo_qui)
            else -> null
        }
    }

    fun haAccesso(): Boolean = Build.VERSION.SDK_INT < 30 || Environment.isExternalStorageManager()

    fun apriPaginaIniziale() = vai<HomeActivity>()

    companion object {
        private const val CARTELLA = "cartella"

        fun intent(context: Context, folder: File): Intent =
            Intent(context, ScannerActivity::class.java).putExtra(CARTELLA, folder.path)
    }
}
