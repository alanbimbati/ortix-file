package it.ortix.file.ui

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.text.TextUtils
import android.util.AttributeSet
import android.view.Gravity
import androidx.appcompat.content.res.AppCompatResources
import androidx.appcompat.widget.AppCompatTextView
import androidx.core.graphics.ColorUtils
import androidx.core.view.isVisible
import androidx.lifecycle.findViewTreeLifecycleOwner
import androidx.lifecycle.lifecycleScope
import it.ortix.file.sync.FileSync
import it.ortix.file.sync.RepositorySync
import it.ortix.file.sync.SyncState
import java8.nio.file.Path
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import me.zhanghai.android.files.R
import me.zhanghai.android.files.provider.linux.isLinuxPath
import java.io.File

/** Sopra l'elenco: lo stato della cartella aperta. Toccandola si apre il dettaglio o la guida. */
class StrisciaSyncthing @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null
) : AppCompatTextView(context, attrs) {
    private val density = resources.displayMetrics.density
    private var directory: File? = null
    private var job: Job? = null
    private var shown: FileSync? = null

    /** Nella griglia accanto ai file non ci sono parole: la spiegazione dell'icona sta qui. */
    var hasLegend = false
        set(value) {
            field = value
            shown?.let { show(it) }
        }

    init {
        gravity = Gravity.CENTER_VERTICAL
        minHeight = (40 * density).toInt()
        val side = (12 * density).toInt()
        setPadding(side, 0, side, 0)
        compoundDrawablePadding = side
        maxLines = 3
        ellipsize = TextUtils.TruncateAt.END
        textSize = 14f
        setOnClickListener {
            directory?.let { context.startActivity(DettaglioActivity.intent(context, it)) }
        }
    }

    fun bind(path: Path) {
        val target = if (path.isLinuxPath) path.toFile() else null
        if (target != directory) {
            directory = target
            isVisible = target != null
            shown = null
            // Finché non si sa niente, nessun colore e nessuno stato di un'altra cartella.
            val known = target?.let { RepositorySync.get(context).cached(it, 0, 0) }
            if (known != null) {
                show(known)
            } else {
                text = "Controllo…"
                background = null
                setCompoundDrawablesRelative(null, null, null, null)
            }
        }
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
        val target = directory ?: return
        if (!isAttachedToWindow || isInEditMode) return
        val scope = findViewTreeLifecycleOwner()?.lifecycleScope ?: return
        val repository = RepositorySync.get(context)
        job = scope.launch {
            repository.version.collectLatest { show(repository.sync(target, true, 0, 0)) }
        }
    }

    private fun show(sync: FileSync) {
        shown = sync
        val look = sync.aspetto()
        val dark = context.isDark
        val tint = look.tint.color(dark)
        text = look.text + sync.folder?.name?.takeIf { it != directory?.name }?.let { " · «$it»" }.orEmpty() +
            if (hasLegend && sync.isDoubtful) "\n$LEGENDA_DA_CONTROLLARE" else ""
        setTextColor(AppCompatResources.getColorStateList(context, R.color.ortix_testo))
        val size = (20 * density).toInt()
        val icon = AppCompatResources.getDrawable(context, look.icon)!!.mutate()
        icon.setTint(tint)
        icon.setBounds(0, 0, size, size)
        setCompoundDrawablesRelative(icon, null, null, null)
        val shape = GradientDrawable().apply {
            cornerRadius = 12 * density
            setColor(
                if (sync.state == SyncState.OUTSIDE) 0
                else ColorUtils.setAlphaComponent(tint, if (dark) 0x33 else 0x1F)
            )
        }
        background =
            RippleDrawable(ColorStateList.valueOf(ColorUtils.setAlphaComponent(tint, 0x33)), shape, null)
    }
}
