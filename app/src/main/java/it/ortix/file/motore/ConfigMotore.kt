package it.ortix.file.motore

import org.w3c.dom.Document
import org.w3c.dom.Element
import org.xml.sax.SAXException
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import javax.xml.parsers.DocumentBuilderFactory
import javax.xml.transform.TransformerFactory
import javax.xml.transform.dom.DOMSource
import javax.xml.transform.stream.StreamResult

/**
 * La configurazione del motore interno (`config.xml`), corretta a motore spento. Codice puro.
 *
 * A ogni avvio l'interfaccia web torna su 127.0.0.1, con HTTPS e password: qualunque cosa ci fosse
 * nella configurazione importata, o fosse stata cambiata da lì.
 */
class ConfigMotore(xml: ByteArray) {
    private val document: Document = parse(xml)
    private val root: Element = document.documentElement
    private val gui: Element get() = root.child("gui") ?: root.add("gui")
    private val options: Element get() = root.child("options") ?: root.add("options")

    val porta: Int? get() = gui.child("address")?.textContent?.substringAfterLast(':')?.toIntOrNull()
    val chiave: String? get() = gui.child("apikey")?.textContent?.trim()?.ifEmpty { null }
    val haPassword: Boolean
        get() = !gui.child("user")?.textContent.isNullOrBlank() &&
            gui.child("password")?.textContent.orEmpty().startsWith("$2")

    /** Cartelle: nome e percorso, per il riepilogo prima di importare. */
    val cartelle: List<Pair<String, String>>
        get() = root.children("folder").map {
            it.getAttribute("label").ifEmpty { it.getAttribute("id") } to it.getAttribute("path")
        }
    val dispositivi: List<Pair<String, String>>
        get() = root.children("device").map { it.getAttribute("id") to it.getAttribute("name") }

    /** Da fare prima di ogni avvio. */
    fun blinda(port: Int) {
        gui.setAttribute("enabled", "true")
        gui.setAttribute("tls", "true")
        gui.set("address", "127.0.0.1:$port")
        listOf(
            "insecureAdminAccess", "insecureSkipHostcheck", "insecureAllowFrameLoading",
            "unixSocketPermissions", "authMode", "metricsWithoutAuth"
        ).forEach { name -> gui.children(name).forEach { gui.removeChild(it) } }
        options.set("startBrowser", "false")
        options.set("autoUpgradeIntervalH", "0")
    }

    fun setChiave(key: String) = gui.set("apikey", key)

    /** Solo per un'identità nuova: niente cartelle predefinite, statistiche o segnalazioni. */
    fun nuova(deviceName: String) {
        root.children("folder").forEach { root.removeChild(it) }
        root.children("device").forEach { it.setAttribute("name", deviceName) }
        options.children("unackedNotificationID").forEach { options.removeChild(it) }
        options.set("urAccepted", "-1")
        options.set("crashReportingEnabled", "false")
    }

    /** Sulla memoria condivisa di Android i permessi non esistono: senza questo ogni file cambia. */
    fun ignoraPermessi() = root.children("folder").forEach { it.setAttribute("ignorePerms", "true") }

    fun toBytes(): ByteArray = ByteArrayOutputStream().also {
        TransformerFactory.newInstance().newTransformer().transform(DOMSource(document), StreamResult(it))
    }.toByteArray()

    companion object {
        @Throws(IOException::class)
        private fun parse(xml: ByteArray): Document {
            // Una configurazione vera non ha DOCTYPE: rifiutarlo evita entità esterne.
            if ("<!DOCTYPE" in xml.toString(Charsets.UTF_8)) throw IOException("Configurazione non valida")
            val document = try {
                DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(ByteArrayInputStream(xml))
            } catch (e: SAXException) {
                throw IOException("Configurazione non valida", e)
            }
            if (document.documentElement.tagName != "configuration") {
                throw IOException("Configurazione non valida")
            }
            return document
        }

        private fun Element.children(name: String): List<Element> =
            (0 until childNodes.length).mapNotNull { childNodes.item(it) as? Element }
                .filter { it.tagName == name }

        private fun Element.child(name: String) = children(name).firstOrNull()

        private fun Element.add(name: String): Element =
            ownerDocument.createElement(name).also { appendChild(it) }

        private fun Element.set(name: String, value: String) {
            (child(name) ?: add(name)).textContent = value
        }
    }
}
