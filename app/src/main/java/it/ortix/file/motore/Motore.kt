package it.ortix.file.motore

import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.Settings
import android.system.Os
import android.system.OsConstants
import it.ortix.file.sync.ClienteSyncthing
import it.ortix.file.sync.ComandiSyncthing
import it.ortix.file.sync.IdDispositivo
import kotlinx.coroutines.flow.MutableStateFlow
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.cert.CertificateFactory
import java.util.concurrent.TimeUnit

enum class Fase { SPENTO, ATTESA, BLOCCATO, AVVIO, ACCESO, ERRORE }

data class StatoMotore(val fase: Fase, val testo: String = "", val dal: Long = System.currentTimeMillis())

/** Quanto lavora il motore, da quando è acceso. */
data class Consumo(val cpuMillis: Long, val memoria: Long, val ricevuti: Long, val inviati: Long)

/**
 * Il programma Syncthing incluso nell'app: cartella privata, configurazione, avvio e arresto.
 * Chi decide quando accenderlo è [MotoreService].
 */
class Motore(private val context: Context) {
    val home = File(context.noBackupFilesDir, "syncthing")
    private val binary = File(context.applicationInfo.nativeLibraryDir, "libsyncthingnative.so")
    private val configFile = File(home, "config.xml")
    val log = File(context.cacheDir, "syncthing.log")

    @Volatile private var process: Process? = null

    /** Su alcune architetture l'app non ha il motore. */
    val disponibile: Boolean get() = binary.exists()
    val esiste: Boolean get() = configFile.exists() && File(home, "cert.pem").exists()
    val porta: Int? get() = try { ConfigMotore(configFile.readBytes()).porta } catch (e: IOException) { null }

    /** Il codice da mostrare agli altri dispositivi, noto anche a motore spento. */
    val codice: String?
        get() = try { IdDispositivo.fromCertificate(File(home, "cert.pem").readBytes()) } catch (e: IOException) { null }

    /** Crea l'identità, se manca, e chiude l'interfaccia web a chiave. */
    @Throws(IOException::class)
    fun prepara() {
        val isNew = !esiste
        home.mkdirs()
        Os.chmod(home.path, 0b111_000_000)
        // La password non si conserva da nessuna parte: Ortix entra con la chiave.
        if (isNew || !ConfigMotore(configFile.readBytes()).haPassword) genera(casuale(40))
        val config = ConfigMotore(configFile.readBytes())
        if (isNew) {
            config.nuova(nomeTelefono(context))
            config.setChiave(casuale(40))
        }
        config.blinda(config.porta?.takeIf { !isNew && it !in AltriSyncthing.PORTE && libera(it) } ?: portaLibera())
        scrivi(config)
    }

    private fun scrivi(config: ConfigMotore) {
        val temporary = File(home, "config.xml.nuovo")
        temporary.writeBytes(config.toBytes())
        Os.rename(temporary.path, configFile.path)
    }

    private fun genera(password: String) {
        val builder = ProcessBuilder(
            binary.path, "generate", "--home=${home.path}", "--no-port-probing",
            "--gui-user=ortix", "--gui-password=-"
        ).redirectErrorStream(true)
        environment(builder)
        val process = builder.start()
        process.outputStream.use { it.write("$password\n".toByteArray()) }
        val output = process.inputStream.bufferedReader().use { it.readText() }
        if (process.waitFor() != 0 || !esiste) {
            throw IOException("Il motore non riesce a creare la sua configurazione: ${output.takeLast(200)}")
        }
    }

    private fun environment(builder: ProcessBuilder) {
        builder.environment().apply {
            @Suppress("DEPRECATION")
            put("HOME", Environment.getExternalStorageDirectory().path)
            put("SQLITE_TMPDIR", context.cacheDir.path)
            put("STNOUPGRADE", "1")
            // Il riavvio lo decide il servizio, non un secondo processo di guardia.
            put("STMONITORED", "1")
        }
    }

    /** Collegamento al motore: chiave e impronta lette dai suoi file, senza doversi fidare di chi risponde. */
    @Throws(IOException::class)
    fun collegamento(): Triple<String, String, String> {
        val config = ConfigMotore(configFile.readBytes())
        val certificate = CertificateFactory.getInstance("X.509")
            .generateCertificate(ByteArrayInputStream(File(home, "https-cert.pem").readBytes()))
        val fingerprint = MessageDigest.getInstance("SHA-256").digest(certificate.encoded)
            .joinToString(":") { "%02X".format(it) }
        return Triple(
            "https://127.0.0.1:${config.porta}",
            config.chiave ?: throw IOException("Manca la chiave"), fingerprint
        )
    }

    @Throws(IOException::class)
    fun comandi(): ComandiSyncthing {
        val (url, key, certificate) = collegamento()
        return ComandiSyncthing(ClienteSyncthing(url, key, certificate))
    }

    private fun risponde(): Boolean = try {
        comandi().ping()
        true
    } catch (e: Exception) {
        false
    }

    /** Un motore rimasto acceso da una vita precedente dell'app. */
    fun fermaOrfano() {
        if (process != null || !esiste || !File(home, "https-cert.pem").exists() || !risponde()) return
        try { comandi().shutdown() } catch (e: IOException) { return }
        repeat(50) {
            if (!risponde()) return
            Thread.sleep(200)
        }
    }

    /** Avvia e aspetta che risponda. Da chiamare fuori dal thread principale. */
    @Throws(IOException::class)
    fun avvia() {
        if (acceso) return
        fermaOrfano()
        prepara()
        if (log.length() > LOG_MASSIMO) log.delete()
        val builder = ProcessBuilder(binary.path, "serve", "--home=${home.path}", "--no-browser")
            .redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.appendTo(log))
        environment(builder)
        val started = builder.start()
        process = started
        val end = System.currentTimeMillis() + AVVIO_MASSIMO
        while (System.currentTimeMillis() < end) {
            if (!vivo(started)) throw IOException("Il motore si è chiuso appena acceso. ${ultimoErrore()}".trim())
            if (File(home, "https-cert.pem").exists() && risponde()) return
            Thread.sleep(300)
        }
        ferma()
        throw IOException("Il motore non risponde.")
    }

    val acceso: Boolean get() = process?.let { vivo(it) } == true

    /** Codice d'uscita se si è chiuso da solo, null se è acceso o fermato da noi. */
    fun uscita(): Int? = process?.let { if (vivo(it)) null else it.exitValue() }

    fun ferma() {
        val current = process ?: return
        if (vivo(current)) {
            try { comandi().shutdown() } catch (e: IOException) { current.destroy() }
            attendi(current, 10_000)
            if (vivo(current)) current.destroy()
            attendi(current, 3_000)
            if (vivo(current) && Build.VERSION.SDK_INT >= 26) current.destroyForcibly()
        }
        process = null
    }

    fun consumo(): Consumo? {
        val pid = process?.let { pid(it) } ?: return null
        return try {
            // Dopo il nome tra parentesi: utime e stime sono il 12° e il 13° campo.
            val fields = File("/proc/$pid/stat").readText().substringAfterLast(") ").split(" ")
            val ticks = fields[11].toLong() + fields[12].toLong()
            val pages = File("/proc/$pid/statm").readText().split(" ")[1].toLong()
            val (received, sent) = comandi().traffic()
            Consumo(
                ticks * 1_000 / Os.sysconf(OsConstants._SC_CLK_TCK),
                pages * Os.sysconf(OsConstants._SC_PAGESIZE), received, sent
            )
        } catch (e: IOException) {
            null
        }
    }

    private fun ultimoErrore(): String = try {
        log.readLines().lastOrNull { " ERR " in it || " WRN " in it }?.substringAfter(" ERR ")?.take(160).orEmpty()
    } catch (e: IOException) {
        ""
    }

    /** Il registro da leggere, fuori dalla cartella privata solo come copia temporanea. */
    fun copiaRegistro(): File = File(context.cacheDir, "registro-syncthing.txt").also {
        if (log.exists()) log.copyTo(it, true) else it.writeText("Ancora niente.\n")
    }

    companion object {
        /** Lo stato, visibile a schermate, notifica, widget e altre app. */
        val stato = MutableStateFlow(StatoMotore(Fase.SPENTO))

        private const val AVVIO_MASSIMO = 90_000L
        private const val LOG_MASSIMO = 500_000L
        private const val SIMBOLI = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789"

        fun casuale(length: Int): String {
            val random = SecureRandom()
            return String(CharArray(length) { SIMBOLI[random.nextInt(SIMBOLI.length)] })
        }

        fun nomeTelefono(context: Context): String =
            Settings.Global.getString(context.contentResolver, "device_name")?.trim()?.ifEmpty { null }
                ?: Build.MODEL

        private fun vivo(process: Process) = try {
            process.exitValue()
            false
        } catch (e: IllegalThreadStateException) {
            true
        }

        private fun attendi(process: Process, millis: Long) {
            if (Build.VERSION.SDK_INT >= 26) {
                process.waitFor(millis, TimeUnit.MILLISECONDS)
            } else {
                val end = System.currentTimeMillis() + millis
                while (vivo(process) && System.currentTimeMillis() < end) Thread.sleep(100)
            }
        }

        /** `Process.pid()` non c'è nelle API pubbliche di Android, ma il testo lo riporta. */
        private fun pid(process: Process): Int? =
            Regex("pid=(\\d+)").find(process.toString())?.groupValues?.get(1)?.toIntOrNull()

        private fun libera(port: Int): Boolean = try {
            ServerSocket(port, 1, InetAddress.getByName("127.0.0.1")).close()
            true
        } catch (e: IOException) {
            false
        }

        private fun portaLibera(): Int {
            val random = SecureRandom()
            return generateSequence { 20_000 + random.nextInt(12_000) }
                .first { it != 22_000 && libera(it) }
        }
    }
}
