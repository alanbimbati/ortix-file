package it.ortix.file.motore

import it.ortix.file.sync.CartellaDaCreare
import it.ortix.file.sync.ComandiSyncthing
import it.ortix.file.sync.DispositivoInAttesa
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class MotoreTest {
    @get:Rule val temporary = TemporaryFolder()

    private fun resource(name: String) = javaClass.getResource("/motore/$name")!!.readBytes()

    private fun zip(vararg entries: Pair<String, ByteArray>): ByteArray = ByteArrayOutputStream().also { out ->
        ZipOutputStream(out).use { zip ->
            entries.forEach { (name, bytes) -> zip.putNextEntry(ZipEntry(name)); zip.write(bytes); zip.closeEntry() }
        }
    }.toByteArray()

    private fun export(vararg extra: Pair<String, ByteArray>) = zip(
        "config.xml" to resource("config.xml"), "cert.pem" to resource("cert.pem"),
        "key.pem" to "chiave finta".toByteArray(), *extra
    )

    private fun read(bytes: ByteArray): Esportazione =
        Importazione.leggi(ByteArrayInputStream(bytes), File(temporary.root, "arrivo"))

    // Condizioni

    @Test fun aspettaSoloQuandoServe() {
        val fine = Situazione(rete = true, wifi = true, inCarica = false, risparmio = false)
        assertNull(motivoAttesa(Regole(), fine))
        assertEquals("Aspetta il Wi-Fi.", motivoAttesa(Regole(), fine.copy(wifi = false)))
        assertNull(motivoAttesa(Regole(soloWifi = false), fine.copy(wifi = false)))
        assertEquals("Aspetta una connessione.", motivoAttesa(Regole(soloWifi = false), fine.copy(rete = false, wifi = false)))
        assertEquals("Aspetta che il telefono sia in carica.", motivoAttesa(Regole(soloInCarica = true), fine))
        assertEquals("Aspetta la fine del risparmio energetico.", motivoAttesa(Regole(), fine.copy(risparmio = true)))
        assertNull(motivoAttesa(Regole(), fine.copy(risparmio = true, inCarica = true)))
    }

    // Configurazione

    @Test fun linterfacciaWebTornaSempreChiusa() {
        val open = resource("config.xml").toString(Charsets.UTF_8)
            .replace("127.0.0.1:8384", "0.0.0.0:8384")
            .replace("</gui>", "<insecureAdminAccess>true</insecureAdminAccess></gui>")
        val config = ConfigMotore(open.toByteArray())
        assertFalse(config.haPassword)
        config.blinda(23_456)
        config.setChiave("nuova")
        val text = config.toBytes().toString(Charsets.UTF_8)
        assertTrue("127.0.0.1:23456" in text)
        assertFalse("0.0.0.0" in text)
        assertFalse("insecureAdminAccess" in text)
        assertTrue(Regex("<gui[^>]*tls=\"true\"").containsMatchIn(text))
        val again = ConfigMotore(config.toBytes())
        assertEquals(23_456, again.porta)
        assertEquals("nuova", again.chiave)
        assertEquals(listOf("Foto finte" to "/storage/emulated/0/FotoFinte"), again.cartelle)
    }

    @Test fun unIdentitaNuovaNonHaCartelleNeStatistiche() {
        val config = ConfigMotore(resource("config.xml")).apply { nuova("Telefono") }
        assertTrue(config.cartelle.isEmpty())
        assertEquals("Telefono", config.dispositivi.single().second)
        val text = config.toBytes().toString(Charsets.UTF_8)
        assertTrue("<urAccepted>-1</urAccepted>" in text)
        assertTrue("<crashReportingEnabled>false</crashReportingEnabled>" in text)
    }

    @Test fun rifiutaConfigurazioniOstili() {
        val hostile = "<!DOCTYPE x [<!ENTITY e SYSTEM \"file:///etc/passwd\">]><configuration>&e;</configuration>"
        assertThrows(IOException::class.java) { ConfigMotore(hostile.toByteArray()) }
        assertThrows(IOException::class.java) { ConfigMotore("<altro/>".toByteArray()) }
        assertThrows(IOException::class.java) { ConfigMotore("non xml".toByteArray()) }
    }

    // Importazione

    @Test fun leggeUnEsportazione() {
        val result = read(export("index-v2/main.db" to ByteArray(10), "sharedpreferences.dat" to ByteArray(5)))
        assertEquals(listOf("Foto finte"), result.cartelle.map { it.first })
        assertEquals(0, result.dispositivi)
        assertEquals(
            setOf("config.xml", "cert.pem", "key.pem", "index-v2"), result.directory.list()!!.toSet()
        )
    }

    @Test fun nonScriveFuoriDallaCartella() {
        read(export("../fuori.txt" to ByteArray(1), "index-v2/../../fuori.txt" to ByteArray(1), "/etc/x" to ByteArray(1)))
        assertFalse(File(temporary.root, "fuori.txt").exists())
        assertFalse(File(temporary.root.parentFile, "fuori.txt").exists())
    }

    @Test fun rifiutaEsportazioniIncompleteODiAltri() {
        val directory = File(temporary.root, "arrivo")
        assertThrows(ImportazioneException::class.java) { read(zip("config.xml" to resource("config.xml"))) }
        assertThrows(IOException::class.java) { read("non è uno zip".toByteArray()) }
        val other = resource("config.xml").toString(Charsets.UTF_8).replace("2EENFYQ", "AAAAAAA")
        assertThrows(ImportazioneException::class.java) {
            read(zip("config.xml" to other.toByteArray(), "cert.pem" to resource("cert.pem"), "key.pem" to ByteArray(1)))
        }
        // Dopo un rifiuto non resta nessuna chiave privata.
        assertFalse(directory.exists())
    }

    // Piano

    @Test fun ilPianoResistePassandoPerLaCoda() {
        val plan = Piano(
            listOf(DispositivoInAttesa("ID", "Pc \"di casa\"")),
            listOf(CartellaDaCreare("foto-a", "Foto", "/x/DCIM", true, listOf("ID")))
        )
        assertEquals(plan, Piano.fromJson(plan.toJson()))
    }

    @Test fun preparareNonToccaCioCheCe() {
        val directory = temporary.newFolder("Foto")
        File(directory, "a.jpg").writeText("foto")
        Piano.prepara(directory)
        assertTrue(".trashed-*" in File(directory, ".stignore").readText())
        File(directory, ".stignore").writeText("mie regole")
        Piano.prepara(directory)
        assertEquals("mie regole", File(directory, ".stignore").readText())
        assertEquals("foto", File(directory, "a.jpg").readText())
        assertThrows(IOException::class.java) { Piano.prepara(File(directory, "a.jpg")) }
    }

    @Test fun leFotoPartonoELeAltreConservanoLeVersioni() {
        val photos = ComandiSyncthing.folderJson(CartellaDaCreare("a", "Foto", "/x", true, listOf("ID")))
        assertEquals("sendonly", photos.getString("type"))
        assertFalse(photos.has("versioning"))
        val music = ComandiSyncthing.folderJson(CartellaDaCreare("b", "Musica", "/y", false, listOf("ID")))
        assertEquals("sendreceive", music.getString("type"))
        assertEquals("trashcan", music.getJSONObject("versioning").getString("type"))
        assertTrue(music.getBoolean("ignorePerms"))
    }
}
