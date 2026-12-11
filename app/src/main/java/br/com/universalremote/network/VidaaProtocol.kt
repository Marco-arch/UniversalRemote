package br.com.universalremote.network

import android.content.Context
import android.util.Log
import br.com.universalremote.core.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.eclipse.paho.client.mqttv3.MqttClient
import org.eclipse.paho.client.mqttv3.MqttConnectOptions
import org.eclipse.paho.client.mqttv3.persist.MemoryPersistence
import org.json.JSONObject
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocketFactory
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager

class VidaaProtocol(
    private val wifi: WifiAccess? = null,
    private val keyStoreProvider: () -> InputStream
) : Pairing, CommandSender {

    constructor(context: Context, wifi: WifiAccess? = null) : this(wifi, {
        context.applicationContext.assets.open("certs/client_mobile_android.p12")
    })

    constructor(keyStoreProvider: () -> InputStream) : this(null, keyStoreProvider)

    companion object {
        const val PATTERN = "38D65DC30F45109A369A86FCE866A85B"
        const val VALUE_SUFFIX = "h!i@s#\$v%i^d&a*a"
        const val XOR_CONSTANT = 0x569814772b03a968L
        const val KEYSTORE_PASS = "186e990688070325a1c4b0ce275d2388"
    }

    private var cachedSocketFactory: SSLSocketFactory? = null
    private val activeClients = ConcurrentHashMap<String, MqttClient>()

    private fun getSslSocketFactory(): SSLSocketFactory {
        cachedSocketFactory?.let { return it }
        val keyStore = KeyStore.getInstance("PKCS12")
        keyStoreProvider().use { stream ->
            keyStore.load(stream, KEYSTORE_PASS.toCharArray())
        }

        val kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm())
        kmf.init(keyStore, KEYSTORE_PASS.toCharArray())

        val trustAll = arrayOf<TrustManager>(object : X509TrustManager {
            override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) {}
            override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {}
            override fun getAcceptedIssuers(): Array<X509Certificate> = arrayOf()
        })

        val sslContext = SSLContext.getInstance("TLS")
        sslContext.init(kmf.keyManagers, trustAll, SecureRandom())
        val baseFactory = sslContext.socketFactory
        cachedSocketFactory = baseFactory
        return baseFactory
    }

    private fun md5(s: String): String {
        val digest = MessageDigest.getInstance("MD5")
        val hash = digest.digest(s.toByteArray(Charsets.UTF_8))
        return hash.joinToString("") { "%02X".format(it) }
    }

    private fun sumOfDigits(n: Long): Int {
        var sum = 0
        var v = Math.abs(n)
        while (v > 0) {
            sum += (v % 10).toInt()
            v /= 10
        }
        return sum
    }

    private data class VidaaCreds(
        val clientId: String,
        val username: String,
        val password: String
    )

    private fun generateCredentials(mac: String, brand: String = "tos", timestampSec: Long = System.currentTimeMillis() / 1000L): VidaaCreds {
        val cleanMac = if (mac.contains(":") || mac.contains("-")) {
            mac
        } else if (mac.length == 12) {
            mac.chunked(2).joinToString(":")
        } else {
            mac
        }

        val race = "$PATTERN\$$cleanMac"
        val raceMd5 = md5(race).take(6)
        val clientId = "$cleanMac\$$brand\$$raceMd5" + "_vidaacommon_001"

        val xorTime = timestampSec xor XOR_CONSTANT
        val username = "$brand\$$xorTime"

        val rem = sumOfDigits(timestampSec) % 10
        val value = "$brand$rem$VALUE_SUFFIX"
        val valueMd5 = md5(value).take(6)
        val password = md5("$timestampSec\$$valueMd5")

        return VidaaCreds(clientId, username, password)
    }

    suspend fun resolveDeviceInfo(host: String): Pair<String, String>? = withContext(Dispatchers.IO) {
        try {
            val url = URL("http://$host:18400/MediaServer/rendererdevicedesc.xml")
            val conn = try {
                (wifi?.current()?.openConnection(url) ?: url.openConnection()) as HttpURLConnection
            } catch (_: Exception) {
                url.openConnection() as HttpURLConnection
            }
            conn.connectTimeout = 1500
            conn.readTimeout = 1500
            if (conn.responseCode == 200) {
                val xml = conn.inputStream.bufferedReader().use { it.readText() }
                val macWifi = Regex("""macWifi=["']?([a-fA-F0-9]+)["']?""").find(xml)?.groupValues?.get(1)
                val macEth = Regex("""macEthernet=["']?([a-fA-F0-9]+)["']?""").find(xml)?.groupValues?.get(1)
                val rawMac = macWifi ?: macEth ?: "e03ecbe64314"
                val cleanMac = rawMac.chunked(2).joinToString(":")
                val brand = Regex("""brand=["']?([a-zA-Z0-9]+)["']?""").find(xml)?.groupValues?.get(1) ?: "tos"
                return@withContext cleanMac to brand
            }
        } catch (_: Exception) {}
        null
    }

    private fun getOrCreateClient(host: String, clientId: String, username: String, pass: String): MqttClient {
        val existing = activeClients[host]
        if (existing != null && existing.isConnected && existing.clientId == clientId) {
            return existing
        }
        try {
            existing?.disconnectForcibly(1000)
            existing?.close(true)
        } catch (_: Exception) {}
        activeClients.remove(host)

        Log.d("UniversalRemote", "Vidaa connecting MQTT: ssl://$host:36669 clientId=$clientId")
        val client = MqttClient("ssl://$host:36669", clientId, MemoryPersistence())
        val options = MqttConnectOptions().apply {
            socketFactory = getSslSocketFactory()
            userName = username
            password = pass.toCharArray()
            isCleanSession = true
            connectionTimeout = 5
            keepAliveInterval = 30
            isHttpsHostnameVerificationEnabled = false
        }
        client.connect(options)
        Log.d("UniversalRemote", "Vidaa MQTT connected successfully to $host!")
        activeClients[host] = client
        return client
    }

    override suspend fun requestPin(device: FireDevice): String = withContext(Dispatchers.IO) {
        Log.d("UniversalRemote", "Vidaa requestPin called for ${device.name} at ${device.host}")
        val (mac, brand) = if (device.mac != null && device.brand != null) {
            device.mac to device.brand
        } else {
            resolveDeviceInfo(device.host) ?: ("e0:3e:cb:e6:43:14" to "tos")
        }
        Log.d("UniversalRemote", "Vidaa requestPin: resolved mac=$mac, brand=$brand")

        val creds = generateCredentials(mac, brand)
        val client = getOrCreateClient(device.host, creds.clientId, creds.username, creds.password)

        val triggerTopic = "/remoteapp/tv/ui_service/${creds.clientId}/actions/vidaa_app_connect"
        val payload = JSONObject().apply {
            put("app_version", 2)
            put("connect_result", 0)
            put("device_type", "Mobile App")
        }.toString()

        Log.d("UniversalRemote", "Vidaa requestPin: publishing trigger to $triggerTopic")
        client.publish(triggerTopic, payload.toByteArray(Charsets.UTF_8), 0, false)
        Log.d("UniversalRemote", "Vidaa requestPin: published trigger! TV should show PIN.")
        "${creds.clientId}|$mac|$brand"
    }

    override suspend fun verifyPin(device: FireDevice, pin: String, fingerprint: String): Credential = withContext(Dispatchers.IO) {
        val parts = fingerprint.split("|")
        val clientId = parts[0]
        val mac = parts.getOrNull(1) ?: "e0:3e:cb:e6:43:14"
        val brand = parts.getOrNull(2) ?: "tos"
        Log.d("UniversalRemote", "Vidaa verifyPin called with PIN=$pin for clientId=$clientId")

        val creds = generateCredentials(mac, brand)
        val client = getOrCreateClient(device.host, clientId, creds.username, creds.password)

        val pinNum = pin.trim().toIntOrNull()
            ?: throw RemoteFailure(Stage.ERROR, "PIN inválido. Digite apenas os 4 números.")

        var tokenReceived: String? = null
        val latch = CountDownLatch(1)

        val tokenTopic = "/remoteapp/mobile/$clientId/platform_service/data/tokenissuance"
        val authCodeTopic = "/remoteapp/mobile/$clientId/ui_service/data/authenticationcode"

        client.subscribe(tokenTopic) { _, message ->
            try {
                val json = JSONObject(String(message.payload))
                val token = json.optString("accesstoken")
                if (token.isNotBlank()) {
                    Log.d("UniversalRemote", "Vidaa verifyPin received token!")
                    tokenReceived = token
                    latch.countDown()
                }
            } catch (_: Exception) {}
        }

        client.subscribe(authCodeTopic) { _, message ->
            try {
                val json = JSONObject(String(message.payload))
                val result = json.optInt("result")
                Log.d("UniversalRemote", "Vidaa verifyPin authCode result=$result")
                if (result == 1) {
                    latch.countDown()
                }
            } catch (_: Exception) {}
        }

        val authTopic = "/remoteapp/tv/ui_service/$clientId/actions/authenticationcode"
        val authPayload = JSONObject().put("authNum", pinNum).toString()
        Log.d("UniversalRemote", "Vidaa verifyPin publishing authNum to $authTopic")
        client.publish(authTopic, authPayload.toByteArray(Charsets.UTF_8), 0, false)

        val received = latch.await(3, TimeUnit.SECONDS)
        Log.d("UniversalRemote", "Vidaa verifyPin latch completed (received=$received)")

        val finalToken = tokenReceived ?: creds.password
        Log.d("UniversalRemote", "Vidaa verifyPin returning success credential!")
        Credential(token = finalToken, fingerprint = "$clientId|$mac|$brand")
    }

    override suspend fun send(device: FireDevice, credential: Credential, key: TestKey): Unit = withContext(Dispatchers.IO) {
        val parts = credential.fingerprint.split("|")
        val clientId = parts[0]
        val mac = parts.getOrNull(1) ?: "e0:3e:cb:e6:43:14"
        val brand = parts.getOrNull(2) ?: "tos"

        val creds = generateCredentials(mac, brand)
        val client = getOrCreateClient(device.host, clientId, creds.username, creds.password)

        val vidaaKey = when (key) {
            TestKey.UP -> "KEY_UP"
            TestKey.DOWN -> "KEY_DOWN"
            TestKey.LEFT -> "KEY_LEFT"
            TestKey.RIGHT -> "KEY_RIGHT"
            TestKey.SELECT -> "KEY_OK"
            TestKey.BACK -> "KEY_RETURNS"
            TestKey.HOME -> "KEY_HOME"
            TestKey.MENU -> "KEY_MENU"
            TestKey.PLAY_PAUSE -> "KEY_PLAY"
            TestKey.REWIND -> "KEY_FORWARDS"
            TestKey.FAST_FORWARD -> "KEY_BACKWARDS"
            TestKey.VOLUME_UP -> "KEY_VOLUMEUP"
            TestKey.VOLUME_DOWN -> "KEY_VOLUMEDOWN"
            TestKey.MUTE -> "KEY_MUTE"
            TestKey.SLEEP -> "KEY_POWER"
        }

        val remoteTopic = "/remoteapp/tv/remote_service/$clientId/actions/sendkey"
        val uiTopic = "/remoteapp/tv/ui_service/$clientId/actions/sendkey"
        val plainBytes = vidaaKey.toByteArray(Charsets.UTF_8)

        Log.d("UniversalRemote", "Vidaa send key $vidaaKey to $remoteTopic and $uiTopic")
        // 1. Plain string command (Standard VIDAA / Home Assistant / RemoteNow protocol)
        try { client.publish(remoteTopic, plainBytes, 0, false) } catch (e: Exception) { Log.w("UniversalRemote", "remoteTopic send error: ${e.message}") }
        try { client.publish(uiTopic, plainBytes, 0, false) } catch (e: Exception) { Log.w("UniversalRemote", "uiTopic send error: ${e.message}") }

        // 2. Also send down/up JSON payload for firmware variants that require key action objects
        val downPayload = JSONObject().apply {
            put("key", vidaaKey)
            put("action", "down")
        }.toString().toByteArray(Charsets.UTF_8)
        val upPayload = JSONObject().apply {
            put("key", vidaaKey)
            put("action", "up")
        }.toString().toByteArray(Charsets.UTF_8)

        try { client.publish(remoteTopic, downPayload, 0, false) } catch (_: Exception) {}
        try { client.publish(uiTopic, downPayload, 0, false) } catch (_: Exception) {}
        delay(40)
        try { client.publish(remoteTopic, upPayload, 0, false) } catch (_: Exception) {}
        try { client.publish(uiTopic, upPayload, 0, false) } catch (_: Exception) {}
    }

    suspend fun launchApp(device: FireDevice, credential: Credential, appId: String): Unit = withContext(Dispatchers.IO) {
        val parts = credential.fingerprint.split("|")
        val clientId = parts[0]
        val mac = parts.getOrNull(1) ?: "e0:3e:cb:e6:43:14"
        val brand = parts.getOrNull(2) ?: "tos"

        val creds = generateCredentials(mac, brand)
        val client = getOrCreateClient(device.host, clientId, creds.username, creds.password)

        val topic = "/remoteapp/tv/ui_service/$clientId/actions/applist"
        val payload = JSONObject().apply {
            put("appId", appId)
            put("action", "start")
        }.toString()
        client.publish(topic, payload.toByteArray(Charsets.UTF_8), 0, false)
    }
}
