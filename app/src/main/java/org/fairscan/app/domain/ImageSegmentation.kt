/*
 * Copyright 2025-2026 The FairScan authors
 *
 * This program is free software: you can redistribute it and/or modify it
 * under the terms of the GNU General Public License as published by the Free
 * Software Foundation, either version 3 of the License, or (at your option)
 * any later version.
 * This program is distributed in the hope that it will be useful, but WITHOUT
 * ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or
 * FITNESS FOR A PARTICULAR PURPOSE. See the GNU General Public License for
 * more details.
 * You should have received a copy of the GNU General Public License along with
 * this program. If not, see <https://www.gnu.org/licenses/>.
 *
 * Modificato per Ortix File, dicembre 2026: senza la libreria di supporto di LiteRT, con riduzione graduale delle foto grandi.
 */
package org.fairscan.app.domain

import android.content.Context
import android.graphics.Bitmap
import org.fairscan.imageprocessing.Mask
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.tensorflow.lite.Interpreter
import java.nio.ByteBuffer
import java.nio.ByteOrder

class ImageSegmentationService(context: Context) {
    private val interpreter: Interpreter
    private val width: Int
    private val height: Int
    private val input: ByteBuffer
    private val output: ByteBuffer

    init {
        val bytes = context.assets.open(MODEL).use { it.readBytes() }
        val model = ByteBuffer.allocateDirect(bytes.size).order(ByteOrder.nativeOrder())
        model.put(bytes).rewind()
        interpreter = Interpreter(model, Interpreter.Options().apply { numThreads = 2 })
        val (_, h, w, _) = interpreter.getOutputTensor(0).shape()
        height = h
        width = w
        input = ByteBuffer.allocateDirect(4 * 3 * h * w).order(ByteOrder.nativeOrder())
        output = ByteBuffer.allocateDirect(4 * h * w).order(ByteOrder.nativeOrder())
    }

    @Synchronized
    fun segment(bitmap: Bitmap): Segmentation {
        val scaled = shrink(bitmap)
        val pixels = IntArray(width * height)
        scaled.getPixels(pixels, 0, width, 0, 0, width, height)
        if (scaled !== bitmap) scaled.recycle()
        input.rewind()
        for (pixel in pixels) {
            // ImageNet normalization
            input.putFloat(((pixel shr 16 and 0xFF) - 123.675f) / 58.395f)
            input.putFloat(((pixel shr 8 and 0xFF) - 116.28f) / 57.12f)
            input.putFloat(((pixel and 0xFF) - 103.53f) / 57.375f)
        }
        input.rewind()
        output.rewind()
        interpreter.run(input, output)
        output.rewind()
        val probmap = FloatArray(width * height)
        output.asFloatBuffer().get(probmap)
        return Segmentation(probmap, width, height)
    }

    /** Dimezza finché serve: un solo salto da una foto grande salterebbe quasi tutti i pixel. */
    private fun shrink(bitmap: Bitmap): Bitmap {
        var current = bitmap
        while (current.width >= width * 4 && current.height >= height * 4) {
            val half = Bitmap.createScaledBitmap(current, current.width / 2, current.height / 2, true)
            if (current !== bitmap) current.recycle()
            current = half
        }
        val result = Bitmap.createScaledBitmap(current, width, height, true)
        if (current !== bitmap && current !== result) current.recycle()
        return result
    }

    class Segmentation(
        private val probmap: FloatArray,
        override val width: Int,
        override val height: Int
    ) : Mask {
        override fun toMat(): Mat {
            val threshold = 0.5f

            val mask = Mat(height, width, CvType.CV_8UC1)
            val data = ByteArray(width * height)

            for (i in probmap.indices) {
                data[i] = if (probmap[i] >= threshold) 255.toByte() else 0.toByte()
            }

            mask.put(0, 0, data)
            return mask
        }
    }

    private companion object {
        const val MODEL = "fairscan-segmentation-model.bin"
    }
}
