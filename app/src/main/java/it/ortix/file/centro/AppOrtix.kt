package it.ortix.file.centro

import android.content.Context
import android.content.pm.PackageManager
import it.ortix.centro.CentroOrtix
import me.zhanghai.android.files.BuildConfig
import org.json.JSONObject

/** Che cosa fa un'app con la sua cartella in `Ortix/`. */
enum class Uso {
    /** La chiede e ci tiene i suoi file. */
    SI,
    /** Non la usa ancora: la riga compare solo quando l'app la chiede o quando contiene dei file. */
    DOPO,
    /** Non ne ha e non ne può avere: i suoi dati non si sincronizzano (Wallet). */
    MAI
}

/** Un'app a cui il centro risponde, riconosciuta dal pacchetto e dal suo certificato. */
data class AppOrtix(
    val pacchetto: String,
    val nome: String,
    /** Nome della cartella proposta; vuoto se l'app non ha file da tenere uguali. */
    val cartella: String,
    val impronte: Set<String>,
    /** Falso per le app che non sono Ortix: restano riconosciute, ma non si offrono a chi non le ha già collegate. */
    val proposta: Boolean = true,
    /**
     * Cartelle di altre app (il loro nome in `cartella`) in cui anche quest'app tiene dei file: ne vede lo
     * stato. Vale solo per le coppie scritte nell'elenco, come la lista della spesa di Bilancio e Voce.
     */
    val comuni: Set<String> = emptySet(),
    val uso: Uso = Uso.SI
) {

    companion object {
        @Volatile private var loaded: List<AppOrtix>? = null

        /** Le cartelle che non nascono in `Ortix/`: per queste app valgono quelle che Android ha già. */
        val DI_ANDROID = setOf("Foto", "Musica")

        /** Fra quelle, l'app che tiene comunque dei dati suoi in `Ortix/<Nome>` (storico e podcast). */
        const val DATI_IN_ORTIX = "Musica"

        /**
         * L'identificativo con cui Ortix condivide la cartella dei brani di Android: comincia con «musica-».
         * Quella dei dati dell'app, condivisa come «Musica di <telefono>», comincia con «musicadi…».
         */
        fun brani(id: String): Boolean = id.startsWith("musica-", true)

        /**
         * I nomi in `Ortix/` che non si condividono mai: quelli delle app i cui dati non si sincronizzano.
         * Codice puro.
         */
        fun vietate(apps: List<AppOrtix>): Set<String> = apps.filter { it.uso == Uso.MAI }
            .flatMap { listOf(it.nome, it.nome.removePrefix("Ortix "), it.cartella) }.filter { it.isNotEmpty() }.toSet()

        /** L'elenco è dentro l'app firmata: nessuno può aggiungersi da solo. */
        fun elenco(context: Context): List<AppOrtix> = loaded ?: leggi(
            context.assets.open("app_ortix.json").bufferedReader().use { it.readText() }
        ).let { it + prova() }.also { loaded = it }

        /** Solo nelle build di prova, che ricevono l'impronta con -PortixProve; vuoto nella consegna. */
        private fun prova(): List<AppOrtix> = if (BuildConfig.IMPRONTA_PROVA.isEmpty()) {
            emptyList()
        } else {
            listOf(
                AppOrtix(
                    "it.ortix.prova", "App di prova", "Prova", setOf(BuildConfig.IMPRONTA_PROVA),
                    comuni = setOf("Calendario")
                )
            )
        }

        fun leggi(text: String): List<AppOrtix> {
            val array = JSONObject(text).getJSONArray("app")
            return List(array.length()) { array.getJSONObject(it) }.map { json ->
                val prints = json.getJSONArray("impronte")
                AppOrtix(
                    json.getString("pacchetto"), json.getString("nome"), json.getString("cartella"),
                    List(prints.length()) { prints.getString(it).lowercase() }.toSet(),
                    json.optBoolean("proposta", true),
                    json.optJSONArray("comuni")?.let { names -> List(names.length()) { names.getString(it) }.toSet() }
                        .orEmpty(),
                    when (json.optString("uso")) {
                        "dopo" -> Uso.DOPO
                        "mai" -> Uso.MAI
                        else -> Uso.SI
                    }
                )
            }
        }

        /**
         * Le cartelle in comune che [app] può vedere: quelle che l'altra app della coppia ha avuto o ha fatto
         * condividere, e `Ortix/<nome>`, dove nasce se nessuno ha scelto altro. Codice puro.
         *
         * @param cartelle per ogni pacchetto, i percorsi assegnati o seguiti.
         */
        fun comuni(
            app: AppOrtix, apps: List<AppOrtix>, cartelle: Map<String, Collection<String>>, memoria: String
        ): List<String> = app.comuni.flatMap { name ->
            apps.filter { it.cartella == name && it.pacchetto != app.pacchetto }
                .flatMap { cartelle[it.pacchetto].orEmpty() } + "${memoria.trimEnd('/')}/Ortix/$name"
        }.distinct()

        /**
         * Le app che hanno una riga tra le cartelle: quelle proposte e quelle che una cartella l'hanno già.
         * Chi non la usa ancora compare solo se l'ha chiesta o se [conDati] dice che la sua contiene dei file.
         */
        fun conCartella(
            apps: List<AppOrtix>, conDati: (AppOrtix) -> Boolean = { false }, assegnata: (String) -> Boolean
        ): List<AppOrtix> = apps.filter {
            it.cartella.isNotEmpty() && it.uso != Uso.MAI &&
                (assegnata(it.pacchetto) || it.proposta && (it.uso == Uso.SI || conDati(it)))
        }

        /**
         * L'app a cui appartiene una cartella offerta da un altro dispositivo, dall'etichetta: «Calendario»,
         * «Ortix Calendario» o «Calendario di <telefono>». Solo le app con la cartella in `Ortix/<Nome>`:
         * Foto usa le cartelle di Android, dove non si versa il telefono di un altro. Musica ha in
         * `Ortix/Musica` storico e podcast: si riconosce solo con l'[id] dell'offerta, perché «Musica di
         * <telefono>» è anche il nome con cui viaggiano i brani, che restano fuori. Codice puro.
         */
        fun daOfferta(etichetta: String, apps: List<AppOrtix>, id: String? = null): AppOrtix? {
            val label = etichetta.trim()
            // Anche il nome del telefono può contenere « di ».
            val names = generateSequence(label.indexOf(" di ")) { label.indexOf(" di ", it + 1) }
                .takeWhile { it >= 0 }.map { label.substring(0, it).trim() }.toList() + label
            return apps.firstOrNull { app ->
                app.cartella.isNotEmpty() && app.uso != Uso.MAI && app.proposta &&
                    (app.cartella !in DI_ANDROID || app.cartella == DATI_IN_ORTIX && id != null && !brani(id)) &&
                    names.any { it.equals(app.cartella, true) || it.equals(app.nome, true) }
            }
        }

        /**
         * Cartelle già accettate da un altro dispositivo che sono di [app] ma stanno altrove rispetto a
         * quella che l'app usa: chi le ha accettate prima della 0.9.2 le ha in «Ortix/<Nome> di <telefono>».
         */
        fun arrivate(
            app: AppOrtix, apps: List<AppOrtix>, condivise: List<CartellaNota>, assegnata: String?
        ): List<CartellaNota> = condivise.filter {
            !it.percorso.trimEnd('/').equals(assegnata?.trimEnd('/'), true) && daOfferta(it.nome, apps) == app
        }.distinctBy { it.percorso.lowercase() }

        /** Le app riconosciute presenti sul telefono, con la firma giusta. */
        fun installate(context: Context): List<AppOrtix> =
            elenco(context).filter { Firme.autentica(it, CentroOrtix.impronta(context, it.pacchetto)) }
    }
}

/** Chi può parlare con il centro. */
object Firme {
    fun autentica(app: AppOrtix, impronta: String?): Boolean = impronta != null && impronta in app.impronte

    /** Codice puro: [impronta] dice con che certificato è firmato un pacchetto installato. */
    fun riconosci(
        apps: List<AppOrtix>, pacchetto: String?, pacchettiDelChiamante: List<String>,
        impronta: (String) -> String?
    ): AppOrtix? {
        if (pacchetto == null || pacchetto !in pacchettiDelChiamante) return null
        val app = apps.firstOrNull { it.pacchetto == pacchetto } ?: return null
        return app.takeIf { autentica(it, impronta(pacchetto)) }
    }

    /** @param uid chi chiama davvero, secondo il sistema. */
    fun riconosci(context: Context, pacchetto: String?, uid: Int): AppOrtix? = riconosci(
        AppOrtix.elenco(context), pacchetto,
        context.packageManager.getPackagesForUid(uid)?.toList().orEmpty()
    ) { CentroOrtix.impronta(context, it) }

    fun icona(context: Context, pacchetto: String) = try {
        context.packageManager.getApplicationIcon(pacchetto)
    } catch (e: PackageManager.NameNotFoundException) {
        null
    }
}
