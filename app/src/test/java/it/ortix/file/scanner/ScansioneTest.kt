package it.ortix.file.scanner

import org.fairscan.imageprocessing.Point
import org.fairscan.imageprocessing.Quad
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.util.Calendar

/** Nomi, pagine provvisorie e salvataggi interrotti. */
class ScansioneTest {
    @get:Rule val folder = TemporaryFolder()

    private val privata by lazy { File(folder.root, "privata") }
    private val scelta by lazy { File(folder.root, "scelta").apply { mkdir() } }
    private val archivio by lazy { ArchivioScansione(privata) }

    private fun pagina(id: String) = PaginaScansione(
        id, Quad(Point(.1, .2), Point(.9, .15), Point(.95, .8), Point(.05, .85)), true, 90, 1.25f
    )

    private fun sessione(pages: Int): Sessione {
        val session = Sessione(scelta.path, List(pages) { pagina("p$it") }, Colore.GRIGI, Formato.PDF, "Bolletta")
        privata.mkdirs()
        session.pagine.forEach {
            archivio.originale(it).writeText("foto")
            archivio.anteprima(it, session.colore).writeText("anteprima")
        }
        archivio.salva(session)
        return session
    }

    private fun nomi() = scelta.list()!!.sorted()

    // Nomi

    @Test fun nomeConDataEOra() {
        val date = Calendar.getInstance().apply { set(2026, 11, 6, 9, 5, 0) }.time
        assertEquals("Scansione 2026-12-06 09.05", NomeScansione.proposto("Scansione", date))
        assertNull(NomeScansione.errore(NomeScansione.proposto("Scansione", date)))
    }

    @Test fun nomiNonValidi() {
        assertEquals(NomeScansione.Errore.VUOTO, NomeScansione.errore("  "))
        assertEquals(NomeScansione.Errore.CARATTERI, NomeScansione.errore("../fuori"))
        assertEquals(NomeScansione.Errore.CARATTERI, NomeScansione.errore("a:b"))
        assertEquals(NomeScansione.Errore.CARATTERI, NomeScansione.errore("a\nb"))
        assertEquals(NomeScansione.Errore.NASCOSTO, NomeScansione.errore(".syncthing.x"))
        assertEquals(NomeScansione.Errore.LUNGO, NomeScansione.errore("è".repeat(120)))
        assertNull(NomeScansione.errore("Ricevuta n. 12 è pagata"))
    }

    @Test fun estensioneScrittaAMano() {
        assertEquals("a", NomeScansione.pulito(" a.PDF ", Formato.PDF))
        assertEquals("a.jpg", NomeScansione.pulito("a.jpg", Formato.PDF))
        assertEquals("a", NomeScansione.pulito("a.jpeg", Formato.JPEG))
        assertEquals("", NomeScansione.pulito("...", Formato.PDF))
    }

    @Test fun nomiOccupatiEPiuPagine() {
        File(scelta, "a.pdf").createNewFile()
        File(scelta, "a (2).pdf").createNewFile()
        assertEquals(3 to listOf("a (3).pdf"), NomeScansione.liberi(scelta, "a", Formato.PDF, 4))
        assertEquals(listOf("a.jpg"), NomeScansione.file("a", Formato.JPEG, 1, 1))
        val many = NomeScansione.file("a", Formato.JPEG, 12, 1)
        assertEquals("a-01.jpg", many.first())
        assertEquals("a-12.jpg", many.last())
        // Basta un nome occupato perché tutto il gruppo cambi numero.
        File(scelta, "a-07.jpg").createNewFile()
        assertEquals("a (2)-01.jpg", NomeScansione.liberi(scelta, "a", Formato.JPEG, 12).second.first())
    }

    // Sessione e provvisori

    @Test fun ripresaDopoLaChiusura() {
        val session = sessione(3)
        assertEquals(session, ArchivioScansione(privata).carica().sessione)
    }

    @Test fun residuiTolti() {
        val session = sessione(2)
        File(privata, "orfana.jpg").writeText("foto non elencata")
        File(privata, "scansione.json.tmp").writeText("{")
        archivio.anteprima(session.pagine[0], Colore.COLORE).writeText("vecchia")
        archivio.carica()
        assertEquals(
            (session.pagine.flatMap {
                listOf(archivio.originale(it).name, archivio.anteprima(it, Colore.GRIGI).name)
            } + "scansione.json").sorted(),
            privata.list()!!.sorted()
        )
    }

    @Test fun fotoMancanteOElencoRovinato() {
        val session = sessione(2)
        archivio.originale(session.pagine[0]).delete()
        assertEquals(listOf(session.pagine[1]), archivio.carica().sessione.pagine)
        File(privata, "scansione.json").writeText("{rotto")
        assertEquals(Sessione(), archivio.carica().sessione)
        assertFalse(privata.exists())
    }

    @Test fun scartoNonLasciaNiente() {
        sessione(3)
        archivio.svuota()
        assertFalse(privata.exists())
    }

    // Salvataggio

    private fun salva(session: Sessione, format: Formato = Formato.PDF, write: (Int) -> String = { "contenuto $it" }) =
        Salvataggio.salva(scelta, session.nome!!, format, session.pagine.size, {
            archivio.salva(session.copy(salvataggio = it))
        }) { index, out -> out.write(write(index).toByteArray()) }

    @Test fun salvataggioNonSovrascrive() {
        val session = sessione(2)
        File(scelta, "Bolletta.pdf").writeText("documento di altri")
        assertEquals(listOf(File(scelta, "Bolletta (2).pdf")), salva(session))
        assertEquals("documento di altri", File(scelta, "Bolletta.pdf").readText())
        assertEquals("contenuto 0", File(scelta, "Bolletta (2).pdf").readText())
        assertEquals(listOf("Bolletta (2).pdf", "Bolletta.pdf"), nomi())
    }

    @Test fun nomeOccupatoAllUltimoMomento() {
        val session = sessione(3)
        // Un altro programma crea lo stesso nome tra il controllo e la prenotazione.
        val saved = Salvataggio.salva(scelta, "Bolletta", Formato.JPEG, 3, {
            if (it.definitivi.firstOrNull()?.endsWith("Bolletta-1.jpg") == true) {
                File(scelta, "Bolletta-2.jpg").writeText("di altri")
            }
        }) { index, out -> out.write(index) }
        assertEquals("Bolletta (2)-1.jpg", saved.first().name)
        assertEquals("di altri", File(scelta, "Bolletta-2.jpg").readText())
        assertEquals(4, nomi().size)
        assertEquals(3, session.pagine.size)
    }

    @Test fun duranteLaScritturaSoloTemporaneiIgnorati() {
        val session = sessione(1)
        salva(session) {
            assertTrue(nomi().toString(), nomi().single().startsWith(".syncthing.ortixfile-"))
            "x"
        }
        assertEquals(listOf("Bolletta.pdf"), nomi())
    }

    @Test fun erroreAMetaNonLasciaResidui() {
        val session = sessione(3)
        try {
            salva(session, Formato.JPEG) { if (it == 1) throw IOException("spazio esaurito") else "x" }
            fail()
        } catch (e: IOException) {
            assertEquals("spazio esaurito", e.message)
        }
        assertEquals(emptyList<String>(), nomi())
        assertEquals(session, archivio.carica().sessione)
    }

    /** Ferma tutto com'è in un certo istante, come farebbe la chiusura forzata. */
    private fun interrompi(session: Sessione, note: SalvataggioInCorso) =
        archivio.salva(session.copy(salvataggio = note))

    @Test fun interruzioneMentreScrive() {
        val session = sessione(2)
        val temporary = File(scelta, ".syncthing.ortixfile-1.tmp").apply { writeText("a me") }
        interrompi(session, SalvataggioInCorso(listOf(temporary.path)))
        val resumed = archivio.carica()
        assertEquals(session, resumed.sessione)
        assertTrue(resumed.salvati.isEmpty())
        assertEquals(emptyList<String>(), nomi())
    }

    @Test fun interruzioneDopoLaPrenotazione() {
        val session = sessione(2)
        val temporary = File(scelta, ".syncthing.ortixfile-1.tmp").apply { writeText("completo") }
        val target = File(scelta, "Bolletta.pdf").apply { createNewFile() }
        interrompi(session, SalvataggioInCorso(listOf(temporary.path), listOf(target.path), listOf(8)))
        assertEquals(listOf(target), archivio.carica().salvati)
        assertEquals("completo", target.readText())
        assertEquals(listOf("Bolletta.pdf"), nomi())
        assertFalse(privata.exists())
    }

    @Test fun interruzioneTraUnFileELAltro() {
        val session = sessione(2)
        val first = File(scelta, "Bolletta-1.jpg").apply { writeText("uno") }
        val second = File(scelta, "Bolletta-2.jpg").apply { createNewFile() }
        val temporary = File(scelta, ".syncthing.ortixfile-2.tmp").apply { writeText("due!") }
        interrompi(
            session, SalvataggioInCorso(
                listOf(File(scelta, ".syncthing.ortixfile-1.tmp").path, temporary.path),
                listOf(first.path, second.path), listOf(3, 4)
            )
        )
        assertEquals(listOf(first, second), archivio.carica().salvati)
        assertEquals("uno" to "due!", first.readText() to second.readText())
        assertEquals(2, nomi().size)
    }

    @Test fun interruzioneDopoIlSalvataggio() {
        val session = sessione(2)
        val saved = salva(session)
        // L'elenco delle pagine non è stato ancora svuotato: non deve nascere un doppione.
        assertEquals(saved, archivio.carica().salvati)
        assertEquals(listOf("Bolletta.pdf"), nomi())
        assertFalse(privata.exists())
    }

    @Test fun ripresaNonToccaUnFileDiAltri() {
        val session = sessione(1)
        val temporary = File(scelta, ".syncthing.ortixfile-1.tmp").apply { writeText("mio") }
        val target = File(scelta, "Bolletta.pdf").apply { writeText("scritto da un altro") }
        interrompi(session, SalvataggioInCorso(listOf(temporary.path), listOf(target.path), listOf(3)))
        val resumed = archivio.carica()
        assertTrue(resumed.salvati.isEmpty())
        assertEquals(session, resumed.sessione)
        assertEquals("scritto da un altro", target.readText())
        assertEquals(listOf("Bolletta.pdf"), nomi())
    }
}
