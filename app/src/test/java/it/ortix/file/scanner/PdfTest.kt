package it.ortix.file.scanner

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import java.util.Random

/** I PDF si controllano con un lettore estraneo, poppler, e non con codice nostro. */
class PdfTest {
    private val pdftoppm = listOf("/usr/bin/pdftoppm", "/usr/local/bin/pdftoppm").map(::File)
        .firstOrNull { it.canExecute() }

    private class Bitmap(val width: Int, val height: Int, val black: (Int, Int) -> Boolean)

    private fun pdf(images: List<Bitmap>): ByteArray {
        val out = ByteArrayOutputStream()
        ScritturaPdf(out).use { pdf ->
            images.forEach { image ->
                val bytes = CcittG4.comprimi(image.width, image.height) { y, row ->
                    for (x in row.indices) row[x] = if (image.black(x, y)) 0 else 255.toByte()
                }
                pdf.pagina(ImmaginePagina(bytes, image.width, image.height, true))
            }
        }
        return out.toByteArray()
    }

    /** I punti dell'immagine contenuta nel PDF, letti da poppler. */
    private fun rilegge(pdf: ByteArray, images: List<Bitmap>) {
        assumeTrue("Manca poppler", pdftoppm != null)
        val directory = Files.createTempDirectory("ortix-pdf").toFile()
        try {
            val file = File(directory, "prova.pdf").apply { writeBytes(pdf) }
            val process = ProcessBuilder(
                File(pdftoppm!!.parentFile, "pdfimages").path, file.path, File(directory, "i").path
            ).redirectErrorStream(true).start()
            val output = process.inputStream.bufferedReader().readText()
            assertEquals(output, 0, process.waitFor())
            assertEquals("", output)
            val found = directory.listFiles()!!.filter { it.extension == "pbm" }.sorted()
            assertEquals(images.size, found.size)
            images.zip(found).forEach { (image, pbm) ->
                val bytes = pbm.readBytes()
                val header = "P4\n${image.width} ${image.height}\n".toByteArray()
                assertArrayEquals(header, bytes.copyOf(header.size))
                val stride = (image.width + 7) / 8
                for (y in 0 until image.height) for (x in 0 until image.width) {
                    val bit = bytes[header.size + y * stride + x / 8].toInt() shr (7 - x % 8) and 1
                    assertEquals("punto $x,$y di ${pbm.name}", image.black(x, y), bit == 1)
                }
            }
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test fun tutteLeLunghezze() {
        // Ogni riga ha un tratto nero e uno bianco lunghi y: usa tutti i codici delle tabelle.
        val runs = Bitmap(6000, 2700) { x, y -> if (y % 2 == 0) x < y else x in y until 2 * y }
        rilegge(pdf(listOf(runs)), listOf(runs))
    }

    @Test fun disegniCasualiEBordi() {
        val images = listOf(1, 7, 8, 9, 63, 64, 65, 333).flatMap { width ->
            listOf(2, 10, 50).map { density ->
                val random = Random(width * 100L + density)
                val points = Array(97) { BooleanArray(width) { random.nextInt(100) < density } }
                Bitmap(width, 97) { x, y -> points[y][x] }
            }
        } + Bitmap(100, 50) { _, _ -> true } + Bitmap(100, 50) { _, _ -> false } +
            Bitmap(500, 500) { x, y -> (x - 250) * (x - 250) + (y - 250) * (y - 250) < 40_000 }
        rilegge(pdf(images), images)
    }

    @Test fun strutturaSenzaMetadati() {
        val text = String(pdf(List(3) { Bitmap(80, 113) { x, y -> x == y } }), Charsets.ISO_8859_1)
        assertTrue(text.startsWith("%PDF-1.4"))
        assertTrue(text.endsWith("%%EOF\n"))
        assertTrue(text.contains("/Count 3"))
        listOf("/Info", "/Metadata", "Date", "Producer", "Creator", "Author", "xmp").forEach {
            assertFalse(it, text.contains(it))
        }
        // Ogni riga dell'indice porta davvero all'oggetto che dichiara.
        val start = text.substringAfterLast("startxref\n").substringBefore("\n").toInt()
        val lines = text.substring(start).lines()
        assertEquals("xref", lines[0])
        val size = lines[1].removePrefix("0 ").toInt()
        assertEquals(12, size)
        (1 until size).forEach { number ->
            val offset = lines[2 + number].substringBefore(' ').toInt()
            assertTrue(text.startsWith("$number 0 obj\n", offset))
        }
    }

    @Test fun misuraDellePagine() {
        assertEquals("595.28" to "841.89", ScritturaPdf.misura(2100, 2970))
        assertEquals("841.89" to "595.28", ScritturaPdf.misura(2970, 2100))
        // Uno scontrino resta stretto, un quadrato non supera la larghezza del foglio.
        assertEquals("168.38" to "841.89", ScritturaPdf.misura(400, 2000))
        assertEquals("612.00" to "612.00", ScritturaPdf.misura(1000, 1000))
    }
}
