package it.ortix.file.sync

/** Gli stessi stati, con le stesse parole, in tutte le app Ortix. */
enum class StatoComune(val text: String) {
    NON_COLLEGATA("Non collegata"),
    /** Solo il segnale, oppure nessun altro dispositivo collegato adesso. */
    COLLEGATA("Collegata a Syncthing"),
    IN_SINCRONIZZAZIONE("In sincronizzazione"),
    /** Solo con una conferma di adesso: segue il nome del dispositivo. */
    AGGIORNATA("Aggiornata su"),
    SPENTO("Syncthing spento o non raggiungibile")
}

/** In ordine alfabetico, così gli stessi dispositivi si leggono sempre allo stesso modo. */
fun elenco(names: List<String>): String {
    val sorted = names.sortedBy { it.lowercase() }
    return if (sorted.size < 2) sorted.joinToString()
    else sorted.dropLast(1).joinToString() + " e " + sorted.last()
}

private fun nome(version: String): String =
    if (version.removePrefix("v").firstOrNull()?.isDigit() == true) "Syncthing ${version.removePrefix("v")}"
    else "una versione di Syncthing non riconosciuta"

/** Da mettere accanto a ogni conferma su un file: che cosa vale e che cosa no. */
fun limiteConferma(doubtfulVersion: String?): String = if (doubtfulVersion == null) {
    "Syncthing conferma che hanno questa versione. È quello che gli altri dispositivi " +
        "dichiarano: l'app non può guardare nei loro dischi."
} else {
    "Syncthing conferma, ma può sbagliarsi: su questo telefono c'è ${nome(doubtfulVersion)}, che " +
        "può dire così anche quando l'altro dispositivo esclude il file e non ce l'ha. Se è " +
        "importante, controlla sull'altro dispositivo. Dalla versione 2.2 questo errore non c'è più."
}

/** Da mettere accanto a ogni «Aggiornata su»: un riepilogo non conferma i singoli file. */
fun limiteRiepilogo(doubtfulVersion: String?): String =
    "È un riepilogo: non vede i file che l'altro dispositivo esclude, e che quindi può non avere. " +
        if (doubtfulVersion == null) {
            "Per la conferma guarda i singoli file."
        } else {
            "Su questo telefono c'è ${nome(doubtfulVersion)}: neanche lo stato dei singoli file " +
                "basta. Se è importante, controlla sull'altro dispositivo."
        }

fun quante(count: Int): String = if (count == 1) "1 cartella" else "$count cartelle"

/** Quadro di tutto il telefono, per la pagina iniziale. Codice puro. */
data class Riepilogo(
    val state: StatoComune,
    val title: String,
    val detail: String,
    val hasError: Boolean = false
) {
    companion object {
        /**
         * @param running senza chiave si può sapere solo se Syncthing è acceso; null se non si sa.
         */
        fun of(
            configured: Boolean,
            problem: Problema?,
            folders: List<FileSync>,
            running: Boolean?,
            installed: Boolean
        ): Riepilogo {
            fun state(state: StatoComune, detail: String) = Riepilogo(state, state.text, detail)
            if (configured && problem == Problema.NON_RAGGIUNGIBILE) {
                return state(
                    StatoComune.SPENTO,
                    if (folders.isEmpty()) "Il Syncthing collegato non risponde."
                    else "${quante(folders.size)} su questo telefono. Il Syncthing collegato non " +
                        "risponde."
                )
            }
            if (configured && problem != null) {
                return state(
                    if (folders.isEmpty()) StatoComune.NON_COLLEGATA else StatoComune.COLLEGATA,
                    problem.testo
                ).copy(hasError = true)
            }
            if (folders.isEmpty()) {
                return state(
                    StatoComune.NON_COLLEGATA,
                    when {
                        configured -> "Syncthing risponde, ma non ha cartelle su questo telefono."
                        installed || running == true ->
                            "Syncthing c'è, ma nessuna cartella risulta collegata."
                        else -> "Nessuna cartella di questo telefono risulta collegata a Syncthing."
                    }
                )
            }
            if (!configured) {
                return state(
                    StatoComune.COLLEGATA,
                    (if (folders.size == 1) "Ho trovato 1 cartella."
                    else "Ho trovato ${folders.size} cartelle.") + when (running) {
                        true -> " Syncthing è acceso."
                        false -> " Syncthing adesso sembra spento."
                        null -> ""
                    } + " Con la chiave vedi anche su quali dispositivi sono i file."
                )
            }
            val broken = folders.count { it.state == SyncState.ERROR }
            if (broken > 0) {
                return Riepilogo(
                    StatoComune.COLLEGATA, "Errore di sincronizzazione",
                    "Syncthing segnala un problema in ${quante(broken)}.", hasError = true
                )
            }
            val moving = folders.count { it.state == SyncState.IN_PROGRESS }
            if (moving > 0) {
                return state(
                    StatoComune.IN_SINCRONIZZAZIONE,
                    "Mancano ancora dei file in ${quante(moving)} su ${folders.size}."
                )
            }
            val updated = folders.count { it.state == SyncState.FOLDER_ALIGNED }
            val devices = folders.flatMap { it.devices }.groupBy { it.device.id }.values
                // Chi ha solo una parte delle cartelle non va nel titolo: farebbe credere troppo.
                .filter { statuses -> statuses.size == folders.size && statuses.all { it.isUpdatedNow } }
                .map { it.first().device.name }
            if (updated == folders.size && devices.isNotEmpty()) {
                return Riepilogo(
                    StatoComune.AGGIORNATA, "${StatoComune.AGGIORNATA.text} ${elenco(devices)}",
                    if (folders.size == 1) "Riepilogo di 1 cartella, di adesso."
                    else "Riepilogo di ${folders.size} cartelle, di adesso."
                )
            }
            return state(
                StatoComune.COLLEGATA,
                if (updated == 0) "${quante(folders.size)}. Nessun altro dispositivo confermato adesso."
                else "Aggiornate $updated su ${folders.size}: guarda le singole cartelle."
            )
        }
    }
}
