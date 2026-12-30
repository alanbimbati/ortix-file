package it.ortix.file.ui

import android.content.Context
import android.content.Intent
import android.os.Environment
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import it.ortix.file.centro.Album
import it.ortix.file.centro.AppOrtix
import it.ortix.file.centro.Centro
import it.ortix.file.centro.Condivisione
import it.ortix.file.centro.Sovrapposizione
import it.ortix.file.centro.Uso
import it.ortix.file.centro.proponibile
import it.ortix.file.motore.Motore
import it.ortix.file.sync.DispositivoInAttesa
import it.ortix.file.sync.StDevice
import it.ortix.file.sync.elenco
import kotlinx.coroutines.launch
import me.zhanghai.android.files.R
import java.io.File
import java.io.IOException

/**
 * Condividere una cartella, o smettere. Ci si arriva dalle schermate di Ortix, oppure dal
 * PendingIntent che [it.ortix.file.centro.CentroProvider] prepara dopo aver riconosciuto l'app che
 * chiede: in quel caso la cartella si assegna anche all'app. Con `condividi_cartella` l'app chiede per
 * una cartella qualunque (un album): non si assegna, l'app ne vede solo lo stato.
 */
class CondivisioneActivity : Schermata() {
    private val centro by lazy { Centro(this) }
    private var changes by mutableIntStateOf(0)

    override fun onResume() {
        super.onResume()
        changes++
    }

    private class Dati(val stato: Condivisione, val dispositivi: List<StDevice>, val ora: String)

    @Composable
    override fun Contenuto() {
        val packageName = intent.getStringExtra(PACCHETTO)
        val app = remember { AppOrtix.installate(this).firstOrNull { it.pacchetto == packageName } }
        if (packageName != null && (app == null || app.uso == Uso.MAI)) {
            finish()
            return
        }
        val revoke = intent.getBooleanExtra(REVOCA, false)
        val asked = intent.getBooleanExtra(CARTELLA, false)
        val type = intent.getStringExtra(TIPO)
        val title = intent.getStringExtra(TITOLO)?.trim()?.take(100)?.ifEmpty { null }
        var directory by remember { mutableStateOf(iniziale(app)) }
        val target = directory
        // Il percorso proposto da un'app si controlla: deve essere una cartella vera e non privata.
        if (target != null && centro.vietata(target)) {
            avviso("«${target.name}» non si sincronizza: resta solo su questo telefono.")
            finish()
            return
        }
        if (target == null || asked && (!proponibile(target.path, volumi(this).map { it.root.path }) ||
                haAccessoAiFile() && !target.isDirectory && !(app != null && centro.preparaPropria(app, target)))
        ) {
            if (asked) avviso("Questa cartella non si può condividere.")
            finish()
            return
        }
        var chosen by remember { mutableStateOf<Set<String>>(emptySet()) }
        var added by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
        var busy by remember { mutableStateOf(false) }
        var question by remember { mutableStateOf<Conferma?>(null) }
        val version by repository.version.collectAsState()
        val engine by Motore.stato.collectAsState()
        // Letto qui perché la schermata si rifaccia al ritorno dal permesso: nell'elenco non basterebbe.
        val access = remember(changes) { haAccessoAiFile() }
        val data by produceState<Dati?>(null, target, version, changes, engine) {
            if (!haAccessoAiFile()) return@produceState
            val state = centro.condivisione(target)
            val now = if (state.id == null) "Non condivisa" else centro.codice(state.percorso).second
            value = Dati(state, centro.dispositivi(), now)
        }
        val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
            val picked = uri?.let { Centro.percorso(this, it) }
            if (picked != null) directory = picked
            else if (uri != null) avviso("Scegli una cartella di questo telefono.")
        }
        val scan = rememberLauncherForActivityResult(QrActivity.Leggi()) { result ->
            result?.let {
                added = added + (it.id to it.nome)
                chosen = chosen + it.id
            }
        }
        val name = title ?: voce(target)?.titolo ?: target.name

        /** Esegue, poi torna a chi ha chiesto. */
        fun run(done: String, block: suspend () -> Unit) {
            if (busy) return
            busy = true
            lifecycleScope.launch {
                try {
                    block()
                    avviso(done)
                    setResult(RESULT_OK)
                    finish()
                } catch (e: IOException) {
                    avviso("Non riuscito: ${e.message}")
                    busy = false
                }
            }
        }

        Pagina(if (revoke) "Smettere di condividere" else "Condividi «$name»", ::finish) { padding ->
            LazyColumn(
                Modifier.padding(padding).padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (!access) {
                    item { ServeAccesso { changes++ } }
                    return@LazyColumn
                }
                val current = data ?: return@LazyColumn
                val state = current.stato
                val shared = state.id != null
                val names = current.dispositivi.associate { it.id to it.name } + added
                item {
                    Riquadro {
                        if (app != null) {
                            Text(
                                when {
                                    revoke -> "${app.nome} chiede di smettere di condividere."
                                    asked -> "${app.nome} chiede di condividere «$name». Decidi tu con chi: " +
                                        "${app.nome} vedrà solo se è aggiornata."
                                    else -> "${app.nome} chiede di condividere la sua cartella. Decidi tu con chi."
                                }
                            )
                        }
                        Text(
                            breve(state.percorso),
                            style = MaterialTheme.typography.titleMedium
                        )
                        Text(current.ora)
                        if (state.dispositivi.isNotEmpty()) {
                            Text("Condivisa con ${elenco(state.dispositivi.map { names[it] ?: it.take(7) })}.")
                        }
                        when (val overlap = state.rapporto) {
                            is Sovrapposizione.Dentro ->
                                Text("Viaggia già dentro «${overlap.nota.nome}»: si gestisce da lì.")
                            is Sovrapposizione.Contiene -> Text(
                                "Contiene già ${elenco(overlap.note.map { "«${it.nome}»" })}: " +
                                    "non ne faccio una seconda sopra."
                            )
                            else -> if (state.segnale) {
                                Text(
                                    "Ha il segnale di un Syncthing (.stfolder) che qui non risulta. " +
                                        "Condividila solo se nessun'altra app la sta usando."
                                )
                            }
                        }
                        if (app != null && !revoke && !shared && !asked) {
                            TextButton(onClick = { picker.launch(null) }) { Text("Cambia cartella") }
                        }
                    }
                }
                // La cartella Ortix intera non può stare sopra quelle condivise da sole: prima si tolgono.
                val overlap = state.rapporto
                if (!revoke && !shared && overlap is Sovrapposizione.Contiene && target.name == "Ortix") item {
                    Riquadro {
                        val singole = elenco(overlap.note.map { "«${it.nome}»" })
                        Text("Per condividere Ortix intera vanno prima smesse di condividere da sole: $singole.")
                        OutlinedButton(onClick = {
                            question = Conferma(
                                "Smettere di condividere da sole?",
                                "$singole: i file restano qui e sugli altri dispositivi. Poi condividi Ortix. " +
                                    "Sugli altri dispositivi togli le vecchie cartelle prima di accettare quella nuova.",
                                "Smetti"
                            ) {
                                lifecycleScope.launch {
                                    try {
                                        overlap.note.forEach { centro.smetti(centro.condivisione(File(it.percorso))) }
                                    } catch (e: IOException) {
                                        avviso("Non riuscito: ${e.message}")
                                    }
                                    changes++
                                }
                            }
                        }) { Text("Smetti di condividerle da sole") }
                    }
                }
                val canShare = !revoke && (shared || state.rapporto == Sovrapposizione.Nessuna)
                if (canShare) {
                    val available = names.filterKeys { it !in state.dispositivi }
                    item {
                        Riquadro {
                            Text(
                                if (shared) "Aggiungi dispositivi" else "Con chi",
                                style = MaterialTheme.typography.labelLarge
                            )
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                available.forEach { (id, device) ->
                                    val on = id in chosen
                                    FilterChip(
                                        on, { chosen = if (on) chosen - id else chosen + id }, { Text(device) },
                                        leadingIcon = if (on) {
                                            { Icon(painterResource(R.drawable.ortix_spunta), null, Modifier.size(18.dp)) }
                                        } else {
                                            null
                                        }
                                    )
                                }
                                AssistChip({ scan.launch(Unit) }, { Text("Aggiungi dispositivo") })
                            }
                            if (!shared) {
                                Text(
                                    "Non è una copia di sicurezza: quello che elimini qui sparisce anche di là.",
                                    style = MaterialTheme.typography.bodyMedium
                                )
                            }
                        }
                    }
                    item {
                        val devices = chosen.mapNotNull { id -> names[id]?.let { DispositivoInAttesa(id, it) } }
                        Button(
                            onClick = {
                                run("Condivisa. Accettala anche sull'altro dispositivo.") {
                                    val album = type?.takeIf { state.id == null }
                                        ?.let { centro.album(state.percorso, it, title) }
                                    centro.condividi(
                                        state,
                                        album?.nome ?: "$name di ${Motore.nomeTelefono(this@CondivisioneActivity)}",
                                        voce(state.percorso)?.soloInvio == true || Album.fotocamera(state.percorso.path),
                                        devices, album?.id
                                    )
                                    app?.let {
                                        if (!asked) centro.assegna(it, state.percorso)
                                        centro.segui(it.pacchetto, state.percorso)
                                    }
                                }
                            },
                            Modifier.fillMaxWidth(), enabled = !busy && devices.isNotEmpty()
                        ) { Text("Condividi") }
                    }
                }
                // Senza niente di nuovo da condividere l'app può comunque imparare dov'è la sua cartella.
                if (app != null && !revoke && (shared || state.rapporto is Sovrapposizione.Dentro) &&
                    if (asked) {
                        state.percorso.path !in centro.assegnazioni.seguite(app.pacchetto)
                    } else {
                        centro.assegnazioni.cartella(app.pacchetto) != state.percorso
                    }
                ) {
                    item {
                        OutlinedButton(onClick = {
                            run("Cartella collegata a ${app.nome}") {
                                if (!asked) centro.assegna(app, state.percorso)
                                centro.segui(app.pacchetto, state.percorso)
                            }
                        }, Modifier.fillMaxWidth()) { Text("Fai vedere lo stato a ${app.nome}") }
                    }
                }
                // Chi è venuto per smettere trova il tasto subito, sopra l'elenco dei dispositivi.
                val fine: LazyListScope.() -> Unit = {
                    if (shared) {
                        item {
                            OutlinedButton(onClick = {
                                question = Conferma(
                                    "Smettere di condividere «${state.nome}»?",
                                    "I file restano qui e sugli altri dispositivi, ma da adesso ognuno va per conto suo.",
                                    "Smetti"
                                ) {
                                    // La cartella resta dell'app: smettere di condividere non gliela toglie.
                                    run("Non è più condivisa") { centro.smetti(state) }
                                }
                            }, Modifier.fillMaxWidth(), enabled = !busy) { Text("Smetti di condividere") }
                        }
                    } else if (revoke && app != null) {
                        item {
                            OutlinedButton(onClick = {
                                run("${app.nome} non vede più la cartella") { centro.togli(app.pacchetto) }
                            }, Modifier.fillMaxWidth()) { Text("Scollega ${app.nome}") }
                        }
                    }
                }
                if (revoke) fine()
                item { Dispositivi(changes) }
                if (!revoke) fine()
            }
        }
        DialogoConferma(question) { question = null }
    }

    /** La cartella indicata, oppure quella dell'app; per la musica quella che Android ha già. */
    private fun iniziale(app: AppOrtix?): File? {
        intent.getStringExtra(PERCORSO)?.let { return File(it) }
        if (app == null) return null
        centro.assegnazioni.cartella(app.pacchetto)?.let { return it }
        @Suppress("DEPRECATION")
        return if (app.cartella == "Musica") {
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC)
        } else {
            centro.proposta(app.copy(cartella = app.cartella.ifEmpty { app.nome }))
        }
    }

    @Suppress("DEPRECATION")
    private fun voce(directory: File): Voce? = Voce.entries.firstOrNull { voce ->
        voce.cartelle.any { Environment.getExternalStoragePublicDirectory(it.first).canonicalFile == directory.canonicalFile }
    }

    companion object {
        private const val PERCORSO = "percorso"
        private const val PACCHETTO = "pacchetto"
        private const val REVOCA = "revoca"
        private const val CARTELLA = "cartella"
        private const val TIPO = "tipo"
        private const val TITOLO = "titolo"

        /** L'app [packageName] chiede di condividere [percorso] senza farsela assegnare. */
        fun intent(context: Context, packageName: String, percorso: String, tipo: String?, titolo: String?): Intent =
            Intent(context, CondivisioneActivity::class.java).setAction("$packageName/$percorso")
                .putExtra(PACCHETTO, packageName).putExtra(PERCORSO, File(percorso).canonicalPath)
                .putExtra(CARTELLA, true).putExtra(TIPO, tipo).putExtra(TITOLO, titolo)

        fun intent(context: Context, directory: File): Intent =
            Intent(context, CondivisioneActivity::class.java).putExtra(PERCORSO, directory.path)

        /** L'azione distingue i due PendingIntent della stessa app. */
        fun intent(context: Context, packageName: String, revoca: Boolean): Intent =
            Intent(context, CondivisioneActivity::class.java).setAction("$packageName/$revoca")
                .putExtra(PACCHETTO, packageName).putExtra(REVOCA, revoca)
    }
}
