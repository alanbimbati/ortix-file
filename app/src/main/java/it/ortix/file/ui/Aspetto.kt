package it.ortix.file.ui

import android.content.Context
import android.content.res.Configuration
import android.text.format.DateUtils
import androidx.annotation.DrawableRes
import it.ortix.file.sync.DeviceState
import it.ortix.file.sync.DeviceStatus
import it.ortix.file.sync.FileSync
import it.ortix.file.sync.StatoComune
import it.ortix.file.sync.SyncState
import it.ortix.file.sync.elenco
import me.zhanghai.android.files.R

/** Colori degli stati. Ogni stato ha anche un'icona diversa: il colore non è mai l'unico indizio. */
enum class Tinta(private val light: Int, private val dark: Int) {
    VERDE(0xFF1E8E3E.toInt(), 0xFF81C995.toInt()),
    BLU(0xFF1A73E8.toInt(), 0xFF8AB4F8.toInt()),
    ARANCIO(0xFFB06000.toInt(), 0xFFFDD663.toInt()),
    ROSSO(0xFFD93025.toInt(), 0xFFF28B82.toInt()),
    GRIGIO(0xFF5F6368.toInt(), 0xFF9AA0A6.toInt()),
    TENUE(0x405F6368, 0x409AA0A6);

    fun color(dark: Boolean): Int = if (dark) this.dark else light
}

class Aspetto(@DrawableRes val icon: Int, val tint: Tinta, val text: String)

val Context.isDark: Boolean
    get() = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK ==
        Configuration.UI_MODE_NIGHT_YES

/** «Pc e Raspberry» finché ci sta, poi «3 dispositivi di 5». */
private fun FileSync.nomi(condition: (DeviceStatus) -> Boolean): String {
    val names = devices.filter(condition).map { it.device.name }
    return if (names.size <= 2) elenco(names) else "${names.size} dispositivi di ${devices.size}"
}

fun FileSync.aspetto(): Aspetto = when (state) {
    SyncState.OUTSIDE -> if (containsLinked) {
        Aspetto(R.drawable.ortix_collegata, Tinta.GRIGIO, "Contiene cartelle collegate")
    } else {
        Aspetto(
            R.drawable.ortix_fuori, Tinta.GRIGIO, if (directory) "Non collegata" else "Non collegato"
        )
    }
    SyncState.LINKED -> Aspetto(
        R.drawable.ortix_collegata, Tinta.BLU,
        if (directory && (isRoot || marker == null)) StatoComune.COLLEGATA.text
        else "In una cartella collegata a Syncthing"
    )
    SyncState.UNREACHABLE ->
        Aspetto(R.drawable.ortix_spento, Tinta.GRIGIO, StatoComune.SPENTO.text)
    SyncState.IGNORED -> Aspetto(R.drawable.ortix_ignorato, Tinta.GRIGIO, "Escluso dalla sincronizzazione")
    SyncState.IN_PROGRESS -> Aspetto(R.drawable.ortix_in_corso, Tinta.ARANCIO, StatoComune.IN_SINCRONIZZAZIONE.text)
    SyncState.COPIED -> {
        val names = nomi { it.state == DeviceState.HAS_NOW }
        if (isDoubtful) {
            Aspetto(R.drawable.ortix_da_controllare, Tinta.BLU, "Forse su $names: da controllare")
        } else {
            Aspetto(R.drawable.ortix_copiato, Tinta.VERDE, "Aggiornato su $names")
        }
    }
    SyncState.LAST_KNOWN -> Aspetto(
        R.drawable.ortix_ultimo_noto, Tinta.BLU,
        "Ultimo dato noto: su ${nomi { it.state == DeviceState.HAD_LAST_TIME }}"
    )
    SyncState.ONLY_HERE -> Aspetto(
        R.drawable.ortix_solo_qui, Tinta.ARANCIO,
        if (directory) "Contenuto non completo altrove" else "Solo su questo telefono"
    )
    SyncState.CONFLICT -> Aspetto(R.drawable.ortix_conflitto, Tinta.ROSSO, "In conflitto")
    SyncState.ERROR -> Aspetto(R.drawable.ortix_errore, Tinta.ROSSO, "Errore di sincronizzazione")
    SyncState.UNKNOWN -> Aspetto(R.drawable.ortix_sconosciuto, Tinta.GRIGIO, "Stato sconosciuto")
    SyncState.FOLDER_ALIGNED -> Aspetto(
        R.drawable.ortix_allineata, Tinta.BLU,
        "${StatoComune.AGGIORNATA.text} ${nomi { it.isUpdatedNow }} ·\u00a0riepilogo"
    )
}

/** In breve, accanto ai singoli file, quando l'icona da sola farebbe credere troppo. */
fun FileSync.nota(): String? = when {
    directory -> null
    state == SyncState.COPIED && isDoubtful -> "da controllare"
    state == SyncState.LAST_KNOWN -> "non confermato adesso"
    else -> null
}

/** Per la griglia, dove accanto ai file non c'è posto per le parole. */
const val LEGENDA_DA_CONTROLLARE = "Nuvola blu vuota: copia da controllare."

/** Un segmento della barra per dispositivo: tinta e parte piena. */
fun DeviceStatus.segmento(sync: FileSync): Pair<Tinta, Float> = when (state) {
    DeviceState.HAS_NOW -> (if (sync.isDoubtful) Tinta.BLU else Tinta.VERDE) to 1f
    DeviceState.HAD_LAST_TIME -> Tinta.BLU to 1f
    DeviceState.PROBABLE -> if (sync.directory && connected) Tinta.BLU to 1f else Tinta.TENUE to 1f
    DeviceState.RECEIVING -> Tinta.ARANCIO to (percent ?: 50).coerceIn(10, 100) / 100f
    else -> Tinta.TENUE to 1f
}

fun DeviceStatus.testo(sync: FileSync): String = when (state) {
    DeviceState.HAS_NOW ->
        if (sync.isDoubtful) "Secondo Syncthing ce l'ha: da controllare"
        else "Syncthing conferma: ha la versione attuale"
    DeviceState.HAD_LAST_TIME -> "L'aveva l'ultima volta che era collegato"
    DeviceState.PROBABLE ->
        when {
            !sync.directory -> "Forse ce l'ha: non confermato"
            connected -> "Non risulta mancargli nulla"
            else -> "L'ultima volta non risultava mancargli nulla"
        }
    DeviceState.RECEIVING ->
        if (missingItems != null) "Mancano $missingItems elementi" else "Lo sta ricevendo"
    DeviceState.MISSING -> when {
        missingItems != null && missingItems > 0 -> "Mancano almeno $missingItems elementi"
        else -> "Non risulta avere questa versione"
    }
    DeviceState.NOT_WANTED -> "Non lo tiene: di solito vuol dire che lo esclude"
    DeviceState.NOT_SHARING -> "Non ha accettato questa cartella, o l'ha messa in pausa"
    DeviceState.PAUSED -> "Dispositivo in pausa"
    DeviceState.UNKNOWN -> "Non si sa"
}

fun Context.data(millis: Long): String =
    DateUtils.formatDateTime(
        this, millis, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_YEAR or
            DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_ABBREV_MONTH
    )
