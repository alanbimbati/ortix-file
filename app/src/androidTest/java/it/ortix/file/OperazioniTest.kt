package it.ortix.file

import android.os.Environment
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import it.ortix.file.cestino.Cestino
import it.ortix.file.sync.Conflitti
import it.ortix.file.ui.Conflitto
import java8.nio.file.FileAlreadyExistsException
import java8.nio.file.Paths
import java8.nio.file.StandardCopyOption
import me.zhanghai.android.files.provider.common.ProgressCopyOption
import me.zhanghai.android.files.provider.common.copyTo
import me.zhanghai.android.files.provider.common.moveTo
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.IOException
import java.io.InterruptedIOException

/** Le operazioni che possono perdere dati, provate su un file system Android vero. */
@RunWith(AndroidJUnit4::class)
class OperazioniTest {
    @Suppress("DEPRECATION")
    private val root = File(Environment.getExternalStorageDirectory(), "OrtixProva")

    @Before fun setUp() {
        assertTrue("Manca l'accesso a tutti i file", Environment.isExternalStorageManager())
        root.deleteRecursively()
        assertTrue(root.mkdirs())
    }

    @After fun tearDown() {
        root.deleteRecursively()
    }

    private fun file(name: String, content: String) = File(root, name).apply { writeText(content) }
    private fun File.nio() = Paths.get(path)
    private fun leftovers(dir: File) = dir.list().orEmpty().filter { it.startsWith(".syncthing.") }

    private fun big(name: String, megabytes: Int) = File(root, name).apply {
        outputStream().use { out -> repeat(megabytes) { out.write(ByteArray(1 shl 20) { 7 }) } }
    }

    @Test fun copiaInterrottaLasciaIntattoIlVecchio() {
        val source = big("grande.bin", 200)
        val target = file("destinazione.bin", "contenuto vecchio")
        val thread = Thread.currentThread()
        try {
            source.nio().copyTo(
                target.nio(), StandardCopyOption.REPLACE_EXISTING,
                ProgressCopyOption(1) { thread.interrupt() }
            )
            fail("La copia doveva fermarsi")
        } catch (e: InterruptedIOException) {
            // Atteso.
        }
        Thread.interrupted()
        assertEquals("contenuto vecchio", target.readText())
        assertEquals(200L shl 20, source.length())
        assertEquals(emptyList<String>(), leftovers(root))
    }

    /** Serve un piccolo volume preparato da prove/emulatore.py. */
    @Test fun spazioEsauritoLasciaIntattoIlVecchio() {
        val small = File(InstrumentationRegistry.getArguments().getString("piccolo") ?: "/inesistente")
        assumeTrue(small.isDirectory)
        val source = big("grande.bin", 20)
        val target = File(small, "destinazione.bin").apply { writeText("contenuto vecchio") }
        for (move in listOf(false, true)) {
            try {
                if (move) source.nio().moveTo(target.nio(), StandardCopyOption.REPLACE_EXISTING)
                else source.nio().copyTo(target.nio(), StandardCopyOption.REPLACE_EXISTING)
                fail("Lo spazio doveva finire")
            } catch (e: IOException) {
                // Atteso.
            }
            assertEquals("contenuto vecchio", target.readText())
            assertEquals(20L shl 20, source.length())
            assertEquals(emptyList<String>(), leftovers(small))
        }
    }

    @Test fun nomeUgualeSenzaSostituzione() {
        val source = file("a.txt", "nuovo")
        val target = file("b.txt", "vecchio")
        for (move in listOf(false, true)) {
            try {
                if (move) source.nio().moveTo(target.nio()) else source.nio().copyTo(target.nio())
                fail("Doveva rifiutare")
            } catch (e: FileAlreadyExistsException) {
                // Atteso.
            }
            assertEquals("vecchio", target.readText())
            assertEquals("nuovo", source.readText())
        }
    }

    @Test fun copiaESpostamentoConSostituzione() {
        val source = file("a.txt", "nuovo")
        val target = file("b.txt", "vecchio")
        source.nio().copyTo(target.nio(), StandardCopyOption.REPLACE_EXISTING)
        assertEquals("nuovo", target.readText())
        source.writeText("ancora più nuovo")
        source.nio().moveTo(target.nio(), StandardCopyOption.REPLACE_EXISTING)
        assertEquals("ancora più nuovo", target.readText())
        assertFalse(source.exists())
        assertEquals(emptyList<String>(), leftovers(root))
    }

    @Test fun cestinoERipristino() {
        val dir = File(root, "cartella").apply { mkdirs() }
        File(dir, "dentro.txt").writeText("ciao")
        val item = Cestino.moveToTrash(dir)
        assertFalse(dir.exists())
        val volume = Cestino.volumeRoot(dir.path)!!
        val listed = Cestino.list(listOf(volume)).single { it.directory == item.directory }
        assertEquals(dir.path, listed.originalPath)
        // Nel frattempo il nome è stato preso: il ripristino non deve sovrascrivere.
        dir.mkdirs()
        File(dir, "dentro.txt").writeText("altro")
        val restored = Cestino.restore(listed)
        assertNotEquals(dir, restored)
        assertEquals("ciao", File(restored, "dentro.txt").readText())
        assertEquals("altro", File(dir, "dentro.txt").readText())
        assertFalse(item.directory.exists())
    }

    @Test fun eliminaPerSempreNonSegueAltro() {
        val item = Cestino.moveToTrash(file("via.txt", "x"))
        Cestino.deleteForever(item)
        assertFalse(item.directory.exists())
    }

    private fun conflict(): Conflitto {
        val original = file("nota.txt", "attuale")
        val copy = file("nota.sync-conflict-20260110-101112-ABCDEFG.txt", "altra")
        return Conflitto(copy, original, Conflitti.parse(copy.name)!!)
    }

    private fun trashed(name: String): File {
        val item = Cestino.list(listOf(Cestino.volumeRoot(root.path)!!)).first { it.content.name == name }
        val bytes = item.content.readBytes()
        Cestino.deleteForever(item)
        return File(root, "letto").apply { writeBytes(bytes) }
    }

    @Test fun conflittoTieniOriginale() {
        val c = conflict()
        c.keepOriginal()
        assertEquals("attuale", c.original.readText())
        assertFalse(c.copy.exists())
        assertEquals("altra", trashed(c.copy.name).readText())
    }

    @Test fun conflittoTieniCopia() {
        val c = conflict()
        c.keepCopy()
        assertEquals("altra", c.original.readText())
        assertEquals("attuale", trashed("nota.txt").readText())
    }

    @Test fun conflittoTieniEntrambi() {
        val c = conflict()
        c.keepBoth()
        assertEquals("attuale", c.original.readText())
        assertEquals("altra", File(root, "nota (altra versione).txt").readText())
        assertArrayEquals(arrayOf("nota (altra versione).txt", "nota.txt"), root.list()!!.sortedArray())
    }

    @Test fun conflittoSiAnnulla() {
        for (choice in listOf(Conflitto::keepOriginal, Conflitto::keepCopy, Conflitto::keepBoth)) {
            val c = conflict()
            choice(c).annulla()
            assertEquals("attuale", c.original.readText())
            assertEquals("altra", c.copy.readText())
            assertEquals(2, root.list()!!.size)
        }
    }

    /** L'app viene uccisa dall'esterno a metà: vedi prove/emulatore.py, che poi controlla i file. */
    @Test fun copiaLungaDaUccidere() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("uccidi") == "si")
        val dir = File(root.parentFile, "OrtixUccisa").apply { mkdirs() }
        val source = big("grande.bin", 300)
        val target = File(dir, "destinazione.bin").apply { writeText("contenuto vecchio") }
        source.nio().copyTo(
            target.nio(), StandardCopyOption.REPLACE_EXISTING,
            // Rallenta la copia, così chi uccide il processo lo trova di sicuro a metà.
            ProgressCopyOption(1) { copied ->
                if (copied > 0) File(dir, "pronto").writeText("")
                Thread.sleep(200)
            }
        )
    }
}
