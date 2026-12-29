package it.ortix.file.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class PercorsiTest {
    @Test
    fun utentePrincipale() = assertEquals("Ortix/Note", breve("/storage/emulated/0/Ortix/Note"))

    @Test
    fun secondoUtente() {
        assertEquals("Ortix/Note", breve("/storage/emulated/10/Ortix/Note"))
        assertEquals("DCIM", breve("/storage/emulated/150/DCIM"))
    }

    @Test
    fun altroveRestaIntero() {
        assertEquals("/storage/1A2B-3C4D/Foto", breve("/storage/1A2B-3C4D/Foto"))
        assertEquals("/storage/emulated/Ortix", breve("/storage/emulated/Ortix"))
        assertEquals("/data/storage/emulated/0/x", breve("/data/storage/emulated/0/x"))
    }

    @Test
    fun laRadiceDaSolaNonSparisce() = assertEquals("/storage/emulated/10", breve("/storage/emulated/10"))
}
