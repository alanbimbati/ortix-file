# Cartelle predefinite e spostamento guidato (ORTIX-102)

Primo giro: Ortix Note e Ortix Calendario.

## Cartelle proposte

| App | Proposta | Si cambia |
|---|---|---|
| Ortix Note | `Ortix/Note` | con il selettore di Android |
| Ortix Calendario | `Ortix/Calendario` | con il selettore di Android |
| Ortix Foto, Ortix Musica | `DCIM`, `Music`: le loro di sempre | come le altre |
| Altre | `Ortix/<Nome>` | come le altre |

Le assegnazioni e le cartelle già scelte restano: la proposta vale solo per chi non ne ha una. Ortix rifiuta una cartella già assegnata a un'altra app, o una dentro l'altra.

La proposta arriva dal servizio di Ortix, che riconosce pacchetto e firma. L'app apre poi il selettore di Android già su quella cartella: l'accesso resta suo, e un cambio in Ortix non la sposta di nascosto. Un'app può **proporre** a Ortix la cartella che ha scelto; vale solo dopo la conferma sullo schermo di Ortix.

## Spostare

Si fa dall'app, perché solo lei sa cosa non ha ancora scritto e ha il permesso sulla sua cartella. Ortix non legge i dati privati di nessuno.

1. **Destinazione** con il selettore di Android. La stessa cartella, o una dentro l'altra, è rifiutata.
2. **Anteprima**: origine, destinazione, file da copiare, già uguali, con lo stesso nome ma diversi, altri file già presenti, spazio che serve e libero.
3. **Omonimi diversi**: per ognuno si sceglie se tenere entrambi (la nostra copia prende il nome `… (copia <impronta>)`) o lasciare quello di destinazione. Il Calendario unisce gli eventi presenti di qua e di là: dove lo stesso dato differisce si sceglie in «Versioni da scegliere».
4. **Copia e verifica**: ogni file si scrive con un nome temporaneo che Syncthing ignora, si rilegge e solo allora prende il suo nome. Niente viene sovrascritto.
5. **Conferma**, dopo un'ultima rilettura. Solo adesso l'app cambia cartella.

Se la destinazione contiene già gli stessi file (per esempio dati copiati a mano in `Ortix/<Nome>`), l'anteprima li conta come «già uguali»: non si copia niente e non nascono doppioni; resta solo da confermare il cambio.

Gli originali restano: non c'è un tasto per cancellarli. Dopo un'interruzione si sceglie «Riprendi»: ciò che è già arrivato risulta uguale e non si ricopia. Il nome della seconda copia dipende solo dal contenuto, così due telefoni che fanno lo stesso spostamento ottengono gli stessi file.

Codice: `client/src/main/java/it/ortix/centro/Trasloco.kt` (Kotlin puro) e `AlberoDocumenti.kt`, copiati nelle due app insieme a `CentroOrtix.kt`.

## Tutta la cartella Ortix in una volta (0.8.0)

In «Cartelle delle app Ortix» la voce **Tutte le app Ortix** condivide `Ortix/` come una sola cartella di Syncthing, con i dispositivi scelti.

- Syncthing non regge una cartella dentro l'altra, quindi vale una sola delle due forme: o `Ortix/` intera, o le sottocartelle una per una.
- Se una sottocartella è già condivisa da sola, la schermata lo dice e offre «Smetti di condividerle da sole» (con conferma): i file restano, poi si condivide `Ortix/`. Sugli altri dispositivi le vecchie cartelle vanno tolte prima di accettare quella nuova.
- Con `Ortix/` condivisa, la cartella di un'app lì dentro risulta «Viaggia già dentro» e non se ne crea una seconda.
- Le cartelle fuori da `Ortix/` (Foto in `DCIM`, Musica in `Music`, o una scelta altrove) non ne fanno parte.

## Limiti

- La condivisione di Syncthing resta sulla cartella di prima. Va confermata la nuova in Ortix e condivisa di nuovo; ciò che altri scrivono nella vecchia non arriva più all'app. Le schermate lo dicono.
- Su ogni dispositivo lo spostamento si fa a parte.
- La data dei file copiati è quella della copia.
- Note: i widget con una nota chiedono di nuovo quale mostrare.
- Con Ortix più vecchio di questa versione la proposta dell'app è ignorata: Ortix mostra la cartella che ha già.

## Prove

Vedi [prove ORTIX-102](prove-ortix-102/README.md).
