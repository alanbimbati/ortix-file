package it.ortix.file.ui

import android.os.Environment
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import androidx.lifecycle.lifecycleScope
import it.ortix.file.centro.AppOrtix
import it.ortix.file.centro.CartellaNota
import it.ortix.file.centro.Centro
import it.ortix.file.centro.Firme
import it.ortix.file.centro.Sovrapposizione
import it.ortix.file.centro.occupata
import it.ortix.file.centro.proponibile
import it.ortix.file.centro.Uso
import it.ortix.file.sync.DispositivoInAttesa
import it.ortix.file.sync.StDevice
import it.ortix.file.sync.elenco
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.zhanghai.android.files.R
import java.io.File
import java.io.IOException

/** Che cosa succede davvero a una cartella scelta per un'app, prima di confermare. */
private fun destino(directory: File, note: List<CartellaNota>): String =
    when (val overlap = Sovrapposizione.di(directory.path, note)) {
        is Sovrapposizione.Uguale -> "Già sincronizzata: resta com'è."
        is Sovrapposizione.Dentro -> "Viaggia già dentro «${overlap.nota.nome}»."
        is Sovrapposizione.Contiene -> "Contiene già ${elenco(overlap.note.map { "«${it.nome}»" })}: scegline un'altra."
        Sovrapposizione.Nessuna -> if (directory.exists()) "C'è già: i suoi file restano." else "Nuova."
    }

/** Percorso senza la parte uguale per tutti. */
internal fun breve(directory: File) = breve(directory.path)

/** Con chi condividere: gli stessi dispositivi per tutte le cartelle di questa schermata. */
@Composable
private fun ScegliDispositivi(devices: List<StDevice>, selected: Set<String>, onChange: (Set<String>) -> Unit) {
    if (devices.isEmpty()) {
        Text("Nessun dispositivo ancora: le cartelle si preparano e si condividono dopo.")
        return
    }
    Text("Con chi", style = MaterialTheme.typography.labelLarge)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        devices.forEach { device ->
            val on = device.id in selected
            FilterChip(
                on, { onChange(if (on) selected - device.id else selected + device.id) }, { Text(device.name) },
                leadingIcon = if (on) {
                    { Icon(painterResource(R.drawable.ortix_spunta), null, Modifier.size(18.dp)) }
                } else {
                    null
                }
            )
        }
    }
}

@Composable
internal fun IconaApp(context: Context, packageName: String) {
    val icon = remember(packageName) { Firme.icona(context, packageName)?.toBitmap(96, 96)?.asImageBitmap() }
    if (icon != null) Image(icon, null, Modifier.size(40.dp))
}

/** Assegna, e condivide solo ciò che non lo è già. Null se è andata, altrimenti il motivo. */
private suspend fun prepara(
    centro: Centro, folders: Map<AppOrtix, File>, devices: List<StDevice>, note: List<CartellaNota>
): String? = try {
    withContext(Dispatchers.IO) {
        folders.forEach { (app, directory) -> centro.assegna(app, directory) }
        val piano = centro.piano(
            folders.map { (app, directory) -> app.nome to directory },
            devices.map { DispositivoInAttesa(it.id, it.name) }, note
        )
        // Senza dispositivi non c'è niente da tenere uguale: si crea solo la cartella.
        if (devices.isNotEmpty() && piano.cartelle.isNotEmpty()) centro.applica(piano)
    }
    null
} catch (e: IOException) {
    e.message ?: "Non riuscito"
}

/** Secondo passo, facoltativo: una cartella per ogni app Ortix installata. */
class AppOrtixActivity : Schermata() {
    private val centro by lazy { Centro(this) }
    private var changes by mutableIntStateOf(0)

    /**
     * Chi ha accettato la cartella di un'app prima della 0.9.2 l'ha in «Ortix/<Nome> di <telefono>», dove
     * l'app non guarda: da qui gliela si dà, senza spostare niente.
     */
    @Composable
    private fun Arrivate(app: AppOrtix, folders: List<CartellaNota>, ask: (Conferma) -> Unit) {
        folders.forEach { folder ->
            val directory = File(folder.percorso)
            Text(
                "Da un altro dispositivo è arrivata «${folder.nome}», in ${breve(directory)}.",
                style = MaterialTheme.typography.bodyMedium
            )
            TextButton(onClick = {
                ask(
                    Conferma(
                        "Usare «${folder.nome}» per ${app.nome}?",
                        "${app.nome} leggerà e scriverà in ${breve(directory)}, che resta sincronizzata com'è. " +
                            "Non si sposta e non si cancella niente: i file della cartella di adesso restano lì.",
                        "Usa questa"
                    ) {
                        try {
                            centro.assegna(app, directory)
                            centro.segui(app.pacchetto, directory)
                            avviso("${app.nome} ora usa ${breve(directory)}")
                        } catch (e: IOException) {
                            avviso(e.message ?: "Non riuscito")
                        }
                        changes++
                    }
                )
            }) { Text("Usa questa") }
        }
    }

    private class Dati(
        val apps: List<Triple<AppOrtix, File?, String>>, val devices: List<StDevice>, val note: List<CartellaNota>,
        /** Per pacchetto: cartelle dell'app arrivate da un altro dispositivo in un posto diverso dal suo. */
        val arrivate: Map<String, List<CartellaNota>>
    )

    override fun onResume() {
        super.onResume()
        changes++
    }

    @Composable
    override fun Contenuto() {
        val version by repository.version.collectAsState()
        // Letto qui perché la schermata si rifaccia al ritorno dal permesso: nell'elenco non basterebbe.
        val access = remember(changes) { haAccessoAiFile() }
        val data by produceState<Dati?>(null, version, changes) {
            value = withContext(Dispatchers.IO) {
                val all = AppOrtix.elenco(this@AppOrtixActivity)
                val shared = centro.condivise()
                val apps = AppOrtix.conCartella(
                    AppOrtix.installate(this@AppOrtixActivity), { centro.conDati(centro.proposta(it)) }
                ) { centro.assegnazioni.cartella(it) != null }
                Dati(
                    apps.map {
                        val directory = centro.assegnazioni.cartella(it.pacchetto)
                        Triple(it, directory, centro.codice(directory).second)
                    }, centro.dispositivi(), centro.note(),
                    apps.associate { app ->
                        app.pacchetto to AppOrtix.arrivate(
                            app, all, shared, centro.assegnazioni.cartella(app.pacchetto)?.path
                        )
                    }
                )
            }
        }
        var excluded by remember { mutableStateOf<Set<String>>(emptySet()) }
        var changed by remember { mutableStateOf<Map<String, File>>(emptyMap()) }
        var devices by remember { mutableStateOf<Set<String>>(emptySet()) }
        var picking by remember { mutableStateOf<AppOrtix?>(null) }
        var question by remember { mutableStateOf<Conferma?>(null) }
        val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri: Uri? ->
            val app = picking
            picking = null
            val directory = uri?.let { Centro.percorso(this, it) }
            if (uri != null && directory == null) avviso("Scegli una cartella di questo telefono.")
            if (app != null && directory != null) changed = changed + (app.pacchetto to directory)
        }
        Pagina("Cartelle delle app Ortix", ::finish) { padding ->
            LazyColumn(
                Modifier.padding(padding).padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item {
                    Gruppo {
                        Riga(
                            R.drawable.ortix_telefono, "App Ortix", "Installa e aggiorna dal catalogo privato",
                            onClick = { vai<CatalogoActivity>() }, trailing = { Freccia() }
                        )
                    }
                }
                if (!access) {
                    item { ServeAccesso { changes++ } }
                    return@LazyColumn
                }
                val current = data
                if (current == null) {
                    item { Text("Cerco le app…") }
                    return@LazyColumn
                }
                if (current.apps.isEmpty()) {
                    item {
                        Text(
                            "Nessuna app Ortix ha ancora una cartella da preparare: ognuna la chiede da sola la " +
                                "prima volta che le serve."
                        )
                    }
                    return@LazyColumn
                }
                item {
                    Text(
                        "Ogni app vede solo la sua cartella, e se è aggiornata. Qui si sceglie dove: i file si " +
                            "spostano dall'app, per esempio da Ortix Note o Ortix Calendario."
                    )
                }
                val todo = current.apps.filter { it.second == null }
                if (todo.isNotEmpty()) {
                    item { Sezione("Da preparare") }
                    items(todo, key = { it.first.pacchetto }) { (app) ->
                        val directory = changed[app.pacchetto] ?: centro.proposta(app)
                        Gruppo {
                            Row(Modifier.padding(12.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                                IconaApp(this@AppOrtixActivity, app.pacchetto)
                                Column(Modifier.weight(1f)) {
                                    Text(app.nome, style = MaterialTheme.typography.bodyLarge)
                                    Text(
                                        "${breve(directory)}. ${destino(directory, current.note)}",
                                        style = MaterialTheme.typography.bodyMedium
                                    )
                                    TextButton(onClick = {
                                        picking = app
                                        picker.launch(null)
                                    }) { Text("Cambia cartella") }
                                    Arrivate(app, current.arrivate[app.pacchetto].orEmpty()) { question = it }
                                }
                                Checkbox(app.pacchetto !in excluded, {
                                    excluded = if (it) excluded - app.pacchetto else excluded + app.pacchetto
                                })
                            }
                        }
                    }
                    item { Riquadro { ScegliDispositivi(current.devices, devices) { devices = it } } }
                    item {
                        val chosen = todo.map { it.first }.filter { it.pacchetto !in excluded }
                            .associateWith { changed[it.pacchetto] ?: centro.proposta(it) }
                        val assigned = centro.assegnazioni.tutte().mapValues { it.value.path } +
                            chosen.entries.associate { it.key.pacchetto to it.value.path }
                        val blocked = chosen.any {
                            Sovrapposizione.di(it.value.path, current.note) is Sovrapposizione.Contiene ||
                                occupata(it.value.path, it.key.pacchetto, assigned) != null
                        }
                        val targets = current.devices.filter { it.id in devices }
                        Button(
                            onClick = {
                                question = Conferma(
                                    "Preparare ${chosen.size} cartelle?".replace("1 cartelle", "1 cartella"),
                                    chosen.map { (app, directory) -> "•  ${app.nome}: ${breve(directory)}" }.joinToString("\n") +
                                        "\n\n" + if (targets.isEmpty()) "Restano su questo telefono."
                                        else "Resteranno uguali su ${elenco(targets.map { it.name })}.",
                                    "Prepara"
                                ) {
                                    lifecycleScope.launch {
                                        avviso(prepara(centro, chosen, targets, current.note) ?: "Pronte")
                                        changes++
                                    }
                                }
                            },
                            Modifier.fillMaxWidth(), enabled = chosen.isNotEmpty() && !blocked
                        ) { Text(if (chosen.size == 1) "Prepara" else "Prepara tutte (${chosen.size})") }
                    }
                }
                item {
                    Gruppo {
                        Riga(
                            R.drawable.ortix_casa, "Tutte le app Ortix", "La cartella Ortix/ in una volta sola",
                            onClick = {
                                @Suppress("DEPRECATION")
                                val tutte = File(Environment.getExternalStorageDirectory(), "Ortix")
                                tutte.mkdirs()
                                startActivity(CondivisioneActivity.intent(this@AppOrtixActivity, tutte))
                            },
                            trailing = { Freccia() }
                        )
                    }
                }
                val ready = current.apps.filter { it.second != null }
                if (ready.isNotEmpty()) {
                    item { Sezione("Pronte") }
                    items(ready, key = { it.first.pacchetto }) { (app, directory, state) ->
                        Gruppo {
                            Row(Modifier.padding(12.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                                IconaApp(this@AppOrtixActivity, app.pacchetto)
                                Column(Modifier.weight(1f)) {
                                    Text(app.nome, style = MaterialTheme.typography.bodyLarge)
                                    Text("${breve(directory!!)}\n$state", style = MaterialTheme.typography.bodyMedium)
                                    FlowRow {
                                        TextButton(onClick = { apriCartella(directory) }) { Text("Apri") }
                                        TextButton(onClick = {
                                            startActivity(RichiestaActivity.intent(this@AppOrtixActivity, app.pacchetto))
                                        }) { Text("Cambia") }
                                        TextButton(onClick = {
                                            question = Conferma(
                                                "Togliere la cartella a ${app.nome}?",
                                                "L'app non la troverà più da sola. I file e la sincronizzazione restano.", "Togli"
                                            ) {
                                                centro.togli(app.pacchetto)
                                                changes++
                                            }
                                        }) { Text("Togli") }
                                    }
                                    Arrivate(app, current.arrivate[app.pacchetto].orEmpty()) { question = it }
                                }
                            }
                        }
                    }
                }
                item { Spacer(Modifier.height(16.dp)) }
            }
        }
        DialogoConferma(question) { question = null }
    }
}

/**
 * Conferma della cartella chiesta da un'altra app. Ci si arriva solo dal PendingIntent che
 * [it.ortix.file.centro.CentroProvider] prepara dopo aver riconosciuto chi chiede.
 */
class RichiestaActivity : Schermata() {
    private val centro by lazy { Centro(this) }
    private var changes by mutableIntStateOf(0)

    override fun onResume() {
        super.onResume()
        changes++
    }

    @Composable
    override fun Contenuto() {
        val app = remember {
            AppOrtix.installate(this).firstOrNull { it.pacchetto == intent.getStringExtra(PACCHETTO) }
        }
        if (app == null || app.uso == Uso.MAI) {
            finish()
            return
        }
        val previous = remember { centro.assegnazioni.cartella(app.pacchetto) }
        var directory by remember {
            val roots = volumi(this).map { it.root.path }
            mutableStateOf(
                Centro.richiesta(
                    intent.getStringExtra(PERCORSO)?.takeIf { proponibile(it, roots) }?.let { File(it) },
                    previous, centro.proposta(app.copy(cartella = app.cartella.ifEmpty { app.nome }))
                )
            )
        }
        var devices by remember { mutableStateOf<Set<String>>(emptySet()) }
        var busy by remember { mutableStateOf(false) }
        // Letto qui perché la schermata si rifaccia al ritorno dal permesso: nell'elenco non basterebbe.
        val access = remember(changes) { haAccessoAiFile() }
        val data by produceState<Pair<List<CartellaNota>, List<StDevice>>?>(null, changes) {
            value = if (haAccessoAiFile()) centro.note() to centro.dispositivi() else null
        }
        val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri: Uri? ->
            val chosen = uri?.let { Centro.percorso(this, it) }
            if (chosen != null) directory = chosen
            else if (uri != null) avviso("Scegli una cartella di questo telefono.")
        }
        Pagina("Una cartella per ${app.nome}", ::finish) { padding ->
            LazyColumn(
                Modifier.padding(padding).padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (!access) {
                    item { ServeAccesso { changes++ } }
                    return@LazyColumn
                }
                val (note, known) = data ?: return@LazyColumn
                val overlap = Sovrapposizione.di(directory.path, note)
                val taken = occupata(
                    directory.path, app.pacchetto, centro.assegnazioni.tutte().mapValues { it.value.path }
                )?.let { owner -> AppOrtix.elenco(this@RichiestaActivity).firstOrNull { it.pacchetto == owner }?.nome ?: owner }
                item {
                    Riquadro {
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            IconaApp(this@RichiestaActivity, app.pacchetto)
                            Text("${app.nome} potrà leggere e scrivere solo qui:")
                        }
                        Text(breve(directory), style = MaterialTheme.typography.titleMedium)
                        Text(destino(directory, note))
                        if (taken != null) {
                            Text("È già la cartella di $taken: scegline un'altra.", color = MaterialTheme.colorScheme.error)
                        }
                        if (previous != null && previous.path != directory.path) {
                            Text(
                                "Ora è ${breve(previous)}. Qui non si sposta e non si cancella niente, e la " +
                                    "condivisione di quella cartella resta com'è."
                            )
                        }
                        TextButton(onClick = { picker.launch(null) }) { Text("Cambia cartella") }
                    }
                }
                if (overlap == Sovrapposizione.Nessuna) {
                    item { Riquadro { ScegliDispositivi(known, devices) { devices = it } } }
                }
                item {
                    Button(
                        onClick = {
                            busy = true
                            lifecycleScope.launch {
                                val error = prepara(
                                    centro, mapOf(app to directory), known.filter { it.id in devices }, note
                                )
                                busy = false
                                if (error != null) return@launch avviso(error)
                                // Condivisa con la sua conferma: l'app ne vede lo stato anche se poi cambia cartella.
                                if (overlap != Sovrapposizione.Nessuna || known.any { it.id in devices }) {
                                    centro.segui(app.pacchetto, directory)
                                }
                                setResult(Activity.RESULT_OK)
                                finish()
                            }
                        },
                        Modifier.fillMaxWidth(), enabled = !busy && taken == null && overlap !is Sovrapposizione.Contiene
                    ) { Text("Conferma") }
                }
            }
        }
    }

    companion object {
        private const val PACCHETTO = "pacchetto"
        private const val PERCORSO = "percorso"

        fun intent(context: Context, packageName: String, proposed: String? = null): Intent =
            Intent(context, RichiestaActivity::class.java).putExtra(PACCHETTO, packageName)
                .putExtra(PERCORSO, proposed)
    }
}
