package br.com.universalremote.network

import br.com.universalremote.core.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.net.Proxy
import java.net.SocketTimeoutException
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLException

class AndroidLocalHttp(private val wifi: WifiAccess) : LocalHttp {
    @Volatile private var cachedClient: OkHttpClient? = null
    @Volatile private var cachedHost: String? = null
    @Volatile private var cachedFingerprint: String? = null
    @Volatile private var activeTrust: LocalTrust? = null

    private fun builder(host: String): OkHttpClient.Builder {
        require(DiscoveryParser.isLocalIpv4(host))
        return OkHttpClient.Builder().socketFactory(wifi.current().socketFactory).proxy(Proxy.NO_PROXY)
            .followRedirects(false).followSslRedirects(false).retryOnConnectionFailure(true)
            .connectTimeout(3, TimeUnit.SECONDS).readTimeout(3, TimeUnit.SECONDS).callTimeout(5, TimeUnit.SECONDS)
    }

    private fun getClient(host: String, expectedFingerprint: String?): Pair<OkHttpClient, LocalTrust> {
        val currentClient = cachedClient
        val currentTrust = activeTrust
        if (currentClient != null && currentTrust != null && cachedHost == host && cachedFingerprint == expectedFingerprint) {
            return currentClient to currentTrust
        }
        val trust = LocalTrust(expectedFingerprint)
        val tls = SSLContext.getInstance("TLS").apply { init(null, arrayOf(trust), SecureRandom()) }
        val newClient = builder(host)
            .sslSocketFactory(tls.socketFactory, trust)
            .hostnameVerifier { hostname, _ -> hostname == host }
            .connectionPool(okhttp3.ConnectionPool(5, 5, TimeUnit.MINUTES))
            .build()
        cachedClient = newClient
        cachedHost = host
        cachedFingerprint = expectedFingerprint
        activeTrust = trust
        return newClient to trust
    }

    override suspend fun postDirect(url: String): Boolean = withContext(Dispatchers.IO) {
        try {
            val client = OkHttpClient.Builder()
                .socketFactory(wifi.current().socketFactory)
                .proxy(Proxy.NO_PROXY)
                .connectTimeout(1500, TimeUnit.MILLISECONDS)
                .readTimeout(1500, TimeUnit.MILLISECONDS)
                .callTimeout(2, TimeUnit.SECONDS)
                .build()
            val req = Request.Builder()
                .url(url)
                .post("".toRequestBody("text/plain".toMediaType()))
                .build()
            client.newCall(req).execute().use { it.isSuccessful }
        } catch (_: Exception) {
            false
        }
    }

    override suspend fun wake(host: String) = withContext(Dispatchers.IO) {
        val client = builder(host).build()
        val emptyBody = "".toRequestBody("text/plain; charset=utf-8".toMediaType())
        val wakeUrls = listOf(
            "http://$host:8009/apps/FireTVRemote",
            "http://$host:8008/apps/system",
            "http://$host:8060/keypress/Home"
        )
        for (url in wakeUrls) {
            try {
                val request = Request.Builder()
                    .url(url)
                    .header("Origin", "package:com.amazon.whisperplay")
                    .header("Content-Type", "text/plain; charset=utf-8")
                    .post(emptyBody)
                    .build()
                client.newCall(request).execute().use { }
            } catch (_: Exception) { }
        }
        delay(400)
    }

    override suspend fun post(host: String, path: String, body: String, credential: Credential?, expectedFingerprint: String?): LocalResponse = withContext(Dispatchers.IO) {
        postInternal(host, path, body, credential, expectedFingerprint, retryOnWake = true)
    }

    private suspend fun postInternal(host: String, path: String, body: String, credential: Credential?, expectedFingerprint: String?, retryOnWake: Boolean): LocalResponse {
        val (client, trust) = getClient(host, expectedFingerprint)
        try {
            val request = Request.Builder().url("https://$host:8080$path")
                .header("X-Api-Key", "0987654321")
                .post(body.toRequestBody("application/json; charset=utf-8".toMediaType()))
                .apply { credential?.let { header("X-Client-Token", it.token) } }.build()
            client.newCall(request).execute().use { response ->
                val cert = (response.handshake?.peerCertificates?.firstOrNull() as? X509Certificate)
                    ?: trust.capturedLeaf
                    ?: throw RemoteFailure(Stage.ERROR, "Não foi possível verificar a identidade da conexão.")
                val bytes = response.body?.byteStream()?.readBounded(16385) ?: byteArrayOf()
                if (bytes.size > 16384) throw RemoteFailure(Stage.ERROR, "Resposta do aparelho excedeu o limite esperado.")
                return LocalResponse(response.code, bytes.toString(Charsets.UTF_8), certificateFingerprint(cert))
            }
        } catch (_: SSLException) {
            throw RemoteFailure(Stage.ERROR, "A identidade segura do aparelho mudou ou não pôde ser verificada. Esqueça o pareamento e confira o aparelho antes de tentar novamente.")
        } catch (_: SocketTimeoutException) {
            if (retryOnWake) {
                wake(host)
                return postInternal(host, path, body, credential, expectedFingerprint, retryOnWake = false)
            }
            throw RemoteFailure(Stage.DISCONNECTED, "A Smart TV não respondeu a tempo. Confira a rede Wi-Fi e tente novamente.")
        } catch (_: IOException) {
            if (retryOnWake) {
                wake(host)
                return postInternal(host, path, body, credential, expectedFingerprint, retryOnWake = false)
            }
            throw RemoteFailure(Stage.DISCONNECTED, "Serviço de controle da Smart TV indisponível. Mantenha a TV ligada e confira o Wi-Fi.")
        }
    }

    override suspend fun get(host: String, path: String, credential: Credential?, expectedFingerprint: String?): LocalResponse = withContext(Dispatchers.IO) {
        val (client, trust) = getClient(host, expectedFingerprint)
        try {
            val request = Request.Builder().url("https://$host:8080$path")
                .header("X-Api-Key", "0987654321")
                .get()
                .apply { credential?.let { header("X-Client-Token", it.token) } }.build()
            client.newCall(request).execute().use { response ->
                val cert = (response.handshake?.peerCertificates?.firstOrNull() as? X509Certificate)
                    ?: trust.capturedLeaf
                    ?: throw RemoteFailure(Stage.ERROR, "Não foi possível verificar a identidade da conexão.")
                val bytes = response.body?.byteStream()?.readBounded(65536) ?: byteArrayOf()
                LocalResponse(response.code, bytes.toString(Charsets.UTF_8), certificateFingerprint(cert))
            }
        } catch (_: SSLException) {
            throw RemoteFailure(Stage.ERROR, "A identidade segura do aparelho mudou ou não pôde ser verificada.")
        } catch (_: Exception) {
            LocalResponse(500, "", "")
        }
    }
}
