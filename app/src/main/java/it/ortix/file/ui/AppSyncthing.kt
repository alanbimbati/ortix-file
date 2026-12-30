package it.ortix.file.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.content.getSystemService
import java.io.File

/** Un'altra app Syncthing su questo telefono: solo per sapere se c'è. Ortix non la apre e non la cerca. */
object AppSyncthing {
    private val PACKAGES = it.ortix.file.motore.AltriSyncthing.NOMI.keys

    private fun launcher(context: Context): Intent? =
        PACKAGES.firstNotNullOfOrNull { context.packageManager.getLaunchIntentForPackage(it) }

    fun isInstalled(context: Context): Boolean = launcher(context) != null
}

fun Context.copiaPercorso(directory: File) {
    getSystemService<ClipboardManager>()!!
        .setPrimaryClip(ClipData.newPlainText("Percorso", directory.path))
    avviso("Percorso copiato: ${directory.path}")
}

/** Gli appunti si leggono solo quando l'utente tocca «Incolla». */
fun Context.testoCopiato(): String =
    getSystemService<ClipboardManager>()!!.primaryClip?.takeIf { it.itemCount > 0 }
        ?.getItemAt(0)?.text?.toString()?.trim().orEmpty()

/** Toglie la chiave dagli appunti, se è ancora lì: altre app potrebbero leggerla. */
fun Context.dimenticaCopiato(secret: String) {
    if (testoCopiato() != secret) return
    val clipboard = getSystemService<ClipboardManager>()!!
    if (Build.VERSION.SDK_INT >= 28) clipboard.clearPrimaryClip()
    else clipboard.setPrimaryClip(ClipData.newPlainText("", ""))
}
