package it.ortix.file.scanner

/**
 * Compressione CCITT gruppo 4 (ITU-T T.6), quella dei fax: per testo in bianco e nero è senza
 * perdite e molto più piccola di un JPEG.
 */
object CcittG4 {
    private const val EOFB = "000000000001000000000001"
    private const val PASS = "0001"
    private const val HORIZONTAL = "001"
    /** Da -3 a +3: di quanto il cambio di colore si sposta rispetto alla riga sopra. */
    private val VERTICAL = arrayOf("0000010", "000010", "010", "1", "011", "000011", "0000011")

    private val WHITE = Tabella(
        "00110101 000111 0111 1000 1011 1100 1110 1111 10011 10100 00111 01000 001000 000011 " +
            "110100 110101 101010 101011 0100111 0001100 0001000 0010111 0000011 0000100 0101000 " +
            "0101011 0010011 0100100 0011000 00000010 00000011 00011010 00011011 00010010 " +
            "00010011 00010100 00010101 00010110 00010111 00101000 00101001 00101010 00101011 " +
            "00101100 00101101 00000100 00000101 00001010 00001011 01010010 01010011 01010100 " +
            "01010101 00100100 00100101 01011000 01011001 01011010 01011011 01001010 01001011 " +
            "00110010 00110011 00110100",
        "11011 10010 010111 0110111 00110110 00110111 01100100 01100101 01101000 01100111 " +
            "011001100 011001101 011010010 011010011 011010100 011010101 011010110 011010111 " +
            "011011000 011011001 011011010 011011011 010011000 010011001 010011010 011000 010011011"
    )
    private val BLACK = Tabella(
        "0000110111 010 11 10 011 0011 0010 00011 000101 000100 0000100 0000101 0000111 00000100 " +
            "00000111 000011000 0000010111 0000011000 0000001000 00001100111 00001101000 " +
            "00001101100 00000110111 00000101000 00000010111 00000011000 000011001010 " +
            "000011001011 000011001100 000011001101 000001101000 000001101001 000001101010 " +
            "000001101011 000011010010 000011010011 000011010100 000011010101 000011010110 " +
            "000011010111 000001101100 000001101101 000011011010 000011011011 000001010100 " +
            "000001010101 000001010110 000001010111 000001100100 000001100101 000001010010 " +
            "000001010011 000000100100 000000110111 000000111000 000000100111 000000101000 " +
            "000001011000 000001011001 000000101011 000000101100 000001011010 000001100110 " +
            "000001100111",
        "0000001111 000011001000 000011001001 000001011011 000000110011 000000110100 " +
            "000000110101 0000001101100 0000001101101 0000001001010 0000001001011 0000001001100 " +
            "0000001001101 0000001110010 0000001110011 0000001110100 0000001110101 0000001110110 " +
            "0000001110111 0000001010010 0000001010011 0000001010100 0000001010101 0000001011010 " +
            "0000001011011 0000001100100 0000001100101"
    )
    private const val EXTENDED =
        "00000001000 00000001100 00000001101 000000010010 000000010011 000000010100 000000010101 " +
            "000000010110 000000010111 000000011100 000000011101 000000011110 000000011111"

    private class Tabella(terminating: String, makeup: String) {
        private val terminating = terminating.split(" ")
        private val makeup = makeup.split(" ") + EXTENDED.split(" ")

        fun scrivi(out: Bit, run: Int) {
            var left = run
            while (left >= 64) {
                val step = minOf(left / 64, makeup.size)
                out.scrivi(makeup[step - 1])
                left -= step * 64
            }
            out.scrivi(terminating[left])
        }
    }

    private class Bit {
        private var bytes = ByteArray(1 shl 16)
        private var size = 0
        private var current = 0
        private var count = 0

        fun scrivi(code: String) {
            for (char in code) {
                current = current shl 1 or (char - '0')
                if (++count == 8) chiudiByte()
            }
        }

        private fun chiudiByte() {
            if (size == bytes.size) bytes = bytes.copyOf(size * 2)
            bytes[size++] = current.toByte()
            current = 0
            count = 0
        }

        fun fine(): ByteArray {
            while (count != 0) scrivi("0")
            return bytes.copyOf(size)
        }
    }

    /** [riga] riempie un vettore di [width] byte; un punto è nero se il suo byte è 0. */
    fun comprimi(width: Int, height: Int, riga: (y: Int, row: ByteArray) -> Unit): ByteArray {
        val out = Bit()
        val row = ByteArray(width)
        // Posizioni dei cambi di colore; quelle pari passano da bianco a nero.
        var above = IntArray(width + 4) { width }
        var changes = IntArray(width + 4)
        for (y in 0 until height) {
            riga(y, row)
            var count = 0
            var black = false
            for (x in 0 until width) {
                if ((row[x].toInt() == 0) != black) {
                    changes[count++] = x
                    black = !black
                }
            }
            changes.fill(width, count, minOf(count + 4, changes.size))
            codifica(out, width, above, changes)
            above = changes.also { changes = above }
        }
        out.scrivi(EOFB)
        return out.fine()
    }

    private fun codifica(out: Bit, width: Int, above: IntArray, changes: IntArray) {
        var a0 = -1
        var black = 0
        var a = 0
        var b = 0
        while (a0 < width) {
            val a1 = changes[a]
            // Il primo cambio della riga sopra dopo a0 e verso il colore opposto a quello attuale.
            if (b and 1 != black) b = if (b > 0) b - 1 else 1
            while (b >= 2 && above[b - 2] > a0) b -= 2
            while (above[b] <= a0 && above[b] < width) b += 2
            val b1 = above[b]
            val b2 = if (b1 == width) width else above[b + 1]
            if (b2 < a1) {
                out.scrivi(PASS)
                a0 = b2
                continue
            }
            val delta = a1 - b1
            if (delta in -3..3) {
                out.scrivi(VERTICAL[delta + 3])
                a0 = a1
                a++
                black = black xor 1
            } else {
                val a2 = if (a1 == width) width else changes[a + 1]
                val first = a1 - maxOf(a0, 0)
                out.scrivi(HORIZONTAL)
                (if (black == 0) WHITE else BLACK).scrivi(out, first)
                (if (black == 0) BLACK else WHITE).scrivi(out, a2 - a1)
                a0 = a2
                a += 2
            }
        }
    }
}
