# Ortix

> **Fork modificato e non ufficiale di [Material Files](https://github.com/zhanghai/MaterialFiles)** (1.7.5, GPL-3.0). Non è affiliato al suo autore.
> *Modified, unofficial fork of Material Files. [English summary](#english).*

Centro di Syncthing per Android, con gestore di file, in italiano: mostra se e con quali dispositivi ogni cartella e file è sincronizzato. Fino alla 0.4.0 si chiamava Ortix File; il pacchetto resta `it.ortix.file` e l'app si aggiorna sopra quella installata.

- [Intento e criteri](docs/intento-e-criteri.md)
- [Stato di sincronizzazione: che cosa garantisce e che cosa no](docs/stato-sincronizzazione.md)
- [Centro di sincronizzazione](docs/centro-syncthing.md) e [guida per le altre app Ortix](docs/client-centro.md)
- [Scanner di documenti](docs/scanner.md)
- [Catalogo privato delle app Ortix](docs/catalogo-privato.md)
- [Manutenzione](docs/MANUTENZIONE.md)
- [Riservatezza](PRIVACY.md)

## Origine e licenza

Opera modificata basata su [Material Files](https://github.com/zhanghai/MaterialFiles) v1.7.5 di Hai Zhang, con licenza [GNU GPL 3.0](LICENSE). Anche le modifiche sono sotto GPL 3.0. Chi riceve l'APK ha diritto al codice sorgente corrispondente.

Lo scanner di documenti usa codice di [FairScan](https://github.com/pynicolas/FairScan) 2.5.0, di pynicolas e contributori (© 2025-2026 The FairScan authors), e il suo [modello di riconoscimento](https://github.com/pynicolas/fairscan-segmentation-model), entrambi con licenza GNU GPL 3.0. I file ripresi sono in `app/src/main/java/org/fairscan` con le intestazioni originali; quelli modificati lo dichiarano. Usa anche [OpenCV](https://github.com/opencv/opencv) 4.12.0 ridotta (`utils/opencv-ridotto.sh`), LiteRT e CameraX, con licenza Apache 2.0.

La sincronizzazione usa [Syncthing](https://github.com/syncthing/syncthing) 2.2.0, con licenza Mozilla Public License 2.0 e una sola modifica ([un router che non risponde non blocca più il motore](app/src/main/assets/syncthing-nat-lucchetto.patch)): `utils/motore-syncthing.sh` lo compila dal sorgente ufficiale firmato e gira come programma separato. I codici QR usano ZXing (Apache 2.0).

Modifiche principali (dal dicembre 2026): stato Syncthing, cestino, pagina iniziale, conflitti, copie con file temporaneo e rinomina, rimozione di Firebase, scanner di documenti, nome e icona.

Ortix non è affiliata a Material Files, FairScan, Syncthing o Google.

## Compilare

    utils/motore-syncthing.sh <cartella di lavoro>     # una volta: crea il motore
    JAVA_HOME=<jdk 21> ./gradlew :app:assembleDebug     # -PortixAbi=x86_64 per l'emulatore

Per la release serve `signing.properties` (vedi `signing.properties.example`), che non va nel repo.

## English
Ortix is a **modified, unofficial fork of [Material Files](https://github.com/zhanghai/MaterialFiles)** v1.7.5 by Hai Zhang, under the
[GNU GPL 3.0](LICENSE). It adds Syncthing inside the app (a patched 2.2.0 engine, MPL-2.0), sync status for folders and files, and a document
scanner based on [FairScan](https://github.com/pynicolas/FairScan) (GPL-3.0). It is not affiliated with Material Files, FairScan, Syncthing or Google.
arm64 only.
