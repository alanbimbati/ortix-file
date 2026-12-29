package it.ortix.file.ui

import android.content.Context
import android.os.Build
import android.os.Environment
import android.os.storage.StorageManager
import androidx.core.content.getSystemService
import java.io.File

class Volume(val name: String, val root: File, val primary: Boolean) {
    val total: Long = root.totalSpace
    val used: Long = total - root.freeSpace
}

fun volumi(context: Context): List<Volume> {
    @Suppress("DEPRECATION")
    val primary = Volume("Memoria interna", Environment.getExternalStorageDirectory(), true)
    if (Build.VERSION.SDK_INT < 30) return listOf(primary)
    val others = context.getSystemService<StorageManager>()!!.storageVolumes
        .filter { !it.isPrimary && it.state == Environment.MEDIA_MOUNTED }
        .mapNotNull { volume ->
            volume.directory?.let { Volume(volume.getDescription(context), it, false) }
        }
    return listOf(primary) + others
}
