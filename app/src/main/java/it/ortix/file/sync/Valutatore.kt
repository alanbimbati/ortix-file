package it.ortix.file.sync

import kotlin.math.abs

/**
 * Decide lo stato di un file. Codice puro, senza rete né Android, così ogni regola è provabile.
 *
 * Regola principale: [SyncState.COPIED] esce solo da `availability` di `db/file`, l'unico dato con
 * cui Syncthing conferma che un dispositivo collegato ha la versione attuale. `completion` e
 * `remoteneed` non bastano: danno 100% e "non manca" anche per i file che l'altro dispositivo
 * ignora e magari non ha più (vedi docs/stato-sincronizzazione.md).
 */
object Valutatore {
    /** Tolleranza sulla data: le schede SD in FAT arrotondano a due secondi. */
    private const val TIME_TOLERANCE_MILLIS = 2_000L

    /** Che cosa si sa di un dispositivo oltre ad `availability`. */
    data class DeviceFacts(
        val connected: Boolean,
        val confirmation: Confirmation? = null,
        /** `remoteState` di db/completion: valid, paused, notSharing o unknown. */
        val remoteState: String? = null,
        /** Il file è tra quelli che mancano al dispositivo; null se non si sa. */
        val needed: Boolean? = null,
        /** Il dispositivo ci ha mandato almeno una volta il suo indice. */
        val indexed: Boolean = false,
        val percent: Int? = null
    )

    fun evaluateFile(
        disk: DiskFile,
        relativePath: String,
        index: IndexFile?,
        folder: StFolder,
        snapshot: StSnapshot,
        ignorePatterns: Ignorati?,
        error: String?,
        hasConflictCopy: Boolean,
        facts: (StDevice) -> DeviceFacts
    ): FileSync {
        val others = snapshot.others(folder)
        fun none(state: SyncState, reason: String) = FileSync(
            state, others.map {
                DeviceStatus(
                    it, if (state == SyncState.UNKNOWN) DeviceState.UNKNOWN else DeviceState.MISSING,
                    it.id in snapshot.connected, snapshot.lastSeen[it.id]
                )
            }, folder, reason
        )

        if (Ignorati.isInternal(relativePath)) {
            return none(SyncState.IGNORED, "File interno di Syncthing: non viene mai inviato.")
        }
        if (index?.local?.ignored == true || (index == null && ignorePatterns?.matches(relativePath) == true)) {
            return none(
                SyncState.IGNORED,
                "Le regole di esclusione di questa cartella lo saltano: Syncthing non lo copia."
            )
        }
        if (error != null) {
            return none(SyncState.ERROR, "Syncthing segnala un errore: $error")
        }
        val local = index?.local
        if (local == null || local.deleted || local.version.isEmpty()) {
            return none(
                SyncState.ONLY_HERE,
                "Syncthing non l'ha ancora visto: comparirà dopo la prossima scansione."
            )
        }
        if (local.directory != disk.directory || (!disk.directory && local.size != disk.size)) {
            return none(
                SyncState.ONLY_HERE,
                "È cambiato dopo l'ultima scansione: la versione di adesso risulta solo qui."
            )
        }
        if (!disk.directory && abs(local.modifiedMillis - disk.modifiedMillis) > TIME_TOLERANCE_MILLIS) {
            return none(
                SyncState.UNKNOWN,
                "La data del file è diversa da quella nota a Syncthing: serve una nuova scansione " +
                    "per sapere se gli altri hanno questa versione."
            )
        }
        if (local.invalid) {
            return none(
                SyncState.ONLY_HERE,
                if (folder.type.startsWith("receive")) {
                    "Modificato qui, ma su questo telefono la cartella è di sola ricezione: " +
                        "la modifica non viene inviata."
                } else {
                    "Syncthing deve ricontrollare questo file prima di inviarlo."
                }
            )
        }
        if (local.version != index.global.version && folder.type == "sendonly" &&
            !hasConflictCopy && !Conflitti.isConflict(disk.name)
        ) {
            return none(
                SyncState.ONLY_HERE,
                if (index.global.deleted) {
                    "Un altro dispositivo l'ha cancellato. Qui resta, perché questa cartella invia soltanto."
                } else {
                    "Un altro dispositivo ne ha una versione diversa. La tua resta com'è, perché questa " +
                        "cartella invia soltanto."
                }
            )
        }
        if (local.version != index.global.version) {
            return FileSync(
                if (hasConflictCopy || Conflitti.isConflict(disk.name)) SyncState.CONFLICT
                else SyncState.IN_PROGRESS,
                others.map {
                    DeviceStatus(
                        it, DeviceState.UNKNOWN, it.id in snapshot.connected, snapshot.lastSeen[it.id]
                    )
                },
                folder,
                if (index.global.deleted) {
                    "Un altro dispositivo l'ha cancellato: Syncthing sta per toglierlo anche da qui."
                } else {
                    "Su un altro dispositivo c'è una versione diversa, che non è ancora arrivata qui."
                }
            )
        }

        val statuses = others.map { device ->
            deviceStatus(device, index, facts(device), snapshot)
        }
        val now = statuses.count { it.state == DeviceState.HAS_NOW }
        val known = statuses.count { it.state == DeviceState.HAD_LAST_TIME }
        val probable = statuses.filter { it.state == DeviceState.PROBABLE }
        val receiving = statuses.any { it.state == DeviceState.RECEIVING }
        val isConflict = Conflitti.isConflict(disk.name)
        return when {
            isConflict || hasConflictCopy -> FileSync(
                SyncState.CONFLICT, statuses, folder,
                if (isConflict) {
                    "È la copia di riserva creata da un conflitto: due dispositivi hanno cambiato " +
                        "lo stesso file."
                } else {
                    "Di questo file esiste anche una copia in conflitto."
                }
            )
            now > 0 -> FileSync(SyncState.COPIED, statuses, folder)
            known > 0 -> FileSync(
                SyncState.LAST_KNOWN, statuses, folder,
                "Ultimo dato noto: chi lo aveva adesso non è collegato. Da allora può averlo " +
                    "cancellato, cambiato o escluso. Ricollegalo per saperlo."
            )
            receiving -> FileSync(SyncState.IN_PROGRESS, statuses, folder, "Invio in corso.")
            probable.isNotEmpty() -> FileSync(
                SyncState.UNKNOWN, statuses, folder,
                "Forse c'è su ${probable.joinToString { it.device.name }}, che adesso non è " +
                    "collegato. Questa app non ha ancora potuto averne conferma."
            )
            others.isEmpty() -> FileSync(
                SyncState.ONLY_HERE, statuses, folder, "Questa cartella non è condivisa con nessuno."
            )
            else -> FileSync(
                SyncState.ONLY_HERE, statuses, folder, "Nessun altro dispositivo risulta averlo."
            )
        }
    }

    private fun deviceStatus(
        device: StDevice,
        index: IndexFile,
        facts: DeviceFacts,
        snapshot: StSnapshot
    ): DeviceStatus {
        val lastSeen = snapshot.lastSeen[device.id]
        if (device.id in index.available) {
            return DeviceStatus(device, DeviceState.HAS_NOW, true, lastSeen, percent = 100)
        }
        val confirmation = facts.confirmation?.takeIf { it.version == index.local.version }
        val state = when {
            facts.connected && facts.remoteState == "valid" -> when (facts.needed) {
                true -> DeviceState.RECEIVING
                false -> DeviceState.NOT_WANTED
                null -> DeviceState.UNKNOWN
            }
            // La data della conferma resta valida anche con cartella o dispositivo in pausa.
            confirmation != null -> DeviceState.HAD_LAST_TIME
            device.paused -> DeviceState.PAUSED
            facts.connected && facts.remoteState in setOf("notSharing", "paused") ->
                DeviceState.NOT_SHARING
            facts.connected -> DeviceState.UNKNOWN
            facts.needed == true || !facts.indexed -> DeviceState.MISSING
            facts.needed == false -> DeviceState.PROBABLE
            else -> DeviceState.UNKNOWN
        }
        return DeviceStatus(
            device, state, facts.connected, lastSeen,
            confirmation?.atMillis?.takeIf { state == DeviceState.HAD_LAST_TIME },
            facts.percent.takeIf { state == DeviceState.RECEIVING }
        )
    }

    /** Vero se la conferma salvata va tolta: collegato, cartella attiva, ma non dice di averlo. */
    fun shouldForget(facts: DeviceFacts, available: Boolean): Boolean =
        !available && facts.connected && facts.remoteState == "valid" && facts.confirmation != null

    data class FolderFacts(
        val connected: Boolean,
        val remoteState: String?,
        val indexed: Boolean,
        /** Elementi mancanti sotto la cartella; null se non si sa. */
        val missing: Int?,
        val percent: Int?,
        /** Tutta la cartella è vuota: chi la condivide non manda un indice, ma non gli manca niente. */
        val empty: Boolean = false
    )

    /** Gli errori vincono sul riepilogo: [errors] sono quelli della cartella o sotto di essa. */
    fun withErrors(summary: FileSync, folderError: String?, errors: Map<String, String>): FileSync {
        val reason = when {
            folderError != null -> "Syncthing ha fermato questa cartella: $folderError"
            errors.isEmpty() -> return summary
            else -> {
                val (path, message) = errors.entries.first()
                (if (errors.size == 1) "Syncthing segnala un errore" else
                    "Syncthing segnala ${errors.size} errori, il primo") + " su «$path»: $message"
            }
        }
        return summary.copy(state = SyncState.ERROR, reason = reason)
    }

    /** Riepilogo di una cartella. Viene dall'indice, quindi non è mai verde. */
    fun evaluateFolder(
        folder: StFolder,
        snapshot: StSnapshot,
        /** Elementi che mancano ancora su questo telefono. */
        missingHere: Int = 0,
        facts: (StDevice) -> FolderFacts
    ): FileSync {
        val statuses = snapshot.others(folder).map { device ->
            val f = facts(device)
            val state = when {
                device.paused -> DeviceState.PAUSED
                f.connected && f.remoteState in setOf("notSharing", "paused") -> DeviceState.NOT_SHARING
                !f.indexed && !(f.empty && f.connected && f.remoteState == "valid") -> DeviceState.MISSING
                f.missing == null -> DeviceState.UNKNOWN
                f.missing > 0 -> if (f.connected) DeviceState.RECEIVING else DeviceState.MISSING
                else -> DeviceState.PROBABLE
            }
            DeviceStatus(
                device, state, f.connected, snapshot.lastSeen[device.id],
                // Il 100% di un riepilogo farebbe credere a una copia controllata.
                percent = f.percent.takeIf { state != DeviceState.PROBABLE }, missingItems = f.missing
            )
        }
        // Con il solo invio non deve arrivare niente: gli altri hanno cambiato qualcosa, e qui non vale.
        val changedElsewhere = if (folder.type == "sendonly") missingHere else 0
        val aligned = statuses.count { it.isUpdatedNow }
        val before = statuses.filter { it.state == DeviceState.PROBABLE && !it.connected }
        val state = when {
            statuses.isEmpty() -> SyncState.ONLY_HERE
            changedElsewhere > 0 -> SyncState.LINKED
            missingHere > 0 -> SyncState.IN_PROGRESS
            aligned > 0 -> SyncState.FOLDER_ALIGNED
            statuses.any { it.state == DeviceState.RECEIVING } -> SyncState.IN_PROGRESS
            before.isNotEmpty() -> SyncState.LINKED
            statuses.any { it.state == DeviceState.UNKNOWN } -> SyncState.UNKNOWN
            else -> SyncState.ONLY_HERE
        }
        val reason = when (state) {
            SyncState.FOLDER_ALIGNED ->
                "A Syncthing non risulta mancare nulla su $aligned " +
                    "${if (aligned == 1) "dispositivo" else "dispositivi"} di ${statuses.size}. " +
                    limiteRiepilogo(snapshot.doubtfulVersion)
            SyncState.IN_PROGRESS ->
                if (missingHere > 0) {
                    "Su questo telefono devono ancora arrivare $missingHere elementi."
                } else {
                    "Mancano ancora dei file agli altri dispositivi."
                }
            SyncState.LINKED ->
                if (changedElsewhere > 0) {
                    "Un altro dispositivo ha cambiato o tolto $changedElsewhere " +
                        "${if (changedElsewhere == 1) "elemento" else "elementi"}. Qui non cambia " +
                        "niente, perché questa cartella invia soltanto."
                } else {
                    "Adesso nessun dispositivo aggiornato è collegato. Ultimo dato noto: non mancava " +
                        "nulla a ${elenco(before.map { it.device.name })}. " +
                        limiteRiepilogo(snapshot.doubtfulVersion)
                }
            SyncState.ONLY_HERE ->
                if (statuses.isEmpty()) "Questa cartella non è condivisa con nessuno."
                else "Nessun altro dispositivo risulta avere tutto il contenuto."
            else -> "Syncthing non ha dato un riepilogo completo."
        }
        return FileSync(
            state, statuses, folder, reason, directory = true,
            doubtfulVersion = snapshot.doubtfulVersion, changedElsewhere = changedElsewhere
        )
    }
}
