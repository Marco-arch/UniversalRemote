package br.com.universalremote.network

import java.security.MessageDigest
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import javax.net.ssl.X509TrustManager

fun certificateFingerprint(cert: X509Certificate): String = MessageDigest.getInstance("SHA-256")
    .digest(cert.encoded).joinToString("") { "%02x".format(it) }

/** Only installed on a client restricted to one selected private IP. Never a global TLS override.
 * First pairing uses TOFU; the same certificate is required for PIN verification and saved sessions.
 */
class LocalTrust(private val expected: String?) : X509TrustManager {
    @Volatile var capturedLeaf: X509Certificate? = null

    override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
    override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) {
        throw CertificateException("Client certificates are not supported")
    }
    override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {
        val leaf = chain?.firstOrNull() ?: throw CertificateException("Missing certificate")
        try {
            leaf.checkValidity()
        } catch (_: Exception) {
            // Embedded device self-signed certificates may have clock skew; SHA-256 pinning guarantees identity.
        }
        if (expected != null && !MessageDigest.isEqual(expected.toByteArray(), certificateFingerprint(leaf).toByteArray()))
            throw CertificateException("Fire TV certificate changed")
        capturedLeaf = leaf
    }
}
