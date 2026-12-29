package it.ortix.file.motore

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GuardiaTest {
    // Il permesso ai file.

    @Test
    fun senzaPermessoAiFileIlMotoreAspetta() {
        // Anche con tutte le altre condizioni a posto: girando vedrebbe le cartelle vuote.
        val pronto = Situazione(rete = true, wifi = true, inCarica = true, risparmio = false)
        assertEquals("Aspetta il permesso ai file: apri Ortix.", motivoAttesa(Regole(), pronto, accessoAiFile = false))
        assertNull(motivoAttesa(Regole(), pronto, accessoAiFile = true))
    }

    @Test
    fun riconosceIlPermessoNegatoDiSyncthing() {
        assertTrue(Guardia.negato("open /storage/emulated/10/Ortix/Note/.stfolder: permission denied"))
        assertTrue(Guardia.negato("Permission Denied"))
        assertFalse(Guardia.negato("folder marker missing"))
        assertFalse(Guardia.negato(null))
    }

    // Voluta accesa ma ferma: la seconda via e la riga nella pagina di stato.

    @Test
    fun volutaAccesaSenzaServizioVaRiaccesa() {
        // Dopo un aggiornamento su un telefono che non avvisa l'app: processo nuovo, nessun servizio.
        assertTrue(Guardia.fermoMaVoluto(attivo = true, servizioVivo = false, fase = Fase.SPENTO))
        assertTrue(Guardia.fermoMaVoluto(attivo = true, servizioVivo = true, fase = Fase.SPENTO))
        assertTrue(Guardia.fermoMaVoluto(attivo = true, servizioVivo = false, fase = Fase.ACCESO))
    }

    @Test
    fun spentaPerSceltaRestaSpenta() {
        for (fase in Fase.entries) {
            assertFalse(Guardia.fermoMaVoluto(attivo = false, servizioVivo = false, fase = fase))
            assertFalse(Guardia.fermoMaVoluto(attivo = false, servizioVivo = true, fase = fase))
        }
    }

    @Test
    fun inAttesaDelleCondizioniNonÈFerma() {
        // Senza Wi-Fi o senza carica il servizio c'è e aspetta: le scelte di chi usa l'app restano.
        for (fase in listOf(Fase.ATTESA, Fase.BLOCCATO, Fase.AVVIO, Fase.ACCESO, Fase.ERRORE)) {
            assertFalse(Guardia.fermoMaVoluto(attivo = true, servizioVivo = true, fase = fase))
        }
    }
}
