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

    // 0.9.2: cartelle predefinite, offerte riconosciute, sola ricezione, spostamento

    private fun app(packageName: String) = apps.first { it.pacchetto == packageName }

    @Test fun passwordHaLaSuaCartellaEWalletNo() {
        assertEquals("Password", app("it.ortix.password").cartella)
        assertEquals(Uso.SI, app("it.ortix.password").uso)
        assertEquals(Uso.MAI, app("dev.ortix.wallet").uso)
        val later = apps.filter { it.uso == Uso.DOPO }.map { it.cartella }.toSet()
        assertEquals(setOf("Chitarra", "Launcher", "Mappe", "Smartwatch", "Tastiera"), later)
        // Restano tutte nel catalogo delle app.
        assertTrue(apps.filter { it.uso != Uso.SI }.all { it.proposta })
    }

    @Test fun chiAvevaGiaUnAltraCartellaLaTiene() {
        val before = File("/m/Documenti/Chiavi")
        val default = File("/m/Ortix/Password")
        assertEquals(before, Centro.richiesta(null, before, default))
        assertEquals(default, Centro.richiesta(null, null, default))
        // Quella che l'app propone si mostra, ma resta da confermare.
        assertEquals(File("/m/Altro"), Centro.richiesta(File("/m/Altro"), before, default))
    }

    @Test fun leCartelleNonUsateNonSiPropongono() {
        val launcher = app("it.ortix.launcher")
        val wallet = app("dev.ortix.wallet")
        val password = app("it.ortix.password")
        val shown = AppOrtix.conCartella(apps) { false }
        assertTrue(password in shown)
        assertFalse(launcher in shown)
        assertFalse(wallet in shown)
        // Quando l'app la chiede, o quando contiene dei file, la riga c'è.
        assertTrue(launcher in AppOrtix.conCartella(apps) { it == launcher.pacchetto })
        assertTrue(launcher in AppOrtix.conCartella(apps, { it == launcher }) { false })
        // Wallet mai, nemmeno con una vecchia assegnazione.
        assertFalse(wallet in AppOrtix.conCartella(apps, { true }) { true })
    }

    @Test fun lOffertaDiUnAppSiRiconosce() {
        val calendario = app("it.ortix.calendario")
        for (label in listOf(
            "Calendario", "calendario", "Ortix Calendario", "Calendario di Telefono", "Calendario di Telefono di Prova",
            "Ortix Calendario di PC"
        )) {
            assertEquals(label, calendario, AppOrtix.daOfferta(label, apps))
        }
        assertEquals(app("it.ortix.voce"), AppOrtix.daOfferta("Spesa di Telefono", apps))
        assertEquals(app("it.ortix.password"), AppOrtix.daOfferta("Password di Telefono", apps))
        // Le cartelle di Android, Wallet e i nomi qualunque no.
        for (label in listOf(
            "Foto di Telefono", "Musica", "Wallet", "Ortix Wallet di Telefono", "Documenti di Telefono",
            "Calendario vecchio", "Il Calendario", "di Telefono", ""
        )) {
            assertNull(label, AppOrtix.daOfferta(label, apps))
        }
    }

    @Test fun lOffertaVaNellaCartellaDellApp() {
        assertEquals(
            "Ortix/Calendario" to app("it.ortix.calendario"),
            Centro.arrivo("calendariodi-abcde-fghij", "Calendario di Telefono", apps)
        )
        assertEquals("Ortix/Vacanze di Telefono" to null, Centro.arrivo("x", "Vacanze di Telefono", apps))
        // Un album resta un album, anche se il titolo è il nome di un'app.
        assertEquals("Ortix/Foto/Note" to null, Centro.arrivo("foto-note-ab12", "Foto · Note", apps))
    }

    @Test fun chiHaAccettatoColNomeLungoLaRitrova() {
        val calendario = app("it.ortix.calendario")
        val shared = listOf(
            CartellaNota("Calendario di Telefono", "/m/Ortix/Calendario di Telefono"),
            CartellaNota("Note di Telefono", "/m/Ortix/Note di Telefono"), CartellaNota("Foto", "/m/DCIM")
        )
        assertEquals(
            listOf(shared[0]), AppOrtix.arrivate(calendario, apps, shared, "/m/Ortix/Calendario")
        )
        assertEquals(listOf(shared[0]), AppOrtix.arrivate(calendario, apps, shared, null))
        // Quella che l'app usa già non si ripropone.
        assertTrue(AppOrtix.arrivate(calendario, apps, shared, "/m/ortix/calendario di telefono/").isEmpty())
    }

    @Test fun walletNonSiCondivide() {
        assertTrue(Centro.vietata("Ortix/Wallet", apps))
        assertTrue(Centro.vietata("Ortix/Ortix Wallet/dati", apps))
        assertTrue(Centro.vietata("ortix/wallet", apps))
        assertFalse(Centro.vietata("Ortix/Password", apps))
        assertFalse(Centro.vietata("Ortix", apps))
        assertFalse(Centro.vietata("Documenti/Wallet", apps))
    }

    @Test fun soloRicezioneNasceReceiveOnly() {
        val folder = it.ortix.file.sync.CartellaDaCreare("id", "Nome", "/m/Ortix/Nome", false, listOf("D"), true)
        val json = it.ortix.file.sync.ComandiSyncthing.folderJson(folder)
        assertEquals("receiveonly", json.getString("type"))
        assertTrue(json.has("versioning"))
        assertEquals("sendreceive", it.ortix.file.sync.ComandiSyncthing.folderJson(folder.copy(soloRicezione = false)).getString("type"))
        assertEquals("sendonly", it.ortix.file.sync.ComandiSyncthing.folderJson(folder.copy(soloInvio = true, soloRicezione = false)).getString("type"))
        // La coda sopravvive a un riavvio, e quella scritta dalla 0.9.1 si legge ancora.
        val piano = it.ortix.file.motore.Piano(emptyList(), listOf(folder))
        assertEquals(piano, it.ortix.file.motore.Piano.fromJson(piano.toJson()))
        val old = piano.toJson().apply { getJSONArray("cartelle").getJSONObject(0).remove("soloRicezione") }
        assertFalse(it.ortix.file.motore.Piano.fromJson(old).cartelle.single().soloRicezione)
    }

    @Test fun ilFornitoreSpostaSoloConUnaRinomina() {
        val root = temporary.newFolder("Note")
        val a = File(root, "a").apply { mkdir() }
        val b = File(root, "b").apply { mkdir() }
        val file = File(a, "uno.txt").apply { writeText("uno") }
        val moved = CartelleProvider.sposta(file, b)
        assertEquals(File(b, "uno.txt"), moved)
        assertFalse(file.exists())
        assertEquals("uno", moved.readText())
        // Mai sopra un file che c'è: restano tutti e due com'erano.
        val again = File(a, "uno.txt").apply { writeText("altro") }
        assertThrows(FileNotFoundException::class.java) { CartelleProvider.sposta(again, b) }
        assertEquals("altro", again.readText())
        assertEquals("uno", moved.readText())
        // Mai una cartella dentro sé stessa, mai verso qualcosa che non è una cartella o non c'è.
        val inner = File(a, "dentro").apply { mkdir() }
        assertThrows(FileNotFoundException::class.java) { CartelleProvider.sposta(a, inner) }
        assertThrows(FileNotFoundException::class.java) { CartelleProvider.sposta(a, a) }
        assertThrows(FileNotFoundException::class.java) { CartelleProvider.sposta(again, moved) }
        assertThrows(FileNotFoundException::class.java) { CartelleProvider.sposta(File(a, "manca"), b) }
        assertTrue(a.isDirectory && inner.isDirectory)
        // Una cartella intera, con quello che contiene.
        assertEquals("altro", File(CartelleProvider.sposta(a, b), "uno.txt").readText())
        // Fuori dalla cartella assegnata non si arriva: il percorso si ferma prima.
        assertThrows(FileNotFoundException::class.java) { CartelleProvider.risolvi(root, "../fuori") }
    }

    @Test fun smettereDiCondividereNonLasciaFileInPiu() {
        val directory = temporary.newFolder("Password")
        it.ortix.file.motore.Piano.prepara(directory)
        assertTrue(File(directory, ".stignore").isFile)
        it.ortix.file.motore.Piano.ripulisci(directory)
        assertTrue(directory.list()!!.isEmpty())
        // Le regole cambiate a mano restano.
        File(directory, ".stignore").writeText("mie\n")
        it.ortix.file.motore.Piano.ripulisci(directory)
        assertEquals("mie\n", File(directory, ".stignore").readText())
    }

    // 0.9.3

    @Test fun iDatiDiMusicaSiRiconosconoMaIBraniNo() {
        val musica = app("it.ortix.musica")
        // Condivisa da Ortix come «Musica di <telefono>»: l'identificativo nasce dal nome intero.
        assertEquals("Ortix/Musica" to musica, Centro.arrivo("musicaditele-abcde-fghij", "Musica di Telefono", apps))
        assertEquals("Ortix/Musica" to musica, Centro.arrivo("musicadia-abcde-fghij", "Musica di A", apps))
        assertEquals(musica, AppOrtix.daOfferta("Ortix Musica", apps, "ortixmusica-abcde-fghij"))
        // La cartella dei brani di Android resta fuori, e senza identificativo non si indovina.
        assertEquals(
            "Ortix/Musica di Telefono" to null, Centro.arrivo("musica-abcde-fghij", "Musica di Telefono", apps)
        )
        assertNull(AppOrtix.daOfferta("Musica di Telefono", apps))
        // Un album di musica resta un album; Foto non cambia.
        assertEquals("Ortix/Musica/Estate" to null, Centro.arrivo("musica-estate-ab12", "Musica · Estate", apps))
        assertEquals("Ortix/Foto di Telefono" to null, Centro.arrivo("fotoditelefo-abcde-fghij", "Foto di Telefono", apps))
        // I brani condivisi da qui non si propongono all'app come cartella dei dati.
        val shared = listOf(CartellaNota("Musica di Telefono", "/m/Music"))
        assertTrue(AppOrtix.arrivate(musica, apps, shared, null).isEmpty())
    }
}
