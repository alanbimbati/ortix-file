package it.ortix.file.centro

import it.ortix.centro.Trasloco
import it.ortix.centro.Trasloco.Scelta
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.FilterOutputStream
import java.io.IOException

/** Trasferimento guidato (ORTIX-102), solo con file finti. */
class TraslocoTest {
    @get:Rule val temporary = TemporaryFolder()

    private open class Disco(val root: File) : Trasloco.Albero {
        /** La scrittura numero tot si interrompe a metà. */
        var rompiAlla = 0
        private var writes = 0
        var dopo: (String) -> Unit = {}

        override fun elenco(): Map<String, Long> = root.walkTopDown().filter { it.isFile }
            .associate { it.relativeTo(root).path to it.length() }
        override fun leggi(percorso: String): java.io.InputStream = File(root, percorso).inputStream()
        override fun crea(percorso: String): java.io.OutputStream {
            val file = File(root, percorso)
            if (file.exists()) throw IOException("c'è già")
            file.parentFile!!.mkdirs()
            val break_ = ++writes == rompiAlla
            return object : FilterOutputStream(file.outputStream()) {
                override fun write(b: ByteArray, off: Int, len: Int) {
                    if (break_) { out.write(b, off, len / 2); throw IOException("interrotto") }
                    out.write(b, off, len)
                }
                override fun close() { super.close(); dopo(percorso) }
            }
        }
        override fun rinomina(percorso: String, nome: String) {
            val file = File(root, percorso)
            val target = File(file.parentFile, nome)
            if (target.exists() || !file.renameTo(target)) throw IOException("non rinomino")
        }
        override fun elimina(percorso: String) {
            require(percorso.substringAfterLast('/').startsWith(Trasloco.TEMPORANEO))
            File(root, percorso).delete()
        }
        fun put(path: String, text: String) = File(root, path).apply { parentFile!!.mkdirs() }.writeText(text)
        fun tutto() = root.walkTopDown().filter { it.isFile }
            .associate { it.relativeTo(root).path to it.readText() }.toSortedMap()
    }

    private fun disco(name: String, vararg files: Pair<String, String>) =
        Disco(temporary.newFolder(name)).apply { files.forEach { put(it.first, it.second) } }

    private fun copia(da: Disco, a: Disco, scelte: Map<String, Scelta> = emptyMap()) =
        Trasloco.copia(da, a, Trasloco.piano(da, a), scelte)

    @Test fun copiaEVerificaSenzaToccareLOrigine() {
        val da = disco(
            "da", "uno.md" to "1", "sotto/due.md" to "22", ".trash/Ortix Note/tre.md" to "333",
            ".stfolder/segnale" to "x", ".stignore" to "a", ".stversions/v.md" to "v", "x/.syncthing.y.tmp" to "t"
        )
        val before = da.tutto()
        val a = disco("a")
        val plan = Trasloco.piano(da, a)
        assertEquals(listOf(".trash/Ortix Note/tre.md", "sotto/due.md", "uno.md"), plan.nuovi)
        assertEquals(6L, plan.byte)
        assertEquals(3, copia(da, a))
        assertEquals(setOf(".trash/Ortix Note/tre.md", "sotto/due.md", "uno.md"), a.tutto().keys)
        assertTrue(Trasloco.mancanti(da, a, emptyMap()).isEmpty())
        assertEquals(before, da.tutto())
        // Rifarlo non aggiunge niente.
        assertEquals(0, copia(da, a))
    }

    /** Il caso dei dati già copiati a mano in Ortix/: niente da fare, niente doppioni. */
    @Test fun destinazioneGiaPienaEIdentica() {
        val da = disco("da", "uno.md" to "1", "sotto/due.md" to "22")
        val a = disco("a", "uno.md" to "1", "sotto/due.md" to "22")
        val before = a.tutto()
        val plan = Trasloco.piano(da, a)
        assertEquals(emptyList<String>(), plan.nuovi)
        assertEquals(emptyList<String>(), plan.diversi)
        assertEquals(2, plan.uguali.size)
        assertEquals(0L, plan.byte)
        assertFalse(Trasloco.stessaCartella(da, a))
        assertEquals(0, copia(da, a))
        assertTrue(Trasloco.mancanti(da, a, emptyMap()).isEmpty())
        assertEquals(before, a.tutto())
        assertEquals(before, da.tutto())
    }

    /** Ripresa dopo aver tenuto entrambe le versioni: non si chiede di nuovo e non si conta come estraneo. */
    @Test fun laSecondaCopiaGiaArrivataNonSiRichiede() {
        val da = disco("da", "spesa.md" to "latte")
        val a = disco("a", "spesa.md" to "pane")
        assertEquals(1, copia(da, a, mapOf("spesa.md" to Scelta.ENTRAMBE)))
        val plan = Trasloco.piano(da, a)
        assertEquals(emptyList<String>(), plan.diversi)
        assertEquals(listOf("spesa.md"), plan.uguali)
        assertEquals(0, plan.soloLa)
        assertEquals(0L, plan.byte)
        assertEquals(0, copia(da, a))
        assertEquals(2, a.tutto().size)
    }

    @Test fun destinazioneInUsoEOmonimi() {
        val da = disco("da", "spesa.md" to "latte", "Uguale.md" to "u", "nuova.md" to "n")
        val a = disco("a", "Spesa.md" to "pane", "Uguale.md" to "u", "altro.md" to "resta")
        val plan = Trasloco.piano(da, a)
        assertEquals(listOf("spesa.md"), plan.diversi)
        assertEquals(listOf("Uguale.md"), plan.uguali)
        assertEquals(1, plan.soloLa)
        // Senza una scelta non si scrive niente.
        assertThrows(IOException::class.java) { copia(da, a) }
        assertFalse(File(a.root, "nuova.md").exists())

        val both = mapOf("spesa.md" to Scelta.ENTRAMBE)
        copia(da, a, both)
        val second = Trasloco.secondoNome("spesa.md", Trasloco.impronta(da, "spesa.md"))
        assertEquals("pane", a.tutto()["Spesa.md"])
        assertEquals("latte", a.tutto()[second])
        assertEquals("resta", a.tutto()["altro.md"])
        assertTrue(Trasloco.mancanti(da, a, both).isEmpty())
        val after = a.tutto()
        copia(da, a, both)
        assertEquals(after, a.tutto())
    }

    @Test fun conDestinazioneNonSiCopiaLaNostra() {
        val da = disco("da", "a.md" to "nostra")
        val a = disco("a", "a.md" to "loro")
        val choice = mapOf("a.md" to Scelta.DESTINAZIONE)
        assertEquals(0, copia(da, a, choice))
        assertEquals(mapOf("a.md" to "loro"), a.tutto())
        assertEquals(mapOf("a.md" to "nostra"), da.tutto())
        assertTrue(Trasloco.mancanti(da, a, choice).isEmpty())
    }

    @Test fun dopoUnInterruzioneSiRiprende() {
        val da = disco("da", "1.md" to "primo", "2.md" to "secondo lungo", "3.md" to "terzo")
        val a = disco("a")
        a.rompiAlla = 2
        assertThrows(IOException::class.java) { copia(da, a) }
        // Il primo c'è, il secondo non ha il suo nome: niente file a metà.
        assertEquals(setOf("1.md"), a.tutto().keys)
        assertEquals(listOf("2.md", "3.md"), Trasloco.mancanti(da, a, emptyMap()))
        // Un processo chiuso di colpo lascia il temporaneo: la ripresa lo toglie.
        a.put("${Trasloco.TEMPORANEO}vecchio.tmp", "seco")
        a.rompiAlla = 0
        assertEquals(2, copia(da, a))
        assertEquals(da.tutto(), a.tutto())
    }

    @Test fun fermarsiTraUnFileELAltro() {
        val da = disco("da", "1.md" to "1", "2.md" to "2")
        val a = disco("a")
        var seen = 0
        Trasloco.copia(da, a, Trasloco.piano(da, a), emptyMap(), { seen++ > 0 })
        assertEquals(setOf("1.md"), a.tutto().keys)
        assertEquals(listOf("2.md"), Trasloco.mancanti(da, a, emptyMap()))
    }

    @Test fun ciòCheCambiaDuranteLaCopiaSiVede() {
        val da = disco("da", "1.md" to "1")
        val a = disco("a")
        a.dopo = { da.put("tardi.md", "scritta durante la copia") }
        copia(da, a)
        assertEquals(listOf("tardi.md"), Trasloco.mancanti(da, a, emptyMap()))
    }

    @Test fun unaCopiaDiversaNonPrendeIlNome() {
        val da = disco("da", "1.md" to "contenuto giusto")
        val a = object : Disco(temporary.newFolder("rotta")) {
            override fun leggi(percorso: String) =
                if (Trasloco.TEMPORANEO in percorso) "altro".byteInputStream() else super.leggi(percorso)
        }
        assertThrows(IOException::class.java) { copia(da, a) }
        assertTrue(a.tutto().isEmpty())
    }

    @Test fun stessaCartellaODentro() {
        assertTrue(Trasloco.sovrapposte("/s/Ortix/Note", "/s/ortix/note/"))
        assertTrue(Trasloco.sovrapposte("/s/Ortix/Note", "/s/Ortix"))
        assertFalse(Trasloco.sovrapposte("/s/Ortix/Note", "/s/Ortix/Note2"))
        assertFalse(Trasloco.sovrapposte(null, "/s"))
        val a = disco("a", "x.md" to "x")
        assertTrue(Trasloco.stessaCartella(a, Disco(a.root)))
        assertTrue(Trasloco.stessaCartella(a, Disco(File(a.root, "sotto").apply { mkdirs() })))
        val b = disco("b")
        assertFalse(Trasloco.stessaCartella(a, b))
        assertEquals(mapOf("x.md" to "x"), a.tutto())
        assertTrue(b.tutto().isEmpty())
    }

    @Test fun spazioCheNonBasta() {
        val plan = Trasloco.piano(disco("da", "a" to "a"), disco("a"))
        assertFalse(Trasloco.spazioSufficiente(plan, 1L))
        assertTrue(Trasloco.spazioSufficiente(plan, 1L shl 30))
        assertTrue(Trasloco.spazioSufficiente(plan, null))
    }

    @Test fun fotoEMusicaRestanoNelleLoroCartelle() {
        // I nomi delle cartelle di Android, senza Android: le due eccezioni e la regola.
        assertEquals("Ortix/Note", Centro.relativa("Note"))
        assertEquals("Ortix/Calendario", Centro.relativa("Calendario"))
    }
}
