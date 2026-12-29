package it.ortix.file.centro

import android.app.PendingIntent
import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.Binder
import android.os.Bundle
import it.ortix.centro.CentroOrtix
import it.ortix.file.sync.RepositorySync
import it.ortix.file.ui.CondivisioneActivity
import it.ortix.file.ui.RichiestaActivity
import kotlinx.coroutines.runBlocking

/**
 * L'API per le altre app Ortix: sola lettura, più la richiesta di una cartella, di condividerla o di
 * smettere: decide sempre chi usa il telefono, nella schermata di conferma. Ogni app vede
 * soltanto la propria cartella. Chiave API, identità e codici dei dispositivi non escono mai.
 */
class CentroProvider : ContentProvider() {
    override fun onCreate() = true

    private fun chiamante(): AppOrtix =
        Firme.riconosci(context!!, callingPackage, Binder.getCallingUid())
            ?: throw SecurityException("App non riconosciuta da Ortix")

    override fun query(
        uri: Uri, projection: Array<String>?, selection: String?, selectionArgs: Array<String>?,
        sortOrder: String?
    ): Cursor? {
        val app = chiamante()
        val segments = uri.pathSegments
        if (segments.size != 2 || segments[0] != "v${CentroOrtix.API}") return null
        val context = context!!
        // Da qui si lavora con i permessi di Ortix: chi chiama è già stato controllato.
        val identity = Binder.clearCallingIdentity()
        try {
            val cursor = runBlocking {
                when (segments[1]) {
                    "stato" -> stato(app)
                    "dispositivi" -> dispositivi(app)
                    "conflitti" -> conflitti(app)
                    "ignorati" -> ignorati(app)
                    else -> null
                }
            } ?: return null
            cursor.setNotificationUri(context.contentResolver, CentroOrtix.BASE)
            Osservatore.richiesto(context)
            return cursor
        } finally {
            Binder.restoreCallingIdentity(identity)
        }
    }

    private suspend fun stato(app: AppOrtix): MatrixCursor {
        val centro = Centro(context!!)
        val directory = centro.assegnazioni.cartella(app.pacchetto)
        val (code, text) = centro.codice(directory)
        val folder = directory?.let { centro.sincronizzazione(it).folder }
        val last = folder?.id?.ifEmpty { null }?.let { RepositorySync.get(context!!).lastReceived(it) }
        val cursor = MatrixCursor(
            arrayOf("codice", "spiegazione", "percorso", "uri", "ultimo_arrivo", "conflitti")
        )
        cursor.addRow(
            arrayOf<Any?>(
                code, text, directory?.path, centro.concedi(app.pacchetto)?.toString(), last ?: 0,
                directory?.let { centro.conflitti(it).size } ?: 0
            )
        )
        return cursor
    }

    private suspend fun dispositivi(app: AppOrtix): MatrixCursor {
        val cursor = MatrixCursor(arrayOf("nome", "collegato", "aggiornato", "visto"))
        val centro = Centro(context!!)
        val directory = centro.assegnazioni.cartella(app.pacchetto) ?: return cursor
        for (status in centro.sincronizzazione(directory).devices) {
            // Un dispositivo senza nome si mostrerebbe con un pezzo del suo codice.
            val name = status.device.name.takeUnless { status.device.id.startsWith(it) } ?: "Dispositivo senza nome"
            cursor.addRow(
                arrayOf<Any?>(
                    name, if (status.connected) 1 else 0, if (status.isUpdatedNow) 1 else 0,
                    status.lastSeenMillis ?: 0
                )
            )
        }
        return cursor
    }

    private fun conflitti(app: AppOrtix): MatrixCursor {
        val cursor = MatrixCursor(arrayOf("copia", "originale", "dimensione", "modificato"))
        val centro = Centro(context!!)
        val directory = centro.assegnazioni.cartella(app.pacchetto) ?: return cursor
        for (conflict in centro.conflitti(directory)) {
            cursor.addRow(
                arrayOf<Any?>(
                    conflict.copy.relativeTo(directory).path, conflict.original.relativeTo(directory).path,
                    conflict.copy.length(), conflict.copy.lastModified()
                )
            )
        }
        return cursor
    }

    private suspend fun ignorati(app: AppOrtix): MatrixCursor {
        val cursor = MatrixCursor(arrayOf("percorso"))
        val directory = Centro(context!!).assegnazioni.cartella(app.pacchetto) ?: return cursor
        RepositorySync.get(context!!).ignoredFiles(directory, 1_000).forEach { cursor.addRow(arrayOf<Any?>(it)) }
        return cursor
    }

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle? {
        val app = chiamante()
        return when (method) {
            CentroOrtix.METODO_VERSIONE -> Bundle().apply { putInt(CentroOrtix.VERSIONE, CentroOrtix.API) }
            CentroOrtix.METODO_RICHIEDI, CentroOrtix.METODO_CONDIVIDI, CentroOrtix.METODO_REVOCA -> {
                // L'app riceve solo il modo di aprire la conferma, già intestata a lei.
                val intent = if (method == CentroOrtix.METODO_RICHIEDI) {
                    // Solo una proposta: la schermata la controlla e la mostra prima di usarla.
                    RichiestaActivity.intent(context!!, app.pacchetto, arg)
                } else {
                    CondivisioneActivity.intent(context!!, app.pacchetto, method == CentroOrtix.METODO_REVOCA)
                }
                val identity = Binder.clearCallingIdentity()
                try {
                    Bundle().apply {
                        putParcelable(
                            CentroOrtix.APRI, PendingIntent.getActivity(
                                context, app.pacchetto.hashCode(), intent,
                                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
                            )
                        )
                    }
                } finally {
                    Binder.restoreCallingIdentity(identity)
                }
            }
            else -> null
        }
    }

    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri = throw UnsupportedOperationException()
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<String>?): Int =
        throw UnsupportedOperationException()
    override fun update(
        uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<String>?
    ): Int = throw UnsupportedOperationException()
}
