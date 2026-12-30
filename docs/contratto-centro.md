# Contratto fra Ortix e le app: versione 2

Documento per chi sviluppa le altre app. **Contratto 2 = Ortix 0.9.0 (codice 14).** Il contratto 1 (Ortix 0.5.0–0.8.1)
resta com'era: stesso provider, stessa API `v1`, stesse letture. Il 2 aggiunge soltanto.

Il client è `client/src/main/java/it/ortix/centro/CentroOrtix.kt`: un file, senza dipendenze, da copiare. Le basi
(manifest, firma, accesso ai file) sono in [client-centro.md](client-centro.md).

## Sapere che contratto c'è

`centro.contratto()`: `0` Ortix manca o non riconosce l'app, `1` Ortix fino alla 0.8.1, `2` Ortix 0.9.0. Le funzioni
nuove con un contratto più basso non fanno niente: `false`, `null` o lista vuota.

## Far condividere una cartella

```kotlin
centro.richiediCondivisioneCartella(activity, percorso, CentroOrtix.ALBUM_FOTO, titolo)   // o ALBUM_MUSICA
```

- `percorso`: assoluto, di una cartella che esiste, dentro un volume, non la radice né `Android/`. Solo la cartella
  propria dell'app (`Ortix/<App>` o una sua sottocartella) può non esserci ancora: Ortix la crea.
- Ortix mostra la schermata «Condividi» su quella cartella; i dispositivi li sceglie la persona. La cartella **non**
  diventa quella dell'app, e quella assegnata non cambia.
- Con `tipo` Ortix crea la condivisione `foto-<id>` / `musica-<id>`, etichetta «Foto · titolo», e scrive
  `.ortix-album.json` se manca (una scheda valida si usa così com'è: l'`id` non cambia mai; una di un'altra versione
  si lascia stare). Senza `tipo` è una cartella qualunque.
- Se è già condivisa, la schermata mostra con chi, permette di aggiungere dispositivi, di smettere e di «far vedere lo
  stato» all'app. `false` se non si può chiedere (contratto sotto 2).
- L'esito non torna come risultato: si rilegge in `onResume` o con `osserva`.

## Leggere più cartelle

| Funzione | Che cosa dà |
|---|---|
| `cartelle()` | La cartella assegnata, quelle condivise confermandole in Ortix, quelle condivise sotto `Ortix/<App>` (album ricevuti) |
| `cartella(percorso)` | Lo stato di una di quelle, o di una sottocartella; `null` se l'app non può vederla |
| `dispositivi(percorso)`, `conflitti(percorso)`, `ignorati(percorso)` | Come quelle senza percorso, per quella cartella |

`CentroOrtix.Cartella`: `percorso`, `codice` (gli stessi di `Stato`), `spiegazione`, `conflitti`, `ultimoArrivo`,
`assegnata`, `condivisa`, `albumId` e `titolo` (dalla scheda, o vuoti), `aggiornata`.

Parole da mostrare, uguali in tutte le app: «Non condivisa» (`condivisa` falso), «Condivisa · in attesa»,
«Sincronizzazione in corso» (`in_corso`), «✓ Sincronizzata» (solo `aggiornata`); per dispositivo «allineato adesso /
collegato, non ancora allineato / non collegato».

Per le stesse cose a mano: `content://it.ortix.file.centro/v1/cartelle`, `/v1/cartella?percorso=…`,
`/v1/cartella_dispositivi`, `/v1/cartella_conflitti`, `/v1/cartella_ignorati`; `call("condividi_cartella", percorso,
extras{"tipo","titolo"})`; `call("versione")` dà `versione`=1 e `contratto`=2.

## Cartelle in comune fra due app (la lista della spesa)

Di regola una cartella è di una sola app, e Ortix rifiuta di assegnarne una uguale, dentro o attorno a quella di
un'altra. L'unica eccezione si scrive in `app_ortix.json`, mai dalle app: `"comuni": ["Spesa"]` sulla riga di Bilancio
dice che Bilancio tiene dei file anche nella cartella dell'app che ha `"cartella": "Spesa"`, cioè Ortix Voce.

- **Voce** fa condividere la cartella della spesa con `richiediCondivisioneCartella(activity, percorso)` (proposta
  `Ortix/Spesa`, la stessa che Bilancio 1.17.1 propone per la lista) e ne legge lo stato con `cartella(percorso)`.
  Se `Ortix/Spesa` non c'è ancora, Ortix la crea: vale solo per la cartella propria dell'app in `Ortix/`.
- **Bilancio** tiene come cartella assegnata le finanze (`Ortix/Bilancio`) e con il contratto 2 vede lo stato della
  spesa: `cartella(percorso)`, `dispositivi(percorso)`, `conflitti(percorso)`, e in `cartelle()` quando esiste. Vale
  per `Ortix/Spesa` e per la cartella che Voce ha avuto o ha fatto condividere, se Alan ne ha scelta un'altra.
- Non vale al contrario (Voce non vede le finanze) né per altre app, e Voce non può farsi assegnare le finanze né
  una cartella dentro o attorno.

## Chi vede che cosa

Un'app vede solo le cartelle qui sopra, più quella dichiarata in comune nell'elenco delle app. «Scollega» in Ortix le toglie tutte. Chiave API, identità e codici dei
dispositivi non escono.

## Utenti secondari di Android (client da ricopiare)

Il client fino alla 0.8.1 cercava le cartelle solo in `/storage/emulated/0/`. Con un utente secondario o di lavoro il
selettore di Android partiva dalla radice e `AlberoDocumenti.percorso` indicava la cartella dell'utente principale.
Corretti `CentroOrtix.kt` e `AlberoDocumenti.kt` (la traduzione da percorso a documento
del selettore è `CentroOrtix.Percorsi.documento`): **chi li ha copiati li ricopi alla prossima versione.**

## Conflitti

Un file è di conflitto se si chiama `nome.sync-conflict-AAAAMMGG-hhmmss-XXXXXXX.est`, con `XXXXXXX` di lettere
`A`–`Z` e cifre `2`–`7`: è il codice breve che Syncthing mette sempre (base32). Nelle prove vanno usati codici così
(`ABCDEFG`, non `ABC1234`).

## Dalla 0.9.2

Contratto ancora 2, client invariato. Per le altre app cambia:

- Password ha la cartella predefinita `Ortix/Password`; Wallet non ne può avere (richieste rifiutate, `non_assegnata`).
- Una cartella accettata da un altro dispositivo che porta il nome dell'app («Calendario», «Ortix Calendario»,
  «Calendario di <telefono>») finisce in `Ortix/<Nome>` e viene assegnata all'app: l'app la trova con `stato`.
- Chi accetta può scegliere «Solo ricezione»: la `spiegazione` finisce con `Centro.SOLO_RICEZIONE`.
- Il fornitore `it.ortix.file.cartelle` ha `FLAG_SUPPORTS_MOVE` e `moveDocument` dentro la stessa cartella assegnata
  (una rinomina, mai sovrascrive). Altrove: copia, rilettura, eliminazione.
