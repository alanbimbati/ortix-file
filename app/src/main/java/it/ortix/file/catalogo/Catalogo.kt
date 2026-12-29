package it.ortix.file.catalogo

import it.ortix.file.centro.AppOrtix
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.security.MessageDigest

/**
 * Il catalogo privato: un `catalogo.json` e gli APK nella stessa cartella. Chi scrive in quella
 * cartella decide solo quali versioni proporre: pacchetti e certificati ammessi stanno dentro
 * Ortix, in `app_ortix.json`.
 */
object Catalogo {
    const val NOME_FILE = "catalogo.json"
    private const val LIMITE_CATALOGO = 256L * 1024
    private const val LIMITE_APK = 1024L * 1024 * 1024

    data class Voce(
        val app: AppOrtix, val versionCode: Long, val versione: String, val file: String,
        val dimensione: Long, val sha256: String
    )

    /** @param ignorate voci di pacchetti che Ortix non conosce. */
    data class Elenco(val voci: List<Voce>, val ignorate: Int)

    /** Pacchetto, versione e certificato letti da un APK o da un'app installata. */
    data class Pacchetto(val nome: String, val versionCode: Long, val impronta: String?)

    enum class Stato { NUOVA, DA_AGGIORNARE, AGGIORNATA, FIRMA_DIVERSA }

    /** Il testo dell'errore è già pronto da mostrare. */
    class Errore(message: String) : IOException(message)

    fun apri(cartella: File, apps: List<AppOrtix>): Elenco {
        val file = File(cartella, NOME_FILE)
        if (!file.isFile) {
            throw Errore("Nella cartella non c'è $NOME_FILE: forse non è ancora arrivato.")
        }
        if (file.length() > LIMITE_CATALOGO) throw Errore("$NOME_FILE è troppo grande.")
        return leggi(file.readText(), apps)
    }

    fun leggi(testo: String, apps: List<AppOrtix>): Elenco = try {
        val json = JSONObject(testo)
        if (json.getInt("versione") != 1) throw Errore("Questo catalogo richiede un Ortix più nuovo.")
        val array = json.getJSONArray("app")
        val note = apps.associateBy { it.pacchetto }
        val viste = mutableSetOf<String>()
        var ignorate = 0
        val voci = (0 until array.length()).mapNotNull { indice ->
            val voce = array.getJSONObject(indice)
            val pacchetto = voce.getString("pacchetto")
            if (!viste.add(pacchetto)) throw Errore("Il catalogo ripete $pacchetto.")
            val app = note[pacchetto]
            if (app == null) {
                ignorate++
                return@mapNotNull null
            }
            Voce(
                app, voce.getLong("versionCode"), voce.getString("versione"), voce.getString("file"),
                voce.getLong("dimensione"), voce.getString("sha256").lowercase()
            ).also(::valida)
        }
        Elenco(voci, ignorate)
    } catch (e: JSONException) {
        throw Errore("$NOME_FILE non si legge: forse non è arrivato tutto.")
    }

    private fun valida(voce: Voce) {
        // Solo un nome: niente percorsi che escano dalla cartella del catalogo.
        val nome = voce.file
        if (nome.contains('/') || nome.contains('\\') || nome.startsWith(".") || !nome.endsWith(".apk") ||
            voce.versionCode < 1 || voce.dimensione !in 1..LIMITE_APK ||
            !voce.sha256.matches(Regex("[0-9a-f]{64}"))
        ) {
            throw Errore("La voce di ${voce.app.nome} nel catalogo non è valida.")
        }
    }

    fun stato(voce: Voce, installata: Pacchetto?): Stato = when {
        installata == null -> Stato.NUOVA
        installata.impronta !in voce.app.impronte -> Stato.FIRMA_DIVERSA
        installata.versionCode < voce.versionCode -> Stato.DA_AGGIORNARE
        else -> Stato.AGGIORNATA
    }

    /**
     * Copia l'APK in [destinazione], che esiste solo se è arrivato intero e uguale al catalogo.
     * @param continua chiamata a ogni blocco; per annullare lancia un'eccezione.
     */
    fun scarica(origine: File, destinazione: File, voce: Voce, continua: (copiati: Long) -> Unit) {
        if (!origine.isFile) throw Errore("Il file ${voce.file} non è ancora arrivato.")
        val parziale = File(destinazione.path + ".parte")
        try {
            val digest = MessageDigest.getInstance("SHA-256")
            var copiati = 0L
            origine.inputStream().use { input ->
                parziale.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        continua(copiati)
                        val letti = input.read(buffer)
                        if (letti < 0) break
                        copiati += letti
                        if (copiati > voce.dimensione) {
                            throw Errore("Il file è più grande di quanto dice il catalogo.")
                        }
                        digest.update(buffer, 0, letti)
                        output.write(buffer, 0, letti)
                    }
                }
            }
            if (copiati < voce.dimensione) {
                throw Errore("Download incompleto: il file non è ancora arrivato tutto.")
            }
            if (digest.digest().esadecimale() != voce.sha256) {
                throw Errore("Il file non corrisponde al catalogo: è rovinato o è cambiato.")
            }
            if (!parziale.renameTo(destinazione)) throw Errore("Non riesco a salvare il file.")
        } finally {
            parziale.delete()
        }
    }

    /** Ultimo controllo prima dell'installer di Android; lancia [Errore] se l'APK non è quello atteso. */
    fun controlla(voce: Voce, apk: Pacchetto?, installata: Pacchetto?) {
        if (apk == null) throw Errore("Il file non è un APK leggibile.")
        if (apk.nome != voce.app.pacchetto) {
            throw Errore("L'APK è di un altro pacchetto (${apk.nome}). Non lo installo.")
        }
        if (apk.impronta !in voce.app.impronte) {
            throw Errore("L'APK non è firmato con il certificato atteso. Non lo installo.")
        }
        if (apk.versionCode != voce.versionCode) {
            throw Errore("La versione dell'APK non è quella del catalogo.")
        }
        if (installata != null && installata.impronta != apk.impronta) {
            throw Errore(FIRMA_DIVERSA)
        }
        if (installata != null && installata.versionCode >= apk.versionCode) {
            throw Errore("È già installata questa versione o una più nuova.")
        }
    }

    const val FIRMA_DIVERSA = "La copia installata ha un'altra firma e Android non la aggiorna. Per passare " +
        "a questa va disinstallata, e i suoi dati si perdono: salvali prima."

    fun ByteArray.esadecimale(): String = joinToString("") { "%02x".format(it) }
}
