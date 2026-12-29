package it.ortix.file.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ConfrontoTest {
    private fun advise(current: String, other: String, same: Boolean = current == other) =
        Confronto.consiglia(true, same, Confronto.righe(current, other), 1, 2).scelta

    @Test fun mostraSoloLeRigheDiverse() {
        val lines = Confronto.righe("a\nb\nc", "a\nx\nc\nd")!!
        assertEquals("a", lines.filter { it.segno == ' ' }.first().testo)
        assertEquals(listOf("b"), lines.filter { it.segno == '-' }.map { it.testo })
        assertEquals(listOf("x", "d"), lines.filter { it.segno == '+' }.map { it.testo })
    }

    @Test fun nonConsigliaMaiDiPerdereRighe() {
        assertEquals(Scelta.ATTUALE, advise("uno\ndue", "uno\ndue"))
        assertEquals(Scelta.ALTRA, advise("uno\ndue", "uno\ndue\ntre"))
        assertEquals(Scelta.ATTUALE, advise("uno\ndue\ntre", "uno\ntre"))
        assertEquals(Scelta.ENTRAMBE, advise("uno\ndue", "uno\ntre"))
        // Stesse righe in ordine diverso: non è chiaro quale sia giusta.
        assertEquals(Scelta.ENTRAMBE, advise("uno\ndue", "due\nuno"))
    }

    @Test fun senzaTestoValeLaPiuRecente() {
        assertEquals(Scelta.ALTRA, Confronto.consiglia(true, false, null, 1, 2).scelta)
        assertEquals(Scelta.ATTUALE, Confronto.consiglia(true, false, null, 2, 1).scelta)
        assertEquals(Scelta.ALTRA, Confronto.consiglia(false, false, null, 9, 1).scelta)
    }

    @Test fun iFileNonDiTestoNonSiConfrontano() {
        assertNull(Confronto.testo(byteArrayOf(1, 0, 2)))
        assertNull(Confronto.testo(byteArrayOf(0xC3.toByte(), 0x28)))
        assertEquals("perché", Confronto.testo("perché".toByteArray()))
        assertNull(Confronto.righe("a\n".repeat(3_000), "b"))
    }
}
