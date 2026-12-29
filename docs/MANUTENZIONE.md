# Manutenzione

## Compilare e provare

Servono JDK 21, SDK Android 37.2, build-tools 37.0.0 e NDK 30.0.16248370. Gradle 9.6.0 si scarica da solo.

    utils/motore-syncthing.sh ~/.cache/ortix-motore        # solo la prima volta o cambiando versione
    JAVA_HOME=~/Android/jdk-21 ./gradlew :app:testDebugUnitTest :app:assembleRelease

- Emulatore: aggiungere `-PortixAbi=x86_64`. La consegna è solo arm64 (valore predefinito).
- Prove con telefono e Syncthing finti: cartella `prove/`. Usano porte e identità proprie, mai il Syncthing vero.

## Firma

Chiave e password in `~/.config/ortix-file/`. Copiare lì dentro `signing.properties` nella radice del progetto: è già ignorato da Git. Perdere la chiave vuol dire non poter più aggiornare l'app installata.

## Aggiornare i pezzi

| Pezzo | Come |
|---|---|
| Material Files (base: tag `v1.7.5`) | `git fetch upstream --tags`, poi `git merge vX.Y.Z`. `upstream` è in sola lettura |
| Syncthing e Go | Versioni e hash in testa a `utils/motore-syncthing.sh`; rilanciarlo, rifare i test e una sincronizzazione vera |
| OpenCV | `utils/opencv-ridotto.sh`; l'elenco delle funzioni sta in testa |
| FairScan e modello | A mano in `org/fairscan`: i file modificati lo dicono in testa |
| Librerie | `app/build.gradle`, versioni fisse |

Dopo ogni cambio aggiornare `docs/componenti.json`.

## Una nuova app Ortix

Una riga in `app/src/main/assets/app_ortix.json` con pacchetto, nome, cartella e impronta. Vedi [client-centro.md](client-centro.md).

## Punti fragili

- **Motore**: è un eseguibile dentro `lib/`. Funziona solo con `useLegacyPackaging` attivo e con il nome `lib*.so`.
- **Un solo motore**: `AltriSyncthing` conosce le altre app per nome del pacchetto. Una nuova va aggiunta lì.
- **API di Syncthing**: usata in `ClienteSyncthing` e `ComandiSyncthing`. Un cambio di versione principale va provato davvero.
- **API del centro**: è `v1`. Si aggiungono colonne, non si tolgono; per cambiare significato si crea `v2`.
- **`mina-core` 2.1.3**: bloccata, le successive non vanno sotto Android 7.
- **Pagine vecchie**: sono in View, quelle nuove in Compose. I colori stanno sia in `ortix_colori.xml` sia in `Colori.kt`.
- **Condivisione e revoca**: passano tutte da `CondivisioneActivity`, anche quelle chieste dalle altre app. Non va esportata.
- **Patch al motore**: `app/src/main/assets/syncthing-nat-lucchetto.patch` corregge il blocco con un router che non risponde. A ogni aggiornamento di Syncthing va riapplicata, o tolta se il difetto è stato corretto a monte (vedi [prove ORTIX-95](prove-ortix-95/README.md)).
- **File originali toccati**: `git diff v1.7.5 --stat -- app/src/main/java/me` li elenca; lì nascono i conflitti con upstream.
