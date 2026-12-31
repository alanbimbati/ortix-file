package it.ortix.file.centro

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.provider.DocumentsContract
import it.ortix.centro.CentroOrtix.Codici
import it.ortix.file.motore.AltriSyncthing
import it.ortix.file.motore.Fase
import it.ortix.file.motore.ImpostazioniMotore
import it.ortix.file.motore.Motore
import it.ortix.file.motore.MotoreService
import it.ortix.file.motore.Piano
import it.ortix.file.sync.CartellaDaCreare
import it.ortix.file.sync.DispositivoInAttesa
import it.ortix.file.sync.FileSync
import it.ortix.file.sync.RepositorySync
import it.ortix.file.sync.StDevice
import it.ortix.file.sync.SyncState
import it.ortix.file.sync.SyncthingException
import it.ortix.file.ui.Conflitto
import it.ortix.file.ui.aspetto
import it.ortix.file.ui.volumi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

/** Chi tiene uguali le cartelle su questo telefono. */
enum class Strada {
    /** Ancora nessuno. */
    NESSUNA,
    /** Il motore dentro Ortix. */
    INTERNA,
    /** Un'altra app Syncthing, collegata con la sua chiave. */
    ESTERNA
}

/** Come è condivisa adesso una cartella. */
data class Condivisione(
    val percorso: File,
    val rapporto: Sovrapposizione,
    /** Identificativo e nome della cartella, se è proprio lei a essere condivisa. */
    val id: String?,
    val nome: String?,
    /** Codici dei dispositivi che la ricevono. */
    val dispositivi: Set<String>,
    /** Ha solo il segnale di un Syncthing che qui non la conosce. */
    val segnale: Boolean
)

/** Punto unico per schermate, widget e altre app. Funziona allo stesso modo nelle due strade. */
class Centro(context: Context) {
    private val context = context.applicationContext
    private val repository = RepositorySync.get(context)
    private val engine = ImpostazioniMotore(context)
    val assegnazioni = Assegnazioni(context)

    val strada: Strada
        get() {
            if (engine.attivo) return Strada.INTERNA
            val url = repository.settings.url ?: return Strada.NESSUNA
            val port = Motore(context).porta
            return if (port != null && url == "https://127.0.0.1:$port") Strada.INTERNA else Strada.ESTERNA
        }

    /** Perché qui non si può ancora decidere: c'è un altro Syncthing, non collegato. */
    suspend fun altroSyncthing(): String? {
        if (strada != Strada.NESSUNA) return null
        AltriSyncthing.installate(context).firstOrNull()?.let { return it.nome }
        return if (AltriSyncthing.risponde(Motore(context).porta)) "un altro Syncthing" else null
    }

    /** Dispositivi già collegati, con i nomi scelti. Vuoto se non si può leggere. */
    suspend fun dispositivi(): List<StDevice> = withContext(Dispatchers.IO) {
        val known = snapshotNoto()?.let { s -> s.devices.values.filter { it.id != s.myId } }.orEmpty()
        val waiting = engine.coda().flatMap { it.dispositivi }.map { StDevice(it.id, it.nome, false) }
        (known + waiting).distinctBy { it.id }.sortedBy { it.name.lowercase() }
    }

    private suspend fun snapshotNoto() = if (!repository.isConfigured) {
        null
    } else {
        try {
            repository.currentSnapshot()
        } catch (e: SyncthingException) {
            repository.settings.lastSnapshot
        }
    }

    /** Tutto ciò che è già condiviso o ne ha l'aria, compreso quello che aspetta il motore. */
    suspend fun note(): List<CartellaNota> = withContext(Dispatchers.IO) {
        val known = snapshotNoto()?.folders.orEmpty()
            .map { CartellaNota(it.name, RepositorySync.folderPath(it)) }
        val waiting = engine.coda().flatMap { it.cartelle }.map { CartellaNota(it.nome, it.percorso) }
        val marked = repository.linkedByMarker(volumi(context).map { it.root }, true)
            .map { CartellaNota(it.root.name, it.root.path) }
        (known + waiting + marked).distinctBy { it.percorso }
    }

    /** Vero se quella cartella è conosciuta dal Syncthing in uso, e non solo per il segnale. */
    suspend fun condivisaDavvero(directory: File): Boolean = withContext(Dispatchers.IO) {
        val path = directory.canonicalPath
        snapshotNoto()?.let { RepositorySync.locate(it, path) } != null ||
            engine.coda().flatMap { it.cartelle }.any { path == it.percorso || path.startsWith(it.percorso + "/") }
    }

    /**
     * Mette in pratica ciò che è stato confermato. Nella strada interna il piano resta in coda
     * finché il motore non può accendersi; nell'altra si applica adesso o si dice perché no.
     */
    @Throws(IOException::class)
    suspend fun applica(piano: Piano) = withContext(Dispatchers.IO) {
        piano.cartelle.firstOrNull { vietata(File(it.percorso)) }?.let {
            throw IOException("«${File(it.percorso).name}» non si sincronizza.")
        }
        piano.cartelle.forEach {
            Piano.prepara(File(it.percorso))
            escludiVietate(File(it.percorso))
        }
        if (strada == Strada.ESTERNA) {
            repository.commands { piano.applica(it) }
        } else {
            engine.accoda(piano)
            engine.attivo = true
            MotoreService.aggiorna(context, true)
        }
        Osservatore.segnala(context)
    }

    suspend fun condivisione(directory: File): Condivisione = withContext(Dispatchers.IO) {
        val path = directory.canonicalFile
        val snapshot = snapshotNoto()
        val queued = engine.coda().flatMap { it.cartelle }
        val shared = snapshot?.folders.orEmpty().map { CartellaNota(it.name, RepositorySync.folderPath(it)) } +
            queued.map { CartellaNota(it.nome, it.percorso) }
        val overlap = Sovrapposizione.di(path.path, shared)
        val folder = snapshot?.folders?.firstOrNull { RepositorySync.folderPath(it).equals(path.path, true) }
        val waiting = queued.filter { it.percorso.equals(path.path, true) }
        Condivisione(
            path, overlap, folder?.id ?: waiting.firstOrNull()?.id, folder?.name ?: waiting.firstOrNull()?.nome,
            folder?.deviceIds.orEmpty().filter { it != snapshot?.myId }.toSet() + waiting.flatMap { it.dispositivi },
            overlap == Sovrapposizione.Nessuna && File(path, ".stfolder").exists()
        )
    }

    /** Crea la condivisione o aggiunge dispositivi a quella che c'è. Solo dopo una conferma. */
    @Throws(IOException::class)
    suspend fun condividi(
        stato: Condivisione, nome: String, soloInvio: Boolean, devices: List<DispositivoInAttesa>,
        nuovo: String? = null
    ) {
        check(stato.rapporto == Sovrapposizione.Nessuna || stato.id != null)
        applica(
            Piano(
                devices, listOf(
                    CartellaDaCreare(
                        stato.id ?: nuovo ?: nuovoId(nomePerId(stato.percorso, nome)), stato.nome ?: nome, stato.percorso.path, soloInvio,
                        devices.map { it.id }
                    )
                )
            )
        )
    }

    /**
     * La cartella dei brani di Android ha sempre un identificativo che comincia con «musica-», da qualunque
     * schermata la si condivida: chi la riceve la distingue così dai dati di Ortix Musica.
     */
    private fun nomePerId(directory: File, nome: String): String {
        @Suppress("DEPRECATION")
        val music = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC)
        return if (directory.path.equals(music.path, true)) "Musica" else nome
    }

    /** Identificativo ed etichetta di un album che si sta per condividere; scrive la scheda se manca. */
    @Throws(IOException::class)
    suspend fun album(directory: File, tipo: String, titolo: String?): Album.Condivisa = withContext(Dispatchers.IO) {
        val used = snapshotNoto()?.folders.orEmpty().associate { it.id to RepositorySync.folderPath(it) } +
            engine.coda().flatMap { it.cartelle }.associate { it.id to it.percorso }
        Album.prepara(directory, tipo, titolo, used, { Motore.casuale(4) })
    }

    fun segui(pacchetto: String, directory: File) {
        assegnazioni.segui(pacchetto, directory.canonicalFile)
        Osservatore.segnala(context)
    }

    /** La cartella degli album e dei file dell'app in `Ortix/`, se ne ha una. */
    private fun propria(app: AppOrtix): File? {
        if (app.cartella.isEmpty()) return null
        @Suppress("DEPRECATION")
        return File(Environment.getExternalStorageDirectory(), "Ortix/${app.cartella}")
    }

    /** Le cartelle che l'elenco delle app dichiara in comune con un'altra app. */
    private fun comuni(app: AppOrtix): List<String> {
        if (app.comuni.isEmpty()) return emptyList()
        @Suppress("DEPRECATION")
        val apps = AppOrtix.elenco(context)
        return AppOrtix.comuni(
            app, apps,
            apps.associate { other ->
                other.pacchetto to
                    listOfNotNull(assegnazioni.cartella(other.pacchetto)?.path) + assegnazioni.seguite(other.pacchetto)
            },
            Environment.getExternalStorageDirectory().path
        )
    }

    /**
     * Crea la cartella che un'app chiede di condividere, se è la sua in `Ortix/` (o ci sta dentro) e non c'è
     * ancora: un'app senza file suoi non l'ha mai scritta. Le altre cartelle devono esistere già.
     */
    fun preparaPropria(app: AppOrtix, directory: File): Boolean {
        val own = propria(app) ?: return false
        if (!Album.visibile(directory.path, listOf(own.path))) return false
        return directory.isDirectory || directory.mkdirs()
    }

    /** [percorso] se quell'app ne può sapere lo stato, altrimenti null. */
    fun consentita(app: AppOrtix, percorso: String): File? {
        if (app.uso == Uso.MAI) return null
        val roots = listOfNotNull(assegnazioni.cartella(app.pacchetto), propria(app)).map { it.path } +
            assegnazioni.seguite(app.pacchetto) + comuni(app)
        val directory = File(percorso)
        if (!directory.isAbsolute || !Album.visibile(percorso, roots)) return null
        // Un collegamento simbolico non deve portare fuori.
        val real = directory.canonicalFile
        return real.takeIf { Album.visibile(it.path, roots.map { root -> File(root).canonicalPath }) }
    }

    /** Cartelle di cui l'app può sapere lo stato, e se ognuna è condivisa. */
    suspend fun cartelle(app: AppOrtix): List<Pair<File, Boolean>> = withContext(Dispatchers.IO) {
        if (app.uso == Uso.MAI) return@withContext emptyList()
        val shared = condivise()
        val own = propria(app)?.path
        val paths = listOfNotNull(assegnazioni.cartella(app.pacchetto)?.path) +
            assegnazioni.seguite(app.pacchetto).sorted() + comuni(app).filter { File(it).isDirectory } +
            shared.map { it.percorso }.filter { own != null && it.startsWith("$own/") }
        paths.distinctBy { it.lowercase() }.map { File(it) to condivisa(it, shared) }
    }

    suspend fun condivise(): List<CartellaNota> = withContext(Dispatchers.IO) {
        snapshotNoto()?.folders.orEmpty().map { CartellaNota(it.name, RepositorySync.folderPath(it)) } +
            engine.coda().flatMap { it.cartelle }.map { CartellaNota(it.nome, it.percorso) }
    }

    fun condivisa(percorso: String, note: List<CartellaNota>): Boolean =
        when (Sovrapposizione.di(percorso, note)) {
            is Sovrapposizione.Uguale, is Sovrapposizione.Dentro -> true
            else -> false
        }

    /** Smette di tenere uguale la cartella con tutti. I file restano dove sono. */
    @Throws(IOException::class)
    suspend fun smetti(stato: Condivisione) = withContext(Dispatchers.IO) {
        engine.scarta(stato.percorso.path)
        val id = stato.id
        // Senza motore né collegamento c'era solo la coda.
        if (id != null && repository.isConfigured) {
            val live = strada == Strada.ESTERNA || Motore.stato.value.fase == Fase.ACCESO
            if (live) {
                repository.commands { it.removeFolder(id) }
            } else if (snapshotNoto()?.folders.orEmpty().any { it.id == id }) {
                throw IOException("Accendi la sincronizzazione, poi riprova.")
            }
        }
        Piano.ripulisci(stato.percorso)
        Osservatore.segnala(context)
    }

    /** Assegna la cartella all'app e gliela apre. Non la condivide con nessuno. */
    @Throws(IOException::class)
    fun assegna(app: AppOrtix, directory: File) {
        if (!directory.isDirectory && !directory.mkdirs()) {
            throw IOException("Non riesco a creare «${directory.name}»")
        }
        revoca(app.pacchetto)
        assegnazioni.assegna(app.pacchetto, directory.canonicalFile)
        concedi(app.pacchetto)
        Osservatore.segnala(context)
    }

    fun togli(pacchetto: String) {
        revoca(pacchetto)
        assegnazioni.togli(pacchetto)
        Osservatore.segnala(context)
    }

    /** Vero per le cartelle che non si condividono mai (oggi solo quella di Wallet). */
    fun vietata(directory: File): Boolean {
        @Suppress("DEPRECATION")
        val root = Environment.getExternalStorageDirectory().path
        val path = directory.path
        return path.startsWith("$root/") && vietata(path.removePrefix("$root/"), AppOrtix.elenco(context))
    }

    /** Condividendo `Ortix/` intera, le cartelle che non si condividono mai restano fuori. */
    private fun escludiVietate(directory: File) {
        @Suppress("DEPRECATION")
        val ortix = File(Environment.getExternalStorageDirectory(), "Ortix")
        if (!directory.path.equals(ortix.path, true)) return
        AppOrtix.vietate(AppOrtix.elenco(context)).forEach { Album.escludi(directory, File(directory, it)) }
    }

    /** Vero se in quella cartella c'è già qualcosa oltre ai file di servizio della sincronizzazione. */
    fun conDati(directory: File): Boolean =
        directory.list().orEmpty().any { it != ".stfolder" && it != ".stignore" }

    /** Foto e Musica hanno già le cartelle di Android: le altre nascono in `Ortix/<Nome>`. */
    fun proposta(app: AppOrtix): File {
        @Suppress("DEPRECATION")
        return File(Environment.getExternalStorageDirectory(), relativa(app.cartella))
    }

    /** Piano per le cartelle delle app: quelle già dentro una condivisa non se ne fanno una seconda. */
    fun piano(
        cartelle: List<Pair<String, File>>, devices: List<DispositivoInAttesa>, note: List<CartellaNota>
    ): Piano = Piano(devices, cartelle.filter { (_, directory) ->
        Sovrapposizione.di(directory.path, note) == Sovrapposizione.Nessuna
    }.map { (name, directory) ->
        CartellaDaCreare(nuovoId(name), name, directory.path, false, devices.map { it.id })
    })

    /** Rinnova l'accesso: quello non ancora salvato dall'app si perde al riavvio del telefono. */
    fun concedi(pacchetto: String): Uri? {
        if (assegnazioni.cartella(pacchetto) == null) return null
        val uri = CartelleProvider.uri(pacchetto)
        context.grantUriPermission(
            pacchetto, uri,
            Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION or
                Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION or Intent.FLAG_GRANT_PREFIX_URI_PERMISSION
        )
        return uri
    }

    private fun revoca(pacchetto: String) {
        context.revokeUriPermission(
            CartelleProvider.uri(pacchetto),
            Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        )
    }

    suspend fun sincronizzazione(directory: File): FileSync = repository.sync(directory, true, 0, 0)

    /** Codice e frase per la cartella di un'app. */
    suspend fun codice(directory: File?): Pair<String, String> {
        if (directory == null) return Codici.NON_ASSEGNATA to "Ortix non ha ancora una cartella per quest'app."
        if (!directory.isDirectory) return Codici.ERRORE to "La cartella «${directory.name}» non c'è più."
        val state = Motore.stato.value
        val waiting = engine.coda().flatMap { it.cartelle }
            .any { directory.path == it.percorso || directory.path.startsWith(it.percorso + "/") }
        if (strada == Strada.INTERNA && state.fase != Fase.ACCESO && (waiting || condivisaDavvero(directory))) {
            return codice(state.fase) to
                listOf(MotoreService.titolo(state.fase), state.testo).filter { it.isNotEmpty() }.joinToString(". ")
        }
        if (waiting) return Codici.ATTESA to "La cartella si sta preparando."
        val sync = sincronizzazione(directory)
        val text = spiegazione(sync.state, sync.containsLinked, sync.aspetto().text)
        // L'app scrive lo stesso: deve poter dire che da qui non parte niente.
        return codice(sync.state) to if (sync.folder?.type == "receiveonly") "$text $SOLO_RICEZIONE" else text
    }

    fun conflitti(directory: File): List<Conflitto> = Conflitto.find(directory)

    companion object {
        fun codice(fase: Fase): String = when (fase) {
            Fase.SPENTO -> Codici.SPENTO
            Fase.ATTESA, Fase.AVVIO, Fase.ACCESO -> Codici.ATTESA
            Fase.BLOCCATO, Fase.ERRORE -> Codici.ERRORE
        }

        fun codice(state: SyncState): String = when (state) {
            SyncState.OUTSIDE -> Codici.NON_COLLEGATA
            SyncState.LINKED, SyncState.LAST_KNOWN, SyncState.ONLY_HERE -> Codici.COLLEGATA
            SyncState.UNREACHABLE -> Codici.SPENTO
            SyncState.IGNORED -> Codici.IGNORATA
            SyncState.IN_PROGRESS -> Codici.IN_CORSO
            SyncState.COPIED, SyncState.FOLDER_ALIGNED -> Codici.AGGIORNATA
            SyncState.CONFLICT, SyncState.ERROR -> Codici.ERRORE
            SyncState.UNKNOWN -> Codici.SCONOSCIUTO
        }

        /**
         * La frase sotto il titolo nelle altre app. Per «non collegata» il testo di Ortix è uguale al
         * titolo che l'app mostra già: lì si dice che cosa fare.
         */
        fun spiegazione(state: SyncState, contieneCollegate: Boolean, testo: String): String =
            if (state == SyncState.OUTSIDE && !contieneCollegate) NON_COLLEGATA else testo

        const val NON_COLLEGATA =
            "Resta solo su questo telefono. Per averla anche sugli altri dispositivi, condividila in Ortix."

        /**
         * Dove va una cartella offerta da un altro dispositivo, relativo alla memoria interna: quella
         * dell'app a cui appartiene, se si riconosce, altrimenti il nome dell'offerta. Codice puro.
         */
        fun arrivo(id: String, etichetta: String, apps: List<AppOrtix>): Pair<String, AppOrtix?> {
            if (Album.album(id, etichetta)) return Album.arrivo(id, etichetta) to null
            val app = AppOrtix.daOfferta(etichetta, apps, id)
            return (app?.let { "Ortix/${it.cartella}" } ?: Album.arrivo(id, etichetta)) to app
        }

        /** Se [relativo] (dalla memoria interna) è una cartella che non si condivide mai, o ci sta dentro. */
        fun vietata(relativo: String, apps: List<AppOrtix>): Boolean {
            val parts = relativo.trim('/').split('/')
            return parts.size >= 2 && parts[0].equals("Ortix", true) &&
                AppOrtix.vietate(apps).any { it.equals(parts[1], true) }
        }

        /**
         * La cartella da mostrare a un'app che ne chiede una: quella che propone lei, se è accettabile,
         * poi quella che ha già, e solo alla fine la predefinita. Chi ne aveva scelta un'altra la tiene.
         */
        fun richiesta(proposta: File?, precedente: File?, predefinita: File): File =
            proposta ?: precedente ?: predefinita

        const val SOLO_RICEZIONE = "Questo telefono riceve soltanto: quello che cambi qui non va agli altri."

        fun relativa(cartella: String): String = when (cartella) {
            "Foto" -> Environment.DIRECTORY_DCIM
            "Musica" -> Environment.DIRECTORY_MUSIC
            else -> "Ortix/$cartella"
        }

        /** Diverso su ogni telefono: due «Foto» di telefoni diversi non si mescolano mai. */
        fun nuovoId(name: String): String {
            val base = name.lowercase().filter { it in 'a'..'z' || it in '0'..'9' }.take(12).ifEmpty { "cartella" }
            return "$base-${Motore.casuale(5).lowercase()}-${Motore.casuale(5).lowercase()}"
        }

        /** Percorso vero di una cartella scelta con la finestra di sistema, o null. */
        fun percorso(context: Context, tree: Uri): File? {
            if (tree.authority != "com.android.externalstorage.documents") return null
            val (volume, relative) = DocumentsContract.getTreeDocumentId(tree).split(":", limit = 2)
                .let { it[0] to it.getOrElse(1) { "" } }
            val root = volumi(context).firstOrNull { if (volume == "primary") it.primary else it.root.name == volume }
                ?.root ?: return null
            return if (relative.isEmpty()) null else File(root, relative)
        }
    }
}
