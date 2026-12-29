package it.ortix.file.sync

import android.annotation.SuppressLint
import android.content.Context
import android.os.Environment
import android.util.LruCache
import it.ortix.file.cestino.Cestino
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.text.Normalizer

/** Che cosa succede agli altri dispositivi se si elimina o si sposta qualcosa da qui. */
data class Conseguenza(
    /** Dispositivi da cui sparirà. */
    val devices: List<StDevice>,
    val folders: List<StFolder>,
    /** Cartelle di Syncthing contenute per intero nella selezione. */
    val wholeFolders: List<StFolder>,
    /** Cartelle di sola ricezione: la cancellazione resta sul telefono. */
    val localOnlyFolders: List<StFolder>,
    /** Cartelle riconosciute solo dal segnale: non si sa con chi siano condivise. */
    val linkedOnly: List<String>,
    /** Problema se i dati vengono dall'ultima configurazione letta e non da adesso. */
    val problem: Problema?
) {
    val isEmpty: Boolean
        get() = folders.isEmpty() && wholeFolders.isEmpty() && localOnlyFolders.isEmpty() &&
            linkedOnly.isEmpty()
}

/**
 * Punto unico da cui l'interfaccia chiede lo stato. Interroga Syncthing solo per ciò che è sullo
 * schermo e tiene i risultati finché un evento dice che qualcosa è cambiato.
 */
class RepositorySync private constructor(context: Context) {
    val settings = ImpostazioniSync(context)
    private val confirmations = ArchivioConferme(context)

    private val permits = Semaphore(3)
    private val snapshotLock = Mutex()

    @Volatile private var client: ClienteSyncthing? = null
    @Volatile private var snapshot: StSnapshot? = null
    @Volatile private var problem: Problema? = null
    @Volatile private var problemAt = 0L
    @Volatile private var lastEvent: String? = null

    private data class CacheKey(val path: String, val size: Long, val modified: Long)
    private class Timed<T>(val value: T, val at: Long)

    private val fileCache = LruCache<CacheKey, FileSync>(2_000)
    private val completionCache = LruCache<String, Timed<ClienteSyncthing.Completion>>(200)
    private val needCache = LruCache<String, Timed<Set<String>>>(20)
    private val ignoreCache = LruCache<String, Timed<Ignorati>>(50)
    private val errorCache = LruCache<String, Timed<Map<String, String>>>(50)
    private val folderStatusCache = LruCache<String, Timed<ClienteSyncthing.FolderStatus>>(50)
    private val linkedLock = Mutex()
    @Volatile private var linked: Timed<List<Segnale>>? = null
    private val conflictCache = LruCache<String, Timed<Set<String>>>(20)

    private val _version = MutableStateFlow(0)
    /** Cambia quando gli stati già mostrati vanno ricalcolati. */
    val version: StateFlow<Int> get() = _version

    val isConfigured: Boolean get() = settings.url != null

    val lastProblem: Problema? get() = problem

    suspend fun currentSnapshot(): StSnapshot = withContext(Dispatchers.IO) { loadSnapshot(false) }

    /** Primo contatto senza chiave: indirizzo trovato e impronta da far approvare. */
    suspend fun probe(input: String): Pair<String, String?> = withContext(Dispatchers.IO) {
        var last = SyncthingException(Problema.NON_RAGGIUNGIBILE)
        for (url in ClienteSyncthing.candidates(input)) {
            try {
                val client = ClienteSyncthing(url, "", null)
                client.health()
                return@withContext url to client.seenCertificate
            } catch (e: SyncthingException) {
                last = e
            } catch (e: IOException) {
                last = SyncthingException(Problema.RISPOSTA_STRANA)
            } catch (e: org.json.JSONException) {
                last = SyncthingException(Problema.RISPOSTA_STRANA)
            }
        }
        throw last
    }

    /** Prova la chiave e salva solo se funziona. */
    suspend fun connect(url: String, certificate: String?, key: String): StSnapshot =
        withContext(Dispatchers.IO) {
            val candidate = ClienteSyncthing(url, key.trim(), certificate)
            val result = candidate.snapshot(System.currentTimeMillis())
            settings.save(ImpostazioniSync.Collegamento(url, key.trim(), certificate))
            settings.lastSnapshot = result
            client = candidate
            snapshot = result
            problem = null
            invalidate()
            result
        }

    fun disconnect() {
        settings.clear()
        confirmations.clear()
        client = null
        snapshot = null
        problem = null
        invalidate()
    }

    fun invalidate() {
        forget()
        problemAt = 0
        _version.value++
    }

    private fun forget() {
        fileCache.evictAll()
        completionCache.evictAll()
        needCache.evictAll()
        ignoreCache.evictAll()
        errorCache.evictAll()
        folderStatusCache.evictAll()
        conflictCache.evictAll()
        // L'elenco resta utile mentre si rifà il giro.
        linked = linked?.let { Timed(it.value, 0) }
        snapshot = null
    }

    private val watchLock = Mutex()

    /**
     * Da tenere attivo finché serve: schermate in primo piano, motore acceso, altre app in ascolto.
     * Ascolta uno solo alla volta; se smette, continua il prossimo.
     */
    suspend fun watch() = watchLock.withLock { listen() }

    private suspend fun listen() {
        // Senza chiave non arrivano eventi: al ritorno si riguardano i segnali sul disco.
        if (!isConfigured) invalidate()
        var since = 0L
        while (true) {
            if (!isConfigured) {
                delay(2_000)
                continue
            }
            try {
                val hadProblem = problem != null
                val events = withContext(Dispatchers.IO) {
                    requireClient().waitForEvents(since, 30)
                }
                val isFirst = since == 0L
                since = events.lastId
                // La prima risposta dice l'ultimo evento avvenuto: se non è quello già visto,
                // qualcosa è cambiato mentre l'app non guardava.
                val changed = if (isFirst) events.mark != lastEvent else events.mark != null
                if (isFirst || changed) lastEvent = events.mark
                if (hadProblem || changed) {
                    problem = null
                    invalidate()
                }
                // Durante una sincronizzazione intensa gli eventi arrivano a raffica.
                delay(if (isFirst && events.mark == null) 5_000 else 2_000)
            } catch (e: CancellationException) {
                throw e
            } catch (e: IOException) {
                since = 0
                if (problem == null) {
                    recordProblem((e as? SyncthingException)?.problema ?: Problema.NON_RAGGIUNGIBILE)
                }
                delay(10_000)
            }
        }
    }

    fun cached(file: File, size: Long, modified: Long): FileSync? =
        fileCache.get(CacheKey(file.path, size, modified))

    suspend fun sync(
        file: File,
        directory: Boolean,
        size: Long,
        modified: Long,
        detail: Boolean = false
    ): FileSync = withContext(Dispatchers.IO) {
        val key = CacheKey(file.path, size, modified)
        if (!detail) fileCache.get(key)?.let { return@withContext it }
        permits.withPermit {
            val versionBefore = _version.value
            val result = compute(file, directory, size, modified, detail)
            // Un evento arrivato nel frattempo renderebbe vecchio il risultato.
            if (versionBefore == _version.value) fileCache.put(key, result)
            result
        }
    }

    private suspend fun compute(
        file: File,
        directory: Boolean,
        size: Long,
        modified: Long,
        detail: Boolean
    ): FileSync {
        if (!isConfigured) return byMarker(file, directory, null)
        var snapshot = try {
            loadSnapshot(false)
        } catch (e: SyncthingException) {
            return unreachable(file, directory, e.problema)
        }
        val path = canonical(file)
        val (folder, relative) = locate(snapshot, path) ?: return outside(snapshot, path, directory)
        if (folder.paused) {
            return unknown(
                snapshot, folder, relative, directory, "La cartella è in pausa su questo telefono."
            )
        }
        try {
            if (directory && relative.isEmpty()) return folderSummary(folder, relative, snapshot)
            val client = requireClient()
            val index = client.file(folder.id, relative)
            val patterns = if (index == null) ignorePatterns(folder) else null
            if (directory) {
                val own = Valutatore.evaluateFile(
                    DiskFile(file.name, size, modified, true), relative, index, folder, snapshot,
                    patterns, null, false
                ) { Valutatore.DeviceFacts(it.id in snapshot.connected) }
                // La voce della cartella da sola non dice nulla sul contenuto.
                return if (index == null || own.state == SyncState.IGNORED) {
                    own.copy(directory = true)
                } else {
                    folderSummary(folder, relative, snapshot)
                }
            }
            if (index != null) {
                // Se un dispositivo risulta collegato ma non disponibile, meglio dati freschi.
                val doubtful = snapshot.others(folder)
                    .any { it.id in snapshot.connected && it.id !in index.available }
                if (doubtful && System.currentTimeMillis() - snapshot.takenAt > 3_000) {
                    snapshot = loadSnapshot(true)
                }
            }
            val now = System.currentTimeMillis()
            val saved = confirmations.load(folder.id, relative)
            val progress = if (detail && index != null) {
                client.downloadProgress(folder.id, relative)
            } else {
                emptyMap()
            }
            val current = snapshot
            val result = Valutatore.evaluateFile(
                DiskFile(file.name, size, modified, false), relative, index, folder, current,
                patterns, errors(folder)[relative], file.name in conflictOriginals(file.parentFile)
            ) { device ->
                val available = index != null && device.id in index.available
                if (available) {
                    Valutatore.DeviceFacts(true)
                } else {
                    val completion = completion(folder.id, device.id)
                    val blocks = progress[device.id]
                    val total = index?.global?.blocks ?: 0
                    val facts = Valutatore.DeviceFacts(
                        device.id in current.connected, saved[device.id], completion.remoteState,
                        isNeeded(folder.id, device.id, relative, completion), completion.indexed,
                        if (blocks != null && total > 0) blocks * 100 / total else null
                    )
                    if (Valutatore.shouldForget(facts, false)) {
                        confirmations.forget(folder.id, relative, device.id)
                        facts.copy(confirmation = null)
                    } else {
                        facts
                    }
                }
            }
            // Si ricorda solo la conferma di una versione che coincide con quella sul disco.
            val confirmed = result.devices.filter { it.state == DeviceState.HAS_NOW }
            // Una conferma che può essere falsa non va ricordata.
            if (index != null && current.seesRemoteIgnores) {
                confirmations.save(
                    folder.id, relative, confirmed.map { it.device.id }, index.local.version, now
                )
            }
            return result.copy(doubtfulVersion = current.doubtfulVersion)
        } catch (e: SyncthingException) {
            recordProblem(e.problema)
            return unreachable(file, directory, e.problema)
        } catch (e: IOException) {
            return unknown(
                snapshot, folder, relative, directory, "Syncthing non ha risposto per questo elemento."
            )
        }
    }

    private fun folderSummary(folder: StFolder, relative: String, snapshot: StSnapshot): FileSync =
        Valutatore.withErrors(
            alignment(folder, relative, snapshot),
            if (relative.isEmpty()) folderStatus(folder).error else null,
            errors(folder).filterKeys {
                relative.isEmpty() || it == relative || it.startsWith("$relative/")
            }
        )

    private fun alignment(folder: StFolder, relative: String, snapshot: StSnapshot): FileSync =
        Valutatore.evaluateFolder(
            folder, snapshot, if (relative.isEmpty()) folderStatus(folder).missingHere else 0
        ) { device ->
            val completion = completion(folder.id, device.id)
            val missing = when {
                completion.missing == 0 -> 0
                !completion.indexed -> completion.missing
                relative.isEmpty() -> completion.missing
                else -> {
                    val need = need(folder.id, device.id)
                    val count = need.count { it == relative || it.startsWith("$relative/") }
                    if (count == 0 && need.size >= NEED_LIMIT) null else count
                }
            }
            Valutatore.FolderFacts(
                device.id in snapshot.connected, completion.remoteState, completion.indexed,
                missing, if (relative.isEmpty()) completion.percent else null,
                empty = relative.isEmpty() && completion.empty
            )
        }

    private fun outside(snapshot: StSnapshot, path: String, directory: Boolean): FileSync {
        val inside = if (directory) {
            snapshot.folders.filter { folderPath(it).startsWith("$path/") }
        } else {
            emptyList()
        }
        return outside(
            directory, inside.map { it.name },
            if (Segnali.find(File(path)) != null) {
                "Qui c'è il segnale .stfolder, ma Syncthing su questo telefono non ha questa " +
                    "cartella: forse è stata tolta, o il segnale è stato copiato."
            } else {
                "Non è in nessuna cartella di Syncthing: esiste solo su questo telefono."
            }
        ).copy(doubtfulVersion = snapshot.doubtfulVersion.takeIf { inside.isNotEmpty() })
    }

    private fun outside(directory: Boolean, inside: List<String>, reason: String) = FileSync(
        SyncState.OUTSIDE,
        reason = if (inside.isEmpty()) reason
        else "Non è una cartella di Syncthing, ma contiene: ${inside.joinToString()}.",
        directory = directory, containsLinked = inside.isNotEmpty()
    )

    /** Quello che si capisce dal disco, senza Syncthing. Mai una conferma. */
    private fun byMarker(file: File, directory: Boolean, note: String?): FileSync {
        val path = canonical(file)
        val marker = Segnali.find(File(path))
        val suffix = if (note == null) "" else " $note"
        if (marker == null) {
            val inside = if (directory) {
                linked?.value.orEmpty().filter { it.root.path.startsWith("$path/") }
                    .map { it.root.name }
            } else {
                emptyList()
            }
            return outside(
                directory, inside,
                "Non c'è il segnale di Syncthing, né qui né nelle cartelle superiori."
            ).let { it.copy(reason = it.reason + suffix) }
        }
        val name = marker.root.name
        val isRoot = path == marker.root.path
        val folder = markerFolder(marker)
        if (!directory && (Conflitti.isConflict(file.name) ||
                file.name in conflictOriginals(file.parentFile))
        ) {
            return FileSync(
                SyncState.CONFLICT, folder = folder, marker = marker,
                reason = "Due dispositivi hanno cambiato questo file: ce n'è più di una versione.$suffix"
            )
        }
        val receiving = directory && Segnali.isReceiving(File(path), System.currentTimeMillis())
        return FileSync(
            SyncState.LINKED, folder = folder, directory = directory, marker = marker,
            isRoot = isRoot,
            reason = (if (isRoot) "Questa cartella è stata aggiunta" else "È dentro «$name», aggiunta") +
                " a Syncthing su questo telefono. Da sola, questa informazione non dice se i file " +
                "sono arrivati altrove." +
                (if (receiving) " Negli ultimi minuti è arrivato qualcosa." else "") + suffix
        )
    }

    private fun markerFolder(marker: Segnale) = StFolder(
        marker.id.orEmpty(), marker.root.name, marker.root.path, "", false, emptyList(), ""
    )

    /** Cartelle con il segnale in tutte le memorie. Il giro completo si rifà al massimo ogni minuto. */
    suspend fun linkedByMarker(volumes: List<File>, force: Boolean = false): List<Segnale> =
        withContext(Dispatchers.IO) {
            linkedLock.withLock {
                val now = System.currentTimeMillis()
                linked?.takeIf { !force && now - it.at < CACHE_MILLIS }?.let { return@withLock it.value }
                val before = linked?.value
                val found = Segnali.scan(volumes)
                linked = Timed(found, now)
                // Le cartelle che ne contengono altre vanno ridisegnate.
                if (found != before) {
                    fileCache.evictAll()
                    _version.value++
                }
                found
            }
        }

    /** Radici delle cartelle collegate: quelle di Syncthing e, senza conferme, quelle col segnale. */
    suspend fun linkedRoots(volumes: List<File>): List<File> = withContext(Dispatchers.IO) {
        val known = try {
            if (isConfigured) loadSnapshot(false) else null
        } catch (e: SyncthingException) {
            null
        }
        val folders = (known ?: settings.lastSnapshot)?.folders.orEmpty()
            .map { File(folderPath(it)) }.filter { it.isDirectory }
        if (known != null) return@withContext folders
        (folders + linkedByMarker(volumes).map { it.root }).distinctBy { it.path }
    }

    /** Senza chiave: vero se su questo telefono c'è un Syncthing che risponde. */
    suspend fun isRunning(): Boolean = try {
        probe(DEFAULT_ADDRESS)
        true
    } catch (e: SyncthingException) {
        false
    }

    /** Trova Syncthing e collega in un colpo solo. [approve] decide se fidarsi prima di mandare la chiave. */
    suspend fun connectAutomatically(
        address: String, key: String,
        approve: suspend (url: String, certificate: String?) -> Boolean
    ): StSnapshot? {
        val (url, certificate) = probe(address)
        if (!approve(url, certificate)) return null
        return connect(url, certificate, key)
    }

    private fun unreachable(file: File, directory: Boolean, problem: Problema): FileSync {
        val path = canonical(file)
        val last = settings.lastSnapshot
        val located = last?.let { locate(it, path) }
            ?: return byMarker(file, directory, problem.testo).copy(stale = true)
        val (folder, relative) = located
        val result = unknown(last, folder, relative, directory, problem.testo)
        return if (problem == Problema.NON_RAGGIUNGIBILE) {
            result.copy(state = SyncState.UNREACHABLE)
        } else {
            result
        }
    }

    private fun unknown(
        snapshot: StSnapshot,
        folder: StFolder,
        relative: String,
        directory: Boolean,
        reason: String
    ): FileSync {
        val saved = if (directory) emptyMap() else confirmations.load(folder.id, relative)
        return FileSync(
            SyncState.UNKNOWN,
            snapshot.others(folder).map {
                DeviceStatus(
                    it, DeviceState.UNKNOWN, false, snapshot.lastSeen[it.id],
                    saved[it.id]?.atMillis
                )
            },
            folder, reason, stale = true, directory = directory
        )
    }

    /** Dispositivi da cui sparirebbero questi percorsi. */
    suspend fun consequences(files: List<File>): Conseguenza = withContext(Dispatchers.IO) {
        if (!isConfigured) return@withContext consequencesByMarker(files, null)
        var problem: Problema? = null
        val snapshot = try {
            loadSnapshot(false)
        } catch (e: SyncthingException) {
            problem = e.problema
            settings.lastSnapshot ?: return@withContext consequencesByMarker(files, e.problema)
        }
        val sending = linkedSetOf<StFolder>()
        val local = linkedSetOf<StFolder>()
        val whole = linkedSetOf<StFolder>()
        for (file in files) {
            val path = canonical(file)
            whole += snapshot.folders.filter {
                val folderPath = folderPath(it)
                folderPath == path || folderPath.startsWith("$path/")
            }
            val (folder, relative) = locate(snapshot, path) ?: continue
            if (relative.isEmpty() || Ignorati.isInternal(relative)) continue
            val ignored = problem == null && try {
                val index = requireClient().file(folder.id, relative)
                index?.local?.ignored == true ||
                    (index == null && ignorePatterns(folder).matches(relative))
            } catch (e: IOException) {
                false
            }
            if (ignored) continue
            if (folder.sendsChanges) sending += folder else local += folder
        }
        Conseguenza(
            sending.flatMap { snapshot.others(it) }.distinctBy { it.id },
            sending.toList(), whole.toList(), local.toList(), emptyList(), problem
        )
    }

    private fun consequencesByMarker(files: List<File>, problem: Problema?): Conseguenza {
        val inside = linkedSetOf<String>()
        val whole = linkedSetOf<StFolder>()
        for (file in files.map { File(canonical(it)) }) {
            Segnali.read(file)?.let { whole += markerFolder(it) }
            linked?.value.orEmpty().filter { it.root.path.startsWith("${file.path}/") }
                .forEach { whole += markerFolder(it) }
            val parent = file.parentFile?.let { Segnali.find(it) } ?: continue
            if (!Ignorati.isInternal(file.path.removePrefix(parent.root.path).trimStart('/'))) {
                inside += parent.root.name
            }
        }
        return Conseguenza(
            emptyList(), emptyList(), whole.toList(), emptyList(), inside.toList(), problem
        )
    }

    /** Vero se spostare da [source] a [targetDirectory] lascia il file nella stessa cartella. */
    suspend fun staysInSameFolder(sources: List<File>, targetDirectory: File): Boolean =
        withContext(Dispatchers.IO) {
            val snapshot = snapshot ?: settings.lastSnapshot
            if (snapshot == null) {
                val root = Segnali.find(targetDirectory)?.root ?: return@withContext false
                return@withContext sources.all { source ->
                    Segnali.read(source) == null &&
                        source.parentFile?.let { Segnali.find(it) }?.root == root
                }
            }
            val target = locate(snapshot, canonical(targetDirectory))?.first
            target != null && sources.all { locate(snapshot, canonical(it))?.first?.id == target.id }
        }

    private suspend fun loadSnapshot(force: Boolean): StSnapshot = snapshotLock.withLock {
        val now = System.currentTimeMillis()
        val current = snapshot
        if (current != null && now - current.takenAt < if (force) 1_000 else SNAPSHOT_MILLIS) {
            return current
        }
        // Se Syncthing è spento non si ritenta per ogni riga dell'elenco.
        val lastProblem = problem
        if (lastProblem != null && now - problemAt < PROBLEM_MILLIS) {
            throw SyncthingException(lastProblem)
        }
        try {
            val result = requireClient().snapshot(now)
            snapshot = result
            settings.lastSnapshot = result
            problem = null
            result
        } catch (e: SyncthingException) {
            recordProblem(e.problema)
            throw e
        } catch (e: IOException) {
            recordProblem(Problema.RISPOSTA_STRANA)
            throw SyncthingException(Problema.RISPOSTA_STRANA)
        }
    }

    private fun recordProblem(value: Problema) {
        val isNew = problem == null
        problem = value
        problemAt = System.currentTimeMillis()
        snapshot = null
        // Al ritorno Syncthing può avere un'altra versione.
        client = null
        // Chiunque se ne accorga per primo, anche una riga dell'elenco: gli stati già letti non
        // valgono più e non devono restare sullo schermo.
        if (isNew) {
            forget()
            _version.value++
        }
    }

    /** Per le modifiche confermate da chi usa l'app. */
    suspend fun <T> commands(block: (ComandiSyncthing) -> T): T = withContext(Dispatchers.IO) {
        try {
            block(ComandiSyncthing(requireClient()))
        } finally {
            invalidate()
        }
    }

    /** Come [commands], per ciò che si legge soltanto: non fa rileggere tutto. */
    suspend fun <T> read(block: (ComandiSyncthing) -> T): T =
        withContext(Dispatchers.IO) { block(ComandiSyncthing(requireClient())) }

    /** Quando è arrivato l'ultimo file da un altro dispositivo, o null. */
    suspend fun lastReceived(folder: String): Long? = withContext(Dispatchers.IO) {
        try {
            requireClient().lastReceived()[folder]
        } catch (e: IOException) {
            null
        }
    }

    /** File sotto [root] che le regole di esclusione tengono solo su questo telefono. */
    suspend fun ignoredFiles(root: File, limit: Int): List<String> = withContext(Dispatchers.IO) {
        try {
            val path = canonical(root)
            val (folder, base) = locate(loadSnapshot(false), path) ?: return@withContext emptyList()
            val patterns = ignorePatterns(folder)
            val prefix = if (base.isEmpty()) "" else "$base/"
            File(path).walkTopDown().filter { it.isFile }
                .map { it.path.removePrefix("$path/") }
                .filter { !Ignorati.isInternal(prefix + it) && patterns.matches(prefix + it) }
                .take(limit).toList()
        } catch (e: IOException) {
            emptyList()
        }
    }

    private fun requireClient(): ClienteSyncthing {
        client?.let { return it }
        val connection = settings.load() ?: throw SyncthingException(Problema.NON_CONFIGURATO)
        return ClienteSyncthing(connection.url, connection.key, connection.certificate)
            .also { client = it }
    }

    private fun completion(folder: String, device: String): ClienteSyncthing.Completion =
        completionCache.fresh("$folder|$device") { requireClient().completion(folder, device) }

    private fun need(folder: String, device: String): Set<String> =
        needCache.fresh("$folder|$device") {
            requireClient().remoteNeed(folder, device, NEED_LIMIT).toHashSet()
        }

    private fun isNeeded(
        folder: String,
        device: String,
        relative: String,
        completion: ClienteSyncthing.Completion
    ): Boolean? {
        if (!completion.indexed) return true
        if (completion.missing == 0) return false
        val need = need(folder, device)
        return if (relative in need) true else if (need.size >= NEED_LIMIT) null else false
    }

    private fun ignorePatterns(folder: StFolder): Ignorati =
        ignoreCache.fresh(folder.id) { Ignorati(requireClient().ignorePatterns(folder.id)) }

    private fun errors(folder: StFolder): Map<String, String> =
        errorCache.fresh(folder.id) { requireClient().errors(folder.id) }

    private fun folderStatus(folder: StFolder): ClienteSyncthing.FolderStatus =
        folderStatusCache.fresh(folder.id) { requireClient().folderStatus(folder.id) }

    /**
     * Cartella di Syncthing che contiene il cestino di [root], o null se il cestino resta davvero
     * solo qui. Capita se la cartella coincide con l'intera memoria. L'app non modifica Syncthing,
     * quindi può solo avvisare.
     */
    suspend fun folderSyncingTrash(root: File): StFolder? = withContext(Dispatchers.IO) {
        val snapshot = try {
            if (isConfigured) loadSnapshot(false) else return@withContext markerSyncingTrash(root)
        } catch (e: SyncthingException) {
            settings.lastSnapshot ?: return@withContext markerSyncingTrash(root)
        }
        val trash = canonical(File(root, Cestino.DIRECTORY_NAME))
        val (folder, relative) = locate(snapshot, trash) ?: return@withContext null
        val ignored = try {
            ignorePatterns(folder).matches(relative)
        } catch (e: IOException) {
            false
        }
        folder.takeIf { !ignored && it.sendsChanges && snapshot.others(it).isNotEmpty() }
    }

    private fun markerSyncingTrash(root: File): StFolder? {
        val marker = Segnali.find(File(canonical(root))) ?: return null
        val rules = try {
            File(marker.root, ".stignore").readLines().map { it.trim() }
        } catch (e: IOException) {
            emptyList()
        }
        val name = Cestino.DIRECTORY_NAME
        return markerFolder(marker).takeIf { rules.none { it in setOf(name, "/$name", "$name/", "/$name/") } }
    }

    private fun conflictOriginals(directory: File?): Set<String> {
        directory ?: return emptySet()
        return conflictCache.fresh(directory.path) {
            directory.list().orEmpty().mapNotNull { Conflitti.parse(it)?.originalName }.toHashSet()
        }
    }

    private inline fun <T : Any> LruCache<String, Timed<T>>.fresh(key: String, load: () -> T): T {
        val now = System.currentTimeMillis()
        get(key)?.let { if (now - it.at < CACHE_MILLIS) return it.value }
        return load().also { put(key, Timed(it, now)) }
    }

    companion object {
        const val DEFAULT_ADDRESS = "127.0.0.1:8384"
        private const val SNAPSHOT_MILLIS = 10_000L
        private const val PROBLEM_MILLIS = 5_000L
        private const val CACHE_MILLIS = 60_000L
        private const val NEED_LIMIT = 5_000

        @SuppressLint("StaticFieldLeak")
        @Volatile private var instance: RepositorySync? = null

        fun get(context: Context): RepositorySync = instance ?: synchronized(this) {
            instance ?: RepositorySync(context.applicationContext).also { instance = it }
        }

        private fun canonical(file: File): String =
            try { file.canonicalPath } catch (e: IOException) { file.absolutePath }

        /** Syncthing accetta percorsi con "~", che su Android è la memoria interna. */
        fun folderPath(folder: StFolder): String {
            @Suppress("DEPRECATION")
            val home = Environment.getExternalStorageDirectory().path
            val path = when {
                folder.path == "~" -> home
                folder.path.startsWith("~/") -> home + folder.path.drop(1)
                else -> folder.path
            }
            return canonical(File(path))
        }

        /** Cartella più interna che contiene il percorso, con il percorso relativo in NFC. */
        fun locate(snapshot: StSnapshot, path: String): Pair<StFolder, String>? =
            snapshot.folders.map { it to folderPath(it) }
                .filter { (_, root) -> path == root || path.startsWith("$root/") }
                .maxByOrNull { (_, root) -> root.length }
                ?.let { (folder, root) ->
                    folder to Normalizer.normalize(
                        path.removePrefix(root).trimStart('/'), Normalizer.Form.NFC
                    )
                }
    }
}
