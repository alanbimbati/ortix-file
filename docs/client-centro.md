# Collegare un'app Ortix al centro di sincronizzazione

Contratto attuale, con le funzioni per più cartelle: [contratto-centro.md](contratto-centro.md).

Ortix sa quale cartella è di ogni app e se è uguale sugli altri dispositivi. Con questo client l'app lo chiede: niente chiave da copiare, niente impostazioni.

Se Ortix manca, è una versione vecchia o non riconosce l'app, il client risponde «non disponibile» e l'app continua come prima.

## 1. Aggiungere il client

È un solo file Kotlin senza dipendenze, da Android 5: `client/src/main/java/it/ortix/centro/CentroOrtix.kt`. Si copia nell'app, oppure si include il modulo `client/`.

Copiando il file serve anche questo nel manifest (il modulo lo porta già):

```xml
<queries>
    <package android:name="it.ortix.file" />
</queries>
```

Non serve alcun permesso.

## 2. Farsi riconoscere

L'app deve stare in `app/src/main/assets/app_ortix.json` di Ortix, con l'impronta del suo certificato:

    apksigner verify --print-certs app.apk      # riga «certificate SHA-256 digest»

```json
{"pacchetto": "it.ortix.note", "nome": "Ortix Note", "cartella": "Note", "impronte": ["fc5b…c372"]}
```

Contano pacchetto **e** firma: una build di debug, firmata con un'altra chiave, viene rifiutata.

## 3. Usarlo

Le letture vanno fatte fuori dal thread principale. Nessuna funzione lancia eccezioni.

```kotlin
val centro = CentroOrtix(context)
val stato = centro.stato()
when {
    !stato.disponibile -> comePrima()                 // .stfolder e spiegazione
    !stato.assegnata -> mostraTasto { centro.richiediCartella(activity) }
    else -> mostra(stato.spiegazione)                 // frase già pronta
}
```

```java
CentroOrtix centro = new CentroOrtix(context);
CentroOrtix.Stato stato = centro.stato();
if (stato.disponibile && stato.getAssegnata()) mostra(stato.spiegazione);
```

| Funzione | Che cosa dà |
|---|---|
| `stato()` | Codice, spiegazione, percorso, Uri, ultimo arrivo, numero di conflitti |
| `dispositivi()` | Nome, collegato, aggiornato, ultima volta visto |
| `conflitti()` | Copia e originale, percorsi relativi alla cartella |
| `ignorati()` | File che restano solo su questo telefono |
| `richiediCartella(activity, percorso)` | Apre la conferma in Ortix, con `percorso` facoltativo come proposta dell'app; al ritorno si rilegge `stato()` |
| `richiediCondivisione(activity)` | Apre in Ortix la schermata di condivisione della cartella dell'app (Ortix 0.5.0) |
| `richiediRevoca(activity)` | Apre in Ortix la conferma per smettere di condividerla (Ortix 0.5.0) |
| `contratto()` | 0, 1 o 2: che cosa sa fare l'Ortix installato (Ortix 0.9.0) |
| `richiediCondivisioneCartella(activity, percorso, tipo, titolo)` | Condividere una cartella che non diventa quella dell'app, per esempio un album |
| `cartelle()`, `cartella(percorso)`, `dispositivi(percorso)`, `conflitti(percorso)`, `ignorati(percorso)` | Lo stato di più cartelle: vedi [contratto-centro.md](contratto-centro.md) |
| `osserva { }` / `smetti()` | Avviso a ogni cambiamento; da usare in `onResume` e `onPause` |

**«Sincronizzato» si scrive solo con `stato.aggiornata`**: un altro dispositivo è collegato adesso e ha tutto. `collegata` vuol dire condivisa, ma senza conferma in questo momento.

## 4. Leggere e scrivere i file

Da Android 11 conoscere il percorso non basta: senza «Accesso a tutti i file» un'app non legge i documenti creati da altri.

```kotlin
val accesso = centro.accesso(stato)
when {
    accesso?.cartella != null -> usaFile(accesso.cartella)       // l'app ha già accesso ai file
    accesso?.uri != null -> usaDocumenti(accesso.uri)            // accesso dato da Ortix
    else -> scegli.launch(centro.scelta(stato))                  // scelta di Android, 2 tocchi
}
```

| Strada | Tocchi nell'app | Quando |
|---|---|---|
| Percorso | 0 | L'app ha già «Accesso a tutti i file» |
| Uri di Ortix | 0 | Sempre, dopo la conferma della cartella in Ortix |
| Scelta di Android | 2 | L'app non può dipendere da Ortix |

Con l'Uri si usa `DocumentsContract` o `DocumentFile.fromTreeUri`, non `java.io.File`. L'accesso resta dopo un riavvio e finisce se Alan toglie la cartella all'app in Ortix: conviene chiamare `accesso()` a ogni avvio.

Per spostare il contenuto in un'altra cartella senza perdere niente c'è `Trasloco.kt` con `AlberoDocumenti.kt`: vedi [cartelle e spostamento](cartelle-e-spostamento.md).

## 5. Che cosa non arriva mai

Chiave API, identità e codici dei dispositivi, cartelle di altre app. L'app non cambia niente da sola: può solo chiedere a Ortix di mostrare una schermata, e condivisione e revoca le conferma la persona lì. Con un Ortix più vecchio della 0.5.0 le due richieste rispondono di no.

## Esempio completo

`prova/` è una piccola app in Java firmata con un'altra chiave. Mostra stato, accesso, scrittura, richiesta della cartella e il comportamento senza Ortix.
