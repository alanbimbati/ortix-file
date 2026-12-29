# Riservatezza

Ortix File non ha account, pubblicità, statistiche o segnalazione automatica degli errori, e non usa servizi Google.

- Da sola l'app non manda niente a nessuno. I file lasciano il telefono solo se attivi la sincronizzazione, per le cartelle e verso i dispositivi che scegli, o se usi una memoria di rete.
- La sincronizzazione la fa Syncthing, incluso nell'app e spento finché non lo accendi. I dati viaggiano cifrati tra i tuoi dispositivi. Per trovarsi fuori casa, il motore annuncia il codice del telefono e il suo indirizzo ai server pubblici di Syncthing; se il collegamento diretto non riesce, i dati cifrati passano da un ripetitore che non può leggerli. Con «Solo rete di casa» (Sincronizzazione → Avanzate) resta tutto nella rete locale. Statistiche e segnalazioni di Syncthing sono spente.
- L'identità e la configurazione del motore stanno nello spazio privato dell'app, fuori dai backup. La sua pagina web risponde solo dentro il telefono, con password e chiave casuali.
- Se usi un'altra app Syncthing, Ortix File le parla solo all'indirizzo locale del telefono e la modifica solo dopo una tua conferma.
- Le altre app Ortix possono chiedere solo lo stato della propria cartella. Ortix File le riconosce dal certificato con cui sono firmate e non dà mai chiave, codici dei dispositivi o cartelle altrui.
- La fotocamera legge anche i codici QR dei dispositivi, sul telefono.
- La chiave API è cifrata con una chiave dell'Android Keystore, non entra nei log ed è esclusa dai backup di Android. "Scollega" la cancella.
- Senza chiave l'app riconosce le cartelle di Syncthing dal segnale nascosto `.stfolder`, leggendo solo i file del telefono, e chiede all'indirizzo locale se Syncthing è acceso.
- Gli appunti si leggono solo quando tocchi "Incolla la chiave". Dalla configurazione esportata, dopo la tua conferma, l'app tiene solo la chiave API.
- L'app conserva sul telefono l'ultima conferma di copia per i file controllati, per mostrarla quando un dispositivo è spento.
- La fotocamera serve solo allo scanner di documenti e il permesso si chiede aprendolo. Riconoscimento e correzione avvengono sul telefono, senza rete.
- Le foto dei documenti restano nello spazio privato dell'app, fuori dai backup, e si cancellano quando salvi o scarti. Se tieni una scansione a metà, restano finché non decidi.
- PDF e JPEG creati dallo scanner non contengono posizione, data di scatto o modello del telefono. Se la cartella è sincronizzata, l'app lo dice prima di salvare: sarà Syncthing a portarli sugli altri dispositivi.
- Si collega ad altri computer solo se aggiungi tu una memoria di rete (FTP, SFTP, SMB, WebDAV), funzione ereditata da Material Files.
