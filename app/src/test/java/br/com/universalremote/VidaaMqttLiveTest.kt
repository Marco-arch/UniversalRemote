package br.com.universalremote

import org.eclipse.paho.client.mqttv3.MqttClient
import org.eclipse.paho.client.mqttv3.MqttConnectOptions
import org.eclipse.paho.client.mqttv3.persist.MemoryPersistence
import org.junit.Test
import java.io.File
import java.io.FileInputStream
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.cert.X509Certificate
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager

class VidaaMqttLiveTest {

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

    private fun isTvReachable(): Boolean {
        return try {
            java.net.Socket().use {
                it.connect(java.net.InetSocketAddress("192.168.0.102", 36669), 300)
                true
            }
        } catch (_: Exception) {
            false
        }
    }

    @Test
    fun testLiveConnectionToTv() {
        org.junit.Assume.assumeTrue("TV 192.168.0.102:36669 must be reachable for live test", isTvReachable())
        val pattern = "38D65DC30F45109A369A86FCE866A85B"
        val valueSuffix = "h!i@s#\$v%i^d&a*a"
        val xorConstant = 0x569814772b03a968L
        val now = System.currentTimeMillis() / 1000L

        val p12File = File("src/main/assets/certs/client_mobile_android.p12")
        require(p12File.exists()) { "p12 file not found at ${p12File.absolutePath}" }

        val keyStore = KeyStore.getInstance("PKCS12")
        FileInputStream(p12File).use {
            keyStore.load(it, "186e990688070325a1c4b0ce275d2388".toCharArray())
        }

        val kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm())
        kmf.init(keyStore, "186e990688070325a1c4b0ce275d2388".toCharArray())

        val trustAll = arrayOf<TrustManager>(object : X509TrustManager {
            override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) {}
            override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {}
            override fun getAcceptedIssuers(): Array<X509Certificate> = arrayOf()
        })

        val sslContext = SSLContext.getInstance("TLS")
        sslContext.init(kmf.keyManagers, trustAll, SecureRandom())

        val macs = listOf("e0:3e:cb:e6:43:14", "c4:08:26:9d:e9:48", "e03ecbe64314", "c408269de948", "E0:3E:CB:E6:43:14", "C4:08:26:9D:E9:48")
        val brands = listOf("his", "tos")
        val valBrands = listOf("his", "tos")

        var connected = false
        for (mac in macs) {
            for (brand in brands) {
                for (vb in valBrands) {
                    val race = "$pattern\$$mac"
                    val raceMd5 = md5(race).take(6)
                    val clientId = "$mac\$$brand\$$raceMd5" + "_vidaacommon_001"

                    val xorTime = now xor xorConstant
                    val username = "$brand\$$xorTime"

                    val rem = sumOfDigits(now) % 10
                    val value = "$vb$rem$valueSuffix"
                    val valueMd5 = md5(value).take(6)
                    val password = md5("$now\$$valueMd5")

                    val client = MqttClient("ssl://192.168.0.102:36669", clientId, MemoryPersistence())
                    val options = MqttConnectOptions().apply {
                        socketFactory = sslContext.socketFactory
                        userName = username
                        this.password = password.toCharArray()
                        isCleanSession = true
                        connectionTimeout = 2
                        isHttpsHostnameVerificationEnabled = false
                    }

                    try {
                        println("Trying mac=$mac brand=$brand vb=$vb...")
                        client.connect(options)
                        println("SUCCESS! CONNECTED! mac=$mac brand=$brand vb=$vb clientId=$clientId")
                        connected = true
                        client.disconnect()
                        return
                    } catch (e: Exception) {
                        // ignore and continue
                    }
                }
            }
        }
        assert(connected) { "No credentials matched!" }
    }

    @Test
    fun testTriggerPinOnScreen() {
        org.junit.Assume.assumeTrue("TV 192.168.0.102:36669 must be reachable for live test", isTvReachable())
        val mac = "e0:3e:cb:e6:43:14"
        val brand = "tos"
        val pattern = "38D65DC30F45109A369A86FCE866A85B"
        val valueSuffix = "h!i@s#\$v%i^d&a*a"
        val xorConstant = 0x569814772b03a968L
        val now = System.currentTimeMillis() / 1000L

        val p12File = File("src/main/assets/certs/client_mobile_android.p12")
        val keyStore = KeyStore.getInstance("PKCS12")
        FileInputStream(p12File).use {
            keyStore.load(it, "186e990688070325a1c4b0ce275d2388".toCharArray())
        }

        val kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm())
        kmf.init(keyStore, "186e990688070325a1c4b0ce275d2388".toCharArray())

        val trustAll = arrayOf<TrustManager>(object : X509TrustManager {
            override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) {}
            override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {}
            override fun getAcceptedIssuers(): Array<X509Certificate> = arrayOf()
        })

        val sslContext = SSLContext.getInstance("TLS")
        sslContext.init(kmf.keyManagers, trustAll, SecureRandom())

        val race = "$pattern\$$mac"
        val raceMd5 = md5(race).take(6)
        val clientId = "$mac\$$brand\$$raceMd5" + "_vidaacommon_001"

        val xorTime = now xor xorConstant
        val username = "$brand\$$xorTime"

        val rem = sumOfDigits(now) % 10
        val value = "$brand$rem$valueSuffix"
        val valueMd5 = md5(value).take(6)
        val password = md5("$now\$$valueMd5")

        val client = MqttClient("ssl://192.168.0.102:36669", clientId, MemoryPersistence())
        val options = MqttConnectOptions().apply {
            socketFactory = sslContext.socketFactory
            userName = username
            this.password = password.toCharArray()
            isCleanSession = true
            connectionTimeout = 5
            isHttpsHostnameVerificationEnabled = false
        }

        println("Connecting to TV to trigger PIN...")
        client.connect(options)
        println("Connected! Subscribing to auth topics...")

        val authTopic = "/remoteapp/mobile/$clientId/ui_service/data/authentication"
        val connectRespTopic = "/remoteapp/mobile/$clientId/ui_service/data/vidaa_app_connect"

        client.subscribe(authTopic) { topic, message ->
            println("RECEIVED AUTH NOTIFICATION (PIN is showing on TV!): ${String(message.payload)}")
        }
        client.subscribe(connectRespTopic) { topic, message ->
            println("RECEIVED VIDAA CONNECT RESPONSE: ${String(message.payload)}")
        }

        val triggerTopic = "/remoteapp/tv/ui_service/$clientId/actions/vidaa_app_connect"
        val payload = "{\"app_version\": 2, \"connect_result\": 0, \"device_type\": \"Mobile App\"}"
        println("Publishing trigger to $triggerTopic...")
        client.publish(triggerTopic, payload.toByteArray(), 0, false)

        Thread.sleep(3000)
        client.disconnect()
        println("Done!")
    }

    @Test
    fun testSendLiveKey() {
        org.junit.Assume.assumeTrue("TV 192.168.0.102:36669 must be reachable for live test", isTvReachable())
        val mac = "e0:3e:cb:e6:43:14"
        val brand = "tos"
        val pattern = "38D65DC30F45109A369A86FCE866A85B"
        val valueSuffix = "h!i@s#\$v%i^d&a*a"
        val xorConstant = 0x569814772b03a968L
        val now = System.currentTimeMillis() / 1000L

        val p12File = File("src/main/assets/certs/client_mobile_android.p12")
        val keyStore = KeyStore.getInstance("PKCS12")
        FileInputStream(p12File).use {
            keyStore.load(it, "186e990688070325a1c4b0ce275d2388".toCharArray())
        }

        val kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm())
        kmf.init(keyStore, "186e990688070325a1c4b0ce275d2388".toCharArray())

        val trustAll = arrayOf<TrustManager>(object : X509TrustManager {
            override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) {}
            override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {}
            override fun getAcceptedIssuers(): Array<X509Certificate> = arrayOf()
        })

        val sslContext = SSLContext.getInstance("TLS")
        sslContext.init(kmf.keyManagers, trustAll, SecureRandom())

        val race = "$pattern\$$mac"
        val raceMd5 = md5(race).take(6)
        val clientId = "$mac\$$brand\$$raceMd5" + "_vidaacommon_001"

        val xorTime = now xor xorConstant
        val username = "$brand\$$xorTime"

        val rem = sumOfDigits(now) % 10
        val value = "$brand$rem$valueSuffix"
        val valueMd5 = md5(value).take(6)
        val password = md5("$now\$$valueMd5")

        val client = MqttClient("ssl://192.168.0.102:36669", clientId, MemoryPersistence())
        val options = MqttConnectOptions().apply {
            socketFactory = sslContext.socketFactory
            userName = username
            this.password = password.toCharArray()
            isCleanSession = true
            connectionTimeout = 5
            isHttpsHostnameVerificationEnabled = false
        }

        println("Connecting to TV to send key...")
        client.connect(options)
        println("Connected to TV!")

        val remoteTopic = "/remoteapp/tv/remote_service/$clientId/actions/sendkey"
        val uiTopic = "/remoteapp/tv/ui_service/$clientId/actions/sendkey"

        println("Publishing plain text KEY_VOLUMEUP to $remoteTopic")
        client.publish(remoteTopic, "KEY_VOLUMEUP".toByteArray(Charsets.UTF_8), 0, false)
        Thread.sleep(500)
        println("Publishing plain text KEY_VOLUMEUP to $uiTopic")
        client.publish(uiTopic, "KEY_VOLUMEUP".toByteArray(Charsets.UTF_8), 0, false)
        Thread.sleep(500)

        client.disconnect()
        println("Send key test complete!")
    }
}
