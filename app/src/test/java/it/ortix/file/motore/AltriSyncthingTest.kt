package it.ortix.file.motore

import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Ortix 0.9.1: un'altra app Syncthing non ferma più il motore, tranne quando ha la stessa identità. */
class AltriSyncthingTest {
    private val sveglia = AltriSyncthing.Altra("com.github.catfriend1.syncthingfork", "Syncthing-Fork", true)
    private val ferma = sveglia.copy(sveglia = false)

    @Test
    fun unAltraAppSvegliaNonFermaIlMotore() {
        // Fino alla 0.9.0 bastava questo a spegnerlo e a chiedere l'«Arresto forzato» dell'altra app.
        assertNull(AltriSyncthing.doppione(importato = false, altre = listOf(sveglia), risponde = false))
        assertNull(AltriSyncthing.doppione(importato = false, altre = listOf(sveglia), risponde = true))
        assertNull(AltriSyncthing.doppione(importato = false, altre = emptyList(), risponde = true))
    }

    @Test
    fun siFermaSoloConLaStessaIdentitaDueVolte() {
        val reason = AltriSyncthing.doppione(importato = true, altre = listOf(sveglia), risponde = false)
        assertNotNull(reason)
        assertTrue("Disinstallala" in reason!!)
        // Non si chiede più di aprirla né di fermarla a mano.
        assertFalse("Arresto forzato" in reason)
        assertFalse("Apri" in reason)
        assertNotNull(AltriSyncthing.doppione(importato = true, altre = emptyList(), risponde = true))
    }

    @Test
    fun importataMaFermaOToltaIlMotoreVa() {
        assertNull(AltriSyncthing.doppione(importato = true, altre = listOf(ferma), risponde = false))
        assertNull(AltriSyncthing.doppione(importato = true, altre = emptyList(), risponde = false))
    }

    @Test
    fun avvisoSoloSeUnAltraAppEInstallata() {
        assertNull(AltriSyncthing.avviso(emptyList()))
        val text = AltriSyncthing.avviso(listOf(ferma))!!
        assertTrue("Syncthing-Fork" in text)
        assertTrue("disinstallala" in text)
        assertFalse("Apri" in text)
    }

    @Test
    fun senzaSceltaLaSincronizzazioneEAccesa() {
        assertTrue(ImpostazioniMotore.accesaSenzaScelta(collegataFuori = false))
        // Chi aveva collegato un'altra app con la chiave resta com'è finché non passa a Ortix.
        assertFalse(ImpostazioniMotore.accesaSenzaScelta(collegataFuori = true))
    }

    @Test fun ilMotoreAccesoDaSoloRestaAccesoDopoUnRiavvio() {
        // 0.9.1: l'indirizzo che il motore interno salva alla prima accensione lo faceva sembrare «un'altra app».
        assertFalse(ImpostazioniMotore.collegataFuori(false, "https://127.0.0.1:8385", 8385))
        assertFalse(ImpostazioniMotore.collegataFuori(false, null, null))
        // Un'altra app collegata con la sua chiave resta com'è; chi ha scelto ha già deciso.
        assertTrue(ImpostazioniMotore.collegataFuori(false, "http://127.0.0.1:8384", 8385))
        assertTrue(ImpostazioniMotore.collegataFuori(false, "http://127.0.0.1:8384", null))
        assertFalse(ImpostazioniMotore.collegataFuori(true, "http://127.0.0.1:8384", 8385))
    }
}
