package it.ortix.file.sync

import it.ortix.file.sync.ClienteSyncthing.Companion.objects
import it.ortix.file.sync.ClienteSyncthing.Companion.orEmpty
import org.json.JSONArray
import org.json.JSONObject

/** Una cartella da tenere uguale su altri dispositivi. */
data class CartellaDaCreare(
    val id: String,
    val nome: String,
    val percorso: String,
    /** Solo invio: quello che succede altrove non cambia il telefono. */
    val soloInvio: Boolean,
    val dispositivi: List<String>,
    /** Solo ricezione: quello che si cambia sul telefono non va agli altri. */
    val soloRicezione: Boolean = false
) {
    val tipo: String
        get() = when {
            soloRicezione -> "receiveonly"
            soloInvio -> "sendonly"
            else -> "sendreceive"
        }
}

data class DispositivoInAttesa(val id: String, val nome: String)
data class CartellaOfferta(val id: String, val nome: String, val dispositivo: String)

/** Una versione precedente tenuta su questo telefono. */
data class FileConservato(val nome: String, val quando: String, val quandoMillis: Long, val dimensione: Long)

/** Le modifiche a Syncthing. Si chiamano solo dopo una conferma. */
class ComandiSyncthing(private val client: ClienteSyncthing) {
    private fun send(
        method: String, path: String, body: String? = null, query: Map<String, String> = emptyMap()
    ) = client.request(path, query, method = method, body = body, readTimeoutMillis = 30_000)

    fun ping() {
        client.request("system/ping", emptyMap(), readTimeoutMillis = 5_000)
    }

    /** L'errore che ferma ciascuna cartella, per quelle che ne hanno uno. */
    fun folderErrors(): List<String> = client.getArray("config/folders").objects()
        .mapNotNull { client.folderStatus(it.getString("id")).error }

    fun shutdown() {
        send("POST", "system/shutdown")
    }

    /** Aggiunge un dispositivo; se c'è già non lo tocca. */
    fun addDevice(id: String, name: String) {
        if (client.getArray("config/devices").objects().any { it.getString("deviceID") == id }) return
        send("PUT", "config/devices/$id", JSONObject().put("deviceID", id).put("name", name).toString())
    }

    fun rename(id: String, name: String) {
        send("PATCH", "config/devices/$id", JSONObject().put("name", name).toString())
    }

    fun removeDevice(id: String) {
        send("DELETE", "config/devices/$id")
    }

    /** Crea la cartella o, se l'identificativo c'è già, aggiunge i dispositivi che mancano. */
    fun addFolder(folder: CartellaDaCreare) {
        val existing = client.getArray("config/folders").objects()
            .firstOrNull { it.getString("id") == folder.id }
        if (existing == null) {
            send("PUT", "config/folders/${segment(folder.id)}", folderJson(folder).toString())
        } else {
            share(folder.id, folder.dispositivi)
        }
    }

    fun share(folderId: String, devices: List<String>) {
        val path = "config/folders/${segment(folderId)}"
        val current = client.getObject(path).optJSONArray("devices").orEmpty()
        val known = current.objects().map { it.getString("deviceID") }.toSet()
        val missing = devices.filter { it !in known }
        if (missing.isEmpty()) return
        missing.forEach { current.put(JSONObject().put("deviceID", it)) }
        send("PATCH", path, JSONObject().put("devices", current).toString())
    }

    /**
     * Toglie un dispositivo da una sola cartella. Se non resta nessun altro, la cartella non è più
     * condivisa. I file restano dove sono.
     */
    fun unshare(folderId: String, deviceId: String, myId: String) {
        val path = "config/folders/${segment(folderId)}"
        val rest = client.getObject(path).optJSONArray("devices").orEmpty().objects()
            .filter { it.getString("deviceID") != deviceId }
        if (rest.none { it.getString("deviceID") != myId }) return removeFolder(folderId)
        send("PATCH", path, JSONObject().put("devices", JSONArray(rest)).toString())
    }

    /** Smette di tenere uguale la cartella. I file restano dove sono. */
    fun removeFolder(folderId: String) {
        send("DELETE", "config/folders/${segment(folderId)}")
    }

    fun setSendOnly(folderId: String, value: Boolean) {
        val change = JSONObject().put("type", if (value) "sendonly" else "sendreceive")
        if (!value) change.put("versioning", versioning())
        send("PATCH", "config/folders/${segment(folderId)}", change.toString())
    }

    /** Solo invio: rimette sugli altri dispositivi i file di questo telefono. */
    fun resend(folderId: String) {
        send("POST", "db/override", query = mapOf("folder" to folderId))
    }

    fun scan(folderId: String) {
        send("POST", "db/scan", query = mapOf("folder" to folderId))
    }

    fun pendingDevices(): List<DispositivoInAttesa> {
        val json = client.getObject("cluster/pending/devices")
        return json.keys().asSequence().map { id ->
            DispositivoInAttesa(id, json.getJSONObject(id).optString("name").ifEmpty { id.take(7) })
        }.toList()
    }

    fun pendingFolders(): List<CartellaOfferta> {
        val json = client.getObject("cluster/pending/folders")
        return json.keys().asSequence().flatMap { id ->
            val offers = json.getJSONObject(id).getJSONObject("offeredBy")
            offers.keys().asSequence().map { device ->
                CartellaOfferta(id, offers.getJSONObject(device).optString("label").ifEmpty { id }, device)
            }
        }.toList()
    }

    fun dismissDevice(id: String) {
        send("DELETE", "cluster/pending/devices", query = mapOf("device" to id))
    }

    fun dismissFolder(offer: CartellaOfferta) {
        send(
            "DELETE", "cluster/pending/folders",
            query = mapOf("device" to offer.dispositivo, "folder" to offer.id)
        )
    }

    fun versions(folderId: String): List<FileConservato> {
        val text = client.request("folder/versions", mapOf("folder" to folderId))
        if (text.isBlank() || text.trim() == "null") return emptyList()
        val json = JSONObject(text)
        return json.keys().asSequence().flatMap { name ->
            json.getJSONArray(name).objects().map {
                val time = it.getString("versionTime")
                FileConservato(name, time, ClienteSyncthing.parseTime(time), it.optLong("size"))
            }
        }.sortedByDescending { it.quandoMillis }.toList()
    }

    /** Rimette al suo posto una versione; quella attuale, se c'è, viene conservata a sua volta. */
    fun restore(folderId: String, file: FileConservato) {
        val text = send(
            "POST", "folder/versions", JSONObject().put(file.nome, file.quando).toString(),
            mapOf("folder" to folderId)
        ).trim()
        if (text.isEmpty() || text == "null") return
        JSONObject(text).optString(file.nome).takeIf { it.isNotEmpty() }?.let { throw java.io.IOException(it) }
    }

    /** Solo rete di casa: niente server di ricerca né ripetitori fuori. */
    fun setLocalOnly(value: Boolean) {
        send(
            "PATCH", "config/options",
            JSONObject().put("globalAnnounceEnabled", !value).put("relaysEnabled", !value)
                .put("natEnabled", !value).toString()
        )
    }

    fun isLocalOnly(): Boolean = client.getObject("config/options").let {
        !it.optBoolean("globalAnnounceEnabled", true) && !it.optBoolean("relaysEnabled", true)
    }

    /** Byte ricevuti e inviati da quando il motore è acceso. */
    fun traffic(): Pair<Long, Long> = client.getObject("system/connections").getJSONObject("total")
        .let { it.optLong("inBytesTotal") to it.optLong("outBytesTotal") }

    /** Codice usa e getta per aprire l'interfaccia web senza mostrare chiave o password. */
    fun loginToken(): String = JSONObject(send("POST", "auth/logintoken")).getString("token")

    companion object {
        const val GIORNI_CONSERVATI = 30

        private fun segment(id: String) =
            java.net.URLEncoder.encode(id, "UTF-8").replace("+", "%20")

        private fun versioning() = JSONObject().put("type", "trashcan")
            .put("params", JSONObject().put("cleanoutDays", "$GIORNI_CONSERVATI"))

        fun folderJson(folder: CartellaDaCreare): JSONObject = JSONObject()
            .put("id", folder.id).put("label", folder.nome).put("path", folder.percorso)
            .put("type", folder.tipo)
            .put("devices", JSONArray(folder.dispositivi.map { JSONObject().put("deviceID", it) }))
            // La memoria condivisa di Android non ha permessi da copiare.
            .put("ignorePerms", true)
            .put("fsWatcherEnabled", true).put("rescanIntervalS", 3_600)
            .apply { if (!folder.soloInvio) put("versioning", versioning()) }
    }
}
