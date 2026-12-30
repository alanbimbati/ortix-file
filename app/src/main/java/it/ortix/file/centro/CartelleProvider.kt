package it.ortix.file.centro

import android.content.res.AssetFileDescriptor
import android.database.Cursor
import android.database.MatrixCursor
import android.graphics.Point
import android.net.Uri
import android.os.CancellationSignal
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import android.provider.DocumentsProvider
import android.webkit.MimeTypeMap
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException

/**
 * I file delle cartelle assegnate, per le app che non possono leggere la memoria condivisa.
 *
 * Non ha radici: non compare nella scelta di sistema e ci arriva solo chi ha ricevuto l'accesso da
 * [Centro.concedi]. Un documento si chiama `pacchetto:percorso relativo`.
 */
class CartelleProvider : DocumentsProvider() {
    override fun onCreate() = true

    override fun queryRoots(projection: Array<String>?): Cursor =
        MatrixCursor(projection ?: arrayOf(DocumentsContract.Root.COLUMN_ROOT_ID))

    private fun file(documentId: String): File {
        val packageName = documentId.substringBefore(':')
        // Un'app che non può avere una cartella non entra nemmeno in quella che aveva prima.
        val root = Assegnazioni(context!!).cartella(packageName)
            ?.takeIf { AppOrtix.elenco(context!!).any { app -> app.pacchetto == packageName && app.uso != Uso.MAI } }
            ?: throw FileNotFoundException("Cartella non più assegnata")
        return risolvi(root, documentId.substringAfter(':', ""))
    }

    private fun id(parentId: String, name: String): String =
        if (parentId.endsWith(":")) parentId + name else "$parentId/$name"

    private fun MatrixCursor.add(documentId: String, file: File) {
        val isRoot = documentId.endsWith(":")
        val flags = when {
            isRoot -> Document.FLAG_DIR_SUPPORTS_CREATE
            file.isDirectory -> Document.FLAG_DIR_SUPPORTS_CREATE or Document.FLAG_SUPPORTS_DELETE or
                Document.FLAG_SUPPORTS_RENAME or Document.FLAG_SUPPORTS_MOVE
            else -> Document.FLAG_SUPPORTS_WRITE or Document.FLAG_SUPPORTS_DELETE or
                Document.FLAG_SUPPORTS_RENAME or Document.FLAG_SUPPORTS_MOVE
        }
        newRow().add(Document.COLUMN_DOCUMENT_ID, documentId)
            .add(Document.COLUMN_DISPLAY_NAME, file.name)
            .add(Document.COLUMN_MIME_TYPE, type(file))
            .add(Document.COLUMN_SIZE, if (file.isDirectory) null else file.length())
            .add(Document.COLUMN_LAST_MODIFIED, file.lastModified())
            .add(Document.COLUMN_FLAGS, flags)
    }

    private fun type(file: File): String = if (file.isDirectory) {
        Document.MIME_TYPE_DIR
    } else {
        MimeTypeMap.getSingleton().getMimeTypeFromExtension(file.extension.lowercase())
            ?: "application/octet-stream"
    }

    override fun queryDocument(documentId: String, projection: Array<String>?): Cursor {
        val file = file(documentId)
        if (!file.exists()) throw FileNotFoundException(documentId)
        return MatrixCursor(projection ?: COLONNE).apply { add(documentId, file) }
    }

    override fun queryChildDocuments(
        parentDocumentId: String, projection: Array<String>?, sortOrder: String?
    ): Cursor {
        val children = file(parentDocumentId).listFiles() ?: throw FileNotFoundException(parentDocumentId)
        val cursor = MatrixCursor(projection ?: COLONNE)
        children.sortedBy { it.name.lowercase() }.forEach { cursor.add(id(parentDocumentId, it.name), it) }
        cursor.setNotificationUri(
            context!!.contentResolver,
            DocumentsContract.buildChildDocumentsUri(AUTORITA, parentDocumentId)
        )
        return cursor
    }

    private fun changed(documentId: String) {
        val parent = documentId.substringBeforeLast('/', documentId.substringBefore(':') + ":")
        context!!.contentResolver.notifyChange(DocumentsContract.buildChildDocumentsUri(AUTORITA, parent), null)
    }

    override fun openDocument(
        documentId: String, mode: String, signal: CancellationSignal?
    ): ParcelFileDescriptor {
        val file = file(documentId)
        val access = ParcelFileDescriptor.parseMode(mode)
        if (access and ParcelFileDescriptor.MODE_WRITE_ONLY == 0) {
            return ParcelFileDescriptor.open(file, access)
        }
        return try {
            ParcelFileDescriptor.open(file, access, Handler(Looper.getMainLooper())) { changed(documentId) }
        } catch (e: IOException) {
            throw FileNotFoundException(e.message)
        }
    }

    override fun createDocument(parentDocumentId: String, mimeType: String, displayName: String): String {
        val parent = file(parentDocumentId)
        val name = displayName.replace('/', '_').ifBlank { "Senza nome" }
        if (name == "." || name == "..") throw FileNotFoundException(name)
        val base = name.substringBeforeLast('.', name)
        val extension = name.substring(base.length)
        // Come fa Android: se il nome c'è già se ne sceglie un altro, senza sovrascrivere.
        val target = generateSequence(0) { it + 1 }
            .map { if (it == 0) File(parent, name) else File(parent, "$base ($it)$extension") }
            .first { !it.exists() }
        val created = try {
            if (mimeType == Document.MIME_TYPE_DIR) target.mkdir() else target.createNewFile()
        } catch (e: IOException) {
            false
        }
        if (!created) throw FileNotFoundException("Non riesco a creare «$name»")
        return id(parentDocumentId, target.name).also { changed(it) }
    }

    override fun deleteDocument(documentId: String) {
        if (documentId.endsWith(":")) throw FileNotFoundException("La cartella assegnata non si elimina")
        if (!file(documentId).deleteRecursively()) throw FileNotFoundException(documentId)
        revokeDocumentPermission(documentId)
        changed(documentId)
    }

    override fun renameDocument(documentId: String, displayName: String): String {
        val source = file(documentId)
        if (documentId.endsWith(":") || '/' in displayName || displayName in setOf("", ".", "..")) {
            throw FileNotFoundException(displayName)
        }
        val target = File(source.parentFile, displayName)
        if (target.exists() || !source.renameTo(target)) throw FileNotFoundException(displayName)
        val parent = documentId.substringBeforeLast('/', documentId.substringBefore(':') + ":")
        return id(parent, displayName).also { changed(it) }
    }

    /** Solo dentro la stessa cartella assegnata: una rinomina, senza copie e senza sovrascrivere. */
    override fun moveDocument(
        sourceDocumentId: String, sourceParentDocumentId: String, targetParentDocumentId: String
    ): String {
        if (sourceDocumentId.endsWith(":") ||
            sourceDocumentId.substringBefore(':') != targetParentDocumentId.substringBefore(':')
        ) {
            throw FileNotFoundException("Si sposta solo dentro la propria cartella")
        }
        val moved = sposta(file(sourceDocumentId), file(targetParentDocumentId))
        revokeDocumentPermission(sourceDocumentId)
        changed(sourceDocumentId)
        return id(targetParentDocumentId, moved.name).also { changed(it) }
    }

    override fun isChildDocument(parentDocumentId: String, documentId: String): Boolean = try {
        documentId.substringBefore(':') == parentDocumentId.substringBefore(':') &&
            contiene(file(parentDocumentId), file(documentId))
    } catch (e: FileNotFoundException) {
        false
    }

    override fun getDocumentType(documentId: String): String = type(file(documentId))

    override fun openDocumentThumbnail(
        documentId: String, sizeHint: Point?, signal: CancellationSignal?
    ): AssetFileDescriptor? = null

    companion object {
        const val AUTORITA = "it.ortix.file.cartelle"
        private val COLONNE = arrayOf(
            Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE,
            Document.COLUMN_SIZE, Document.COLUMN_LAST_MODIFIED, Document.COLUMN_FLAGS
        )

        fun uri(pacchetto: String): Uri = DocumentsContract.buildTreeDocumentUri(AUTORITA, "$pacchetto:")

        private fun contiene(root: File, file: File): Boolean =
            file.path == root.path || file.path.startsWith(root.path + "/")

        /**
         * Sposta [source] dentro [targetDirectory] con una rinomina sola: o riesce tutta o non cambia niente.
         * Non sovrascrive, non mette una cartella dentro sé stessa e non ripiega su copia ed eliminazione.
         */
        fun sposta(source: File, targetDirectory: File): File {
            if (!source.exists()) throw FileNotFoundException(source.name)
            if (!targetDirectory.isDirectory) throw FileNotFoundException("La destinazione non è una cartella")
            if (contiene(source, targetDirectory)) throw FileNotFoundException("Una cartella non va dentro sé stessa")
            val target = File(targetDirectory, source.name)
            if (target.path == source.path) return source
            if (target.exists()) throw FileNotFoundException("«${source.name}» lì c'è già")
            if (!source.renameTo(target)) throw FileNotFoundException("Non riesco a spostare «${source.name}»")
            return target
        }

        /** Niente `..` né collegamenti che portino fuori dalla cartella. */
        fun risolvi(root: File, relative: String): File {
            val base = root.canonicalFile
            val file = try {
                File(base, relative).canonicalFile
            } catch (e: IOException) {
                throw FileNotFoundException(relative)
            }
            if (!contiene(base, file)) throw FileNotFoundException("Fuori dalla cartella")
            return file
        }
    }
}
