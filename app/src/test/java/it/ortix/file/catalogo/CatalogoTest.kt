package it.ortix.file.catalogo

import it.ortix.file.catalogo.Catalogo.Pacchetto
import it.ortix.file.catalogo.Catalogo.Stato
import it.ortix.file.centro.AppOrtix
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.security.MessageDigest
import kotlin.coroutines.cancellation.CancellationException

class CatalogoTest {
    @get:Rule val folder = TemporaryFolder()

    private val app = AppOrtix("it.ortix.prova", "App di prova", "Prova", setOf("attesa"))
    private val contenuto = ByteArray(200_000) { it.toByte() }
    private val sha = MessageDigest.getInstance("SHA-256").digest(contenuto)
        .joinToString("") { "%02x".format(it) }
    private val voce = Catalogo.Voce(app, 2, "2", "prova.apk", contenuto.size.toLong(), sha)

    private fun json(pacchetto: String = app.pacchetto, file: String = "prova.apk", hash: String = sha) =
        """{"pacchetto":"$pacchetto","versionCode":2,"versione":"2","file":"$file","dimensione":10,"sha256":"$hash"}"""

    private fun leggi(vararg voci: String) =
        Catalogo.leggi("""{"versione":1,"app":[${voci.joinToString()}]}""", listOf(app))

    @Test
    fun leggeLeVociConosciuteEContaLeAltre() {
        val elenco = leggi(json(), json(pacchetto = "com.example.altra"))
        assertThat(elenco.voci.map { it.app.nome }).containsExactly("App di prova")
        assertThat(elenco.ignorate).isEqualTo(1)
    }

    @Test
    fun rifiutaPercorsiHashEVersioniNonValidi() {
        for (file in listOf("../prova.apk", "a/prova.apk", ".prova.apk", "prova.zip")) {
            assertThatThrownBy { leggi(json(file = file)) }.hasMessageContaining("non è valida")
        }
        assertThatThrownBy { leggi(json(hash = "abc")) }.hasMessageContaining("non è valida")
        assertThatThrownBy { leggi(json(), json()) }.hasMessageContaining("ripete")
        assertThatThrownBy { Catalogo.leggi("""{"versione":2,"app":[]}""", listOf(app)) }
            .hasMessageContaining("più nuovo")
        assertThatThrownBy { Catalogo.leggi("""{"versione":1,"app":[""", listOf(app)) }
            .hasMessageContaining("non si legge")
        assertThatThrownBy { Catalogo.apri(folder.root, listOf(app)) }
            .hasMessageContaining("non c'è")
    }

    @Test
    fun statoSecondoQuelloInstallato() {
        assertThat(Catalogo.stato(voce, null)).isEqualTo(Stato.NUOVA)
        assertThat(Catalogo.stato(voce, pacchetto(1))).isEqualTo(Stato.DA_AGGIORNARE)
        assertThat(Catalogo.stato(voce, pacchetto(2))).isEqualTo(Stato.AGGIORNATA)
        assertThat(Catalogo.stato(voce, pacchetto(3))).isEqualTo(Stato.AGGIORNATA)
        assertThat(Catalogo.stato(voce, pacchetto(1, "altra"))).isEqualTo(Stato.FIRMA_DIVERSA)
    }

    @Test
    fun consegnaSoloUnFileInteroEUguale() {
        val origine = folder.newFile("prova.apk")
        val destinazione = File(folder.root, "copia.apk")
        fun scarica() = Catalogo.scarica(origine, destinazione, voce) {}

        origine.writeBytes(contenuto.copyOf(1000))
        assertThatThrownBy { scarica() }.hasMessageContaining("incompleto")
        origine.writeBytes(contenuto + 1)
        assertThatThrownBy { scarica() }.hasMessageContaining("più grande")
        origine.writeBytes(contenuto.copyOf().also { it[0] = 99 })
        assertThatThrownBy { scarica() }.hasMessageContaining("non corrisponde")
        assertThat(folder.root.list()).containsExactly("prova.apk")

        origine.writeBytes(contenuto)
        scarica()
        assertThat(destinazione.readBytes()).isEqualTo(contenuto)

        origine.delete()
        assertThatThrownBy { scarica() }.hasMessageContaining("non è ancora arrivato")
    }

    @Test
    fun annullareNonLasciaPezziESiPuoRiprovare() {
        val origine = folder.newFile("prova.apk").apply { writeBytes(contenuto) }
        val destinazione = File(folder.root, "copia.apk")
        assertThatThrownBy {
            Catalogo.scarica(origine, destinazione, voce) { if (it > 0) throw CancellationException() }
        }.isInstanceOf(CancellationException::class.java)
        assertThat(folder.root.list()).containsExactly("prova.apk")
        Catalogo.scarica(origine, destinazione, voce) {}
        assertThat(destinazione).exists()
    }

    @Test
    fun controllaPacchettoCertificatoEVersionePrimaDiInstallare() {
        Catalogo.controlla(voce, pacchetto(2), null)
        Catalogo.controlla(voce, pacchetto(2), pacchetto(1))
        fun rifiuta(apk: Pacchetto?, installata: Pacchetto?, motivo: String) =
            assertThatThrownBy { Catalogo.controlla(voce, apk, installata) }.hasMessageContaining(motivo)
        rifiuta(null, null, "non è un APK")
        rifiuta(Pacchetto("it.ortix.altra", 2, "attesa"), null, "altro pacchetto")
        rifiuta(pacchetto(2, "altra"), null, "certificato atteso")
        rifiuta(pacchetto(2, null), null, "certificato atteso")
        rifiuta(pacchetto(3), null, "versione dell'APK")
        rifiuta(pacchetto(2), pacchetto(1, "altra"), "un'altra firma")
        rifiuta(pacchetto(2), pacchetto(2), "già installata")
    }

    private fun pacchetto(versionCode: Long, impronta: String? = "attesa") =
        Pacchetto(app.pacchetto, versionCode, impronta)
}
