package it.ortix.file.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp

fun Context.haAccessoAiFile(): Boolean =
    if (Build.VERSION.SDK_INT >= 30) {
        Environment.isExternalStorageManager()
    } else {
        checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
    }

/** Senza questo permesso non si può fare niente: lo dicono allo stesso modo tutte le schermate. */
@Composable
fun Schermata.ServeAccesso(onResult: () -> Unit) {
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { onResult() }
    Riquadro {
        Text("Serve l'accesso ai file", style = MaterialTheme.typography.titleMedium)
        Text(
            "Per mostrare, copiare e spostare i tuoi file l'app ha bisogno del permesso di accesso a " +
                "tutti i file. Niente lascia il telefono finché non attivi tu la sincronizzazione o " +
                "un collegamento di rete."
        )
        Button(onClick = {
            if (Build.VERSION.SDK_INT >= 30) {
                startActivity(
                    Intent(
                        Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                        Uri.parse("package:$packageName")
                    )
                )
            } else {
                launcher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
            }
        }) { Text("Concedi l'accesso") }
    }
}

/** Tutta la riga accende e spegne, così il bersaglio è grande. */
@Composable
fun Interruttore(
    title: String, subtitle: String?, checked: Boolean, enabled: Boolean = true, icon: Int? = null,
    onChange: (Boolean) -> Unit
) {
    Row(
        Modifier.fillMaxWidth()
            .toggleable(checked, enabled = enabled, role = Role.Switch, onValueChange = onChange)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        if (icon != null) {
            Icon(painterResource(icon), null, Modifier.size(24.dp), MaterialTheme.colorScheme.primary)
        }
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (subtitle != null) {
                Text(
                    subtitle, style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        Switch(checked, null, enabled = enabled)
    }
}

@Composable
fun Gruppo(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) = Card(
    modifier.fillMaxWidth(),
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    content = content
)

class Conferma(val title: String, val text: String, val confirm: String, val action: () -> Unit)

@Composable
fun DialogoConferma(question: Conferma?, close: () -> Unit) {
    if (question == null) return
    AlertDialog(
        onDismissRequest = close, title = { Text(question.title) }, text = { Text(question.text) },
        confirmButton = {
            TextButton(onClick = {
                close()
                question.action()
            }) { Text(question.confirm) }
        },
        dismissButton = { TextButton(onClick = close) { Text("Annulla") } }
    )
}

fun file(count: Int): String = if (count == 1) "1 file" else "%,d file".format(java.util.Locale.ITALY, count)
