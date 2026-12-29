package it.ortix.file.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.text.format.DateUtils
import android.util.Log
import android.view.View
import android.widget.RemoteViews
import it.ortix.file.scanner.ScannerActivity
import it.ortix.file.sync.StatoComune
import it.ortix.file.ui.CentroActivity
import it.ortix.file.ui.HomeActivity
import it.ortix.file.ui.leggiQuadro
import java8.nio.file.Paths
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeout
import me.zhanghai.android.files.R
import me.zhanghai.android.files.file.MimeType
import me.zhanghai.android.files.file.guessFromPath
import me.zhanghai.android.files.filelist.FileListActivity
import me.zhanghai.android.files.filelist.OpenFileActivity
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.util.valueCompat
import java.io.File

/**
 * I widget usano i colori Ortix dalle risorse: chi li ospita li disegna in chiaro o in scuro senza
 * che l'app debba ridisegnarli.
 */
object Widgets {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val lock = Mutex()

    fun aggiorna(context: Context, done: () -> Unit = {}) {
        val app = context.applicationContext
        scope.launch {
            try {
                // Il sistema dà pochi secondi a chi aggiorna un widget.
                withTimeout(8_000) { lock.withLock { disegna(app) } }
            } catch (e: kotlinx.coroutines.TimeoutCancellationException) {
                Log.w("OrtixWidget", "Aggiornamento rimandato", e)
            } finally {
                done()
            }
        }
    }

    private suspend fun disegna(context: Context) {
        val manager = AppWidgetManager.getInstance(context) ?: return
        fun ids(type: Class<*>) = manager.getAppWidgetIds(ComponentName(context, type))
        val status = ids(WidgetStato::class.java)
        if (status.isNotEmpty()) {
            val view = stato(context)
            status.forEach { manager.updateAppWidget(it, view(rows(manager, it))) }
        }
        ids(WidgetPreferiti::class.java).forEach {
            manager.updateAppWidget(it, preferiti(context, rows(manager, it)))
        }
        val scans = ids(WidgetScansione::class.java)
        if (scans.isNotEmpty()) {
            val view = scansione(context)
            scans.forEach { manager.updateAppWidget(it, view(rows(manager, it))) }
        }
    }

    /** Altezza disponibile, in righe da 48 dp, tolti titolo e margini. */
    private fun rows(manager: AppWidgetManager, id: Int): Int {
        val height = manager.getAppWidgetOptions(id).getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 110)
        return ((height - 64) / 48).coerceIn(0, 8)
    }

    private fun open(context: Context, code: Int, intent: Intent): PendingIntent =
        PendingIntent.getActivity(
            context, code, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

    private suspend fun stato(context: Context): (Int) -> RemoteViews {
        val summary = leggiQuadro(context).let { it.summary to it.folders.size }.first
        val icon = when {
            summary.hasError -> R.drawable.ortix_errore
            summary.state == StatoComune.AGGIORNATA -> R.drawable.ortix_spunta
            summary.state == StatoComune.IN_SINCRONIZZAZIONE -> R.drawable.ortix_in_corso
            summary.state == StatoComune.COLLEGATA -> R.drawable.ortix_collegata
            summary.state == StatoComune.SPENTO -> R.drawable.ortix_spento
            else -> R.drawable.ortix_fuori
        }
        val time = DateUtils.formatDateTime(context, System.currentTimeMillis(), DateUtils.FORMAT_SHOW_TIME)
        return { rows ->
            RemoteViews(context.packageName, R.layout.ortix_widget_stato).apply {
                setImageViewResource(R.id.icona, icon)
                // In una casella sola il titolo lungo non ci sta.
                val short = if (rows > 0 || summary.hasError) null else when (summary.state) {
                    StatoComune.IN_SINCRONIZZAZIONE -> "In corso"
                    StatoComune.COLLEGATA -> "Collegata"
                    StatoComune.AGGIORNATA -> "Aggiornata"
                    else -> null
                }
                setTextViewText(R.id.titolo, short ?: summary.title)
                if (rows == 0) {
                    setInt(R.id.titolo, "setMaxLines", 1)
                    margini(context, 14, 2)
                }
                setTextViewText(R.id.testo, summary.detail)
                setViewVisibility(R.id.testo, if (rows >= 1) View.VISIBLE else View.GONE)
                // Un widget può restare indietro: l'ora dice di quando è lo stato.
                setTextViewText(R.id.ora, "Visto alle $time")
                setOnClickPendingIntent(android.R.id.background, open(context, 1, Intent(context, CentroActivity::class.java)))
            }
        }
    }

    private fun preferiti(context: Context, rows: Int): RemoteViews {
        val favorites = Settings.BOOKMARK_DIRECTORIES.valueCompat
        return RemoteViews(context.packageName, R.layout.ortix_widget_preferiti).apply {
            removeAllViews(R.id.elenco)
            setOnClickPendingIntent(R.id.titolo, open(context, 2, Intent(context, HomeActivity::class.java)))
            // Con poco spazio conta la cartella, non il titolo.
            setViewVisibility(R.id.titolo, if (rows == 0) View.GONE else View.VISIBLE)
            if (rows == 0) margini(context, 12, 0)
            setViewVisibility(R.id.testo, if (favorites.isEmpty()) View.VISIBLE else View.GONE)
            favorites.take(rows.coerceAtLeast(1)).forEachIndexed { index, favorite ->
                val row = RemoteViews(context.packageName, R.layout.ortix_widget_riga)
                row.setTextViewText(R.id.nome, favorite.name)
                row.setOnClickPendingIntent(
                    R.id.riga, open(context, 100 + index, FileListActivity.createViewIntent(favorite.path))
                )
                addView(R.id.elenco, row)
            }
        }
    }

    private fun RemoteViews.margini(context: Context, sides: Int, ends: Int) {
        val unit = context.resources.displayMetrics.density
        val x = (sides * unit).toInt()
        val y = (ends * unit).toInt()
        setViewPadding(android.R.id.background, x, y, x, y)
    }

    private fun scansione(context: Context): (Int) -> RemoteViews {
        val folder = context.getSharedPreferences("scanner", 0).getString("cartella", null)?.let { File(it) }
        val last = folder?.listFiles { file -> file.extension.lowercase() == "pdf" }
            ?.maxByOrNull { it.lastModified() }
        return { rows ->
            RemoteViews(context.packageName, R.layout.ortix_widget_scansione).apply {
                setViewVisibility(R.id.ultimo, if (rows == 0) View.GONE else View.VISIBLE)
                if (rows == 0) margini(context, 0, 0)
                setOnClickPendingIntent(
                    R.id.scansiona, open(context, 3, Intent(context, ScannerActivity::class.java))
                )
                setTextViewText(R.id.testo, last?.name ?: "Ancora nessun PDF")
                setTextViewText(R.id.ora, if (last == null) "Tocca «Scansiona»" else "Ultimo PDF: tocca per aprirlo")
                setOnClickPendingIntent(
                    R.id.ultimo, if (last == null) open(context, 3, Intent(context, ScannerActivity::class.java))
                    else open(
                        context, 4, OpenFileActivity.createIntent(
                            Paths.get(last.path), MimeType.guessFromPath(last.path)
                        )
                    )
                )
            }
        }
    }
}

abstract class WidgetOrtix : AppWidgetProvider() {
    private fun refresh(context: Context) {
        val pending = goAsync()
        Widgets.aggiorna(context) { pending?.finish() }
    }

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = refresh(context)

    override fun onAppWidgetOptionsChanged(
        context: Context, manager: AppWidgetManager, id: Int, options: Bundle
    ) = refresh(context)
}

class WidgetStato : WidgetOrtix()
class WidgetPreferiti : WidgetOrtix()
class WidgetScansione : WidgetOrtix()
