package it.ortix.file.scanner

import java.io.Closeable
import java.io.OutputStream
import java.util.Locale

/** Una pagina già compressa, pronta per il file. */
class ImmaginePagina(
    val bytes: ByteArray,
    val width: Int,
    val height: Int,
    /** Vero per il bianco e nero in CCITT G4, falso per un JPEG a colori. */
    val bitonale: Boolean
)

/**
 * Un PDF fatto solo di immagini a pagina intera, scritto una pagina alla volta: in memoria resta al
 * massimo una pagina. Non contiene data, autore, programma né altri metadati.
 */
class ScritturaPdf(private val out: OutputStream) : Closeable {
    private var position = 0L
    private val offsets = sortedMapOf<Int, Long>()
    private val pages = mutableListOf<Int>()
    private var next = 3

    init {
        // I quattro byte alti dicono ai programmi che il file non è testo.
        text("%PDF-1.4\n%")
        raw(byteArrayOf(0xE2.toByte(), 0xE3.toByte(), 0xCF.toByte(), 0xD3.toByte()))
        text("\n")
    }

    fun pagina(image: ImmaginePagina) {
        val (width, height) = misura(image.width, image.height)
        val page = next
        val content = next + 1
        val picture = next + 2
        next += 3
        pages += page
        obj(page) {
            text(
                "<</Type/Page/Parent 2 0 R/MediaBox[0 0 $width $height]" +
                    "/Resources<</XObject<</I $picture 0 R>>>>/Contents $content 0 R>>"
            )
        }
        val draw = "q $width 0 0 $height 0 0 cm /I Do Q"
        obj(content) { text("<</Length ${draw.length}>>stream\n$draw\nendstream") }
        obj(picture) {
            val coding = if (image.bitonale) {
                "/ColorSpace/DeviceGray/BitsPerComponent 1/Filter/CCITTFaxDecode" +
                    "/DecodeParms<</K -1/Columns ${image.width}/Rows ${image.height}>>"
            } else {
                "/ColorSpace/DeviceRGB/BitsPerComponent 8/Filter/DCTDecode"
            }
            text(
                "<</Type/XObject/Subtype/Image/Width ${image.width}/Height ${image.height}$coding" +
                    "/Length ${image.bytes.size}>>stream\n"
            )
            raw(image.bytes)
            text("\nendstream")
        }
    }

    /** Completa il file. Non chiude [out]. */
    override fun close() {
        obj(1) { text("<</Type/Catalog/Pages 2 0 R>>") }
        obj(2) {
            text(
                "<</Type/Pages/Count ${pages.size}/Kids[${pages.joinToString(" ") { "$it 0 R" }}]>>"
            )
        }
        val start = position
        text("xref\n0 $next\n0000000000 65535 f \n")
        offsets.values.forEach { text(String.format(Locale.ROOT, "%010d 00000 n \n", it)) }
        text("trailer\n<</Size $next/Root 1 0 R>>\nstartxref\n$start\n%%EOF\n")
        out.flush()
    }

    private fun obj(number: Int, body: () -> Unit) {
        offsets[number] = position
        text("$number 0 obj\n")
        body()
        text("\nendobj\n")
    }

    private fun text(value: String) = raw(value.toByteArray(Charsets.ISO_8859_1))

    private fun raw(value: ByteArray) {
        out.write(value)
        position += value.size
    }

    companion object {
        private const val POINTS = 72 / 25.4
        private const val A4_HEIGHT = 297.0
        private const val LETTER_WIDTH = 215.9

        /** Il lato lungo diventa quello di un A4, senza superare la larghezza di un foglio. */
        fun misura(width: Int, height: Int): Pair<String, String> {
            val scale = minOf(
                A4_HEIGHT / maxOf(width, height), LETTER_WIDTH / minOf(width, height)
            ) * POINTS
            return punti(width * scale) to punti(height * scale)
        }

        private fun punti(value: Double) = String.format(Locale.ROOT, "%.2f", value)
    }
}
