package it.ortix.file.ui

import android.content.Context
import android.content.Intent
import android.text.format.Formatter
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import it.ortix.file.centro.Album
import it.ortix.file.centro.AppOrtix
import it.ortix.file.centro.Centro
import it.ortix.file.centro.Sovrapposizione
import it.ortix.file.centro.Strada
import it.ortix.file.motore.AltriSyncthing
import it.ortix.file.motore.Consumo
import it.ortix.file.motore.Fase
import it.ortix.file.motore.Guardia
import it.ortix.file.motore.ImpostazioniMotore
import it.ortix.file.motore.Motore
import it.ortix.file.motore.MotoreService
import it.ortix.file.motore.SempreAcceso
import it.ortix.file.motore.Piano
import it.ortix.file.sync.CartellaDaCreare
import it.ortix.file.sync.CartellaOfferta
import it.ortix.file.sync.ComandiSyncthing
import it.ortix.file.sync.DispositivoInAttesa
import it.ortix.file.sync.RepositorySync
import it.ortix.file.sync.StFolder
import it.ortix.file.sync.StSnapshot
import it.ortix.file.sync.SyncthingException
import it.ortix.file.sync.elenco
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.zhanghai.android.files.R
import java.io.File
import java.io.IOException

/** Una parte sola del centro, per arrivarci direttamente dalle Impostazioni. */
enum class SezioneCentro(val titolo: String) {
    CARTELLE("Cartelle"), DISPOSITIVI("Dispositivi"), CONDIZIONI("Quando sincronizzare"), AVANZATE("Opzioni tecniche")
}

/** Il centro: stato, quando lavora, cartelle, dispositivi e tutto il resto, nelle due strade. */
class CentroActivity : Schermata() {
    private val centro by lazy { Centro(this) }
    private val settings by lazy { ImpostazioniMotore(this) }
    private var resumes by mutableIntStateOf(0)
    private var question by mutableStateOf<Conferma?>(null)
    private var arrival by mutableStateOf<Arrivo?>(null)

    /** Una cartella offerta da un altro dispositivo, dopo aver guardato dove andrebbe. */
    private class Arrivo(
        val offer: CartellaOfferta, val from: String, val snapshot: StSnapshot, val directory: File,
        /** L'app a cui appartiene, se si riconosce e la sua cartella è libera. */
        val app: AppOrtix?,
        /** Vero se all'app si può assegnare: è installata e non ne usa un'altra. */
        val assegna: Boolean,
        /** La cartella diversa che l'app usa già. */
        val altra: File?,
        /** Nella destinazione ci sono già dei file. */
        val piena: Boolean,
        /** Dove va se si sceglie di non unirla; null se non c'è alternativa. */
        val separata: File?,
        /** La cartella condivisa che contiene l'album in arrivo. */
        val parent: File?, val nota: String?
    )
    private val section by lazy {
        intent.getStringExtra(SEZIONE)?.let { name -> SezioneCentro.entries.firstOrNull { it.name == name } }
    }

    /** Senza una sezione richiesta si vede tutto. */
    private fun mostra(vararg sections: SezioneCentro) = section == null || section in sections

    private class Attese(val devices: List<DispositivoInAttesa>, val folders: List<CartellaOfferta>)

    override fun onResume() {
        super.onResume()
        resumes++
        // Se Android aveva fermato tutto, aprire l'app basta a riprendere.
        MotoreService.aggiorna(this)
        SempreAcceso.primaVolta(this)
    }

    /** Ogni modifica passa da qui: l'errore si dice, lo stato si rilegge. */
    private fun esegui(done: String? = null, block: (ComandiSyncthing) -> Unit) {
        lifecycleScope.launch {
            try {
                repository.commands(block)
                done?.let { avviso(it) }
            } catch (e: IOException) {
                avviso((e as? SyncthingException)?.problema?.testo ?: "Non riuscito: ${e.message}")
            }
            resumes++
        }
    }

    @Composable
    override fun Contenuto() {
        val version by repository.version.collectAsState()
        val engine by Motore.stato.collectAsState()
        val access = remember(resumes) { haAccessoAiFile() }
        val current by produceState<Quadro?>(null, version, engine, resumes) {
            value = leggiQuadro(this@CentroActivity)
        }
        val road = remember(version, engine, resumes) { centro.strada }
        val other by produceState<String?>(null, road, resumes) { value = centro.altroSyncthing() }
        val snapshot by produceState<StSnapshot?>(null, version, engine, resumes) {
            value = if (!repository.isConfigured || road == Strada.INTERNA && engine.fase != Fase.ACCESO) null
            else try { repository.currentSnapshot() } catch (e: SyncthingException) { null }
        }
        val waiting by produceState<Attese?>(null, version, snapshot) {
            value = if (snapshot == null) null else withContext(Dispatchers.IO) {
                try {
                    repository.read { Attese(it.pendingDevices(), it.pendingFolders()) }
                } catch (e: IOException) {
                    null
                }
            }
        }
        Pagina(section?.titolo ?: "Sincronizzazione", ::finish) { padding ->
            LazyColumn(
                Modifier.padding(padding).padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (!access) {
                    item { ServeAccesso { resumes++ } }
                    return@LazyColumn
                }
                item { CartaStato(current?.summary) { Spiegazione(current) } }
                when (road) {
                    Strada.NESSUNA -> {
                        // Le condizioni si possono scegliere prima di avviare: non accendono niente.
                        if (section == SezioneCentro.CONDIZIONI) item { MotoreInterno(engine.fase, master = false) }
                        else if (mostra(SezioneCentro.CARTELLE, SezioneCentro.DISPOSITIVI)) item {
                            val name = other
                            if (name != null) AltroMotore(name) else Inizio()
                        }
                    }
                    Strada.INTERNA -> if (mostra(SezioneCentro.CONDIZIONI)) item { MotoreInterno(engine.fase, current = current) }
                    Strada.ESTERNA -> if (mostra(SezioneCentro.CONDIZIONI)) item {
                        Riquadro {
                            Text("La sincronizzazione la fa un'app esterna. Qui la vedi e la comandi con la sua chiave.")
                            if (section == SezioneCentro.CONDIZIONI) Text("Quando sincronizzare si sceglie in quell'app.")
                            Text("Ortix include Syncthing: può prendere il suo posto.")
                            Button(onClick = { vai<ImportaActivity>() }) { Text("Passa a Ortix") }
                            TextButton(onClick = { vai<CollegaActivity>() }) { Text("Collegamento") }
                        }
                    }
                }
                if (mostra(SezioneCentro.CARTELLE, SezioneCentro.DISPOSITIVI)) {
                    waiting?.let { if (it.devices.isNotEmpty() || it.folders.isNotEmpty()) item { DaAccettare(it, snapshot!!) } }
                }
                if (road != Strada.NESSUNA) {
                    if (mostra(SezioneCentro.CARTELLE)) item { Cartelle(current, snapshot) }
                    if (mostra(SezioneCentro.DISPOSITIVI)) item { Dispositivi(resumes) }
                }
                if (section == null) {
                    item { Sezione("App Ortix") }
                    item {
                        Gruppo {
                            Riga(
                                R.drawable.ortix_casa, "Cartelle delle app Ortix", "Ognuna trova da sola la sua",
                                onClick = { vai<AppOrtixActivity>() }, trailing = { Freccia() }
                            )
                            Riga(
                                R.drawable.ortix_conflitto, "Conflitti", "File cambiati su due dispositivi",
                                onClick = { vai<ConflittiActivity>() }, trailing = { Freccia() }
                            )
                        }
                    }
                    if (road == Strada.INTERNA && engine.fase == Fase.ACCESO) item { ConsumoMotore() }
                }
                if (mostra(SezioneCentro.AVANZATE)) item { Avanzate(road, snapshot != null) }
                item { Spacer(Modifier.height(16.dp)) }
            }
        }
        DialogoConferma(question) { question = null }
        arrival?.let { DialogoArrivo(it) { arrival = null } }
    }

    @Composable
    private fun Inizio() = Riquadro {
        Text("Foto, musica e documenti uguali su più dispositivi, senza passare da un cloud.")
        Button(onClick = { vai<SincronizzaActivity>() }) { Text("Scegli che cosa sincronizzare") }
        OutlinedButton(onClick = {
            question = confermaAvvio {
                lifecycleScope.launch {
                    centro.applica(Piano(emptyList(), emptyList()))
                    resumes++
                    SempreAcceso.primaVolta(this@CentroActivity)
                }
            }
        }) { Text("Riaccendi la sincronizzazione") }
    }

    @Composable
    private fun MotoreInterno(phase: Fase, master: Boolean = true, current: Quadro? = null) = Gruppo {
        var active by remember(resumes) { mutableStateOf(settings.attivo) }
        var rules by remember(resumes) { mutableStateOf(settings.regole) }
        fun save(value: it.ortix.file.motore.Regole) {
            rules = value
            settings.regole = value
            MotoreService.aggiorna(this@CentroActivity, true)
        }
        if (master && active) {
            // Accesa resta accesa: lo spegnimento voluto sta in Avanzate.
            // Voluta accesa ma ferma: lo si dice, con il tasto per riaccenderla. Si aspetta un attimo,
            // perché aprendo la schermata il servizio sta già ripartendo.
            val stopped by produceState(false, phase, resumes) {
                value = false
                if (Guardia.fermoMaVoluto(true, MotoreService.vivo, phase)) {
                    delay(3_000)
                    value = Guardia.fermoMaVoluto(settings.attivo, MotoreService.vivo, Motore.stato.value.fase)
                }
            }
            if (stopped) Riga(
                R.drawable.ortix_info, "La sincronizzazione dovrebbe essere accesa, ma è ferma",
                "Android l'ha chiusa, oppure non è ripartita dopo un aggiornamento",
                tint = MaterialTheme.colorScheme.error,
                trailing = {
                    Button(onClick = { MotoreService.aggiorna(this@CentroActivity, true); resumes++ }) { Text("Riaccendi") }
                }
            )
            if (!SempreAcceso.esente(this@CentroActivity) && resumes >= 0) Riga(
                R.drawable.ortix_info, "Manca l'esclusione dal risparmio energetico",
                "Senza, Android può fermare la sincronizzazione",
                onClick = { SempreAcceso.chiediEsenzione(this@CentroActivity) }, trailing = { Freccia() }
            )
            var seen by remember(resumes) { mutableStateOf(SempreAcceso.avvioVisto(this@CentroActivity)) }
            if (SempreAcceso.haAvvioAutomatico && !seen) Riga(
                R.drawable.ortix_info, "Controlla l'«avvio automatico»",
                "Questo telefono può chiedere di consentirlo, e non dice se l'hai fatto",
                onClick = { seen = true; SempreAcceso.apriAvvioAutomatico(this@CentroActivity) },
                trailing = { Freccia() }
            )
        } else if (master) {
            Interruttore("Sincronizzazione", "Spenta: i file restano dove sono", false) {
                active = true
                settings.attivo = true
                MotoreService.aggiorna(this@CentroActivity, true)
                resumes++
                SempreAcceso.primaVolta(this@CentroActivity)
            }
        } else {
            Text("Valgono per il Syncthing dentro Ortix, da quando lo avvii.", Modifier.padding(16.dp))
        }
        if (active || section == SezioneCentro.CONDIZIONI) {
            Interruttore("Solo con il Wi-Fi", null, rules.soloWifi) { save(rules.copy(soloWifi = it)) }
            Interruttore("Solo in carica", null, rules.soloInCarica) { save(rules.copy(soloInCarica = it)) }
            Interruttore("Ferma nel risparmio energetico", null, rules.fermoInRisparmio) {
                save(rules.copy(fermoInRisparmio = it))
            }
        }
        if (phase != Fase.BLOCCATO) current?.daTogliere?.let { other ->
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { AltraDaTogliere(other) }
        }
        if (phase == Fase.BLOCCATO || phase == Fase.ERRORE) {
            FlowRow(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (phase == Fase.BLOCCATO) {
                    AltriSyncthing.installate(this@CentroActivity).firstOrNull { it.sveglia }?.let { awake ->
                        Button(onClick = { startActivity(AltriSyncthing.paginaApp(awake.pacchetto)) }) {
                            Text("Disinstalla ${awake.nome}")
                        }
                    }
                }
                OutlinedButton(onClick = { MotoreService.aggiorna(this@CentroActivity, true) }) { Text("Riprova") }
            }
        }
    }

    @Composable
    private fun DaAccettare(waiting: Attese, snapshot: StSnapshot) = Column {
        Sezione("Da accettare")
        Riquadro {
            for (device in waiting.devices) {
                Text("«${device.nome}» vuole collegarsi a questo telefono.")
                Text(
                    "Accetta solo se è tuo: sul suo schermo il codice comincia con ${device.id.take(7)}.",
                    style = MaterialTheme.typography.bodyMedium
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { esegui("Dispositivo aggiunto") { it.addDevice(device.id, device.nome) } }) {
                        Text("Accetta")
                    }
                    TextButton(onClick = { esegui { it.dismissDevice(device.id) } }) { Text("Ignora") }
                }
            }
            for (folder in waiting.folders) {
                val from = snapshot.devices[folder.dispositivo]?.name ?: "Un dispositivo"
                Text("$from vuole condividere «${folder.nome}».")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { accetta(folder, from, snapshot) }) { Text("Accetta") }
                    TextButton(onClick = { esegui { it.dismissFolder(folder) } }) { Text("Ignora") }
                }
            }
        }
    }

    /**
     * Se c'è già si aggiunge solo il dispositivo; altrimenti si crea la cartella dell'app a cui appartiene
     * («Ortix/Calendario»), o «Ortix/nome», o «Ortix/Foto/titolo» per un album.
     */
    private fun accetta(offer: CartellaOfferta, from: String, snapshot: StSnapshot) {
        if (snapshot.folders.any { it.id == offer.id }) {
            esegui("Cartella condivisa") { it.share(offer.id, listOf(offer.dispositivo)) }
            return
        }
        lifecycleScope.launch {
            val apps = AppOrtix.elenco(this@CentroActivity)
            val root = volumi(this@CentroActivity).first().root
            val note = centro.note()
            fun free(relative: String) =
                Sovrapposizione.di(File(root, relative).path, note) == Sovrapposizione.Nessuna
            val long = Album.arrivo(offer.id, offer.nome)
            val (own, app) = Centro.arrivo(offer.id, offer.nome, apps)
            // La cartella dell'app può essere già sincronizzata per conto suo: allora questa le va accanto.
            val taken = app != null && !free(own)
            val relative = if (taken) long else own
            if (Centro.vietata(relative, apps)) {
                avviso("«${offer.nome}» non si sincronizza: resta solo su ogni telefono.")
                return@launch
            }
            val directory = File(root, relative)
            val overlap = Sovrapposizione.di(directory.path, note)
            // Un album può arrivare dentro Ortix/Foto già condivisa fra i propri dispositivi: quella lo salta.
            val parent = (overlap as? Sovrapposizione.Dentro)?.takeIf { Album.album(offer.id, offer.nome) }
                ?.let { File(it.nota.percorso) }
            if (overlap != Sovrapposizione.Nessuna && parent == null) {
                avviso("In «$relative» c'è già una cartella sincronizzata: rinominala prima di accettare.")
                return@launch
            }
            val target = app?.takeIf { !taken }
            val installed = target != null &&
                AppOrtix.installate(this@CentroActivity).any { it.pacchetto == target.pacchetto }
            val assigned = target?.let { centro.assegnazioni.cartella(it.pacchetto) }?.takeIf { installed }
            val same = assigned?.path.equals(directory.path, true)
            arrival = Arrivo(
                offer, from, snapshot, directory, target, installed && (assigned == null || same),
                assigned?.takeIf { !same }, withContext(Dispatchers.IO) { centro.conDati(directory) },
                File(root, long).takeIf { target != null && long != relative && free(long) }, parent,
                if (taken) "«$own» è già sincronizzata per conto suo: questa le va accanto." else null
            )
        }
    }

    private fun accetta(arrival: Arrivo, separata: Boolean, soloRicezione: Boolean) {
        val directory = arrival.separata?.takeIf { separata } ?: arrival.directory
        val offer = arrival.offer
        esegui("Cartella aggiunta") { commands ->
            arrival.parent?.let { parent ->
                Album.escludi(parent, directory)
                arrival.snapshot.folders.firstOrNull { RepositorySync.folderPath(it) == parent.path }
                    ?.let { commands.scan(it.id) }
            }
            Piano(
                emptyList(),
                listOf(
                    CartellaDaCreare(
                        offer.id, offer.nome, directory.path, false, listOf(offer.dispositivo), soloRicezione
                    )
                )
            ).applica(commands)
            // L'app la trova da sola: è la sua cartella, e ne vede lo stato.
            if (!separata && arrival.assegna && arrival.app != null) {
                centro.assegna(arrival.app, directory)
                centro.segui(arrival.app.pacchetto, directory)
            }
        }
    }

    @Composable
    private fun DialogoArrivo(arrival: Arrivo, close: () -> Unit) {
        // Con dei file già lì non c'è una scelta già fatta: unire o tenere separata lo decide chi legge.
        val ask = arrival.piena && arrival.separata != null
        var separate by remember(arrival) { mutableStateOf<Boolean?>(if (ask) null else false) }
        var receiveOnly by remember(arrival) { mutableStateOf(false) }
        val app = arrival.app
        AlertDialog(
            onDismissRequest = close, title = { Text("Accettare «${arrival.offer.nome}»?") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
                    arrival.nota?.let { Text(it) }
                    Text(
                        (when {
                            app == null -> "Va"
                            app.cartella in AppOrtix.DI_ANDROID ->
                                "Sono i dati di ${app.nome} (storico e podcast, non i brani): vanno"
                            else -> "È la cartella di ${app.nome}: va"
                        }) +
                            " in «${breve(arrival.directory)}» e resterà uguale su ${arrival.from}." +
                            if (arrival.parent == null) ""
                            else " «${arrival.parent.name}» non lo porterà sugli altri tuoi dispositivi."
                    )
                    if (app != null && arrival.assegna) Text("${app.nome} la troverà da sola.")
                    arrival.altra?.let {
                        Text(
                            "${app?.nome} ora usa «${breve(it)}»: resta lì. Per passare a questa, dopo, apri " +
                                "«Cartelle delle app Ortix»."
                        )
                    }
                    if (ask) {
                        Text("Lì ci sono già dei file.", style = MaterialTheme.typography.labelLarge)
                        Scelta(
                            separate == false, "Unisci",
                            "Niente si perde: se due file hanno lo stesso nome resta il più recente e l'altro " +
                                "rimane accanto come copia in conflitto."
                        ) { separate = false }
                        Scelta(
                            separate == true, "Tieni separata",
                            "Va in «${breve(arrival.separata!!)}» e i file di adesso non si toccano."
                        ) { separate = true }
                    } else if (arrival.piena) {
                        Text("Lì ci sono già dei file: si uniranno.")
                    }
                    Text("Su questo telefono", style = MaterialTheme.typography.labelLarge)
                    Scelta(!receiveOnly, "Invia e riceve", "Quello che cambi qui arriva anche agli altri.") {
                        receiveOnly = false
                    }
                    Scelta(
                        receiveOnly, "Solo ricezione",
                        "Qui si vede soltanto: quello che cambi su questo telefono non va agli altri."
                    ) { receiveOnly = true }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    close()
                    accetta(arrival, separate == true, receiveOnly)
                }, enabled = separate != null) { Text("Accetta") }
            },
            dismissButton = { TextButton(onClick = close) { Text("Annulla") } }
        )
    }

    @Composable
    private fun Scelta(selected: Boolean, title: String, text: String, onClick: () -> Unit) {
        Row(
            Modifier.fillMaxWidth().selectable(selected, role = Role.RadioButton, onClick = onClick),
            verticalAlignment = Alignment.CenterVertically
        ) {
            RadioButton(selected, null)
            Column(Modifier.padding(start = 12.dp)) {
                Text(title, style = MaterialTheme.typography.bodyLarge)
                Text(text, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }

    @Composable
    private fun Cartelle(current: Quadro?, snapshot: StSnapshot?) = Column {
        Sezione("Cartelle")
        Gruppo {
            current?.folders.orEmpty().forEach { (root, sync) ->
                CartellaCollegata(root, sync)
                val folder = snapshot?.folders?.firstOrNull { it.id == sync.folder?.id }
                if (folder != null) AzioniCartella(folder, sync.changedElsewhere)
            }
            TextButton(onClick = { vai<SincronizzaActivity>() }) { Text("Aggiungi foto, musica o documenti") }
        }
    }

    @Composable
    private fun AzioniCartella(folder: StFolder, changedElsewhere: Int) {
        FlowRow(Modifier.padding(start = 48.dp, end = 16.dp)) {
            TextButton(onClick = {
                startActivity(
                    CondivisioneActivity.intent(this@CentroActivity, File(RepositorySync.folderPath(folder)))
                )
            }) { Text("Condividi con…") }
            if (changedElsewhere > 0) {
                TextButton(onClick = {
                    question = Conferma(
                        "Rimandare i tuoi file?",
                        "Quello che gli altri dispositivi hanno cambiato o tolto in «${folder.name}» torna " +
                            "com'è su questo telefono.", "Rimanda"
                    ) { esegui("Rimandati") { it.resend(folder.id) } }
                }) { Text("Rimanda i miei ($changedElsewhere)") }
            }
            if (folder.versioning.isNotEmpty()) {
                TextButton(onClick = {
                    startActivity(VersioniActivity.intent(this@CentroActivity, folder))
                }) { Text("File conservati") }
            }
            // Sola ricezione: si sceglie accettando la cartella, e da qui si può solo tornare a inviare.
            if (folder.type == "receiveonly") TextButton(onClick = {
                question = Conferma(
                    "Inviare anche le modifiche?",
                    "Quello che cambi o elimini in «${folder.name}» su questo telefono arriverà anche agli altri " +
                        "dispositivi.", "Invia e riceve"
                ) { esegui { it.setSendOnly(folder.id, false) } }
            }) { Text("Solo ricezione") }
            else if (!folder.sendsChanges) Text(
                "Solo ricezione", Modifier.padding(horizontal = 12.dp, vertical = 14.dp),
                style = MaterialTheme.typography.labelLarge
            ) else TextButton(onClick = {
                question = if (folder.type == "sendonly") Conferma(
                    "Ricevere anche le modifiche?",
                    "Quello che gli altri dispositivi cambiano o eliminano in «${folder.name}» cambierà anche " +
                        "qui. Le versioni di prima restano 30 giorni in «File conservati».", "Ricevi anche"
                ) { esegui { it.setSendOnly(folder.id, false) } }
                else Conferma(
                    "Solo inviare?",
                    "«${folder.name}» partirà da qui, ma quello che succede sugli altri dispositivi non " +
                        "cambierà più il telefono.", "Solo invio"
                ) { esegui { it.setSendOnly(folder.id, true) } }
            }) { Text(if (folder.type == "sendonly") "Solo invio" else "Invia e riceve") }
            TextButton(onClick = {
                question = Conferma(
                    "Smettere di sincronizzare «${folder.name}»?",
                    "I file restano qui e sugli altri dispositivi, ma da adesso ognuno va per conto suo.", "Smetti"
                ) { esegui("Non è più sincronizzata") { it.removeFolder(folder.id) } }
            }) { Text("Smetti") }
        }
    }

    @Composable
    private fun ConsumoMotore() {
        val usage by produceState<Consumo?>(null, resumes) {
            while (true) {
                value = withContext(Dispatchers.IO) { MotoreService.consumo() }
                delay(5_000)
            }
        }
        val current = usage ?: return
        val since = Motore.stato.value.dal
        Column {
            Sezione("Consumo")
            Riquadro {
                val minutes = (System.currentTimeMillis() - since) / 60_000
                val percent = current.cpuMillis * 100.0 / (System.currentTimeMillis() - since).coerceAtLeast(1)
                Text("Acceso da ${if (minutes < 60) "$minutes min" else "${minutes / 60} h ${minutes % 60} min"}")
                Text("Processore: %d s in tutto, %.1f%% in media".format(java.util.Locale.ITALY, current.cpuMillis / 1_000, percent))
                Text("Memoria: ${size(current.memoria)}")
                Text("Ricevuti ${size(current.ricevuti)}, inviati ${size(current.inviati)}")
            }
        }
    }

    private fun size(bytes: Long) = Formatter.formatShortFileSize(this, bytes)

    @Composable
    private fun Avanzate(road: Strada, connected: Boolean) {
        var open by rememberSaveable { mutableStateOf(section == SezioneCentro.AVANZATE) }
        if (!open) {
            TextButton(onClick = { open = true }) { Text("Avanzate") }
            return
        }
        Column {
            Sezione("Avanzate")
            Gruppo {
                if (connected && road == Strada.INTERNA) {
                    val local by produceState<Boolean?>(null, resumes) {
                        value = withContext(Dispatchers.IO) {
                            try { repository.read { it.isLocalOnly() } } catch (e: IOException) { null }
                        }
                    }
                    local?.let { value ->
                        Interruttore(
                            "Solo rete di casa",
                            "Niente server pubblici di Syncthing: fuori casa non si aggiorna", value
                        ) { on -> esegui { it.setLocalOnly(on) } }
                    }
                    Riga(
                        R.drawable.ortix_info, "Amministrazione di Syncthing",
                        "Pagina tecnica del motore di Ortix: per sincronizzare non serve",
                        onClick = { vai<WebActivity>() }, trailing = { Freccia() }
                    )
                }
                if (road == Strada.INTERNA) {
                    Riga(
                        R.drawable.ortix_info, "Registro", "Che cosa ha scritto il motore",
                        onClick = { apriFile(Motore(this@CentroActivity).copiaRegistro()) }, trailing = { Freccia() }
                    )
                }
                Riga(
                    R.drawable.ortix_incolla, "Importa da un'altra app Syncthing", "Cartelle, dispositivi e identità",
                    onClick = { vai<ImportaActivity>() }, trailing = { Freccia() }
                )
                if (road == Strada.INTERNA && settings.attivo && resumes >= 0) {
                    Riga(
                        R.drawable.ortix_info, "Spegni la sincronizzazione",
                        "Si riaccende solo se lo fai tu",
                        onClick = {
                            question = Conferma(
                                "Spegnere la sincronizzazione?",
                                "I file restano dove sono, ma le modifiche non passano più finché non la riaccendi.",
                                "Spegni"
                            ) {
                                settings.attivo = false
                                MotoreService.aggiorna(this@CentroActivity, true)
                                resumes++
                            }
                        }
                    )
                }
            }
        }
    }

    companion object {
        private const val SEZIONE = "sezione"

        fun intent(context: Context, section: SezioneCentro) =
            Intent(context, CentroActivity::class.java).putExtra(SEZIONE, section.name)
    }
}
