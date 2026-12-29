package it.ortix.file.cestino

import android.system.ErrnoException
import android.system.Os
import android.system.OsConstants
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.UUID

/** Un elemento nel cestino. */
data class VoceCestino(
    val directory: File,
    val content: File,
    val originalPath: String,
    val deletedAtMillis: Long
)

/**
 * Cestino per volume: spostare lì dentro è una rinomina, quindi non copia nulla e non può
 * fermarsi a metà. Non si svuota mai da solo.
 */
object Cestino {
    const val DIRECTORY_NAME = ".OrtixCestino"
    private const val INFO = "info.json"
    private const val CONTENT = "contenuto"

    private val EMULATED = Regex("""^/storage/emulated/\d+(?=/)""")
    private val VOLUME = Regex("""^/storage/[^/]+(?=/)""")

    /** Radice del volume, o null dove il cestino non è possibile. */
    fun volumeRoot(path: String): File? {
        val normalized = when {
            path.startsWith("/sdcard/") -> "/storage/emulated/0/" + path.removePrefix("/sdcard/")
            else -> path
        }
        if (normalized.startsWith("/storage/self/")) return null
        val root = (EMULATED.find(normalized) ?: VOLUME.find(normalized))?.value ?: return null
        return File(root).takeIf { root != "/storage/emulated" }
    }

    fun canTrash(file: File): Boolean {
        val root = volumeRoot(file.path) ?: return false
        return !isInside(file, root)
    }

    private fun isInside(file: File, root: File): Boolean {
        val trash = File(root, DIRECTORY_NAME).path
        return file.path == trash || file.path.startsWith("$trash/")
    }

    @Throws(IOException::class)
    fun moveToTrash(
        file: File,
        now: Long = System.currentTimeMillis(),
        root: File? = volumeRoot(file.path)
    ): VoceCestino {
        root ?: throw IOException("Cestino non disponibile qui")
        val directory = File(File(root, DIRECTORY_NAME), "$now-${UUID.randomUUID()}")
        val contentDirectory = File(directory, CONTENT)
        if (!contentDirectory.mkdirs()) throw IOException("Impossibile creare il cestino")
        val nomedia = File(File(root, DIRECTORY_NAME), ".nomedia")
        if (!nomedia.exists()) nomedia.createNewFile()
        val target = File(contentDirectory, file.name)
        try {
            // Prima si annota da dove viene, poi si sposta: mai un file senza origine.
            File(directory, INFO).writeText(
                JSONObject().put("percorso", file.path).put("quando", now).toString()
            )
            rename(file, target)
        } catch (e: IOException) {
            File(directory, INFO).delete()
            contentDirectory.delete()
            directory.delete()
            throw e
        }
        return VoceCestino(directory, target, file.path, now)
    }

    fun list(roots: List<File>): List<VoceCestino> =
        roots.flatMap { File(it, DIRECTORY_NAME).listFiles().orEmpty().toList() }
            .filter { it.isDirectory }
            .mapNotNull { directory ->
                val content = File(directory, CONTENT).listFiles()?.singleOrNull()
                    ?: return@mapNotNull null
                val info = try {
                    JSONObject(File(directory, INFO).readText())
                } catch (e: IOException) {
                    JSONObject()
                } catch (e: JSONException) {
                    JSONObject()
                }
                VoceCestino(
                    directory, content, info.optString("percorso"),
                    info.optLong("quando", directory.lastModified())
                )
            }
            .sortedByDescending { it.deletedAtMillis }

    /** Rimette l'elemento al suo posto senza mai sovrascrivere: se il nome è preso ne usa un altro. */
    @Throws(IOException::class)
    fun restore(item: VoceCestino): File {
        if (item.originalPath.isEmpty()) throw IOException("Posizione di partenza sconosciuta")
        val original = File(item.originalPath)
        val parent = original.parentFile ?: throw IOException("Posizione di partenza sconosciuta")
        if (!parent.isDirectory && !parent.mkdirs()) {
            throw IOException("La cartella di partenza non si può ricreare")
        }
        val target = freeName(original)
        rename(item.content, target)
        File(item.directory, INFO).delete()
        item.content.parentFile?.delete()
        item.directory.delete()
        return target
    }

    @Throws(IOException::class)
    fun deleteForever(item: VoceCestino) = deleteTree(item.directory)

    fun freeName(file: File): File {
        if (!exists(file)) return file
        val isDirectory = file.isDirectory
        val base = if (isDirectory) file.name else file.nameWithoutExtension.ifEmpty { file.name }
        val extension = file.name.removePrefix(base)
        return generateSequence(1) { it + 1 }
            .map { File(file.parentFile, "$base ($it)$extension") }
            .first { !exists(it) }
    }

    /** Rinomina che non sovrascrive mai. */
    @Throws(IOException::class)
    fun rename(source: File, target: File) {
        if (exists(target)) throw IOException("Esiste già: ${target.name}")
        try {
            Os.rename(source.path, target.path)
        } catch (e: ErrnoException) {
            throw IOException("Spostamento non riuscito", e)
        }
    }

    private fun exists(file: File): Boolean =
        try {
            Os.lstat(file.path)
            true
        } catch (e: ErrnoException) {
            e.errno != OsConstants.ENOENT
        }

    /** Non segue i collegamenti simbolici, per non uscire dal cestino. */
    private fun deleteTree(file: File) {
        val stat = try {
            Os.lstat(file.path)
        } catch (e: ErrnoException) {
            throw IOException(e)
        }
        if (OsConstants.S_ISDIR(stat.st_mode)) file.listFiles().orEmpty().forEach { deleteTree(it) }
        if (!file.delete()) throw IOException("Non eliminato: ${file.name}")
    }
}
