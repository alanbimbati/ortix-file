package it.ortix.file.ui

import it.ortix.file.cestino.Cestino
import it.ortix.file.sync.Conflitti
import java.io.File
import java.io.IOException

/** Una copia in conflitto e il file con il nome originale, se c'è ancora. */
data class Conflitto(val copy: File, val original: File, val info: Conflitti.Info) {
    /** Rimette tutto com'era prima della scelta. */
    fun interface Annullo {
        @Throws(IOException::class)
        fun annulla()
    }

    /** Tiene il file con il nome originale; la copia va nel cestino. */
    @Throws(IOException::class)
    fun keepOriginal(): Annullo {
        if (!original.exists()) throw IOException("Il file originale non c'è più: niente è stato toccato.")
        val trashed = Cestino.moveToTrash(copy)
        return Annullo { Cestino.restore(trashed) }
    }

    /** Tiene la copia al posto dell'originale, che va nel cestino. */
    @Throws(IOException::class)
    fun keepCopy(): Annullo {
        if (!copy.exists()) throw IOException("La copia non c'è più: niente è stato toccato.")
        val trashed = if (original.exists()) Cestino.moveToTrash(original) else null
        try {
            Cestino.rename(copy, original)
        } catch (e: IOException) {
            trashed?.let { Cestino.restore(it) }
            throw e
        }
        return Annullo {
            Cestino.rename(original, copy)
            trashed?.let { Cestino.restore(it) }
        }
    }

    /** Tiene entrambi dando alla copia un nome normale. */
    @Throws(IOException::class)
    fun keepBoth(): Annullo {
        val extension = original.extension.let { if (it.isEmpty()) "" else ".$it" }
        val base = original.name.removeSuffix(extension)
        val target = Cestino.freeName(File(copy.parentFile, "$base (altra versione)$extension"))
        Cestino.rename(copy, target)
        return Annullo { Cestino.rename(target, copy) }
    }

    companion object {
        fun find(root: File): List<Conflitto> =
            root.walkTopDown()
                .onEnter { it.name != ".stversions" && it.name != Cestino.DIRECTORY_NAME }
                .filter { it.isFile }
                .mapNotNull { file ->
                    Conflitti.parse(file.name)?.let {
                        Conflitto(file, File(file.parentFile, it.originalName), it)
                    }
                }.toList()
    }
}
