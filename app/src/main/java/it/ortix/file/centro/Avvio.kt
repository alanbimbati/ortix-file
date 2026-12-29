package it.ortix.file.centro

import android.app.Application
import it.ortix.file.motore.MotoreService
import it.ortix.file.widget.Widgets
import me.zhanghai.android.files.settings.Settings

/** Da fare a ogni partenza del processo. */
object Avvio {
    fun inizia(application: Application) {
        // Se Android aveva chiuso l'app, il motore riparte con lei.
        MotoreService.aggiorna(application)
        Settings.BOOKMARK_DIRECTORIES.observeForever { Widgets.aggiorna(application) }
    }
}
