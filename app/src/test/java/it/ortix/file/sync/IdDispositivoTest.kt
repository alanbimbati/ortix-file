package it.ortix.file.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class IdDispositivoTest {
    private val id = "2EENFYQ-7NVDGTB-UNFY7BJ-ABGFHDP-WP37GGG-FNVRUOQ-R4NLJH4-235LCAG"

    @Test fun riconosceIlCodiceComunqueScritto() {
        assertEquals(id, IdDispositivo.find(id))
        assertEquals(id, IdDispositivo.find("  ${id.lowercase()}\n"))
        assertEquals(id, IdDispositivo.find(id.replace("-", "")))
        assertEquals(id, IdDispositivo.find(id.replace("-", " ")))
        assertEquals(id, IdDispositivo.find("npub1abcdef:$id"))
    }

    @Test fun rifiutaCodiciSbagliati() {
        assertNull(IdDispositivo.find("3" + id.drop(1)))
        assertNull(IdDispositivo.find(id.dropLast(1)))
        assertNull(IdDispositivo.find("https://esempio.it/pagina"))
        assertNull(IdDispositivo.find(""))
    }

    /** Lo stesso che dice `syncthing device-id` per quel certificato. */
    @Test fun ricavaIlCodiceDalCertificato() {
        assertEquals(id, IdDispositivo.fromCertificate(javaClass.getResource("/motore/cert.pem")!!.readBytes()))
        assertNull(IdDispositivo.fromCertificate("non è un certificato".toByteArray()))
    }
}
