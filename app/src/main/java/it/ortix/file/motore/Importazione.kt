package it.ortix.file.motore

import android.content.Context
import android.system.Os
import it.ortix.file.sync.IdDispositivo
import java.io.BufferedInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.zip.ZipException
import java.util.zip.ZipInputStream

/** Contenuto di un'esportazione di Syncthing-Fork o Nsync, controllato prima di usarlo. */
class Esportazione(val directory: File, val cartelle: List<Pair<String, String>>, val dispositivi: Int)

class ImportazioneException(message: String) : IOException(message)

/**
 * Passaggio da un'altra app Syncthing. L'identità resta la stessa, quindi gli altri dispositivi non
 * si accorgono di niente; per lo stesso motivo le due app non devono mai lavorare insieme.
 */
object Importazione {
    private val FILES = setOf("config.xml", "cert.pem", "key.pem", "https-cert.pem", "https-key.pem")
    private const val INDEX = "index-v2/"
    private const val MAX_FILE = 8L * 1024 * 1024
    private const val MAX_TOTAL = 4L * 1024 * 1024 * 1024

    /**
     * Estrae in [directory], privata, solo i file che servono e controlla che siano coerenti.
     * Non tocca il motore già presente.
     */
    @Throws(IOException::class)
    fun leggi(input: InputStream, directory: File): Esportazione {
        directory.deleteRecursively()
        if (!directory.mkdirs()) throw IOException("Manca lo spazio per leggere l'esportazione")
        try {
            ZipInputStream(BufferedInputStream(input)).use { estrai(it, directory) }
            return controlla(directory)
        } catch (e: ZipException) {
            directory.deleteRecursively()
            // ZipInputStream non legge le voci cifrate e lo dice con questa eccezione.
            throw ImportazioneException(
                "Il file ha una password o è rovinato. Esporta di nuovo senza password."
            )
        } catch (e: IOException) {
            directory.deleteRecursively()
            throw e
        }
    }

    private fun estrai(zip: ZipInputStream, directory: File) {
        var total = 0L
        while (true) {
            val entry = zip.nextEntry ?: return
            val name = entry.name
            val isIndex = name.startsWith(INDEX) && !entry.isDirectory &&
                name.removePrefix(INDEX).let { it.isNotEmpty() && '/' !in it && ".." !in it }
            if (name !in FILES && !isIndex) continue
            val target = File(directory, name)
            target.parentFile!!.mkdirs()
            var size = 0L
            target.outputStream().use { output ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    val count = zip.read(buffer)
                    if (count < 0) break
                    size += count
                    total += count
                    if (total > MAX_TOTAL || !isIndex && size > MAX_FILE) {
                        throw ImportazioneException("Il file è troppo grande per essere un'esportazione.")
                    }
                    output.write(buffer, 0, count)
                }
            }
        }
    }

    private fun controlla(directory: File): Esportazione {
        val missing = listOf("config.xml", "cert.pem", "key.pem").filter { !File(directory, it).isFile }
        if (missing.isNotEmpty()) {
            throw ImportazioneException("Non è un'esportazione completa di Syncthing-Fork o Nsync.")
        }
        val config = ConfigMotore(File(directory, "config.xml").readBytes())
        val id = IdDispositivo.fromCertificate(File(directory, "cert.pem").readBytes())
        // Chiavi di un dispositivo e configurazione di un altro: meglio fermarsi.
        if (id == null || config.dispositivi.none { it.first == id }) {
            throw ImportazioneException("Le chiavi e la configurazione non sono dello stesso dispositivo.")
        }
        return Esportazione(directory, config.cartelle, config.dispositivi.size - 1)
    }

    /** Mette l'identità importata al posto di quella attuale, che resta accanto come copia. */
    @Throws(IOException::class)
    fun applica(context: Context, export: Esportazione) {
        val motore = Motore(context)
        val config = ConfigMotore(File(export.directory, "config.xml").readBytes())
        config.ignoraPermessi()
        config.setChiave(Motore.casuale(40))
        File(export.directory, "config.xml").copyTo(File(export.directory, "config-importata.xml"), true)
        File(export.directory, "config.xml").writeBytes(config.toBytes())
        val previous = File(motore.home.parentFile, "syncthing-prima-${System.currentTimeMillis()}")
        val hadPrevious = motore.home.exists()
        if (hadPrevious) Os.rename(motore.home.path, previous.path)
        try {
            Os.rename(export.directory.path, motore.home.path)
        } catch (e: android.system.ErrnoException) {
            if (hadPrevious) Os.rename(previous.path, motore.home.path)
            throw IOException("Importazione non riuscita: niente è cambiato", e)
        }
    }

    fun temporanea(context: Context) = File(context.noBackupFilesDir, "syncthing-in-arrivo")
}
