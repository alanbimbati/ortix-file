# Scanner di documenti (0.3.0)

## Richiesta (parole di Alan)

> Con Ortix File puoi aggiungere uno scanner di documenti? Puoi sfruttare FairScan come codice eventualmente.

## Intento

Fotografare un foglio e ritrovarlo come PDF nella cartella che si stava guardando, senza un'altra app, senza rete e senza servizi Google. Se la cartella è sincronizzata, deve essere chiaro prima di salvare.

## Criteri di accettazione

### Percorso
- [x] «Scansiona documento» nel menu di aggiunta di una cartella e tra le scorciatoie dell'icona. Il file va nella cartella aperta.
- [x] Inquadra, bordo trovato da solo, scatta, prospettiva corretta e pagina migliorata.
- [x] Più pagine: riordina, ruota, rifai, elimina. Angoli correggibili a mano. Foto già presenti importabili.
- [x] PDF o JPEG; colore, grigi, bianco e nero; nome con data e ora, modificabile.

### Sicurezza dei dati
- [x] Mai sovrascrivere un file esistente.
- [x] Prima un temporaneo che Syncthing ignora, poi il nome definitivo.
- [x] Pagine provvisorie solo nello spazio privato, escluse dai backup, cancellate dopo salvataggio o scarto.
- [x] Scansione recuperabile dopo rotazione, chiusura o arresto, anche a metà salvataggio.
- [x] Nessuna posizione né altri metadati nei file creati.

### Permessi e rete
- [x] Fotocamera chiesta solo aprendo lo scanner. Senza, resta l'importazione. Dichiarata non obbligatoria.
- [x] Nessun uso della rete per scansionare. Niente ML Kit o Google Play Services.

### Aspetto
- [x] Italiano e inglese, chiaro e scuro.
- [x] Riga di avviso se la cartella è sincronizzata; stato del nuovo file come per gli altri.
- [x] Autore di FairScan, licenza e link nell'app e nel README.

## Che cosa pesa in FairScan 2.5.0

APK arm64: 46,9 MB. Le librerie lì non sono compresse; in Ortix File sì.

| Parte (arm64) | Nell'APK di FairScan | Compressa |
|---|---|---|
| OpenCV 4.12.0 completa | 23,5 MB | 9,3 MB |
| OCR: Tesseract, Leptonica, JPEG, PNG | 8,3 MB | non usata |
| Modello di riconoscimento | 4,9 MB | 4,3 MB |
| Runtime del modello (LiteRT 1.4.1) | 4,3 MB | 1,7 MB |
| libc++ | 1,3 MB | 0,4 MB |
| PDFBox: font e tabelle | circa 1,5 MB | non usata |

## Strade confrontate

Aumento stimato dell'APK (librerie compresse, più circa 0,5 MB di CameraX):

| Strada | Solo arm64 | arm64 + armv7 + x86_64 |
|---|---|---|
| Moduli di FairScan con OpenCV completa | circa 16 MB | circa 52 MB |
| **Moduli di FairScan con OpenCV ridotta** | circa 8 MB | **+14,5 MB (misurati)** |
| Riscrivere tutto senza OpenCV | circa 7 MB | circa 11 MB |

Riscrivere farebbe perdere la messa a punto di FairScan per risparmiare poco.

## Decisioni

1. **Moduli di FairScan riusati**: rilevamento, geometria, prospettiva, miglioramento e regolazione degli angoli restano nei pacchetti `org.fairscan` con le intestazioni originali. Ogni file modificato lo dichiara in testa.
2. **OpenCV ridotta**: compilata dai sorgenti ufficiali 4.12.0 con `utils/opencv-ridotto.sh`, solo `core` e `imgproc` e solo le funzioni chiamate.
3. **Architetture**: scanner su arm64, armv7 e x86_64. Sui rarissimi telefoni x86 a 32 bit l'app si aggiorna e funziona, senza scanner. Includere x86_64 permette di provare sull'emulatore lo stesso APK che si consegna.
4. **Android 8 o più recente** per lo scanner: sotto, il runtime del modello si chiude (nota di FairScan). Il resto dell'app resta da Android 7.
5. **PDF scritto da noi**, una pagina alla volta: niente PDFBox, poca memoria, nessun metadato. Bianco e nero in CCITT G4.
6. **Solo cartelle del telefono e della scheda SD**. Nelle memorie di rete il pulsante non c'è.
7. **Foto scelte dal selettore di documenti di Android**, che esiste senza servizi Google e non chiede permessi.
8. **Nome occupato**: si aggiunge «(2)». Il nome si prenota con una creazione esclusiva, poi il temporaneo lo sostituisce.

## Licenze

| Parte | Licenza | Con la GPL 3.0 di Ortix File |
|---|---|---|
| FairScan 2.5.0 | GPL 3.0 o successiva | sì |
| Modello fairscan-segmentation-model 1.2.0 | GPL 3.0 | sì |
| OpenCV 4.12.0 | Apache 2.0 | sì |
| LiteRT 1.4.1 | Apache 2.0 | sì |
| CameraX 1.6.2 | Apache 2.0 | sì |

LiteRT è una libreria di Google, ma aperta e autonoma: non è ML Kit, non passa da Play Services e non usa la rete. FairScan è su F-Droid con la stessa libreria.

## OCR

Fuori da questa versione. Senza Google si può fare con Tesseract (Apache 2.0), come FairScan. Le sue librerie (Tesseract, Leptonica, JPEG e PNG) pesano 8,3 MB su arm64, 3,5 MB compresse; con armv7 e x86_64 circa il triplo (stima). A parte servono i dati della lingua, da inserire nell'app o da scaricare: FairScan li scarica, e qui sarebbe un uso della rete da decidere.

## Esito (26 dicembre 2026)

### Peso
| | Prima (0.2.2) | Dopo (0.3.0) |
|---|---|---|
| APK | 10,54 MB | 25,04 MB |

| Che cosa cresce, compresso | MB |
|---|---|
| Modello | 4,3 |
| LiteRT: arm64, armv7, x86_64 | 1,7 + 1,3 + 2,4 |
| OpenCV ridotta: arm64, armv7, x86_64 | 1,4 + 1,1 + 1,5 |
| CameraX, scanner, risorse | circa 0,6 |

OpenCV su arm64 passa da 23,5 a 3,4 MB non compressi. **Alternativa**: un APK solo arm64 peserebbe circa 15,0 MB, ma non si installerebbe sui telefoni a 32 bit e non si potrebbe provare sull'emulatore lo stesso file consegnato.

### Bordo riconosciuto
50 foto finte di `prove/documenti_finti.py`, angoli veri noti. «Giusto»: sovrapposizione almeno 95% e nessun angolo fuori di oltre il 2% della diagonale. «Usabile»: almeno 90%.

| Gruppo | Giusti allo scatto | Usabili |
|---|---|---|
| Dritti | 10 su 10 | 10 su 10 |
| Molto storti e di sbieco | 7 su 10 | 10 su 10 |
| Tavolo quasi bianco | 10 su 10 | 10 su 10 |
| Ombre | 10 su 10 | 10 su 10 |
| Scontrini | 5 su 5 | 5 su 5 |
| Nessun foglio: non deve trovarlo | 5 su 5 | 5 su 5 |

I tre meno precisi: storti 01, 06 e 08, con un angolo fuori del 3-6%. Le foto finte sono più facili di quelle vere: niente pieghe, mani o sfondi disordinati. Le tre foto vere di esempio di FairScan sono state riconosciute tutte, a occhio.

### Memoria e tempi, sull'emulatore
| Prova | Tempo | Memoria massima (PSS) |
|---|---|---|
| 20 scatti; la fotocamera virtuale dà circa 1 megapixel | non misurato | 124 MB |
| 20 foto da 12 megapixel importate | 11 s | 197 MB |
| Le stesse salvate in PDF (4,1 MB) | 7 s | 222 MB |

### Difetti trovati e corretti provando
- Il trascinamento in verticale di una pagina veniva preso dallo scorrimento.
- `Core.LUT` mancava da OpenCV ridotta. Trovata confrontando le funzioni native usate dall'APK con quelle esportate.

### Limiti
- A colori le ombre nette restano. In bianco e nero spariscono.
- Tra la prenotazione del nome e la rinomina il file definitivo esiste vuoto per un istante. Syncthing non ne ha mai visto uno a metà durante la prova.
- Le stringhe di LiteRT citano il servizio TensorFlow di Google Play, ma l'app usa solo il runtime incluso.
- Non provato: telefoni veri, fotocamera vera, luce del flash, armv7, scheda SD, Android diversi dal 15.
