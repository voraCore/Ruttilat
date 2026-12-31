package com.ruttilat.studio.data

import android.content.Context
import android.os.Build
import com.ruttilat.studio.R
import java.net.InetAddress
import java.net.Socket
import java.security.KeyStore
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocketFactory
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager

/**
 * Android 6 and 7.0 were made before ISRG Root X1, the authority behind most publishers, their file stores and the site of the app.
 * It is added to the ones the system knows, as every later version does.
 */
internal object LegacyPublisherTls {
    fun install(context: Context) {
        if (Build.VERSION.SDK_INT >= 26) return
        val original = HttpsURLConnection.getDefaultSSLSocketFactory()
        if (original is CompleteSocketFactory) return
        HttpsURLConnection.setDefaultSSLSocketFactory(CompleteSocketFactory(original) {
            val roots = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm()).apply {
                init(null as KeyStore?)
            }.trustManagers.filterIsInstance<X509TrustManager>().single().acceptedIssuers
            val isrg = context.resources.openRawResource(R.raw.isrg_root_x1).use {
                CertificateFactory.getInstance("X.509").generateCertificate(it) as X509Certificate
            }
            if (isrg in roots) original else SSLContext.getInstance("TLS").apply {
                init(null, publisherTrust(roots, isrg).trustManagers, null)
            }.socketFactory
        })
    }

    /** Use the platform's certificate-path validator with its existing anchors plus the official CA. */
    internal fun publisherTrust(roots: Array<X509Certificate>, isrg: X509Certificate): TrustManagerFactory {
        val store = KeyStore.getInstance(KeyStore.getDefaultType()).apply {
            load(null, null)
            roots.forEachIndexed { index, cert -> setCertificateEntry("system-$index", cert) }
            setCertificateEntry("isrg-root-x1", isrg)
        }
        return TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm()).apply { init(store) }
    }

    // Read at the first connection, not while the app opens. Android still checks the name of the host.
    private class CompleteSocketFactory(private val platform: SSLSocketFactory, create: () -> SSLSocketFactory) : SSLSocketFactory() {
        private val complete by lazy(create)

        override fun createSocket(socket: Socket, host: String, port: Int, autoClose: Boolean): Socket = complete.createSocket(socket, host, port, autoClose)
        override fun createSocket(host: String, port: Int): Socket = complete.createSocket(host, port)
        override fun createSocket(host: String, port: Int, local: InetAddress, localPort: Int): Socket = complete.createSocket(host, port, local, localPort)
        override fun createSocket(): Socket = complete.createSocket()
        override fun createSocket(address: InetAddress, port: Int): Socket = complete.createSocket(address, port)
        override fun createSocket(address: InetAddress, port: Int, local: InetAddress, localPort: Int): Socket = complete.createSocket(address, port, local, localPort)
        override fun getDefaultCipherSuites(): Array<String> = platform.defaultCipherSuites
        override fun getSupportedCipherSuites(): Array<String> = platform.supportedCipherSuites
    }
}
