package it.ortix.file.ui

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import it.ortix.file.centro.Centro
import it.ortix.file.centro.Strada
import it.ortix.file.motore.AltriSyncthing
import it.ortix.file.motore.Fase
import it.ortix.file.motore.Motore
import it.ortix.file.motore.MotoreService
import it.ortix.file.sync.FileSync
import it.ortix.file.sync.Problema
import it.ortix.file.sync.RepositorySync
import it.ortix.file.sync.Riepilogo
import it.ortix.file.sync.StatoComune
import it.ortix.file.sync.SyncState
import it.ortix.file.sync.limiteRiepilogo
import me.zhanghai.android.files.R
import java.io.File

/** Stato di Syncthing su tutto il telefono: lo usano la pagina iniziale e la guida. */
class Quadro(
    val summary: Riepilogo,
    val folders: List<Pair<File, FileSync>>,
    val installed: Boolean,
    val running: Boolean?,
    val problem: Problema?,
    /** Il motore è quello di Ortix. */
    val interna: Boolean,
    /** L'altro Syncthing da cui si può passare a Ortix, se ce n'è uno. */
    val altra: String? = null,
    /** Sincronizza Ortix, ma un'altra app Syncthing è ancora installata: va tolta. */
    val daTogliere: AltriSyncthing.Altra? = null
) {
    val doubtfulVersion: String? get() = folders.firstNotNullOfOrNull { it.second.doubtfulVersion }
}

suspend fun leggiQuadro(context: Context): Quadro {
    val repository = RepositorySync.get(context)
    val configured = repository.isConfigured
    val folders = repository.linkedRoots(volumi(context).map { it.root })
        .map { it to repository.sync(it, true, 0, 0) }
        .sortedBy { it.first.name.lowercase() }
    val installed = AppSyncthing.isInstalled(context)
    val centro = Centro(context)
    val others = AltriSyncthing.installate(context)
    val engine = Motore.stato.value
    if (centro.strada == Strada.INTERNA && engine.fase != Fase.ACCESO) {
        val waiting = engine.fase == Fase.ATTESA || engine.fase == Fase.AVVIO
        val summary = Riepilogo(
            StatoComune.SPENTO, MotoreService.titolo(engine.fase),
            engine.testo.ifEmpty { "I file restano dove sono, ma non si aggiornano." },
            hasError = !waiting && engine.fase != Fase.SPENTO
        )
        return Quadro(summary, folders, installed, false, null, true, daTogliere = others.firstOrNull())
    }
    val running = if (configured) null else repository.isRunning()
    val problem = if (configured) repository.lastProblem else null
    val interna = centro.strada == Strada.INTERNA
    val altra = if (interna) null else others.firstOrNull()?.nome
        ?: if (configured || running == true) "un altro Syncthing" else null
    return Quadro(
        Riepilogo.of(configured, problem, folders.map { it.second }, running, installed),
        folders, installed, running, problem, interna, altra, if (interna) others.firstOrNull() else null
    )
}

private fun Riepilogo.aspetto(): Pair<Int, Tinta> = when {
    hasError -> R.drawable.ortix_errore to Tinta.ROSSO
    state == StatoComune.COLLEGATA -> R.drawable.ortix_collegata to Tinta.BLU
    state == StatoComune.IN_SINCRONIZZAZIONE -> R.drawable.ortix_in_corso to Tinta.ARANCIO
    state == StatoComune.AGGIORNATA -> R.drawable.ortix_spunta to Tinta.BLU
    state == StatoComune.SPENTO -> R.drawable.ortix_spento to Tinta.GRIGIO
    else -> R.drawable.ortix_fuori to Tinta.GRIGIO
}

/** Lo stato in grande: icona, stesse parole di tutte le app, una spiegazione e un'azione. */
@Composable
fun Schermata.CartaStato(
    summary: Riepilogo?, onClick: (() -> Unit)? = null,
    actions: @Composable ColumnScope.() -> Unit = {}
) {
    val (icon, tint) = summary?.aspetto() ?: (R.drawable.ortix_sconosciuto to Tinta.GRIGIO)
    val color = Color(tint.color(isDark))
    val colors = CardDefaults.cardColors(
        containerColor = color.copy(alpha = if (isDark) 0.20f else 0.12f)
            .compositeOver(MaterialTheme.colorScheme.surface),
        contentColor = MaterialTheme.colorScheme.onSurface
    )
    val content: @Composable ColumnScope.() -> Unit = {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Box(
                    Modifier.size(52.dp).background(color, CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        painterResource(icon), null, Modifier.size(30.dp),
                        if (isDark) Color.Black else Color.White
                    )
                }
                Text(
                    summary?.title ?: "Controllo…", style = MaterialTheme.typography.titleLarge
                )
            }
            summary?.let { Text(it.detail, style = MaterialTheme.typography.bodyMedium) }
            actions()
        }
    }
    if (onClick != null) {
        Card(onClick = onClick, Modifier.fillMaxWidth(), colors = colors, content = content)
    } else {
        Card(Modifier.fillMaxWidth(), colors = colors, content = content)
    }
}

@Composable
fun Schermata.CartellaCollegata(directory: File, sync: FileSync) {
    val look = sync.aspetto()
    Riga(
        look.icon, sync.folder?.name?.ifEmpty { null } ?: directory.name, look.text,
        Color(look.tint.color(isDark)), onClick = { apriCartella(directory) },
        trailing = {
            if (sync.state == SyncState.FOLDER_ALIGNED) {
                IconButton(onClick = {
                    startActivity(DettaglioActivity.intent(this@CartellaCollegata, directory))
                }) {
                    Icon(
                        painterResource(R.drawable.ortix_info), "Che cosa vuol dire",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                Freccia()
            }
        }
    )
}

/** Accanto ad «Aggiornata su»: apre la spiegazione sui file esclusi. */
@Composable
fun Spiegazione(current: Quadro?) {
    if (current?.summary?.state != StatoComune.AGGIORNATA) return
    var open by remember { mutableStateOf(false) }
    TextButton(onClick = { open = true }) { Text("Che cosa vuol dire") }
    if (open) {
        AlertDialog(
            onDismissRequest = { open = false }, title = { Text(current.summary.title) },
            text = { Text(limiteRiepilogo(current.doubtfulVersion)) },
            confirmButton = { TextButton(onClick = { open = false }) { Text("Ho capito") } }
        )
    }
}

@Composable
fun Freccia() = Icon(
    painterResource(R.drawable.ortix_avanti), null, Modifier.size(20.dp),
    MaterialTheme.colorScheme.onSurfaceVariant
)

@Composable
fun Sezione(text: String) = Text(
    text, Modifier.padding(top = 12.dp, start = 4.dp), style = MaterialTheme.typography.titleSmall,
    color = MaterialTheme.colorScheme.primary
)

/** Chi ha spento la sincronizzazione la riaccende da qui. */
fun confermaAvvio(avvia: () -> Unit) = Conferma(
    "Riaccendere la sincronizzazione?",
    "Ortix tiene acceso il suo Syncthing, con una notifica fissa. Nessuna cartella viene condivisa.",
    "Accendi", avvia
)

/** Un'altra app Syncthing è ancora installata: si dice perché toglierla e si porta alla sua scheda di Android. */
@Composable
fun Schermata.AltraDaTogliere(altra: AltriSyncthing.Altra?) {
    if (altra == null) return
    Text(AltriSyncthing.avviso(listOf(altra))!!, color = MaterialTheme.colorScheme.error)
    androidx.compose.material3.OutlinedButton(onClick = { startActivity(AltriSyncthing.paginaApp(altra.pacchetto)) }) {
        Text("Disinstalla ${altra.nome}")
    }
    TextButton(onClick = { vai<ImportaActivity>() }) { Text("Porta qui le sue cartelle") }
}
