package it.ortix.file.centro

import it.ortix.centro.CentroOrtix
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.util.Date

class AlbumTest {
    @get:Rule val temporary = TemporaryFolder()

    private fun prepara(folder: File, used: Map<String, String> = emptyMap(), title: String? = "Gita al lago") =
        Album.prepara(folder, "foto", title, used, { "K3F9x" }, Date(0))

    @Test
    fun albumNuovoScriveLaScheda() {
        val folder = temporary.newFolder("Gita")
        assertEquals(Album.Condivisa("foto-gita-al-lago-k3f9", "Foto · Gita al lago"), prepara(folder))
        val card = JSONObject(File(folder, Album.SCHEDA).readText())
        assertEquals("gita-al-lago-k3f9", card.getString("id"))
        assertEquals("1970-01-01T00:00:00Z", card.getString("modificato"))
        assertEquals(Album.Scheda("gita-al-lago-k3f9", "foto", "Gita al lago"), Album.leggi(folder))
        assertEquals(listOf(Album.SCHEDA), folder.list()!!.toList())
    }

    @Test
    fun schedaValidaNonCambiaENonSiRiscrive() {
        val folder = temporary.newFolder("Gita")
        val text = """{"formato":"ortix-album","versione":1,"id":"vecchio-ab12","tipo":"foto","altro":5}"""
        File(folder, Album.SCHEDA).writeText(text)
        assertEquals(Album.Condivisa("foto-vecchio-ab12", "Foto · Gita al lago"), prepara(folder))
        assertEquals(text, File(folder, Album.SCHEDA).readText())
    }

    @Test
    fun schedaDiUnAltraVersioneSiLascia() {
        val folder = temporary.newFolder("Gita")
        val text = """{"formato":"ortix-album","versione":2,"id":"nuovo-ab12","tipo":"foto"}"""
        File(folder, Album.SCHEDA).writeText(text)
        assertEquals("foto-gita-al-lago-k3f9", prepara(folder).id)
        assertEquals(text, File(folder, Album.SCHEDA).readText())
    }

    @Test
    fun unaCopiaDellAlbumÈUnAltroAlbum() {
        val original = temporary.newFolder("Gita")
        val copy = temporary.newFolder("Gita copia")
        File(copy, Album.SCHEDA).writeText(
            """{"formato":"ortix-album","versione":1,"id":"gita-ab12","tipo":"foto","titolo":"Gita","altro":5}"""
        )
        val shared = prepara(copy, mapOf("foto-gita-ab12" to original.path))
        assertEquals(Album.Condivisa("foto-gita-k3f9", "Foto · Gita"), shared)
        assertEquals(5, JSONObject(File(copy, Album.SCHEDA).readText()).getInt("altro"))
    }

    @Test
    fun albumRinominatoAncoraCondivisoDaPrimaSiFerma() {
        val folder = temporary.newFolder("Nuovo nome")
        File(folder, Album.SCHEDA).writeText("""{"formato":"ortix-album","versione":1,"id":"gita-ab12","tipo":"foto"}""")
        assertThrows(IOException::class.java) { prepara(folder, mapOf("foto-gita-ab12" to folder.path + "-sparita")) }
    }

    @Test
    fun identificativiAmmessi() {
        assertEquals("citta-d-estate-abcd", Album.nuovoId("Città d'estate!", "ABCD"))
        assertEquals("album-abcd", Album.nuovoId("写真", "abcd"))
        assertTrue(Album.nuovoId("x".repeat(200), "abcd").length <= 64)
        assertNull(Album.leggi("""{"formato":"ortix-album","versione":1,"id":"../x","tipo":"foto"}"""))
        assertNull(Album.leggi("non è json"))
    }

    @Test
    fun arriviNellaCartellaDellApp() {
        assertEquals("Ortix/Foto/Gita", Album.arrivo("foto-gita-ab12", "Foto · Gita"))
        assertEquals("Ortix/Musica/AC_DC", Album.arrivo("musica-acdc-ab12", "Musica · AC/DC"))
        // Una cartella qualunque chiamata «Foto» ha un identificativo simile, ma non è un album.
        assertEquals("Ortix/Foto", Album.arrivo("foto-abcde-fghij", "Foto"))
        assertFalse(Album.album("note-abcde", "Foto · Gita"))
    }

    @Test
    fun albumDentroUnaCondivisaSiSalta() {
        val parent = temporary.newFolder("Foto")
        File(parent, ".stignore").writeText("!**\n")
        Album.escludi(parent, File(parent, "Gita [2026]"))
        Album.escludi(parent, File(parent, "Gita [2026]"))
        assertEquals("/Gita \\[2026\\]\n!**\n", File(parent, ".stignore").readText())
    }

    @Test
    fun siVedonoSoloLeProprieCartelle() {
        val roots = listOf("/storage/emulated/0/Pictures/Gita", "/storage/emulated/0/Ortix/Foto")
        assertTrue(Album.visibile("/storage/emulated/0/Pictures/Gita", roots))
        assertTrue(Album.visibile("/storage/emulated/0/Ortix/Foto/Mare", roots))
        assertFalse(Album.visibile("/storage/emulated/0/Pictures", roots))
        assertFalse(Album.visibile("/storage/emulated/0/Pictures/Gita2", roots))
        assertFalse(Album.visibile("/storage/emulated/0/Ortix/Foto/../Note", roots))
        assertTrue(Album.fotocamera("/storage/emulated/10/DCIM/Camera"))
        assertFalse(Album.fotocamera("/storage/emulated/0/Pictures/Camera"))
    }

    @Test
    fun percorsiDelSelettorePerOgniUtente() {
        assertEquals("primary:Ortix/Note", CentroOrtix.Percorsi.documento("/storage/emulated/0/Ortix/Note"))
        assertEquals("primary:Ortix/Note", CentroOrtix.Percorsi.documento("/storage/emulated/10/Ortix/Note"))
        assertEquals("1A2B-3C4D:DCIM", CentroOrtix.Percorsi.documento("/storage/1A2B-3C4D/DCIM"))
        assertNull(CentroOrtix.Percorsi.documento("/data/data/x"))
    }
}
