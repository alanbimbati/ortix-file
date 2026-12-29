package it.ortix.file.ui

import android.os.Environment
import android.text.format.Formatter
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import it.ortix.file.centro.Centro
import it.ortix.file.centro.Sovrapposizione
import it.ortix.file.motore.Motore
import it.ortix.file.motore.Piano
import it.ortix.file.sync.Problema
import it.ortix.file.sync.StatoComune
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.zhanghai.android.files.R
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.settings.SettingsActivity
import me.zhanghai.android.files.util.valueCompat
import java.io.File

/** Pagina iniziale: prima lo stato di Syncthing, poi i file. */
class HomeActivity : Schermata() {
    private var resumes by mutableIntStateOf(0)

    override fun onResume() {
        super.onResume()
        resumes++
        it.ortix.file.motore.SempreAcceso.primaVolta(this)
    }

    private var question by mutableStateOf<Conferma?>(null)

    @Composable
    override fun Contenuto() {
        val access = remember(resumes) { haAccessoAiFile() }
        val volumes = remember(resumes) { volumi(this) }
        val version by repository.version.collectAsState()
        var all by remember { mutableStateOf(false) }
        val current by produceState<Quadro?>(null, version, resumes, access) {
            if (access) value = leggiQuadro(this@HomeActivity)
        }
        Pagina("Ortix", null, actions = {
            IconButton(onClick = { apriCartella(volumi(this).first().root) }) {
                Icon(painterResource(R.drawable.directory_icon_white_24dp), "Sfoglia")
            }
            IconButton(onClick = { vai<SettingsActivity>() }) {
                Icon(painterResource(R.drawable.settings_icon_white_24dp), "Impostazioni")
            }
        }) { padding ->
            LazyColumn(
                Modifier.padding(padding).padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (!access) {
                    item { ServeAccesso { resumes++ } }
                } else {
                    item { StatoSyncthing(current) }
                    item { Sezione("Le tue cartelle") }
                    item { Gruppo { PRINCIPALI.forEach { VocePrincipale(it, version, resumes) } } }
                    val folders = current?.folders.orEmpty()
                    if (folders.isNotEmpty()) {
                        item { Sezione("Cartelle collegate") }
                        item {
                            Gruppo {
                                val shown = if (all) folders else folders.take(FOLDERS)
                                shown.forEach { (root, sync) -> CartellaCollegata(root, sync) }
                                if (shown.size < folders.size) {
                                    TextButton(onClick = { all = true }) {
                                        Text("Mostra tutte (${folders.size})")
                                    }
                                }
                            }
                        }
                    }
                    item { Sezione("Categorie") }
                    items(Categoria.entries.chunked(3)) { row ->
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            row.forEach { VoceCategoria(it, Modifier.weight(1f)) }
                        }
                    }
                    item { Sezione("Memorie") }
                    item { Gruppo { volumes.forEach { VoceVolume(it) } } }
                    val favorites = Settings.BOOKMARK_DIRECTORIES.valueCompat
                    if (resumes >= 0 && favorites.isNotEmpty()) {
                        item { Sezione("Preferiti") }
                        item {
                            Gruppo {
                                favorites.forEach { favorite ->
                                    Riga(R.drawable.directory_icon_white_24dp, favorite.name,
                                        favorite.path.toString(), onClick = {
                                            apriCartella(File(favorite.path.toString()))
                                        })
                                }
                            }
                        }
                    }
                    item { Sezione("Strumenti") }
                    item { Gruppo { Strumenti(folders.isNotEmpty()) } }
                }
                item { Spacer(Modifier.height(16.dp)) }
            }
        }
        DialogoConferma(question) { question = null }
    }

    @Composable
    private fun Strumenti(hasFolders: Boolean) {
        if (repository.isConfigured) {
            Riga(
                R.drawable.ortix_solo_qui, "Solo su questo telefono",
                "Trova i file senza copie altrove", onClick = { vai<SoloQuiActivity>() },
                trailing = { Freccia() }
            )
        }
        if (repository.isConfigured || hasFolders) {
            Riga(
                R.drawable.ortix_conflitto, "Conflitti", "File cambiati su due dispositivi",
                onClick = { vai<ConflittiActivity>() }, trailing = { Freccia() }
            )
        }
        Riga(
            R.drawable.ortix_collegata, "Sincronizzazione", "Cartelle, dispositivi e app Ortix",
            onClick = { vai<CentroActivity>() }, trailing = { Freccia() }
        )
        Riga(
            R.drawable.ortix_cestino, "Cestino", "Non si svuota da solo",
            onClick = { vai<CestinoActivity>() }, trailing = { Freccia() }
        )
    }

    @Composable
    private fun VoceCategoria(category: Categoria, modifier: Modifier) {
        val total by produceState<Long?>(null, resumes) {
            value = withContext(Dispatchers.IO) { category.totalSize(this@HomeActivity) }
        }
        Card(
            onClick = { startActivity(CategoriaActivity.intent(this, category)) }, modifier = modifier,
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceContainer
            )
        ) {
            Column(
                Modifier.fillMaxWidth().padding(vertical = 14.dp, horizontal = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Icon(
                    painterResource(category.icon), null, Modifier.size(28.dp),
                    MaterialTheme.colorScheme.primary
                )
                Text(
                    category.title, style = MaterialTheme.typography.labelLarge, maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    total?.let { Formatter.formatShortFileSize(this@HomeActivity, it) } ?: "…",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }

    /** Le cartelle di Android in primo piano. Un tocco mostra con chi; non condivide niente da solo. */
    @Composable
    private fun VocePrincipale(voce: Voce, version: Int, resumes: Int) {
        @Suppress("DEPRECATION")
        val directory = remember { Environment.getExternalStoragePublicDirectory(voce.cartelle.single().first) }
        val engine by Motore.stato.collectAsState()
        val state by produceState("…", version, resumes, engine) {
            val centro = Centro(this@HomeActivity)
            val shared = centro.condivisione(directory)
            value = when {
                shared.id != null -> centro.codice(directory.canonicalFile).second
                shared.segnale -> "Ha il segnale di un Syncthing che qui non risulta"
                shared.rapporto is Sovrapposizione.Dentro -> "Viaggia dentro «${shared.rapporto.nota.nome}»"
                shared.rapporto is Sovrapposizione.Contiene -> "Contiene cartelle già condivise"
                else -> "Non condivisa"
            }
        }
        val name = if (voce == Voce.FOTO) "Foto (DCIM)" else voce.titolo
        Riga(
            voce.icona, name, state, MaterialTheme.colorScheme.primary,
            onClick = { startActivity(CondivisioneActivity.intent(this, directory)) },
            trailing = {
                IconButton(onClick = { apriCartella(directory) }) {
                    Icon(painterResource(R.drawable.directory_icon_white_24dp), "Apri $name")
                }
            }
        )
    }

    /** Chi sincronizza e l'azione che serve adesso. Passare a Ortix è sempre in vista. */
    @Composable
    private fun StatoSyncthing(current: Quadro?) {
        CartaStato(current?.summary, onClick = { vai<CentroActivity>() }) {
            if (current == null) return@CartaStato
            Spiegazione(current)
            val other = current.altra
            when {
                current.interna -> {
                    Text("Sincronizza il Syncthing dentro Ortix.")
                    if (current.summary.state == StatoComune.SPENTO) {
                        Button(onClick = { vai<CentroActivity>() }) { Text("Vedi che cosa serve") }
                    }
                }
                other != null -> {
                    Text("Ortix include Syncthing: può fare tutto da sé, al posto di $other.")
                    Button(onClick = { vai<ImportaActivity>() }) { Text("Passa a Ortix") }
                    when {
                        current.problem != null && current.problem != Problema.NON_RAGGIUNGIBILE ->
                            TextButton(onClick = { vai<CollegaActivity>() }) { Text("Rivedi il collegamento") }
                        current.installed ->
                            TextButton(onClick = { AppSyncthing.openOrFind(this@HomeActivity) }) {
                                Text("Apri $other (app esterna)")
                            }
                        else -> TextButton(onClick = { repository.invalidate() }) { Text("Ricontrolla") }
                    }
                    if (!repository.isConfigured) {
                        TextButton(onClick = { vai<CollegaActivity>() }) { Text("Continua con $other") }
                    }
                }
                else -> {
                    Text("Syncthing è già dentro Ortix: non serve installare altro.")
                    Button(onClick = { chiediAvvio() }) { Text("Avvia Syncthing in Ortix") }
                    TextButton(onClick = { vai<SincronizzaActivity>() }) {
                        Text("Scegli che cosa sincronizzare")
                    }
                }
            }
        }
    }

    private fun chiediAvvio() {
        question = confermaAvvio { lifecycleScope.launch { Centro(this@HomeActivity).applica(Piano(emptyList(), emptyList())) } }
    }

    @Composable
    private fun VoceVolume(volume: Volume) {
        val used = Formatter.formatShortFileSize(this, volume.used)
        val total = Formatter.formatShortFileSize(this, volume.total)
        Riga(
            if (volume.primary) R.drawable.ortix_telefono else R.drawable.ortix_scheda_sd,
            volume.name, "$used usati su $total", MaterialTheme.colorScheme.primary,
            onClick = { apriCartella(volume.root) },
            trailing = {
                TextButton(onClick = {
                    startActivity(SpazioActivity.intent(this@HomeActivity, volume.root))
                }) { Text("Spazio") }
            }
        )
        LinearProgressIndicator(
            progress = { if (volume.total > 0) volume.used.toFloat() / volume.total else 0f },
            modifier = Modifier.fillMaxWidth().padding(start = 56.dp, end = 16.dp, bottom = 14.dp)
        )
    }

    private companion object {
        const val FOLDERS = 5
        val PRINCIPALI = listOf(Voce.FOTO, Voce.MUSICA, Voce.DOCUMENTI, Voce.VIDEO)
    }
}
