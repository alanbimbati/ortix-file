package it.ortix.file.ui

import android.Manifest
import android.app.Application
import android.content.Intent
import android.os.Build
import android.os.Environment
import android.os.PowerManager
import android.text.format.Formatter
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.core.content.getSystemService
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import it.ortix.file.centro.CartellaNota
import it.ortix.file.centro.Centro
import it.ortix.file.centro.Sovrapposizione
import it.ortix.file.motore.Motore
import it.ortix.file.motore.Piano
import it.ortix.file.motore.SempreAcceso
import it.ortix.file.sync.CartellaDaCreare
import it.ortix.file.sync.DispositivoInAttesa
import it.ortix.file.sync.elenco
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.zhanghai.android.files.R
import java.io.File
import java.io.IOException

/** Le cartelle che Android ha già. Restano dove sono: non si sposta e non si copia niente. */
enum class Voce(
    val titolo: String, val icona: Int, val cartelle: List<Pair<String, String>>,
    /** Le foto partono e basta: chi le riceve non può cambiare né cancellare quelle del telefono. */
    val soloInvio: Boolean
) {
    FOTO("Foto", R.drawable.ortix_foto, listOf(Environment.DIRECTORY_DCIM to "Foto"), true),
    MUSICA("Musica", R.drawable.audio_icon_white_24dp, listOf(Environment.DIRECTORY_MUSIC to "Musica"), false),
    DOCUMENTI(
        "Documenti", R.drawable.document_icon_white_24dp, listOf(Environment.DIRECTORY_DOCUMENTS to "Documenti"), false
    ),
    VIDEO("Video", R.drawable.video_icon_white_24dp, listOf(Environment.DIRECTORY_MOVIES to "Video"), false),
    IMMAGINI("Immagini", R.drawable.image_icon_white_24dp, listOf(Environment.DIRECTORY_PICTURES to "Immagini"), true),
    DOWNLOAD(
        "Download", R.drawable.download_icon_white_24dp, listOf(Environment.DIRECTORY_DOWNLOADS to "Download"), false
    )
}

/** Una voce dopo averla guardata sul disco. */
class VoceVista(
    val voce: Voce, val file: Int, val byte: Long,
    /** Cartelle che si possono condividere adesso, con il nome da mostrare. */
    val libere: List<Pair<File, String>>,
    /** Perché alcune non si possono, o null. */
    val nota: String?,
    /** Hanno solo il segnale di un Syncthing che non risponde. */
    val segnale: List<File>
)

class SincronizzaModel(application: Application) : AndroidViewModel(application) {
    private val centro = Centro(application)
    var voci by mutableStateOf<List<VoceVista>?>(null)
        private set
    var altro by mutableStateOf<String?>(null)
        private set
    /** Codice → nome, già collegati o appena aggiunti. */
    var dispositivi by mutableStateOf<Map<String, String>>(emptyMap())
        private set
    private var nuovi = emptyMap<String, String>()
    var accese by mutableStateOf<Set<Voce>>(emptySet())
        private set
    var scelti by mutableStateOf<Map<Voce, Set<String>>>(emptyMap())
        private set
    var lavoro by mutableStateOf(false)
        private set
    var errore by mutableStateOf<String?>(null)
        private set
    /** Compare dopo la partenza: nomi delle cartelle e dei dispositivi. */
    var partita by mutableStateOf<Piano?>(null)
        private set
    private val riprese = mutableSetOf<String>()

    fun leggi() {
        viewModelScope.launch {
            altro = centro.altroSyncthing()
            dispositivi = centro.dispositivi().associate { it.id to it.name } + nuovi
            val known = centro.note()
            voci = withContext(Dispatchers.IO) { Voce.entries.map { guarda(it, known) } }
        }
    }

    private suspend fun guarda(voce: Voce, known: List<CartellaNota>): VoceVista {
        var count = 0
        var size = 0L
        val free = mutableListOf<Pair<File, String>>()
        val notes = mutableListOf<String>()
        val marked = mutableListOf<File>()
        for ((type, label) in voce.cartelle) {
            @Suppress("DEPRECATION")
            val directory = Environment.getExternalStoragePublicDirectory(type)
            val state = Sovrapposizione.di(directory.path, known.filter { it.percorso !in riprese })
            val stale = state is Sovrapposizione.Uguale && !centro.condivisaDavvero(directory)
            when {
                state == Sovrapposizione.Nessuna -> free += directory to label
                stale -> {
                    marked += directory
                    notes += "«${directory.name}» ha il segnale di un Syncthing (.stfolder) che qui non risulta."
                }
                state is Sovrapposizione.Uguale -> notes += "«${directory.name}» è già sincronizzata."
                state is Sovrapposizione.Dentro ->
                    notes += "«${directory.name}» viaggia già dentro «${state.nota.nome}»."
                state is Sovrapposizione.Contiene ->
                    notes += "«${directory.name}» contiene già ${elenco(state.note.map { "«${it.nome}»" })}, " +
                        "sincronizzata per conto suo: non ne faccio una seconda sopra."
            }
            directory.walkTopDown().onEnter { it == directory || !it.name.startsWith(".") }
                .filter { it.isFile && !it.name.startsWith(".") }.forEach {
                    count++
                    size += it.length()
                }
        }
        return VoceVista(voce, count, size, free, notes.joinToString(" ").ifEmpty { null }, marked)
    }

    fun accendi(voce: Voce, on: Boolean) {
        accese = if (on) accese + voce else accese - voce
    }

    fun scegli(voce: Voce, id: String) {
        val current = scelti[voce].orEmpty()
        scelti = scelti + (voce to if (id in current) current - id else current + id)
    }

    fun aggiungi(voce: Voce, id: String, name: String) {
        nuovi = nuovi + (id to name)
        dispositivi = dispositivi + (id to (dispositivi[id] ?: name))
        scelti = scelti + (voce to scelti[voce].orEmpty() + id)
    }

    /** Gli stessi dispositivi della prima voce che ne ha, per tutte quelle accese. */
    fun stessiPerTutto() {
        val source = accese.sorted().firstNotNullOfOrNull { scelti[it]?.ifEmpty { null } } ?: return
        scelti = scelti + accese.associateWith { source }
    }

    /** Il segnale è di un Syncthing che non c'è più: la cartella si può usare. */
    fun riprendi(files: List<File>) {
        riprese += files.map { it.path }
        leggi()
    }

    val mancanti: List<Voce> get() = accese.sorted().filter { scelti[it].isNullOrEmpty() }

    fun piano(): Piano {
        val phone = Motore.nomeTelefono(getApplication())
        val folders = voci.orEmpty().filter { it.voce in accese }.flatMap { seen ->
            seen.libere.map { (directory, label) ->
                CartellaDaCreare(
                    Centro.nuovoId(label), "$label di $phone", directory.path, seen.voce.soloInvio,
                    scelti[seen.voce].orEmpty().toList()
                )
            }
        }
        val ids = folders.flatMap { it.dispositivi }.distinct()
        return Piano(ids.map { DispositivoInAttesa(it, dispositivi.getValue(it)) }, folders)
    }

    fun parti() {
        if (lavoro) return
        lavoro = true
        errore = null
        val piano = piano()
        viewModelScope.launch {
            try {
                centro.applica(piano)
                partita = piano
            } catch (e: IOException) {
                errore = "Non è partita: ${e.message}"
            } finally {
                lavoro = false
            }
        }
    }
}

/** Primo avvio: che cosa, con chi, via. */
class SincronizzaActivity : Schermata() {
    private val model by viewModels<SincronizzaModel>()
    private var resumes by mutableIntStateOf(0)

    override fun onResume() {
        super.onResume()
        resumes++
        if (haAccessoAiFile()) model.leggi()
    }

    @Composable
    override fun Contenuto() {
        val access = remember(resumes) { haAccessoAiFile() }
        LaunchedEffect(access) { if (access) model.leggi() }
        val done = model.partita
        var question by remember { mutableStateOf<Conferma?>(null) }
        Pagina(if (done == null) "Che cosa sincronizzi" else "Ci siamo", ::finish) { padding ->
            Column(Modifier.padding(padding).fillMaxSize()) {
                LazyColumn(
                    Modifier.weight(1f).padding(horizontal = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    val other = model.altro
                    val items = model.voci
                    when {
                        !access -> item { ServeAccesso { resumes++; model.leggi() } }
                        done != null -> item { Partita(done) }
                        other != null -> item { AltroMotore(other) }
                        items == null -> item { Text("Guardo le cartelle…") }
                        else -> {
                            items(items, key = { it.voce }) { Scheda(it) { asked -> question = asked } }
                            item { DaSapere() }
                        }
                    }
                    item { Spacer(Modifier.height(8.dp)) }
                }
                if (access && done == null && model.altro == null && model.voci != null) Riepilogo()
            }
        }
        DialogoConferma(question) { question = null }
    }

    @Composable
    private fun Scheda(seen: VoceVista, ask: (Conferma) -> Unit) = Gruppo {
        val voce = seen.voce
        val on = voce in model.accese
        val amount = if (seen.file == 0) "Vuota: partirà quello che aggiungerai"
        else "${file(seen.file)}, ${Formatter.formatShortFileSize(this@SincronizzaActivity, seen.byte)}"
        Interruttore(voce.titolo, amount, on, seen.libere.isNotEmpty(), voce.icona) { model.accendi(voce, it) }
        seen.nota?.let {
            Text(
                it, Modifier.padding(start = 56.dp, end = 16.dp, bottom = 12.dp),
                style = MaterialTheme.typography.bodyMedium
            )
        }
        if (seen.segnale.isNotEmpty()) {
            TextButton(
                onClick = {
                    ask(
                        Conferma(
                            "Ricominciare da Ortix?",
                            "Fallo solo se nessun'altra app tiene uguale questa cartella: due Syncthing " +
                                "sugli stessi file li rovinano. I file non vengono toccati.",
                            "Non la usa più nessuno"
                        ) { model.riprendi(seen.segnale) }
                    )
                },
                Modifier.padding(start = 44.dp)
            ) { Text("Non la uso più altrove") }
        }
        if (on) ConChi(voce)
    }

    @Composable
    private fun ConChi(voce: Voce) {
        val scan = rememberLauncherForActivityResult(QrActivity.Leggi()) { result ->
            result?.let { model.aggiungi(voce, it.id, it.nome) }
        }
        Column(Modifier.padding(start = 56.dp, end = 16.dp, bottom = 12.dp)) {
            Text("Con chi", style = MaterialTheme.typography.labelLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                model.dispositivi.forEach { (id, name) ->
                    val selected = id in model.scelti[voce].orEmpty()
                    FilterChip(
                        selected, { model.scegli(voce, id) }, { Text(name) },
                        leadingIcon = if (selected) {
                            { Icon(painterResource(R.drawable.ortix_spunta), null, Modifier.size(18.dp)) }
                        } else {
                            null
                        }
                    )
                }
                AssistChip(
                    { scan.launch(Unit) }, { Text("Aggiungi dispositivo") },
                    leadingIcon = { Icon(painterResource(R.drawable.ortix_qr), null, Modifier.size(18.dp)) }
                )
            }
        }
    }

    @Composable
    private fun DaSapere() = Riquadro {
        Text("Non è una copia di sicurezza", style = MaterialTheme.typography.titleMedium)
        Text("Se elimini un file da qui, sparisce anche dagli altri dispositivi.")
        Text(
            "Le foto partono soltanto: chi le riceve non può cancellare le tue. Per il resto, quello " +
                "che gli altri cambiano o eliminano resta qui 30 giorni in «File conservati»."
        )
        Text(
            "Per recuperare anche quello che elimini tu, attiva il cestino sul dispositivo che riceve: " +
                "in Syncthing, nella cartella, «Controllo versione dei file» → «Cestino»."
        )
    }

    @Composable
    private fun Riepilogo() = Surface(
        Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.surfaceContainerHigh
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val active = model.accese.sorted()
            val different = active.size > 1 && active.map { model.scelti[it].orEmpty() }.distinct().size > 1
            if (different) {
                OutlinedButton(onClick = model::stessiPerTutto) { Text("Stessi dispositivi per tutto") }
            }
            Text(
                when {
                    active.isEmpty() -> "Niente è condiviso. Accendi quello che vuoi sincronizzare."
                    model.mancanti.isNotEmpty() ->
                        "Scegli con chi: ${elenco(model.mancanti.map { it.titolo })}."
                    else -> frase(active)
                }
            )
            model.errore?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            val notifications = rememberLauncherForActivityResult(
                ActivityResultContracts.RequestPermission()
            ) { model.parti() }
            Button(
                onClick = {
                    // La notifica dice quando lavora; se è negata, si parte lo stesso.
                    if (Build.VERSION.SDK_INT >= 33) notifications.launch(Manifest.permission.POST_NOTIFICATIONS)
                    else model.parti()
                },
                Modifier.fillMaxWidth(),
                enabled = active.isNotEmpty() && model.mancanti.isEmpty() && !model.lavoro
            ) { Text("Inizia a sincronizzare") }
        }
    }

    /** «Foto (120 file) su Pc; Musica (3 file) su Pc e Nas.» */
    private fun frase(active: List<Voce>): String {
        val seen = model.voci.orEmpty().associateBy { it.voce }
        return active.groupBy { model.scelti[it].orEmpty() }.map { (ids, items) ->
            elenco(items.map { "${it.titolo} (${file(seen.getValue(it).file)})" }) + " su " +
                elenco(ids.map { model.dispositivi.getValue(it) })
        }.joinToString("; ") + "."
    }

    @Composable
    private fun Partita(piano: Piano) = Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Riquadro {
            Text(
                "Adesso, su ${elenco(piano.dispositivi.map { it.nome })}",
                style = MaterialTheme.typography.titleMedium
            )
            Text(
                "Apri Syncthing e accetta prima «${Motore.nomeTelefono(this@SincronizzaActivity)}», poi " +
                    "${elenco(piano.cartelle.map { "«${it.nome}»" })}. Se lo conosce già, accetta solo le cartelle."
            )
        }
        val exempt = getSystemService<PowerManager>()!!.isIgnoringBatteryOptimizations(packageName)
        if (!exempt && resumes >= 0) {
            Riquadro {
                Text("A schermo spento", style = MaterialTheme.typography.titleMedium)
                Text("Android può fermare la sincronizzazione. Per evitarlo, consenti a Ortix di ignorare il risparmio energetico.")
                OutlinedButton(onClick = {
                    SempreAcceso.chiediEsenzione(this@SincronizzaActivity)
                }) { Text("Consenti") }
            }
        }
        Button(onClick = {
            vai<CentroActivity>()
            finish()
        }, Modifier.fillMaxWidth()) { Text("Fine") }
    }
}

/** C'è già un Syncthing: due strade, mai due motori sugli stessi file. */
@Composable
fun Schermata.AltroMotore(name: String) = Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
    Riquadro {
        Text("Qui c'è già $name", style = MaterialTheme.typography.titleMedium)
        Text(
            "Due app non possono tenere uguali le stesse cartelle. Scegli chi lo fa: le altre app Ortix " +
                "funzionano in tutti e due i casi."
        )
    }
    Riquadro {
        Text("Passa a Ortix", style = MaterialTheme.typography.titleMedium)
        Text(
            "Ortix include Syncthing. Porti qui cartelle e dispositivi con il file esportato, poi " +
                "l'altra app si ferma. Gli altri dispositivi non si accorgono del cambio."
        )
        Button(onClick = { vai<ImportaActivity>() }) { Text("Passa a Ortix") }
    }
    Riquadro {
        Text("Tieni $name", style = MaterialTheme.typography.titleMedium)
        Text("Copi la sua chiave una volta sola. Cartelle e dispositivi restano come sono.")
        OutlinedButton(onClick = { vai<CollegaActivity>() }) { Text("Collega") }
    }
}
