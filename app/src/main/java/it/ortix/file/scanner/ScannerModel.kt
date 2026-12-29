package it.ortix.file.scanner

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Matrix
import android.net.Uri
import android.os.Environment
import android.util.Log
import androidx.camera.core.ImageProxy
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import me.zhanghai.android.files.R
import org.fairscan.app.ui.screens.camera.QuadStabilizer
import org.fairscan.imageprocessing.Mode
import org.fairscan.imageprocessing.Quad
import org.fairscan.imageprocessing.scaledTo
import java.io.File
import java.io.IOException
import java.util.Date
import java.util.UUID

enum class Passo { FOTOCAMERA, PAGINE, PAGINA, ANGOLI, SALVA }

/** Che cosa sta facendo lo scanner mentre chi lo usa aspetta. */
sealed interface Lavoro {
    data object Scatto : Lavoro
    data class Importa(val done: Int, val total: Int) : Lavoro
    data class Salva(val done: Int, val total: Int) : Lavoro
}

/** Sopravvive alla rotazione. Ogni modifica è scritta subito sul disco, per la chiusura forzata. */
class ScannerModel(application: Application, private val saved: SavedStateHandle) :
    AndroidViewModel(application) {
    private val archive = archivio(application)
    private val processing by lazy { Elaborazione(application) }
    /** Una sola elaborazione alla volta: ognuna può occupare molta memoria. */
    private val heavy = Mutex()
    private val writing = Mutex()

    var pronto by mutableStateOf(false)
        private set
    var sessione by mutableStateOf(Sessione())
        private set
    /** Vero quando all'apertura c'erano pagine di una scansione non salvata. */
    var ripresa by mutableStateOf(false)
        private set
    var lavoro by mutableStateOf<Lavoro?>(null)
        private set
    var avviso by mutableStateOf<Int?>(null)
    var salvati by mutableStateOf<List<File>?>(null)
        private set
    /** Bordo riconosciuto adesso nell'inquadratura, da 0 a 1. */
    var bordo by mutableStateOf<Quad?>(null)
        private set
    val anteprime = mutableStateMapOf<String, File>()

    var passo by mutableStateOf(saved.get<String>("passo")?.let(Passo::valueOf) ?: Passo.FOTOCAMERA)
        private set
    /** Pagina aperta, o da rifare quando il passo è la fotocamera. */
    var scelta by mutableStateOf(saved.get<String>("scelta"))
        private set

    private var stabilizer = QuadStabilizer()

    fun vai(step: Passo, page: String? = null) {
        passo = step
        scelta = page
        saved["passo"] = step.name
        saved["scelta"] = page
        bordo = null
        stabilizer = QuadStabilizer()
    }

    fun apri(folder: String?) {
        if (pronto || lavoro != null) return
        viewModelScope.launch {
            val resumed = withContext(Dispatchers.IO) { archive.carica() }
            var session = resumed.sessione
            if (resumed.salvati.isNotEmpty()) {
                salvati = resumed.salvati
                return@launch
            }
            val target = folder ?: session.cartella ?: ultimaCartella()
            session = session.copy(cartella = target)
            sessione = session
            val pages = session.pagine.isNotEmpty()
            // Con il passo salvato è la stessa schermata che torna, non una scansione ritrovata.
            ripresa = pages && saved.get<String>("passo") == null
            if (!pages) vai(Passo.FOTOCAMERA)
            else if (ripresa || (scelta != null && session.pagine.none { it.id == scelta })) vai(Passo.PAGINE)
            pronto = true
            if (pages) {
                conserva(session)
                aggiornaAnteprime()
            }
        }
    }

    fun ripresaVista() {
        ripresa = false
    }

    private fun ultimaCartella(): String {
        val last = getApplication<Application>().getSharedPreferences(PREFERENCES, 0)
            .getString("cartella", null)
        @Suppress("DEPRECATION")
        return last?.takeIf { File(it).isDirectory }
            ?: Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS).path
    }

    // Fotocamera

    /** Chiamata per ogni fotogramma, su un filo suo. */
    fun analizza(image: ImageProxy) {
        image.use {
            if (lavoro != null || passo != Passo.FOTOCAMERA) return
            try {
                val frame = image.dritta()
                val size = QUAD_SPACE
                // Lo stabilizzatore di FairScan ragiona su un'inquadratura di 640 × 480.
                val found = processing.bordo(frame, Mode.LIVE_ANALYSIS)?.scaledTo(1, 1, size, size)
                frame.recycle()
                bordo = stabilizer.update(found)?.scaledTo(size, size, 1, 1)
            } catch (e: RuntimeException) {
                Log.w(TAG, "Fotogramma saltato", e)
            }
        }
    }

    /** Prenota lo scatto. Falso se ne è già in corso uno. */
    fun iniziaScatto(): Boolean {
        if (lavoro != null) return false
        lavoro = Lavoro.Scatto
        return true
    }

    fun scattata(image: ImageProxy?, focal: Float?) {
        viewModelScope.launch {
            try {
                if (image == null) {
                    avviso = R.string.scanner_scatto_fallito
                    return@launch
                }
                val page = withContext(Dispatchers.Default) {
                    image.use { creaPagina(it.dritta(), Mode.CAPTURE, focal) }
                }
                inserisci(page)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                segnala(e, R.string.scanner_scatto_fallito)
            } finally {
                lavoro = null
            }
            pulisci()
        }
    }

    fun importa(uris: List<Uri>) {
        if (uris.isEmpty() || lavoro != null) return
        val replacing = scelta
        viewModelScope.launch {
            var failed = 0
            uris.forEachIndexed { index, uri ->
                lavoro = Lavoro.Importa(index, uris.size)
                try {
                    val page = withContext(Dispatchers.Default) {
                        creaPagina(processing.importa(uri), Mode.CAPTURE, null)
                    }
                    inserisci(page)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, "Foto non importata", e)
                    failed++
                } catch (e: OutOfMemoryError) {
                    Log.w(TAG, "Foto troppo grande", e)
                    failed++
                }
            }
            lavoro = null
            if (failed > 0) avviso = R.string.scanner_importazione_fallita
            if (sessione.pagine.isNotEmpty() && failed < uris.size && replacing == null) vai(Passo.PAGINE)
        }
    }

    private suspend fun creaPagina(photo: Bitmap, mode: Mode, focal: Float?): PaginaScansione =
        heavy.withLock {
            try {
                val found = processing.bordo(photo, mode)
                val page = PaginaScansione(
                    UUID.randomUUID().toString(), found ?: FOTO_INTERA, found != null, focale = focal
                )
                processing.scriviOriginale(photo, archive.originale(page))
                page
            } finally {
                photo.recycle()
            }
        }

    /** Aggiunge in fondo, oppure al posto della pagina da rifare. */
    private suspend fun inserisci(page: PaginaScansione) {
        val replaced = scelta.takeIf { passo == Passo.FOTOCAMERA }
        val pages = sessione.pagine.toMutableList()
        val index = pages.indexOfFirst { it.id == replaced }
        if (index >= 0) pages[index] = page else pages += page
        cambia(sessione.copy(pagine = pages))
        if (index >= 0) vai(Passo.PAGINA, page.id)
        if (!page.trovato) avviso = R.string.scanner_bordo_non_trovato
    }

    // Pagine

    fun pagina(id: String?): PaginaScansione? = sessione.pagine.firstOrNull { it.id == id }

    fun ruota(id: String) = modifica(id) { it.copy(rotazione = (it.rotazione + 90) % 360) }

    fun angoli(id: String, quad: Quad) = modifica(id) { it.copy(quad = quad, trovato = true) }

    private fun modifica(id: String, change: (PaginaScansione) -> PaginaScansione) =
        aggiorna(sessione.copy(pagine = sessione.pagine.map { if (it.id == id) change(it) else it }))

    fun elimina(id: String) {
        val pages = sessione.pagine.filter { it.id != id }
        aggiorna(sessione.copy(pagine = pages))
        vai(if (pages.isEmpty()) Passo.FOTOCAMERA else Passo.PAGINE)
    }

    fun sposta(from: Int, to: Int) {
        val pages = sessione.pagine.toMutableList()
        if (from !in pages.indices || to !in pages.indices || from == to) return
        pages.add(to, pages.removeAt(from))
        // Durante il trascinamento si scrive una volta sola, alla fine.
        sessione = sessione.copy(pagine = pages)
    }

    fun spostato() = aggiorna(sessione)

    fun colore(color: Colore) = aggiorna(sessione.copy(colore = color))
    fun formato(format: Formato) = aggiorna(sessione.copy(formato = format))
    fun nome(name: String) = aggiorna(sessione.copy(nome = name))
    fun cartella(path: String) = aggiorna(sessione.copy(cartella = path))

    /** Il nome si propone una volta, quando si arriva a salvare, e poi resta quello scelto. */
    fun preparaNome() {
        if (sessione.nome == null) {
            val prefix = getApplication<Application>().getString(R.string.scanner_nome)
            nome(NomeScansione.proposto(prefix, Date()))
        }
    }

    private fun aggiorna(session: Sessione) {
        sessione = session
        viewModelScope.launch {
            try {
                cambia(session)
            } catch (e: IOException) {
                segnala(e, R.string.scanner_spazio)
            }
        }
    }

    private suspend fun cambia(session: Sessione) {
        sessione = session
        conserva(session)
        viewModelScope.launch { aggiornaAnteprime() }
    }

    private suspend fun conserva(session: Sessione) = writing.withLock {
        // Vale sempre l'ultima: una scrittura rimasta indietro non deve tornare al passato.
        if (session === sessione && salvati == null) {
            withContext(Dispatchers.IO) { archive.salva(session) }
        }
    }

    private suspend fun aggiornaAnteprime() {
        for (page in sessione.pagine) {
            val session = sessione
            val current = session.pagine.firstOrNull { it.id == page.id } ?: continue
            val file = archive.anteprima(current, session.colore)
            try {
                withContext(Dispatchers.Default) {
                    heavy.withLock {
                        if (!file.exists()) {
                            processing.scriviAnteprima(archive.originale(current), current, session.colore, file)
                        }
                    }
                }
                anteprime[page.id] = file
            } catch (e: IOException) {
                Log.w(TAG, "Anteprima non creata", e)
            } catch (e: RuntimeException) {
                Log.w(TAG, "Anteprima non creata", e)
            }
        }
        pulisci()
    }

    private suspend fun pulisci() = heavy.withLock {
        // Con un lavoro in corso può esserci una foto già scritta e non ancora in elenco.
        val session = sessione
        if (lavoro == null && salvati == null && session.pagine.isNotEmpty()) {
            withContext(Dispatchers.IO) { archive.pulisci(session) }
        }
    }

    fun originale(page: PaginaScansione): File = archive.originale(page)

    // Fine

    fun salva(name: String) {
        if (lavoro != null) return
        val session = sessione.copy(nome = name)
        val folder = File(session.cartella!!)
        val pages = session.pagine
        sessione = session
        lavoro = Lavoro.Salva(0, pages.size)
        viewModelScope.launch {
            try {
                val files = withContext(Dispatchers.Default) {
                    heavy.withLock { writing.withLock { scrivi(session, folder, pages) } }
                }
                getApplication<Application>().getSharedPreferences(PREFERENCES, 0).edit()
                    .putString("cartella", folder.path).apply()
                salvati = files
                withContext(Dispatchers.IO) { writing.withLock { archive.svuota() } }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                segnala(e, R.string.scanner_salvataggio_fallito)
            } finally {
                lavoro = null
            }
        }
    }

    private fun scrivi(session: Sessione, folder: File, pages: List<PaginaScansione>): List<File> {
        folder.mkdirs()
        val jpeg = session.formato == Formato.JPEG
        fun image(index: Int): ImmaginePagina {
            lavoro = Lavoro.Salva(index, pages.size)
            return processing.esporta(archive.originale(pages[index]), pages[index], session.colore, jpeg)
        }
        return Salvataggio.salva(folder, session.nome!!, session.formato, pages.size, {
            archive.salva(session.copy(salvataggio = it))
        }) { index, out ->
            if (jpeg) {
                out.write(image(index).bytes)
            } else {
                ScritturaPdf(out).use { pdf -> pages.indices.forEach { pdf.pagina(image(it)) } }
            }
        }
    }

    /** Butta le pagine. Con [close] lo scanner si chiude, altrimenti ricomincia nella stessa cartella. */
    fun scarta(close: (() -> Unit)? = null) {
        val folder = sessione.cartella
        pronto = false
        sessione = Sessione(folder)
        anteprime.clear()
        vai(Passo.FOTOCAMERA)
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                heavy.withLock { writing.withLock { if (sessione.pagine.isEmpty()) archive.svuota() } }
            }
            if (close != null) close() else pronto = true
        }
    }

    private fun segnala(e: Exception, message: Int) {
        Log.w(TAG, "Scanner", e)
        avviso = if (File(getApplication<Application>().noBackupFilesDir.path).usableSpace < LOW_SPACE) {
            R.string.scanner_spazio
        } else {
            message
        }
    }

    private fun ImageProxy.dritta(): Bitmap = Elaborazione.trasforma(
        toBitmap(), Matrix().apply { postRotate(imageInfo.rotationDegrees.toFloat()) }
    )

    companion object {
        private const val TAG = "OrtixScanner"
        private const val PREFERENCES = "scanner"
        private const val QUAD_SPACE = 560
        private const val LOW_SPACE = 20L shl 20

        /** Fuori dai backup di Android e invisibile alle altre app e a Syncthing. */
        fun archivio(application: Application) =
            ArchivioScansione(File(application.noBackupFilesDir, "scansione"))
    }
}
