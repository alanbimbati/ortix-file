# Stato di sincronizzazione

## Perché Material Files

Confrontati Material Files 1.7.5, Fossify File Manager 1.6.5 e Amaze 3.11.5, tutti GPL 3.0. Material Files ha già SD, griglia con anteprime, ricerca, zip, preferiti e dialoghi per copie con nomi uguali, e Firebase era isolato in pochi punti facili da togliere. Lo spazio dei nomi Java originale resta, per poter unire gli aggiornamenti futuri; il codice nuovo sta in `it.ortix.file`.

## Che cosa dà davvero l'API di Syncthing

Verificato sul sorgente della v2.2.0 e con istanze vere isolate (`prove/verifica_api.py`).

| Chiamata | Che cosa dice | Limite |
|---|---|---|
| `db/file` → `availability` | Chi ha la versione attuale, tra i dispositivi collegati adesso | Non dice nulla sui dispositivi spenti. Con la 2.1.7 sul telefono elenca anche chi esclude il file e non ce l'ha |
| `db/completion` | Percentuale di una cartella su un dispositivo, anche spento | Segna 100% anche se l'altro dispositivo ignora un file |
| `db/remoteneed` | File che mancano a un dispositivo, anche spento | Non elenca i file che l'altro dispositivo ignora |
| `stats/device` | Ultima volta visto | |
| `db/ignores` | Regole di esclusione di questo telefono | Non quelle degli altri |
| `folder/errors` | Errori di questo telefono | |

`remoteneed` e `completion` sbagliano così: con un file ignorato e cancellato sul PC, il primo non lo elencava e il secondo dava 100%. Perciò non fanno mai diventare verde un file.

## Garanzie

- **Verde** solo se `availability` elenca adesso almeno un altro dispositivo, e se dimensione e data del file sul telefono sono quelle che Syncthing ha registrato. Serve anche Syncthing 2.2 o successivo sul telefono: vedi sotto.
- **Dispositivo spento**: l'app mostra l'ultima conferma che ha visto lei stessa, con la data, mai in verde e con «non confermato adesso» accanto al file. Se non l'ha mai vista, lo dice.
- **Syncthing non risponde, chiave errata o certificato cambiato**: "sconosciuto".
- **Appena Syncthing smette di rispondere o rifiuta la chiave** gli stati già letti si buttano tutti, anche quelli sullo schermo. Se ne accorge chi fa la prima richiesta; un verde può restare fino ad allora.
- **Errori**: se Syncthing segnala un errore su un file o sulla cartella, l'app mostra "errore" con il motivo, anche sulle cartelle che contengono il file.
- **App in secondo piano**: al ritorno l'app confronta l'ultimo evento di Syncthing con l'ultimo visto. Se è diverso ricalcola tutti gli stati; per circa un secondo può ancora vedersi quello vecchio.
- **Cartelle**: il riepilogo usa i conteggi di Syncthing, quindi non conferma i singoli file: scrive «riepilogo», non mostra il 100% e al tocco spiega che i file esclusi dall'altro dispositivo non si vedono. Rimanda ai singoli file solo con Syncthing 2.2 o successivo; altrimenti dice di controllare sull'altro dispositivo.

## Che cosa non garantisce

- Il verde vale per il momento del controllo. Syncthing riferisce ciò che l'altro dispositivo dichiara: l'app non rilegge i file di là.
- «Ultimo dato noto» può essere superato: da allora l'altro dispositivo può avere cancellato, cambiato o escluso il file.
- Le conferme salvate fino alla 0.2.0 non dicono con quale versione di Syncthing sono nate. La 0.2.1 le cancella tutte, anche quelle buone: tornano quando si riapre la cartella con l'altro dispositivo collegato.
- Con Syncthing precedente alla 2.2 l'app non conferma nessun file e non salva conferme.
- Una copia sincronizzata non è un backup: modifiche e cancellazioni si ripetono sugli altri dispositivi, anche su quelli di sola ricezione.
- L'API non dice se un altro dispositivo conserva le versioni vecchie. "Copia protetta" compare solo se lo dichiara chi usa l'app.

## Collegamento

- Solo indirizzi di questo telefono, solo richieste GET, nessun reindirizzamento.
- Il certificato è autofirmato: al primo collegamento se ne salva l'impronta, poi si accetta solo quello.
- La chiave è cifrata con AES-GCM e una chiave dell'Android Keystore.
- L'app interroga Syncthing solo mentre è aperta e solo per i file sullo schermo. "Solo su questo telefono" controlla invece tutti i file, su richiesta.

## Copie e spostamenti

Material Files eliminava la destinazione prima di copiare: una copia interrotta perdeva il file vecchio. Ora la copia va in un file temporaneo e poi una rinomina lo mette al suo posto. Il temporaneo usa il prefisso `.syncthing.`, che Syncthing non invia agli altri.

## Cestino

Sta in `.OrtixCestino`, nella radice della memoria. Se una cartella di Syncthing coincide con l'intera memoria, anche il cestino viene inviato agli altri dispositivi. L'app non modifica Syncthing, quindi avvisa e suggerisce di aggiungere `/.OrtixCestino` ai file ignorati di quella cartella.

## Se l'altro dispositivo esclude il file

Provato il 25 dicembre 2026 con `prove/verifica_ignorati.py`, in tutte le combinazioni di 2.1.7 e 2.2.0 tra telefono e PC.

| Syncthing sul telefono | `availability` per un file che il PC esclude e non ha |
| --- | --- |
| 2.1.7 | Elenca il PC: è falso, qualunque versione abbia il PC |
| 2.2.0 | Non lo elenca: è giusto, qualunque versione abbia il PC |

`completion` dà 100% e `remoteneed` è vuoto in tutti i casi. L'app legge `system/version`: prima della 2.2, o se non riconosce la versione, mostra una nuvola blu vuota al posto di quella verde, «Forse su …: da controllare» nel dettaglio e «da controllare» accanto al file, nell'elenco e nelle categorie. Nella griglia, dove non c'è posto, la legenda è nella striscia in alto. Le versioni tra 2.1.7 e 2.2.0 e la serie 1.x non sono provate e contano come vecchie. Con la 2.2 scrive «Syncthing conferma»: è comunque ciò che l'altro dispositivo dichiara, non un controllo del suo disco.
