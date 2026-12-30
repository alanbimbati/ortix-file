package it.ortix.prova;

import android.app.Activity;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.provider.DocumentsContract;
import android.util.Log;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.File;
import java.io.OutputStream;
import java.nio.file.Files;

import it.ortix.centro.CentroOrtix;

/** Quello che farebbe un'app Ortix in Java, con ogni risultato sullo schermo e nel registro. */
public class ProvaActivity extends Activity {
    private CentroOrtix centro;
    private Object ascolto;
    private TextView testo;
    private int cambi;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        centro = new CentroOrtix(this);
        testo = new TextView(this);
        testo.setTextIsSelectable(true);
        Button chiedi = new Button(this);
        chiedi.setText("Chiedi la cartella a Ortix File");
        chiedi.setOnClickListener(v -> new Thread(() -> dico("chiesta=" + centro.richiediCartella(this))).start());
        Button scrivi = new Button(this);
        scrivi.setText("Scrivi un file");
        scrivi.setOnClickListener(v -> new Thread(this::scrivi).start());
        Button sposta = new Button(this);
        sposta.setText("Sposta il file");
        sposta.setOnClickListener(v -> new Thread(this::sposta).start());
        Button spia = new Button(this);
        spia.setText("Prova quello che è vietato");
        spia.setOnClickListener(v -> new Thread(this::vietato).start());
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setPadding(32, 330, 32, 32);
        page.addView(chiedi);
        for (String album : new String[]{"Gita", "Famiglia"}) {
            Button condividi = new Button(this);
            condividi.setText("Condividi l'album " + album);
            condividi.setOnClickListener(v -> new Thread(() -> dico("chiesta=" + centro.richiediCondivisioneCartella(
                    this, new File(Environment.getExternalStorageDirectory(), "Pictures/" + album).getPath(),
                    CentroOrtix.ALBUM_FOTO, album))).start());
            page.addView(condividi);
        }
        page.addView(scrivi);
        page.addView(sposta);
        page.addView(spia);
        page.addView(testo);
        ScrollView scroll = new ScrollView(this);
        scroll.addView(page);
        setContentView(scroll);
    }

    @Override
    protected void onResume() {
        super.onResume();
        ascolto = centro.osserva(() -> {
            cambi++;
            leggi();
        });
        leggi();
    }

    @Override
    protected void onPause() {
        centro.smetti(ascolto);
        super.onPause();
    }

    private void leggi() {
        new Thread(() -> {
            CentroOrtix.Stato stato = centro.stato();
            StringBuilder text = new StringBuilder("disponibile=" + centro.disponibile()
                    + "\ncodice=" + stato.codice + "\n" + stato.spiegazione
                    + "\npercorso=" + stato.percorso + "\nconflitti=" + stato.conflitti
                    + "\nultimoArrivo=" + stato.ultimoArrivo + "\ncambi=" + cambi);
            for (CentroOrtix.Dispositivo d : centro.dispositivi()) {
                text.append("\ndispositivo ").append(d.nome).append(" collegato=").append(d.collegato)
                        .append(" aggiornato=").append(d.aggiornato);
            }
            for (CentroOrtix.Conflitto c : centro.conflitti()) text.append("\nconflitto ").append(c.copia);
            for (String i : centro.ignorati()) text.append("\nignorato ").append(i);
            CentroOrtix.Accesso accesso = centro.accesso(stato);
            text.append("\naccesso=").append(accesso == null ? "nessuno" : accesso.cartella != null ? "percorso" : "documenti");
            if (accesso != null && accesso.uri != null && accesso.cartella == null) {
                try {
                    text.append("\nfile=").append(elenca(accesso.uri));
                } catch (Exception e) {
                    text.append("\nerrore=").append(e);
                }
            }
            text.append("\ncontratto=").append(centro.contratto());
            for (CentroOrtix.Cartella c : centro.cartelle()) {
                text.append("\ncartella ").append(c.percorso).append(" codice=").append(c.codice)
                        .append(" condivisa=").append(c.condivisa).append(" assegnata=").append(c.assegnata)
                        .append(" album=").append(c.albumId).append(" conflitti=").append(c.conflitti);
                for (CentroOrtix.Dispositivo d : centro.dispositivi(c.percorso)) {
                    text.append(" [").append(d.nome).append(" collegato=").append(d.collegato).append(']');
                }
            }
            File fuori = new File(Environment.getExternalStorageDirectory(), "Documents");
            text.append("\nfuori=").append(centro.cartella(fuori.getPath()) == null ? "negata" : "VISIBILE");
            if (!stato.disponibile) text.append("\nRipiego: ").append(ripiego());
            dico(text.toString());
        }).start();
    }

    /** Come fanno oggi le app senza Ortix File: guardano il segnale e lo spiegano. */
    private String ripiego() {
        File marker = new File(Environment.getExternalStorageDirectory(), "Ortix/Prova/.stfolder");
        return marker.exists() ? "collegata a Syncthing (.stfolder)" : "nessun segnale .stfolder";
    }

    private String elenca(Uri tree) {
        Uri children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree));
        StringBuilder names = new StringBuilder();
        try (Cursor cursor = getContentResolver().query(children,
                new String[]{DocumentsContract.Document.COLUMN_DISPLAY_NAME}, null, null, null)) {
            while (cursor.moveToNext()) names.append(cursor.getString(0)).append(' ');
        }
        return names.toString();
    }

    private void scrivi() {
        try {
            CentroOrtix.Accesso accesso = centro.accesso(centro.stato());
            if (accesso == null) {
                dico("scritto=no, nessun accesso");
                return;
            }
            byte[] bytes = "scritto dall'app di prova\n".getBytes();
            if (accesso.cartella != null) {
                Files.write(new File(accesso.cartella, "dalla-prova.txt").toPath(), bytes);
            } else {
                Uri parent = DocumentsContract.buildDocumentUriUsingTree(accesso.uri,
                        DocumentsContract.getTreeDocumentId(accesso.uri));
                Uri created = DocumentsContract.createDocument(getContentResolver(), parent, "text/plain", "dalla-prova.txt");
                try (OutputStream output = getContentResolver().openOutputStream(created)) {
                    output.write(bytes);
                }
            }
            dico("scritto=si");
        } catch (Exception e) {
            dico("scritto=no " + e);
        }
    }

    /** Dal fornitore di Ortix: «dalla-prova.txt» finisce in «archivio»; la seconda volta lì c'è già. */
    private void sposta() {
        try {
            Uri tree = DocumentsContract.buildTreeDocumentUri("it.ortix.file.cartelle", getPackageName() + ":");
            String root = DocumentsContract.getTreeDocumentId(tree);
            Uri parent = DocumentsContract.buildDocumentUriUsingTree(tree, root);
            Uri file = DocumentsContract.buildDocumentUriUsingTree(tree, root + "dalla-prova.txt");
            Uri archive = DocumentsContract.buildDocumentUriUsingTree(tree, root + "archivio");
            int flags = -1;
            try (Cursor cursor = getContentResolver().query(file,
                    new String[]{DocumentsContract.Document.COLUMN_FLAGS}, null, null, null)) {
                if (cursor != null && cursor.moveToFirst()) flags = cursor.getInt(0);
            }
            dico("si_sposta=" + (flags >= 0 && (flags & DocumentsContract.Document.FLAG_SUPPORTS_MOVE) != 0));
            try (Cursor cursor = getContentResolver().query(archive, null, null, null, null)) {
                if (cursor == null || !cursor.moveToFirst()) throw new java.io.FileNotFoundException();
            } catch (Exception e) {
                archive = DocumentsContract.createDocument(getContentResolver(), parent,
                        DocumentsContract.Document.MIME_TYPE_DIR, "archivio");
            }
            Uri moved = DocumentsContract.moveDocument(getContentResolver(), file, parent, archive);
            dico("spostato=" + (moved == null ? "no" : DocumentsContract.getDocumentId(moved)));
        } catch (Exception e) {
            dico("spostato=no " + e);
        }
    }

    /** Senza passare dal client: tutto questo deve fallire. */
    private void vietato() {
        StringBuilder text = new StringBuilder("VIETATI");
        String[] uris = {
                "content://it.ortix.file.centro/v1/stato", "content://it.ortix.file.centro/v1/chiave",
                "content://it.ortix.file.centro/v9/stato",
                "content://it.ortix.file.cartelle/tree/it.ortix.note%3A/document/it.ortix.note%3A/children",
                "content://it.ortix.file.cartelle/tree/it.ortix.prova%3A/document/it.ortix.prova%3A..%2F..%2FDCIM/children",
        };
        for (String uri : uris) {
            String result;
            try (Cursor cursor = getContentResolver().query(Uri.parse(uri), null, null, null, null)) {
                result = cursor == null ? "null" : "RISPOSTA con " + cursor.getCount() + " righe";
            } catch (Exception e) {
                result = "rifiutato: " + e.getClass().getSimpleName() + " " + e.getMessage();
            }
            text.append("\n").append(uri.substring(10)).append(" -> ").append(result);
        }
        dico(text.toString());
    }

    private void dico(String text) {
        for (String line : text.split("\n")) Log.i("ProvaCentro", line);
        runOnUiThread(() -> testo.setText(text));
    }
}
