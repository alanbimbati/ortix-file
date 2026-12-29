package it.ortix.file.motore

/** Quando il motore può lavorare. Scelte di chi usa l'app. */
data class Regole(
    val soloWifi: Boolean = true,
    val soloInCarica: Boolean = false,
    val fermoInRisparmio: Boolean = true
)

/** Com'è il telefono in questo momento. */
data class Situazione(
    val rete: Boolean,
    /** Wi-Fi o cavo. */
    val wifi: Boolean,
    val inCarica: Boolean,
    val risparmio: Boolean
)

/** Perché il motore deve aspettare, in parole semplici; null se può andare. Codice puro. */
fun motivoAttesa(regole: Regole, situazione: Situazione, accessoAiFile: Boolean = true): String? = when {
    // Senza il permesso ai file il motore non deve girare: da Android 11 vedrebbe le cartelle vuote e
    // segnerebbe i file come cancellati, anche sugli altri dispositivi.
    !accessoAiFile -> "Aspetta il permesso ai file: apri Ortix."
    regole.fermoInRisparmio && situazione.risparmio && !situazione.inCarica ->
        "Aspetta la fine del risparmio energetico."
    regole.soloInCarica && !situazione.inCarica -> "Aspetta che il telefono sia in carica."
    regole.soloWifi && !situazione.wifi -> "Aspetta il Wi-Fi."
    !situazione.rete -> "Aspetta una connessione."
    else -> null
}
