package it.ortix.file.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/** Dove trovare il sorgente del motore e i testi delle licenze di ciò che contiene. */
class LicenzeActivity : Schermata() {
    @Composable
    override fun Contenuto() {
        val parts = remember {
            assets.open("licenze-syncthing.txt").bufferedReader().use { it.readText() }.split("\n\n")
        }
        // La modifica viaggia dentro l'app: chi riceve l'APK ha il sorgente che è cambiato.
        val patch = remember {
            assets.open("syncthing-nat-lucchetto.patch").bufferedReader().use { it.readText() }
        }
        Pagina("Motore Syncthing", ::finish) { padding ->
            LazyColumn(
                Modifier.padding(padding).padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                item {
                    Text(
                        "Syncthing 2.2.0, con licenza Mozilla Public License 2.0 e una modifica di Ortix: un " +
                            "router che non risponde non blocca più il motore. Gira come programma " +
                            "separato. Ortix non è affiliata al progetto Syncthing."
                    )
                }
                item {
                    TextButton(onClick = { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(SORGENTE))) }) {
                        Text("Codice sorgente")
                    }
                }
                item { Text("La modifica", style = MaterialTheme.typography.titleSmall) }
                item { Text(patch, style = MaterialTheme.typography.bodySmall) }
                items(parts) { Text(it, style = MaterialTheme.typography.bodySmall) }
            }
        }
    }

    private companion object {
        const val SORGENTE = "https://github.com/syncthing/syncthing/releases/tag/v2.2.0"
    }
}
