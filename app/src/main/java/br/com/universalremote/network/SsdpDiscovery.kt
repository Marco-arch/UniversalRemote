package br.com.universalremote.network

import android.content.Context
import android.net.wifi.WifiManager
import android.util.Log
import br.com.universalremote.core.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.SocketTimeoutException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

class SsdpDiscovery(
    context: Context,
    private val wifi: WifiAccess,
    private val identifier: DeviceIdentifier = DialDeviceIdentifier(),
) : DeviceDiscovery {
    private val wifiManager = context.applicationContext.getSystemService(WifiManager::class.java)

    private fun getSubnetPrefix(): String {
        try {
            val ipInt = wifiManager?.connectionInfo?.ipAddress ?: 0
            if (ipInt != 0) {
                val prefix = String.format(
                    java.util.Locale.US,
                    "%d.%d.%d.",
                    ipInt and 0xff,
                    ipInt shr 8 and 0xff,
                    ipInt shr 16 and 0xff
                )
                Log.d("UniversalRemote", "Subnet prefix from WifiManager: $prefix")
                return prefix
            }
        } catch (_: Exception) {}

        try {
            val wlan = java.net.NetworkInterface.getByName("wlan0")
            if (wlan != null) {
                for (addr in wlan.inetAddresses) {
                    if (addr is Inet4Address && !addr.isLoopbackAddress) {
                        val host = addr.hostAddress ?: continue
                        val prefix = host.substringBeforeLast('.') + "."
                        Log.d("UniversalRemote", "Subnet prefix from wlan0: $prefix")
                        return prefix
                    }
                }
            }
        } catch (_: Exception) {}

        Log.d("UniversalRemote", "Subnet prefix fallback: 192.168.0.")
        return "192.168.0."
    }

    private fun checkTvPort(network: android.net.Network, host: String, port: Int, timeoutMs: Int = 200): Boolean {
        return try {
            network.socketFactory.createSocket().use { socket ->
                socket.connect(InetSocketAddress(host, port), timeoutMs)
                true
            }
        } catch (_: Exception) {
            false
        }
    }

    override suspend fun discover(): List<FireDevice> = withContext(Dispatchers.IO) {
        val network = wifi.current()
        val multicast = wifiManager.createMulticastLock("smarttv-discovery").apply { setReferenceCounted(false) }
        val foundDevices = ConcurrentHashMap<String, FireDevice>()

        val client = OkHttpClient.Builder()
            .socketFactory(network.socketFactory)
            .proxy(Proxy.NO_PROXY)
            .followRedirects(false)
            .followSslRedirects(false)
            .connectTimeout(1200, TimeUnit.MILLISECONDS)
            .readTimeout(1500, TimeUnit.MILLISECONDS)
            .callTimeout(2, TimeUnit.SECONDS)
            .build()

        try {
            withTimeoutOrNull(4500) {
                coroutineScope {
                    // 1. Direct High-Speed Subnet Probe
                    launch {
                        val prefix = getSubnetPrefix()
                        val priorityIps = listOf(102, 100, 101, 103, 104, 105, 106, 107, 108, 109, 110, 111, 112, 115, 1, 2, 3, 4, 5, 10)
                        val remainingIps = (1..254).filterNot { priorityIps.contains(it) }
                        val orderedIps = (priorityIps + remainingIps).map { "$prefix$it" }

                        val sem = Semaphore(80)
                        coroutineScope {
                            orderedIps.map { host ->
                                async {
                                    sem.withPermit {
                                        ensureActive()
                                        if (foundDevices.values.any { it.host == host }) return@withPermit

                                        var matchedUrl: String? = null
                                        if (checkTvPort(network, host, 18400, 200)) {
                                            matchedUrl = "http://$host:18400/MediaServer/rendererdevicedesc.xml"
                                        } else if (checkTvPort(network, host, 8008, 200)) {
                                            matchedUrl = "http://$host:8008/ssdp/device-desc.xml"
                                        } else if (checkTvPort(network, host, 8060, 200)) {
                                            matchedUrl = "http://$host:8060/query/device-info"
                                        } else if (checkTvPort(network, host, 60000, 200)) {
                                            matchedUrl = "http://$host:60000/dd.xml"
                                        }

                                        if (matchedUrl != null) {
                                            Log.d("UniversalRemote", "Port open on $host! Fetching $matchedUrl")
                                            try {
                                                val req = Request.Builder()
                                                    .url(matchedUrl)
                                                    .header("Origin", "package:com.amazon.whisperplay")
                                                    .build()
                                                client.newCall(req).execute().use { resp ->
                                                    if (resp.isSuccessful) {
                                                        val xml = resp.body?.string() ?: return@use
                                                        val dev = identifier.identify(Advertisement(host, matchedUrl), xml)
                                                        if (dev != null) {
                                                            Log.d("UniversalRemote", "SUCCESS! Identified device directly: ${dev.name} at $host")
                                                            foundDevices[dev.id] = dev
                                                        }
                                                    }
                                                }
                                            } catch (e: Exception) {
                                                Log.w("UniversalRemote", "Error reading descriptor from $host: ${e.message}")
                                            }
                                        }
                                    }
                                }
                            }.awaitAll()
                        }
                    }

                    // 2. Multicast SSDP
                    launch {
                        try {
                            multicast.acquire()
                            DatagramSocket().use { socket ->
                                network.bindSocket(socket)
                                socket.soTimeout = 250
                                val targets = listOf(
                                    "ssdp:all",
                                    DiscoveryParser.DIAL,
                                    "upnp:rootdevice",
                                    "roku:ecp"
                                )
                                val destination = InetAddress.getByName("239.255.255.250")
                                targets.forEach { target ->
                                    val query = ("M-SEARCH * HTTP/1.1\r\nHOST: 239.255.255.250:1900\r\n" +
                                        "MAN: \"ssdp:discover\"\r\nMX: 2\r\nST: $target\r\n\r\n").toByteArray(Charsets.US_ASCII)
                                    socket.send(DatagramPacket(query, query.size, destination, 1900))
                                }
                                val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(2)
                                while (System.nanoTime() < deadline && foundDevices.size < 32) {
                                    ensureActive()
                                    val packet = DatagramPacket(ByteArray(8192), 8192)
                                    try {
                                        socket.receive(packet)
                                        if (packet.address !is Inet4Address) continue
                                        val source = packet.address.hostAddress ?: continue
                                        val ad = DiscoveryParser.advertisement(String(packet.data, 0, packet.length, Charsets.UTF_8), source)
                                        if (ad != null && (ad.location.contains(".xml") || ad.location.contains("desc") || ad.location.contains("device-info"))) {
                                            if (!foundDevices.values.any { it.host == ad.host }) {
                                                launch {
                                                    try {
                                                        client.newCall(Request.Builder().url(ad.location).build()).execute().use { resp ->
                                                            if (resp.isSuccessful) {
                                                                val xml = resp.body?.string() ?: return@use
                                                                val dev = identifier.identify(ad, xml)
                                                                if (dev != null) {
                                                                    Log.d("UniversalRemote", "SSDP identified device: ${dev.name} at ${ad.host}")
                                                                    foundDevices[dev.id] = dev
                                                                }
                                                            }
                                                        }
                                                    } catch (_: Exception) {}
                                                }
                                            }
                                        }
                                    } catch (_: SocketTimeoutException) { /* Poll */ }
                                }
                            }
                        } catch (e: Exception) {
                            Log.w("UniversalRemote", "Multicast SSDP error: ${e.message}")
                        } finally {
                            if (multicast.isHeld) multicast.release()
                        }
                    }
                }
            }

            val unique = deduplicate(foundDevices.values.toList())
            Log.d("UniversalRemote", "Final unique devices returned: ${unique.size}")
            unique
        } finally {
            client.connectionPool.evictAll()
        }
    }
}
