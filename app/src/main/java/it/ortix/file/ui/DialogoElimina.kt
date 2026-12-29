package it.ortix.file.ui

import android.content.Context
import android.content.DialogInterface
import android.text.format.DateUtils
import androidx.appcompat.app.AlertDialog
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import it.ortix.file.cestino.Cestino
import it.ortix.file.sync.Conseguenza
import it.ortix.file.sync.RepositorySync
import java8.nio.file.Path
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import me.zhanghai.android.files.provider.linux.isLinuxPath
import java.io.File

/** Avvisi prima di eliminare o spostare, con i nomi dei dispositivi coinvolti. */
object DialogoElimina {
    /**
     * I pulsanti che cambiano qualcosa restano spenti finché il controllo non è finito, così
     * nessuno conferma senza aver potuto leggere l'avviso.
     */
    fun create(
        context: Context,
        owner: LifecycleOwner,
        question: String,
        paths: List<Path>,
        onDelete: (permanently: Boolean) -> Unit
    ): AlertDialog {
        val files = paths.filter { it.isLinuxPath }.map { it.toFile() }
        val canTrash = files.size == paths.size && files.all { Cestino.canTrash(it) }
        val builder = MaterialAlertDialogBuilder(context).setMessage(question + "\n\nControllo della sincronizzazione…")
            .setNegativeButton(android.R.string.cancel, null)
        if (canTrash) {
            builder.setPositiveButton("Sposta nel cestino") { _, _ -> onDelete(false) }
            builder.setNeutralButton("Elimina per sempre") { _, _ -> onDelete(true) }
        } else {
            builder.setPositiveButton("Elimina per sempre") { _, _ -> onDelete(true) }
        }
        val dialog = builder.create()
        dialog.setOnShowListener {
            val buttons = listOf(DialogInterface.BUTTON_POSITIVE, DialogInterface.BUTTON_NEUTRAL)
                .mapNotNull { dialog.getButton(it) }
            buttons.forEach { it.isEnabled = false }
            owner.lifecycleScope.launch {
                val warning = warning(context, files, moving = false)
                val syncing = if (canTrash) syncedTrash(context, files) else null
                val trash = if (syncing != null) {
                    syncing
                } else if (canTrash) {
                    "Nel cestino resta recuperabile, ma solo su questo telefono."
                } else {
                    "Qui il cestino non è disponibile: non si potrà recuperare."
                }
                dialog.setMessage(listOfNotNull(question, warning, trash).joinToString("\n\n"))
                buttons.forEach { it.isEnabled = true }
            }
        }
        return dialog
    }

    private suspend fun syncedTrash(context: Context, files: List<File>): String? {
        val repository = RepositorySync.get(context)
        val folder = withTimeoutOrNull(8_000) {
            files.mapNotNull { Cestino.volumeRoot(it.path) }.distinct()
                .firstNotNullOfOrNull { repository.folderSyncingTrash(it) }
        } ?: return null
        return syncedTrashWarning(folder.name)
    }

    fun syncedTrashWarning(folder: String): String =
        "Attenzione: anche il cestino è dentro la cartella sincronizzata «$folder», quindi ciò che " +
            "ci metti finisce nel cestino degli altri dispositivi. Per tenerlo solo qui, in " +
            "Syncthing aggiungi alle esclusioni di quella cartella la riga " +
            "/${Cestino.DIRECTORY_NAME}"

    /** Chiama [onConfirm] subito se lo spostamento non tocca altri dispositivi. */
    fun confirmMove(
        context: Context,
        owner: LifecycleOwner,
        sources: List<Path>,
        target: Path,
        onConfirm: () -> Unit
    ) {
        val files = sources.filter { it.isLinuxPath }.map { it.toFile() }
        owner.lifecycleScope.launch {
            val repository = RepositorySync.get(context)
            val same = target.isLinuxPath && repository.staysInSameFolder(files, target.toFile())
            val warning = if (same) null else warning(context, files, moving = true)
            if (warning == null) {
                onConfirm()
            } else {
                MaterialAlertDialogBuilder(context).setTitle("Spostare?").setMessage(warning)
                    .setPositiveButton("Sposta") { _, _ -> onConfirm() }
                    .setNegativeButton(android.R.string.cancel, null).show()
            }
        }
    }

    private suspend fun warning(context: Context, files: List<File>, moving: Boolean): String? {
        if (files.isEmpty()) return null
        val repository = RepositorySync.get(context)
        val result = withTimeoutOrNull(8_000) { repository.consequences(files) }
            ?: return "Attenzione: Syncthing non ha risposto in tempo. Se questi file sono " +
                "sincronizzati, spariranno anche dagli altri dispositivi."
        return text(context, result, moving, repository)
    }

    fun text(
        context: Context,
        result: Conseguenza,
        moving: Boolean,
        repository: RepositorySync
    ): String? {
        val parts = mutableListOf<String>()
        if (result.folders.isNotEmpty()) {
            val names = result.devices.joinToString { it.name }
            parts += if (result.devices.isEmpty()) {
                "La cartella sincronizzata ${result.folders.joinToString { it.name }} non è " +
                    "condivisa con altri dispositivi."
            } else {
                "Attenzione: ${if (moving) "uscendo dalla" else "è nella"} cartella sincronizzata " +
                    "«${result.folders.joinToString { it.name }}»${if (moving) "" else ", quindi"} " +
                    "sparirà anche da: $names. Chi è spento lo perderà quando si ricollega."
            }
        }
        if (result.linkedOnly.isNotEmpty()) {
            parts += "Attenzione: ${if (moving) "esce da" else "è in"} " +
                "«${result.linkedOnly.joinToString()}», collegata a Syncthing. Se la cartella è " +
                "condivisa, sparirà anche dagli altri dispositivi."
        }
        if (result.wholeFolders.isNotEmpty()) {
            parts += "Contiene per intero la cartella di Syncthing " +
                "${result.wholeFolders.joinToString { it.name }}: Syncthing si fermerà con un " +
                "errore finché non la togli o la ricrei."
        }
        if (result.localOnlyFolders.isNotEmpty()) {
            parts += "«${result.localOnlyFolders.joinToString { it.name }}» qui è di sola " +
                "ricezione: gli altri dispositivi tengono la loro copia."
        }
        result.problem?.let {
            val at = repository.settings.lastSnapshot?.takenAt
            parts += it.testo + if (at != null) {
                " L'avviso usa la configurazione letta " +
                    DateUtils.getRelativeTimeSpanString(at).toString().lowercase() + "."
            } else {
                " Se questi file sono sincronizzati, spariranno anche dagli altri dispositivi."
            }
        }
        return parts.joinToString("\n\n").ifEmpty { null }
    }
}
