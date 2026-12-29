package it.ortix.file.catalogo

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import it.ortix.centro.CentroOrtix
import it.ortix.file.catalogo.Catalogo.esadecimale
import java8.nio.file.Paths
import me.zhanghai.android.files.file.MimeType
import me.zhanghai.android.files.file.fileProviderUri
import java.io.File
import java.security.MessageDigest

/** Quello che del catalogo dipende da Android. */
object Pacchetti {
    private fun versionCode(info: PackageInfo): Long =
        if (Build.VERSION.SDK_INT >= 28) info.longVersionCode
        else @Suppress("DEPRECATION") info.versionCode.toLong()

    fun installato(context: Context, pacchetto: String): Catalogo.Pacchetto? = try {
        val info = context.packageManager.getPackageInfo(pacchetto, 0)
        Catalogo.Pacchetto(pacchetto, versionCode(info), CentroOrtix.impronta(context, pacchetto))
    } catch (e: PackageManager.NameNotFoundException) {
        null
    }

    /** Legge un APK non installato; Android ne verifica la firma mentre raccoglie il certificato. */
    @Suppress("DEPRECATION")
    fun apk(context: Context, file: File): Catalogo.Pacchetto? {
        // Con il solo GET_SIGNING_CERTIFICATES alcune versioni non danno il certificato di un file.
        val flags = PackageManager.GET_SIGNATURES or
            if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES else 0
        val info = context.packageManager.getPackageArchiveInfo(file.path, flags) ?: return null
        val firme = (if (Build.VERSION.SDK_INT >= 28) info.signingInfo?.apkContentsSigners else null)
            ?: info.signatures
        val impronta = firme?.singleOrNull()?.let {
            MessageDigest.getInstance("SHA-256").digest(it.toByteArray()).esadecimale()
        }
        return Catalogo.Pacchetto(info.packageName, versionCode(info), impronta)
    }

    /**
     * La conferma di Android. Non ACTION_VIEW: per gli APK risponderebbe anche il lettore di
     * archivi di Ortix.
     */
    @Suppress("DEPRECATION")
    fun installer(apk: File): Intent = Intent(Intent.ACTION_INSTALL_PACKAGE)
        .setDataAndType(Paths.get(apk.path).fileProviderUri, MimeType.APK.value)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)

    private fun preferenze(context: Context) = context.getSharedPreferences("catalogo", Context.MODE_PRIVATE)

    fun cartella(context: Context): File? = preferenze(context).getString("cartella", null)?.let(::File)

    fun scegli(context: Context, cartella: File) {
        preferenze(context).edit().putString("cartella", cartella.path).apply()
    }
}
