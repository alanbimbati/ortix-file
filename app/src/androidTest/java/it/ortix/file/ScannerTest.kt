package it.ortix.file

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.pdf.PdfRenderer
import android.media.ExifInterface
import android.net.Uri
import android.os.ParcelFileDescriptor
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import it.ortix.file.scanner.Colore
import it.ortix.file.scanner.Elaborazione
import it.ortix.file.scanner.FOTO_INTERA
import it.ortix.file.scanner.PaginaScansione
import it.ortix.file.scanner.ScritturaPdf
import org.fairscan.imageprocessing.Mode
import org.fairscan.imageprocessing.Point
import org.fairscan.imageprocessing.Quad
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import kotlin.math.abs
import kotlin.math.hypot

/** Riconoscimento, prospettiva e PDF con le librerie native vere. */
@RunWith(AndroidJUnit4::class)
class ScannerTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val processing = Elaborazione(context)
    private val directory = File(context.cacheDir, "scanner-prova")

    @Before
    fun prepara() {
        directory.deleteRecursively()
        directory.mkdirs()
    }

    @After
    fun togli() {
        directory.deleteRecursively()
    }

    private val quad = Quad(Point(0.2, 0.1), Point(0.8, 0.15), Point(0.9, 0.9), Point(0.1, 0.85))

    /** Un foglio di sbieco con un quadrato di colore diverso in ogni angolo. */
    private fun foto(): Bitmap {
        val bitmap = Bitmap.createBitmap(1200, 1600, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.rgb(60, 40, 30))
        val paint = Paint(Paint.FILTER_BITMAP_FLAG)
        val sheet = Bitmap.createBitmap(1000, 1400, Bitmap.Config.ARGB_8888)
        Canvas(sheet).apply {
            drawColor(Color.rgb(245, 245, 240))
            fun corner(x: Float, y: Float, color: Int) =
                drawRect(x, y, x + 200, y + 200, Paint().apply { this.color = color })
            corner(100f, 100f, Color.RED)
            corner(700f, 100f, Color.rgb(0, 160, 0))
            corner(700f, 1100f, Color.BLUE)
            corner(100f, 1100f, Color.BLACK)
        }
        val matrix = android.graphics.Matrix().apply {
            setPolyToPoly(
                floatArrayOf(0f, 0f, 1000f, 0f, 1000f, 1400f, 0f, 1400f), 0,
                floatArrayOf(240f, 160f, 960f, 240f, 1080f, 1440f, 120f, 1360f), 0, 4
            )
        }
        canvas.drawBitmap(sheet, matrix, paint)
        return bitmap
    }

    private fun pagina(rotation: Int, quad: Quad = this.quad): Pair<File, PaginaScansione> {
        val original = File(directory, "foto.jpg")
        processing.scriviOriginale(foto(), original)
        return original to PaginaScansione("p", quad, true, rotation)
    }

    private fun Bitmap.at(x: Double, y: Double) = getPixel((x * width).toInt(), (y * height).toInt())
    private fun rosso(c: Int) = Color.red(c) > 130 && Color.green(c) < 110 && Color.blue(c) < 110
    private fun blu(c: Int) = Color.blue(c) > 130 && Color.red(c) < 110
    private fun verde(c: Int) = Color.green(c) > 90 && Color.red(c) < 100 && Color.blue(c) < 100
    private fun chiaro(c: Int) = Color.red(c) > 215 && Color.green(c) > 215 && Color.blue(c) > 205

    private fun esporta(rotation: Int, color: Colore = Colore.COLORE, quad: Quad = this.quad): Bitmap {
        val (original, page) = pagina(rotation, quad)
        val image = processing.esporta(original, page, color, true)
        return BitmapFactory.decodeByteArray(image.bytes, 0, image.bytes.size)
    }

    @Test
    fun prospettivaRaddrizzataSenzaTavolo() {
        val page = esporta(0)
        assertTrue("in piedi", page.height > page.width)
        assertTrue(rosso(page.at(0.2, 0.143)))
        assertTrue(verde(page.at(0.8, 0.143)))
        assertTrue(blu(page.at(0.8, 0.857)))
        // Del tavolo non resta niente: i quattro angoli sono carta.
        for (x in listOf(0.02, 0.98)) for (y in listOf(0.02, 0.98)) {
            assertTrue("angolo $x $y: ${Integer.toHexString(page.at(x, y))}", chiaro(page.at(x, y)))
        }
    }

    @Test
    fun rotazioneInSensoOrario() {
        val page = esporta(90)
        assertTrue("sdraiata", page.width > page.height)
        assertTrue("il rosso va in alto a destra", rosso(page.at(0.857, 0.2)))
        assertTrue("il blu va in basso a sinistra", blu(page.at(0.143, 0.8)))
    }

    @Test
    fun grigiEBiancoNero() {
        val gray = esporta(0, Colore.GRIGI)
        val c = gray.at(0.2, 0.143)
        assertTrue(abs(Color.red(c) - Color.green(c)) < 6 && abs(Color.red(c) - Color.blue(c)) < 6)
        val mono = esporta(0, Colore.BIANCO_NERO)
        assertTrue(chiaro(mono.at(0.5, 0.5)))
    }

    @Test
    fun fotoInteraResta() {
        val page = esporta(0, quad = FOTO_INTERA)
        assertEquals(0.75, page.width.toDouble() / page.height, 0.02)
    }

    @Test
    fun pdfApertoDaAndroidESenzaMetadati() {
        val file = File(directory, "prova.pdf")
        file.outputStream().use { out ->
            ScritturaPdf(out).use { pdf ->
                for ((rotation, color) in listOf(0 to Colore.COLORE, 90 to Colore.GRIGI, 0 to Colore.BIANCO_NERO)) {
                    val (original, page) = pagina(rotation)
                    pdf.pagina(processing.esporta(original, page, color, false))
                }
            }
        }
        PdfRenderer(ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)).use { pdf ->
            assertEquals(3, pdf.pageCount)
            for (index in 0..2) pdf.openPage(index).use { page ->
                val bitmap = Bitmap.createBitmap(page.width, page.height, Bitmap.Config.ARGB_8888)
                bitmap.eraseColor(Color.WHITE)
                page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                val ink = (0 until 400).count { !chiaro(bitmap.at((it % 20) / 20.0, (it / 20) / 20.0)) }
                assertTrue("pagina $index: $ink", ink in 20..200)
            }
        }
        val text = file.readBytes().toString(Charsets.ISO_8859_1)
        for (word in listOf("/Info", "/CreationDate", "/Author", "/Producer", "/Metadata", "Exif", "GPS")) {
            assertTrue(word, word !in text)
        }
    }

    @Test
    fun importazioneRaddrizzaETogliePosizione() {
        val source = File(directory, "galleria.jpg")
        source.outputStream().use { foto().compress(Bitmap.CompressFormat.JPEG, 95, it) }
        ExifInterface(source.path).apply {
            setAttribute(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_ROTATE_90.toString())
            setAttribute(ExifInterface.TAG_GPS_LATITUDE, "45/1,30/1,0/1")
            setAttribute(ExifInterface.TAG_GPS_LATITUDE_REF, "N")
            setAttribute(ExifInterface.TAG_MODEL, "TelefonoFinto")
            saveAttributes()
        }
        val photo = processing.importa(Uri.fromFile(source))
        assertTrue("dritta secondo l'EXIF", photo.width > photo.height)
        val original = File(directory, "p.jpg")
        processing.scriviOriginale(photo, original)
        val page = PaginaScansione("p", FOTO_INTERA, false)
        val exported = processing.esporta(original, page, Colore.COLORE, true).bytes
        for (bytes in listOf(original.readBytes(), exported)) {
            val text = bytes.toString(Charsets.ISO_8859_1)
            assertTrue("TelefonoFinto" !in text && "Exif" !in text)
        }
    }

    /**
     * Quante volte il bordo è giusto sui documenti di prove/documenti_finti.py, copiati in
     * /sdcard/finti. Scrive il risultato foto per foto in /sdcard/finti/esito.json.
     */
    @Test
    fun bordiSuDocumentiFinti() {
        val folder = File("/sdcard/finti")
        assumeTrue("Documenti finti assenti", File(folder, "angoli.json").canRead())
        val truth = JSONObject(File(folder, "angoli.json").readText())
        val results = JSONArray()
        for (name in truth.keys().asSequence().sorted()) {
            val photo = BitmapFactory.decodeFile(File(folder, "$name.jpg").path)
            val expected = truth.optJSONArray(name)?.let { a ->
                List(4) { a.getJSONArray(it).run { Point(getDouble(0), getDouble(1)) } }
            }
            for (mode in listOf(Mode.CAPTURE, Mode.LIVE_ANALYSIS)) {
                val start = System.nanoTime()
                val found = processing.bordo(photo, mode)?.let {
                    listOf(it.topLeft, it.topRight, it.bottomRight, it.bottomLeft)
                }
                val result = JSONObject().put("foto", name).put("modo", mode.name)
                    .put("ms", (System.nanoTime() - start) / 1_000_000).put("trovato", found != null)
                if (found != null && expected != null) {
                    result.put("sovrapposizione", sovrapposizione(found, expected))
                    // Gli angoli possono avere un ordine diverso se il foglio è molto girato.
                    result.put("errore", (0..3).minOf { turn ->
                        (0..3).maxOf {
                            val a = found[(it + turn) % 4]
                            val b = expected[it]
                            hypot((a.x - b.x) * photo.width, (a.y - b.y) * photo.height)
                        }
                    } / hypot(photo.width.toDouble(), photo.height.toDouble()))
                }
                results.put(result)
            }
            photo.recycle()
        }
        File(folder, "esito.json").writeText(results.toString(1))
    }

    private fun sovrapposizione(a: List<Point>, b: List<Point>): Double {
        var both = 0
        var any = 0
        for (i in 0 until 400) for (j in 0 until 400) {
            val x = (i + 0.5) / 400
            val y = (j + 0.5) / 400
            val inA = dentro(a, x, y)
            val inB = dentro(b, x, y)
            if (inA && inB) both++
            if (inA || inB) any++
        }
        return both.toDouble() / any
    }

    private fun dentro(polygon: List<Point>, x: Double, y: Double): Boolean {
        var inside = false
        for (i in polygon.indices) {
            val p = polygon[i]
            val q = polygon[(i + 1) % polygon.size]
            if ((p.y > y) != (q.y > y) && x < (q.x - p.x) * (y - p.y) / (q.y - p.y) + p.x) inside = !inside
        }
        return inside
    }
}
