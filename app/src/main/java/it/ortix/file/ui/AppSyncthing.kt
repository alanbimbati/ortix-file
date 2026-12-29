package it.ortix.file.ui

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.core.content.getSystemService
import java.io.File

/** L'app Syncthing di questo telefono: solo per aprirla o cercarla, mai per comandarla. */
object AppSyncthing {
    private const val FORK = "com.github.catfriend1.syncthingfork"
    private val PACKAGES =
        listOf(FORK, "com.github.catfriend1.syncthingandroid", "com.nutomic.syncthingandroid")

    private fun launcher(context: Context): Intent? =
        PACKAGES.firstNotNullOfOrNull { context.packageManager.getLaunchIntentForPackage(it) }

    fun isInstalled(context: Context): Boolean = launcher(context) != null

    /** Apre Syncthing o, se manca, la sua pagina nel negozio di app o su F-Droid. */
    fun openOrFind(context: Context) {
        val intents = listOfNotNull(
            launcher(context),
            Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$FORK")),
            Intent(Intent.ACTION_VIEW, Uri.parse("https://f-droid.org/packages/$FORK"))
        )
        for (intent in intents) {
            try {
                context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                return
            } catch (e: ActivityNotFoundException) {
                continue
            }
        }
        context.avviso("Cerca «Syncthing-Fork» su F-Droid.")
    }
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
