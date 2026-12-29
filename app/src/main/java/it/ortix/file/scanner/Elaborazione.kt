package it.ortix.file.scanner

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import android.os.Build
import androidx.exifinterface.media.ExifInterface
import org.fairscan.app.domain.ImageSegmentationService
import org.fairscan.imageprocessing.CameraIntrinsics
import org.fairscan.imageprocessing.ColorMode
import org.fairscan.imageprocessing.ImageSize
import org.fairscan.imageprocessing.Mode
import org.fairscan.imageprocessing.OpticalMeasures
import org.fairscan.imageprocessing.Quad
import org.fairscan.imageprocessing.detectDocumentQuad
import org.fairscan.imageprocessing.extractDocument
import org.fairscan.imageprocessing.scaledTo
import org.opencv.android.Utils
import org.opencv.core.Mat
import org.opencv.imgproc.Imgproc
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import kotlin.math.max
import kotlin.math.sqrt

/** Dalla foto alla pagina: riconoscimento del bordo, prospettiva, miglioramento, compressione. */
class Elaborazione(private val context: Context) {
    private val segmentation by lazy { ImageSegmentationService(context) }

    init {
        System.loadLibrary("opencv_java4")
    }

    /** Il bordo del documento, da 0 a 1, o null se non si riconosce. */
    fun bordo(photo: Bitmap, mode: Mode): Quad? {
        val mask = segmentation.segment(photo)
        return detectDocumentQuad(mask, ImageSize(photo.width, photo.height), mode)
            ?.scaledTo(mask.width, mask.height, 1, 1)
            ?.takeIf { it.isConvex() }
    }

    /**
     * Apre una foto già presente, dritta e non più grande di [MAX_PHOTO] punti. Della foto si
     * tengono solo i punti: posizione, data e modello del telefono restano fuori.
     */
    fun importa(uri: Uri): Bitmap {
        val resolver = context.contentResolver
        fun open() = resolver.openInputStream(uri) ?: throw IOException("Foto non leggibile")
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        open().use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0) throw IOException("Formato non riconosciuto")
        val options = BitmapFactory.Options()
        val pixels = bounds.outWidth.toLong() * bounds.outHeight
        while (pixels / (options.inSampleSize.coerceAtLeast(1).let { it * it }) > MAX_PHOTO * 2) {
            options.inSampleSize = options.inSampleSize.coerceAtLeast(1) * 2
        }
        val decoded = open().use { BitmapFactory.decodeStream(it, null, options) }
            ?: throw IOException("Foto non leggibile")
        val exif = open().use { ExifInterface(it) }
        val scale = sqrt(MAX_PHOTO.toDouble() / (decoded.width.toLong() * decoded.height))
            .coerceAtMost(1.0).toFloat()
        val matrix = Matrix().apply {
            postScale(scale, scale)
            if (exif.isFlipped) postScale(-1f, 1f)
            postRotate(exif.rotationDegrees.toFloat())
        }
        return trasforma(decoded, matrix)
    }

    fun scriviOriginale(photo: Bitmap, file: File) {
        file.parentFile!!.mkdirs()
        FileOutputStream(file).use {
            if (!photo.compress(Bitmap.CompressFormat.JPEG, 92, it)) throw IOException("Foto non salvata")
            it.fd.sync()
        }
    }

    fun scriviAnteprima(original: File, page: PaginaScansione, color: Colore, file: File) {
        val mat = pagina(original, page, color, PREVIEW_PIXELS)
        val bitmap = try {
            mat.bitmap()
        } finally {
            mat.release()
        }
        val temporary = File(file.path + ".tmp")
        FileOutputStream(temporary).use { bitmap.compress(Bitmap.CompressFormat.JPEG, 80, it) }
        bitmap.recycle()
        if (!temporary.renameTo(file)) throw IOException("Anteprima non salvata")
    }

    /** La pagina finale per il PDF; con [jpeg] sempre in JPEG, anche in bianco e nero. */
    fun esporta(original: File, page: PaginaScansione, color: Colore, jpeg: Boolean): ImmaginePagina {
        val mono = color == Colore.BIANCO_NERO
        val mat = pagina(original, page, color, if (mono) MONO_PIXELS else COLOR_PIXELS)
        try {
            val width = mat.cols()
            val height = mat.rows()
            if (mono && !jpeg) {
                val bytes = CcittG4.comprimi(width, height) { y, row -> mat.get(y, 0, row) }
                return ImmaginePagina(bytes, width, height, true)
            }
            val bitmap = mat.bitmap()
            val out = ByteArrayOutputStream(1 shl 19)
            val ok = bitmap.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, out)
            bitmap.recycle()
            if (!ok) throw IOException("Pagina non compressa")
            return ImmaginePagina(out.toByteArray(), width, height, false)
        } finally {
            mat.release()
        }
    }

    private fun pagina(original: File, page: PaginaScansione, color: Colore, pixels: Long): Mat {
        val photo = BitmapFactory.decodeFile(original.path) ?: throw IOException("Foto non leggibile")
        val rgba = Mat()
        Utils.bitmapToMat(photo, rgba)
        photo.recycle()
        val bgr = Mat()
        Imgproc.cvtColor(rgba, bgr, Imgproc.COLOR_RGBA2BGR)
        rgba.release()
        try {
            val quad = page.quad.scaledTo(1, 1, bgr.cols(), bgr.rows())
            val mode = when (color) {
                Colore.COLORE -> ColorMode.COLOR
                Colore.GRIGI -> ColorMode.GRAYSCALE
                Colore.BIANCO_NERO -> ColorMode.BLACK_AND_WHITE
            }
            val optics = page.focale?.let { OpticalMeasures(CameraIntrinsics(it, 1f), null) }
            return extractDocument(bgr, quad, page.rotazione, mode, ColorMode.COLOR, pixels, optics)
        } finally {
            bgr.release()
        }
    }

    private fun Mat.bitmap(): Bitmap {
        val rgba = Mat()
        Imgproc.cvtColor(
            this, rgba, if (channels() == 1) Imgproc.COLOR_GRAY2RGBA else Imgproc.COLOR_BGR2RGBA
        )
        val bitmap = Bitmap.createBitmap(cols(), rows(), Bitmap.Config.ARGB_8888)
        Utils.matToBitmap(rgba, bitmap)
        rgba.release()
        return bitmap
    }

    companion object {
        /** Circa 250 punti per pollice su un A4 inquadrato bene, con 32 MB di memoria. */
        const val MAX_PHOTO = 8_000_000L
        private const val PREVIEW_PIXELS = 1_200_000L
        const val COLOR_PIXELS = 3_000_000L
        const val MONO_PIXELS = 6_000_000L
        private const val JPEG_QUALITY = 75

        /**
         * Android 8 per il runtime del modello. Sui telefoni x86 a 32 bit le librerie non ci sono.
         */
        val disponibile: Boolean
            get() = Build.VERSION.SDK_INT >= 26 && Build.SUPPORTED_ABIS.first() != "x86"

        fun trasforma(bitmap: Bitmap, matrix: Matrix): Bitmap {
            if (matrix.isIdentity) return bitmap
            val result = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
            if (result !== bitmap) bitmap.recycle()
            return result
        }

        /** Legge un'immagine riducendola: il lato lungo resta almeno [side] punti, se li aveva. */
        fun leggi(file: File, side: Int): Bitmap? {
            val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.path, options)
            options.inJustDecodeBounds = false
            options.inSampleSize = 1
            while (max(options.outWidth, options.outHeight) / (options.inSampleSize * 2) >= side) {
                options.inSampleSize *= 2
            }
            return BitmapFactory.decodeFile(file.path, options)
        }
    }
}
