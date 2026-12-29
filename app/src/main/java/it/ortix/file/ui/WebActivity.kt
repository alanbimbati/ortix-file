package it.ortix.file.ui

import android.annotation.SuppressLint
import android.net.Uri
import android.net.http.SslError
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.SslErrorHandler
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import it.ortix.file.motore.Motore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream
import java.io.IOException
import java.security.MessageDigest
import java.security.cert.CertificateFactory

/** La pagina di Syncthing del motore interno. Non esce mai da 127.0.0.1. */
class WebActivity : Schermata() {
    private class Pagina(val url: String, val base: Uri, val certificate: String)

    @Composable
    override fun Contenuto() {
        val page by produceState<Result<Pagina>?>(null) {
            value = withContext(Dispatchers.IO) {
                try {
                    val engine = Motore(this@WebActivity)
                    val (url, _, certificate) = engine.collegamento()
                    // Un codice che vale una volta sola: chiave e password non passano dalla pagina.
                    Result.success(Pagina("$url/?token=${engine.comandi().loginToken()}", Uri.parse(url), certificate))
                } catch (e: IOException) {
                    Result.failure(e)
                }
            }
        }
        Pagina("Pagina di Syncthing", ::finish) { padding ->
            page?.fold(
                { current -> AndroidView({ web(current) }, Modifier.padding(padding).fillMaxSize()) },
                { Text("La sincronizzazione è spenta: accendila per aprire questa pagina.", Modifier.padding(padding).padding(16.dp)) }
            )
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun web(page: Pagina) = WebView(this).apply {
        layoutParams = ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
        )
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.allowFileAccess = false
        settings.allowContentAccess = false
        webViewClient = object : WebViewClient() {
            /** Il certificato è fatto in casa: va bene solo se è proprio quello del motore. */
            @SuppressLint("WebViewClientOnReceivedSslError")
            override fun onReceivedSslError(view: WebView, handler: SslErrorHandler, error: SslError) {
                if (isLocal(Uri.parse(error.url)) && impronta(error) == page.certificate) handler.proceed()
                else handler.cancel()
            }

            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) =
                !isLocal(request.url)

            private fun isLocal(uri: Uri) = uri.scheme == page.base.scheme && uri.authority == page.base.authority
        }
        loadUrl(page.url)
    }

    private fun impronta(error: SslError): String? {
        val bytes = android.net.http.SslCertificate.saveState(error.certificate)
            ?.getByteArray("x509-certificate") ?: return null
        val certificate = CertificateFactory.getInstance("X.509").generateCertificate(ByteArrayInputStream(bytes))
        return MessageDigest.getInstance("SHA-256").digest(certificate.encoded)
            .joinToString(":") { "%02X".format(it) }
    }

    override fun onDestroy() {
        if (isFinishing) CookieManager.getInstance().removeAllCookies(null)
        super.onDestroy()
    }
}
