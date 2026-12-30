# Ortix File, centro di Syncthing (0.4.0)

## Richiesta (parole di Alan)

> Ognuna può avere più widget, sarebbe figo se ci fosse un'app per cui in automatico possa avere la configurazione di tutto il resto. Per esempio un fork di Syncthing, che potrebbe stare già dentro Ortix File, per cui tutte le altre app Ortix leggano la API di Syncthing.

> Magari proponi già un setup in cui si condividono le foto, la musica, i documenti e si sceglie con chi in Files, cioè quelle cartelle basiche di Android. Obiettivo: semplicità.

## Intento

Alan sceglie una volta, in Ortix File, che cosa tenere uguale e con quali dispositivi. Le altre app Ortix trovano da sole la propria cartella e sanno se è aggiornata, con chi e se ci sono conflitti, senza una chiave da copiare.

## Criteri di accettazione

### Primo avvio
- [x] Una schermata: Foto, Musica, Documenti e Download, con numero di file e spazio. Tutto spento finché non si sceglie.
- [x] «Con chi» per ogni voce, scelta unica per tutte, aggiunta di un dispositivo con QR.
- [x] Riepilogo in una frase e conferma. Prima della conferma nulla è condiviso e il motore non parte.
- [x] Nessun ID, porta o termine di Syncthing fuori da «Avanzate».
- [x] Cartelle già sincronizzate, contenute in una già condivisa o che ne contengono una: dette, mai duplicate.
- [x] Spiegato che non è una copia di sicurezza; protezione dalle cancellazioni attiva da sola su questo telefono.

### Motore
- [x] Facoltativo e spento all'inizio. Servizio in primo piano, avvio al riavvio, condizioni di rete, carica e risparmio energetico, stato e consumo visibili.
- [x] Interfaccia web solo su 127.0.0.1, HTTPS, chiave e password casuali.
- [x] Mai due motori: con un altro Syncthing attivo non parte, e si ferma se l'altro si riaccende.

### Due strade
- [x] Restare con l'altro Syncthing, collegandolo una volta con la sua chiave.
- [x] Passare a Ortix File importando l'esportazione, con copia di sicurezza e solo dopo che l'altra app è ferma.
- [x] Il centro funziona in tutte e due.

### API per le altre app
- [x] ContentProvider con versione, sola cartella dell'app che chiama, notifiche di cambiamento.
- [x] Mai chiave API, identità del dispositivo o cartelle di altre app.
- [x] Chiamante verificato con nome del pacchetto e impronta SHA-256 del certificato.
- [x] Cartella creata o assegnata solo con la conferma di Alan.
- [x] File leggibili e scrivibili da un'app senza permessi sui file, senza tocchi in più.
- [x] Modulo client riusabile, app di prova firmata con un'altra chiave, guida.

### Resto
- [x] Cartelle proposte per le app Ortix installate, un tasto per prepararle tutte.
- [x] Conflitti: elenco unico, confronto, suggerimento, copia nel cestino, annulla.
- [x] Tre widget: stato, preferiti, scansione rapida.
- [x] Aggiornamento dalla 0.3.0 senza perdere impostazioni. Testi sulla rete aggiornati.

## Licenze

Verificate sui sorgenti il 26 dicembre 2026.

| Parte | Licenza | Con la GPL 3.0 di Ortix File |
|---|---|---|
| Syncthing 2.2.0 | MPL 2.0 | sì |
| Librerie Go incluse in Syncthing | MIT, BSD, ISC, Apache 2.0, MPL 2.0 | sì |
| researchxxl/syncthing-android 2.2.0.2 | MPL 2.0 | sì, ma non ne è stato copiato codice |
| FairScan, già inclusa | GPL 3.0 o successiva | sì |
| ZXing core 3.5.x (codici QR) | Apache 2.0 | sì |

- La MPL 2.0, punto 3.3, permette di unire il codice a un'opera GPL, salvo i file marcati «Incompatible With Secondary Licenses». Cercato in tutto il sorgente di Syncthing e nelle librerie: la frase c'è solo nel testo della licenza, mai come avviso su un file.
- Il motore è comunque un programma separato, avviato da Ortix File, e non è modificato.
- **Obblighi MPL**: i file di Syncthing restano MPL; chi riceve l'APK deve sapere dove trovare il sorgente esatto. Sta in «Informazioni», nel README e in `utils/motore-syncthing.sh`, che scarica quel sorgente e ne controlla firma e hash. Se un giorno si modifica un file di Syncthing, quel file modificato va pubblicato sotto MPL.
- Il nome Syncthing indica solo il programma incluso. Ortix File non è affiliata al progetto.

## Scelte

### Motore compilato dal sorgente
`utils/motore-syncthing.sh` compila la 2.2.0 ufficiale con Go 1.27.5 e l'NDK già usato dall'app.

| Strada | Pro | Contro |
|---|---|---|
| **Sorgente ufficiale firmato** | Corrispondenza certa tra sorgente e binario, dipendenze incluse, solo le architetture che servono | Una compilazione di alcuni minuti a ogni versione |
| Binario di una release del fork | Pronto | Il pacchetto dei binari ha un hash ma non una firma propria; ci si fida di chi l'ha compilato |

I binari non stanno nel repository: pesano circa 30 MB l'uno. Lo script li ricrea.

### Codice Android scritto qui, non copiato dal fork
Del fork servono l'avvio del motore e il formato dell'esportazione. Il resto (circa 100 file, Dagger, Volley, schermate proprie) raddoppierebbe quello che Ortix File ha già. Il fork è servito da riferimento.

### Un'altra app Syncthing sul telefono
Conta come «sveglia» un'app Syncthing nota (Syncthing-Fork, Syncthing, Nsync) installata, attivata e non fermata con «Arresto forzato». Android non riavvia da sola un'app fermata così, nemmeno dopo un riavvio del telefono. Il motore interno parte solo se:
1. nessun'altra app Syncthing nota è sveglia;
2. nessun altro Syncthing risponde sulle porte 8384 e 8385.

Il controllo si ripete mentre il motore è acceso: se l'altra si risveglia, il motore interno si ferma e lo dice.

### Password sull'interfaccia web
Senza utente e password, l'interfaccia di Syncthing si lascia comandare da qualunque app del telefono che apra 127.0.0.1. Perciò, oltre alla chiave, il motore nasce con una password casuale, su HTTPS e su una porta scelta a caso.

### Foto in «solo invio»
Le foto nascono sul telefono. Con «solo invio» una cancellazione fatta sul PC non le toglie dal telefono e non nascono conflitti. Una cancellazione sul telefono arriva invece al PC. Chi vuole ricevere anche le foto altrui lo cambia in «Avanzate».

### Protezione dalle cancellazioni
Le versioni di Syncthing valgono sul dispositivo che **riceve** la modifica. Sul telefono le attiva Ortix File: ciò che un altro dispositivo cancella o cambia resta 30 giorni e si recupera da «File conservati». Per ciò che si cancella sul telefono, la protezione va attivata sull'altro dispositivo: l'app lo dice in una riga.

### Accesso ai file delle altre app
Un percorso non basta: da Android 11 un'app senza «accesso a tutti i file» non legge i documenti creati da altri.

| Strada | Tocchi nell'app | Limite |
|---|---|---|
| **Uri concesso da Ortix File** | 0, dopo la conferma in Ortix File | L'app usa Uri, non percorsi; serve Ortix File installata |
| Scelta della cartella di Android, già aperta sul posto giusto | 2 | Nessuna dipendenza da Ortix File |
| «Accesso a tutti i file» | 3 e una pagina di impostazioni | Permesso molto ampio |

Il client usa la prima e ripiega sulla seconda. Se l'app ha già accesso ai file, usa il percorso.

### Cartelle delle app
In `Ortix/<Nome>`, fuori da Documenti: così condividere Documenti non crea cartelle una dentro l'altra. Se la cartella scelta sta già dentro una condivisa, si assegna quella senza crearne una seconda.

### App autorizzate
`app/src/main/assets/app_ortix.json`, impronte ricavate con `apksigner` dagli APK pubblicati. Nsync non c'è: è un altro motore. I nomi visibili delle app stanno solo in quel file; il campo `cartella` è il nome dei dati e non cambia con il nome. Con `"proposta": false` (app non Ortix) l'app resta riconosciuta ma non compare tra le cartelle da preparare né nel catalogo; chi l'ha già collegata la ritrova. Dalla 0.9.2 anche Ortix Password ha la sua cartella (`Ortix/Password`, solo l'archivio cifrato). Il campo `"uso"` dice che cosa fa l'app con la cartella: assente, la usa; `"dopo"`, non ancora (la riga compare solo quando l'app la chiede o quando contiene dei file: oggi Launcher, Tastiera, Mappe, Smartwatch, Chitarra); `"mai"` per Ortix Wallet, che resta nel catalogo ma non può avere né far condividere una cartella, e `Ortix/Wallet` non si condivide nemmeno a mano.

## Esito (27 dicembre 2026)

Prove su emulatore AOSP x86_64 con un Syncthing finto sul PC, più test JVM e sull'emulatore.

| Che cosa | Esito |
|---|---|
| Test JVM | 140, 138 passati e 2 saltati (`SyncthingVeroTest`, eseguito a parte contro Syncthing 2.2.0 vero: passato) |
| Test sull'emulatore | 18 passati |
| Primo avvio | passato, 10 tocchi di cui 5 sono permessi di Android |
| Uso, client, widget, aggiornamento dalla 0.3.0 | passati |
| Due strade e «Prepara tutte» | passate |
| Dipendenze e APK | nessun servizio Google proprietario |

Provato in altro modo: cartelle una dentro l'altra (solo test JVM). Visto nel codice ma non controllato a schermo: il riquadro «Consumo».

Non provato: l'APK arm64 su un telefono o emulatore arm64, l'uso prolungato e il consumo di batteria, le altre app Syncthing vere (l'«altro» era un Syncthing avviato a mano).

Eccezioni alle regole di manutenzione: le dipendenze stanno in `app/build.gradle` e non in `gradle/libs.versions.toml`; ci sono piccole modifiche nei file originali di Material Files 1.7.5. I colori che hanno un significato (`Tinta`) non sono quelli comuni Ortix.

## Ortix 0.5.0 (ORTIX-95)

Ortix File diventa Ortix. Stessa app (`it.ortix.file`, stessa firma): cartelle e dispositivi restano.

- La pagina iniziale mostra Foto (DCIM), Musica, Documenti e Video. Nessuna si condivide da sola.
- Una schermata per cartella: stato, con chi, condividi, smetti.
- «Collega prima un dispositivo» accende il motore senza condividere niente.
- L'abbinamento si fa con il QR o scrivendo l'ID.
- Le app Ortix possono chiedere condivisione e revoca; la conferma resta in Ortix. La prima è Ortix Musica 0.3.0.

Criteri e prove in [prove-ortix-95](prove-ortix-95/README.md).

Dalla 0.5.1 il motore **è modificato** in un punto (la patch in `app/src/main/assets/`), quindi la riga «non è modificato» sotto Licenze vale fino alla 0.5.0: il file modificato resta MPL 2.0 e la modifica è inclusa nell'app.

## Ortix 0.6.0 (ORTIX-95): Ortix è il Syncthing

Chi vedeva «Apri Syncthing» pensava di dover tenere Syncthing-Fork. Il motore esterno resta una scelta, ma non è più l'unica cosa proposta.

### Pagina iniziale
| Situazione | Azione principale | Altre |
|---|---|---|
| Installazione pulita | **Avvia Syncthing in Ortix**, con conferma | Scegli che cosa sincronizzare |
| Syncthing-Fork installato o già collegato | **Passa a Ortix**, apre direttamente il passaggio | Apri l'app esterna; Continua con lei, se non è ancora collegata |
| Motore di Ortix | Nessuna: «Sincronizza il Syncthing dentro Ortix» | Se è fermo, «Vedi che cosa serve» |

Niente passa o si accende da solo. «Amministrazione di Syncthing» (in «Avanzate») è la pagina tecnica del motore: non serve per sincronizzare.

### Passare a Ortix
1. In Syncthing-Fork: **Importa ed Esporta → Esporta Configurazione**, senza password.
2. In Ortix: **Passa a Ortix → Trova il file**.
3. **Ferma Syncthing-Fork → Arresto forzato** e non riaprirla.
4. **4. Passa a Ortix → Passa**.

Annullare prima di «Passa» non cambia niente. Se il passaggio non riesce, il motore interno torna com'era.

### Dispositivi e cartelle
Da «Condividi» (e da «Sincronizzazione») si vede ogni dispositivo con i percorsi condivisi. Toccandolo si aggiunge o si toglie una cartella, sempre con conferma. Togliendo l'unico dispositivo la cartella non è più condivisa; i file restano. Il dispositivo nuovo si aggiunge con QR o codice, con lo stesso lettore di prima. La casa in alto riporta alla pagina iniziale.

### Limiti
- Con il motore spento l'elenco dei dispositivi non si legge e da lì non si aggiunge niente.
- Il passaggio non conserva le preferenze di Syncthing-Fork (condizioni di avvio comprese).
- Il catalogo Apps e il collegamento di altre app sono fuori da questa modifica.

## Ortix 0.8.0 (ORTIX-102): sempre acceso

Richiesta di Alan: «L'app di Ortix che fa da syncthing dovrebbe rimanere sempre forzatamente acceso».

Con la sincronizzazione accesa il servizio riparte da solo:

| Caso | Come |
|---|---|
| Tolta dalle app recenti | Il servizio in primo piano resta; per i telefoni che lo chiudono c'è la sveglia |
| Processo ucciso | Android riavvia il servizio; se rifiuta, la sveglia riprova |
| Riavvio del telefono, aggiornamento dell'app | `AvvioReceiver` |
| Motore morto a servizio vivo | Il controllo del servizio lo riaccende (entro un minuto circa; in Doze anche un minuto e mezzo) |
| Servizio fermato | Sveglia ogni 15 minuti circa, anche a telefono a riposo (`SempreAcceso.veglia`) |

- La prima volta Ortix chiede l'esclusione dal risparmio energetico con la richiesta diretta di Android. Se manca, la schermata Sincronizzazione lo dice in una riga, che riapre la richiesta.
- Sui telefoni con «avvio automatico» (Xiaomi, Oppo, Realme, Vivo, Huawei, Honor, TCL) c'è una riga che porta alla pagina del produttore, o alla scheda dell'app se la pagina non si apre. Android non dice se è acceso: la riga sparisce dopo che la si è aperta.
- Wi-Fi, carica e risparmio energetico mettono in pausa il motore; il servizio e la notifica restano e si riprende da soli.
- L'interruttore in vista serve solo ad accendere. Lo spegnimento voluto è in «Avanzate» → «Spegni la sincronizzazione», con conferma.

Limiti: l'«Arresto forzato» dalle impostazioni di Android ferma tutto, sveglia compresa, finché non si riapre l'app. Per TCL non c'è una pagina dell'avvio automatico apribile da fuori: si apre la scheda dell'app.

### Altro nella 0.8.0

- **Tutte le app Ortix**: vedi [cartelle e spostamento](cartelle-e-spostamento.md).
- `com.velocitrack.app` è ora **Ortix Moto**, di nuovo tra le app proposte, con `Ortix/Moto`. Le assegnazioni sono per pacchetto e percorso: chi ha già la cartella `VelociTrack` la conserva.
- La build si ferma se manca il motore Syncthing dell'architettura scelta (`app/build.gradle`).
- `utils/opencv-ridotto.sh` toglie dal riepilogo di compilazione, che finisce dentro la libreria, le cartelle di chi compila.

## Ortix 0.8.1: quello che ha mostrato il telefono vero

La 0.8.0 è stata provata su un Hisense A2 Pro (Android 7.1.2, utente secondario). Tre correzioni.

- **Senza permesso ai file il motore aspetta.** Il motore è un processo a parte: il permesso concesso dopo la sua accensione non lo raggiunge, e su Android 7 le cartelle restavano in «Errore di sincronizzazione» («permission denied») fino alla chiusura dell'app. Da Android 11 è peggio: senza il permesso il motore vede le cartelle vuote e segna i file come **cancellati**, e la cancellazione arriverebbe agli altri dispositivi (visto nell'emulatore: `localDeleted: 1` dopo un aggiornamento col permesso tolto). Ora il permesso è una condizione come il Wi-Fi (`motivoAttesa`): se manca, il motore si spegne e la notifica dice «Aspetta il permesso ai file: apri Ortix.»; appena il permesso c'è si accende (subito quando una schermata di Ortix torna in primo piano, altrimenti entro mezzo minuto). In più, al ritorno in primo piano, se trova cartelle ferme per «permission denied» mentre il permesso c'è, riaccende il motore, non più di una volta al minuto.
- **Seconda via per restare accesi** (`Guardia`). Quel telefono non consegna `MY_PACKAGE_REPLACED` alle app «ristrette», e un aggiornamento cancella la sveglia. Un lavoro periodico di `JobScheduler`, che Android conserva dopo aggiornamenti e riavvii, ogni quarto d'ora circa controlla se la sincronizzazione è voluta accesa ma il servizio non c'è, e lo riavvia. Le condizioni (Wi-Fi, carica, risparmio) le applica il servizio, come sempre. Provato sull'Hisense: riaccende 13 minuti dopo un aggiornamento. Quella ROM però non salva su disco il lavoro delle app «ristrette» (`autorun_job: Unable to save jobStatus`), quindi dopo un riavvio del telefono può mancare finché non si apre Ortix; e il primo aggiornamento dalla 0.7.0, che il lavoro non lo aveva, chiede di aprire Ortix una volta. Nella schermata Sincronizzazione, se resta ferma, compare «La sincronizzazione dovrebbe essere accesa, ma è ferma» con il tasto «Riaccendi».
- **Percorsi accorciati per ogni utente**: `/storage/emulated/<numero>/` sparisce dai percorsi mostrati, non solo per l'utente 0.

Limite noto: per un utente secondario le app Ortix che usano il selettore di Android partono ancora dalla radice invece che dalla cartella proposta (`client/`, `CentroOrtix`), perché il percorso proposto si confronta con `/storage/emulated/0/`.
