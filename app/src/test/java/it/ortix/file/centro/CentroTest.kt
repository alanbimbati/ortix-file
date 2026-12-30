package it.ortix.file.centro

import it.ortix.centro.CentroOrtix.Codici
import it.ortix.file.sync.SyncState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.FileNotFoundException
import java.nio.file.Files

class CentroTest {
    @get:Rule val temporary = TemporaryFolder()

    private val apps = AppOrtix.leggi(File("src/main/assets/app_ortix.json").readText())
    private val note = apps.first { it.pacchetto == "it.ortix.note" }

    private fun recognize(packageName: String?, callers: List<String>, print: String?) =
        Firme.riconosci(apps, packageName, callers) { print }

    // Firme

    @Test fun nonCollegataHaUnaSpiegazioneVera() {
        // Le app mostrano già «Non collegata» come titolo: la frase non lo deve ripetere (0.9.1).
        val text = Centro.spiegazione(SyncState.OUTSIDE, false, "Non collegata")
        assertNotEquals("Non collegata", text)
        assertTrue("condividila in Ortix" in text)
        assertEquals("Contiene cartelle collegate", Centro.spiegazione(SyncState.OUTSIDE, true, "Contiene cartelle collegate"))
        assertEquals("In sincronizzazione", Centro.spiegazione(SyncState.IN_PROGRESS, false, "In sincronizzazione"))
    }

    @Test fun lelencoEValido() {
        assertEquals(apps.size, apps.map { it.pacchetto }.toSet().size)
        // Ogni app ha una chiave sua: due impronte uguali sarebbero un errore di copiatura.
        assertEquals(apps.size, apps.flatMap { it.impronte }.toSet().size)
        assertTrue(apps.flatMap { it.impronte }.all { Regex("[0-9a-f]{64}").matches(it) })
        val folders = apps.map { it.cartella }.filter { it.isNotEmpty() }
        assertEquals(folders.size, folders.toSet().size)
        assertTrue(apps.none { "casa" in it.nome.lowercase() || it.pacchetto == "app.nsync" })
    }

    @Test fun leAppNonOrtixRestanoRiconosciuteMaNonSiPropongono() {
        val fuori = setOf("com.craftanything.cronached20", "it.orologiopraga.app")
        assertEquals(fuori, apps.filterNot { it.proposta }.map { it.pacchetto }.toSet())
        assertTrue(apps.any { it.pacchetto == "it.ortix.mappe" && it.proposta })
        // Senza cartella non compaiono; con una cartella già assegnata restano, per non perdere niente.
        assertTrue(AppOrtix.conCartella(apps) { false }.none { it.pacchetto in fuori })
        val assegnate = AppOrtix.conCartella(apps) { it == "com.craftanything.cronached20" }.map { it.pacchetto }
        assertTrue("com.craftanything.cronached20" in assegnate && "it.orologiopraga.app" !in assegnate)
        val cronache = apps.first { it.pacchetto == "com.craftanything.cronached20" }
        assertEquals(cronache, recognize(cronache.pacchetto, listOf(cronache.pacchetto), cronache.impronte.single()))
    }

    /** La lista della spesa: la cartella è di Voce, Bilancio ne vede lo stato; le finanze restano di Bilancio. */
    @Test fun laSpesaÈInComuneFraBilancioEVoce() {
        val voce = apps.single { it.pacchetto == "it.ortix.voce" }
        val bilancio = apps.single { it.pacchetto == "casa.bilancio.app" }
        assertEquals("Ortix Voce", voce.nome)
        assertEquals("Ortix/Spesa", Centro.relativa(voce.cartella))
        assertTrue(voce.proposta)
        assertEquals(voce, recognize(voce.pacchetto, listOf(voce.pacchetto), voce.impronte.single()))
        // Solo le coppie dichiarate, e ogni nome è la cartella di un'altra app.
        assertEquals(listOf(bilancio), apps.filter { it.comuni.isNotEmpty() })
        assertEquals(setOf("Spesa"), bilancio.comuni)
        assertTrue(apps.all { app -> app.comuni.all { name -> apps.any { it.cartella == name && it != app } } })

        val memory = "/storage/emulated/0"
        val finances = mapOf(bilancio.pacchetto to "$memory/Ortix/Bilancio")
        val folders = finances.mapValues { listOf(it.value) }
        // Finché Voce non ha scelto altro vale la cartella proposta, che è anche quella di Bilancio 1.17.1.
        assertEquals(listOf("$memory/Ortix/Spesa"), AppOrtix.comuni(bilancio, apps, folders, memory))
        // Poi anche quella che Voce ha avuto o ha fatto condividere.
        val chosen = folders + (voce.pacchetto to listOf("$memory/Documents/Spesa Ortix"))
        val common = AppOrtix.comuni(bilancio, apps, chosen, memory)
        assertEquals(listOf("$memory/Documents/Spesa Ortix", "$memory/Ortix/Spesa"), common)
        assertTrue(Album.visibile("$memory/Documents/Spesa Ortix", common))
        assertFalse(Album.visibile("$memory/Ortix/Note", common))
        assertFalse(Album.visibile("$memory/Ortix/Bilancio", AppOrtix.comuni(voce, apps, chosen, memory)))
        // Non vale al contrario, né per le altre app.
        assertTrue(AppOrtix.comuni(voce, apps, chosen, memory).isEmpty())
        assertTrue(AppOrtix.comuni(note, apps, chosen, memory).isEmpty())
        // Voce non prende le finanze, né una cartella dentro o attorno.
        for (path in listOf("$memory/Ortix/Bilancio", "$memory/Ortix/Bilancio/Spesa", "$memory/Ortix")) {
            assertEquals(bilancio.pacchetto, occupata(path, voce.pacchetto, finances))
        }
        assertNull(occupata("$memory/Ortix/Spesa", voce.pacchetto, finances))
    }

    /** VelociTrack è diventata Ortix Moto: stesso pacchetto e stessa firma, di nuovo proposta, cartella Ortix/Moto. */
    @Test fun velociTrackDiventaOrtixMoto() {
        val moto = apps.single { it.pacchetto == "com.velocitrack.app" }
        assertEquals("Ortix Moto", moto.nome)
        assertEquals("Moto", moto.cartella)
        assertTrue(moto.proposta)
        assertEquals(setOf("1518d6a770bd4414783054aa29794559351c022815922c09e27cd012bb680bb7"), moto.impronte)
        assertTrue(moto in AppOrtix.conCartella(apps) { false })
        assertEquals("Ortix/Moto", Centro.relativa(moto.cartella))
        assertEquals(moto, recognize(moto.pacchetto, listOf(moto.pacchetto), moto.impronte.single()))
        assertTrue(apps.none { "velocitrack" in it.nome.lowercase() || it.cartella == "VelociTrack" })
    }

    @Test fun passaSoloChiHaPacchettoEFirmaGiusti() {
        val print = note.impronte.single()
        val other = apps.first { it.pacchetto == "it.ortix.foto" }.impronte.single()
        assertEquals(note, recognize("it.ortix.note", listOf("it.ortix.note"), print))
        // Stesso pacchetto, firma di qualcun altro: anche se è quella di un'altra app Ortix.
        assertNull(recognize("it.ortix.note", listOf("it.ortix.note"), "00".repeat(32)))
        assertNull(recognize("it.ortix.note", listOf("it.ortix.note"), other))
        assertNull(recognize("it.ortix.note", listOf("it.ortix.note"), null))
        // App estranea, o che si spaccia per un'altra nella chiamata.
        assertNull(recognize("com.estranea", listOf("com.estranea"), print))
        assertNull(recognize("it.ortix.note", listOf("com.estranea"), print))
        assertNull(recognize(null, listOf("it.ortix.note"), print))
    }

    // Cartelle

    @Test fun nonEsceDallaCartellaAssegnata() {
        val root = temporary.newFolder("Note")
        val outside = temporary.newFolder("Segreti")
        File(outside, "x.txt").writeText("x")
        assertEquals(root.canonicalFile, CartelleProvider.risolvi(root, ""))
        assertEquals(File(root.canonicalFile, "a/b.txt"), CartelleProvider.risolvi(root, "a/b.txt"))
        for (path in listOf("..", "../Segreti/x.txt", "a/../../Segreti", "../NoteFalse")) {
            assertThrows(path, FileNotFoundException::class.java) { CartelleProvider.risolvi(root, path) }
        }
        Files.createSymbolicLink(File(root, "link").toPath(), outside.toPath())
        assertThrows(FileNotFoundException::class.java) { CartelleProvider.risolvi(root, "link/x.txt") }
    }

    @Test fun vedeLeSovrapposizioni() {
        val known = listOf(CartellaNota("Fotocamera", "/s/DCIM/Camera"), CartellaNota("Documenti", "/s/Documents"))
        assertEquals(Sovrapposizione.Nessuna, Sovrapposizione.di("/s/Music", known))
        assertEquals(Sovrapposizione.Nessuna, Sovrapposizione.di("/s/Documents2", known))
        assertEquals(Sovrapposizione.Uguale(known[1]), Sovrapposizione.di("/s/documents/", known))
        assertEquals(Sovrapposizione.Dentro(known[1]), Sovrapposizione.di("/s/Documents/Ortix/Note", known))
        assertEquals(Sovrapposizione.Contiene(listOf(known[0])), Sovrapposizione.di("/s/DCIM", known))
    }

    @Test fun ogniTelefonoHaIdentificativiSuoi() {
        val id = Centro.nuovoId("Foto di là")
        assertTrue(id, Regex("fotodil-[a-z0-9]{5}-[a-z0-9]{5}").matches(id))
        assertNotEquals(id, Centro.nuovoId("Foto di là"))
        assertTrue(Centro.nuovoId("日本").startsWith("cartella-"))
    }

    /** «Aggiornata» esce solo quando Syncthing lo conferma adesso. */
    @Test fun soloLaConfermaDiAdessoValeAggiornata() {
        val updated = SyncState.entries.filter { Centro.codice(it) == Codici.AGGIORNATA }
        assertEquals(listOf(SyncState.COPIED, SyncState.FOLDER_ALIGNED), updated)
    }

    // ORTIX-102

    @Test fun unaCartellaGiaDiUnAltraAppSiRiconosce() {
        val assigned = mapOf("it.ortix.note" to "/s/Ortix/Note", "it.ortix.calendario" to "/s/Ortix/Calendario")
        assertNull(occupata("/s/Ortix/Note", "it.ortix.note", assigned))
        assertNull(occupata("/s/Ortix/Altro", "it.ortix.note", assigned))
        for (path in listOf("/s/ortix/calendario", "/s/Ortix/Calendario/sotto", "/s/Ortix")) {
            assertEquals("it.ortix.calendario", occupata(path, "it.ortix.note", assigned))
        }
    }

    @Test fun unAppProponeSoloCartelleNormali() {
        val roots = listOf("/storage/emulated/0")
        assertTrue(proponibile("/storage/emulated/0/Ortix/Note", roots))
        for (path in listOf(
            "/storage/emulated/0", "/storage/emulated/0/", "/storage/emulated/0/Android/data/x",
            "/storage/emulated/0/a/../Android", "/data/data/it.ortix.file", "/storage/emulated/0x/a", ""
        )) {
            assertTrue(path, !proponibile(path, roots))
        }
    }
}
