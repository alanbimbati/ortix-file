# Riconoscere Syncthing da soli, e una grafica più chiara (0.2.0)

## Richiesta (parole di Alan)

> Tutti devono capire in base alla cartella nascosta di Syncthing se sono in sincronizzazione, altrimenti devono prendere la chiave di default che c'è da Syncthing o spiegare come fare.

> Graficamente può migliorare e capire di più da solo se usano Syncthing.

## Che cosa ho verificato

- **Segnale `.stfolder`**: Syncthing 2.2.0 crea la cartella `.stfolder` con dentro `syncthing-folder-<6 cifre>.txt`, che contiene `folderID: <id>` e `created: <data>`.
- **Syncthing-Fork 2.2.0.2**: se la cartella si aggiunge dall'app, il segnale lo crea lei, con dentro solo `DO_NOT_DELETE.txt`. Lì l'identificativo non c'è. Crea anche `.stversions`, quindi `.stversions` da sola non prova che le versioni vecchie siano attive.
- **Il segnale resta** quando la cartella si toglie da Syncthing, e si copia insieme ai file. Prova che la cartella è stata aggiunta, non che lo sia ancora.
- **Chiave predefinita**: non esiste. Ogni installazione ne genera una.
- **Chiave dalle altre app**: Syncthing-Fork non ha intent, provider o servizi che la restituiscano. Trasmette lo stato solo a `org.decsync.cc`.
- **Esportazione**: Syncthing-Fork, su richiesta dell'utente, salva `backups/syncthing/config.zip` nella memoria condivisa. Dentro `config.xml` c'è la chiave, ma nell'archivio ci sono anche le chiavi private. Può avere una password.
- **Senza chiave** Syncthing risponde a `rest/noauth/health`: si può sapere se è acceso, non altro.

## Criteri

### Riconoscimento
- [x] Senza chiave l'app trova da sola le cartelle con il segnale e le segna nell'elenco e nella pagina iniziale.
- [x] Il segnale vale anche nelle cartelle superiori, fino alla radice della memoria.
- [x] L'identificativo si usa solo se il file lo riporta.
- [x] Il segnale da solo dice «Collegata a Syncthing»: mai verde, mai «sincronizzato».
- [x] Con la chiave, un segnale rimasto di una cartella tolta da Syncthing dice «Non collegata» e spiega perché.
- [x] Avviso prima di eliminare e pagina dei conflitti funzionano anche senza chiave.

### Stati comuni
- [x] «Non collegata», «Collegata a Syncthing», «In sincronizzazione», «Aggiornata su <dispositivo>», «Syncthing spento o non raggiungibile».
- [x] «Aggiornata su» solo per dispositivi collegati adesso.

### Collegamento con la chiave (facoltativo)
- [x] Un solo gesto: copiata la chiave in Syncthing-Fork, «Incolla la chiave» trova Syncthing e collega. Appunti letti solo al tocco, poi svuotati se contengono ancora la chiave.
- [x] In alternativa la configurazione esportata, scelta dall'utente: conferma prima di leggerla, solo la chiave, tutto in memoria.
- [x] Guida con pulsanti per aprire o cercare Syncthing-Fork, copiare il percorso e ricontrollare.

### Grafica
- [x] Pagina iniziale con lo stato in testa e una sola azione evidente.
- [x] Nell'elenco lo stato delle cartelle è scritto, non solo disegnato. Chi non è collegato non ha icone inutili.
- [x] Chiaro e scuro coerenti. Schermate prima e dopo.

### Prove
- [x] Con segnale, senza, segnale in cartella superiore, Syncthing spento, chiave errata, sincronizzazione incompleta.

## Esito (25 dicembre 2026)

Criteri provati sull'emulatore con `prove/prova_riconoscimento.py` e `prove/prova_collegamento.py`. L'identificativo nel segnale è provato solo nei test unitari. Con Syncthing prima della 2.2 una conferma sul singolo file può essere falsa: vedi `docs/stato-sincronizzazione.md`.
