package it.ortix.file.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View
import androidx.appcompat.content.res.AppCompatResources
import androidx.core.view.isVisible
import androidx.lifecycle.findViewTreeLifecycleOwner
import androidx.lifecycle.lifecycleScope
import it.ortix.file.sync.FileSync
import it.ortix.file.sync.RepositorySync
import it.ortix.file.sync.SyncState
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import me.zhanghai.android.files.file.FileItem
import me.zhanghai.android.files.provider.linux.isLinuxPath
import java.io.File

/**
 * Icona dello stato con sotto una barra a segmenti, uno per ogni altro dispositivo della cartella.
 * Chiede lo stato solo mentre è sullo schermo.
 */
class SyncBadgeView @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null
) : View(context, attrs) {
    private val repository = if (isInEditMode) null else RepositorySync.get(context)
    private val density = resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()
    private val dark = context.isDark

    private var file: FileItem? = null
    private var sync: FileSync? = null
    private var job: Job? = null
    /** Riceve lo stato da scrivere accanto al nome, o null se non c'è niente da dire. */
    var onSync: ((FileSync?) -> Unit)? = null

    init {
        setOnClickListener {
            file?.let { context.startActivity(DettaglioActivity.intent(context, it.path.toFile())) }
        }
    }

    fun bind(item: FileItem) {
        val usable = repository != null && item.path.isLinuxPath
        isVisible = usable
        file = item.takeIf { usable }
        show(if (usable) repository.cached(item.toFile(), item.size, item.modified) else null)
        restart()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        restart()
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        job?.cancel()
        job = null
    }

    private fun restart() {
        job?.cancel()
        job = null
        val item = file ?: return
        val repository = repository ?: return
        if (!isAttachedToWindow) return
        val scope = findViewTreeLifecycleOwner()?.lifecycleScope ?: return
        job = scope.launch {
            repository.version.collectLatest {
                show(
                    repository.sync(
                        item.toFile(), item.attributes.isDirectory, item.size, item.modified
                    )
                )
            }
        }
    }

    private fun show(value: FileSync?) {
        sync = value
        val shown = value?.takeIf { it.isWorthShowing }
        val look = shown?.aspetto()
        contentDescription = look?.text
        // Senza niente da dire resta lo spazio, così i nomi non si spostano mentre arriva lo stato.
        isClickable = look != null
        importantForAccessibility =
            if (look != null) IMPORTANT_FOR_ACCESSIBILITY_YES else IMPORTANT_FOR_ACCESSIBILITY_NO
        onSync?.invoke(shown)
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val sync = sync?.takeIf { it.isWorthShowing } ?: return
        val look = sync.aspetto()
        val segments = if (sync.state == SyncState.OUTSIDE || sync.state == SyncState.IGNORED ||
            sync.state == SyncState.UNREACHABLE
        ) emptyList() else sync.devices
        val iconSize = 22 * density
        val barHeight = 4 * density
        val gap = 3 * density
        val total = if (segments.isEmpty()) iconSize else iconSize + gap + barHeight
        val top = (height - total) / 2
        val left = (width - iconSize) / 2
        AppCompatResources.getDrawable(context, look.icon)!!.mutate().apply {
            setTint(look.tint.color(dark))
            setBounds(
                left.toInt(), top.toInt(), (left + iconSize).toInt(), (top + iconSize).toInt()
            )
            draw(canvas)
        }
        if (segments.isEmpty()) return
        val barWidth = minOf(width.toFloat(), 32 * density)
        val space = 2 * density
        val segmentWidth = (barWidth - space * (segments.size - 1)) / segments.size
        val barTop = top + iconSize + gap
        var x = (width - barWidth) / 2
        for (device in segments) {
            val (tint, fill) = device.segmento(sync)
            rect.set(x, barTop, x + segmentWidth, barTop + barHeight)
            paint.color = Tinta.TENUE.color(dark)
            canvas.drawRoundRect(rect, barHeight / 2, barHeight / 2, paint)
            if (tint != Tinta.TENUE) {
                rect.right = x + segmentWidth * fill
                paint.color = tint.color(dark)
                canvas.drawRoundRect(rect, barHeight / 2, barHeight / 2, paint)
            }
            x += segmentWidth + space
        }
    }
}

fun FileItem.toFile(): File = path.toFile()
val FileItem.size: Long get() = attributes.size()
val FileItem.modified: Long get() = attributes.lastModifiedTime().toMillis()
