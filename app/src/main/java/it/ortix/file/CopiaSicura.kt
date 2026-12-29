package it.ortix.file

import me.zhanghai.android.files.provider.common.ByteString
import me.zhanghai.android.files.provider.common.toByteString
import java.util.UUID

/**
 * Nomi dei file temporanei usati durante le copie.
 *
 * Il prefisso `.syncthing.` è quello dei temporanei di Syncthing: così, in una cartella
 * sincronizzata, una copia a metà non viene mai inviata agli altri dispositivi e, se l'app viene
 * interrotta, Syncthing toglie il residuo da solo dopo un giorno.
 */
object CopiaSicura {
    private const val PREFIX = ".syncthing.ortixfile-"

    fun temporaryName(): String = "$PREFIX${UUID.randomUUID()}.tmp"

    fun temporaryFor(target: ByteString): ByteString {
        val path = target.toString()
        val slash = target.lastIndexOf('/'.code.toByte())
        check(slash >= 0) { path }
        return target.substring(0, slash + 1) + temporaryName().toByteString()
    }
}
