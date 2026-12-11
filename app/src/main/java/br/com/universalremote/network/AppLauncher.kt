package br.com.universalremote.network

import br.com.universalremote.core.Credential
import br.com.universalremote.core.DiscoveryParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.net.Proxy
import java.util.concurrent.TimeUnit
import kotlin.math.abs

data class TvApp(
    val name: String,
    val appId: String,
    val backgroundColorHex: Long,
    val textColorHex: Long = 0xFFFFFFFF
)

data class AppCatalogItem(
    val name: String,
    val dialName: String,
    val packageName: String,
    val backgroundColorHex: Long,
    val textColorHex: Long = 0xFFFFFFFF
)

object KnownTvApps {
    val catalog = listOf(
        AppCatalogItem("YouTube", "YouTube", "com.amazon.firetv.youtube", 0xFFFF0000),
        AppCatalogItem("Netflix", "Netflix", "com.netflix.ninja", 0xFFE50914),
        AppCatalogItem("Prime Video", "AmazonVideo", "com.amazon.avod", 0xFF00A8E1),
        AppCatalogItem("Disney+", "DisneyPlus", "com.disney.disneyplus", 0xFF113CCF),
        AppCatalogItem("Max", "HBO", "com.wbd.stream", 0xFF002BE7),
        AppCatalogItem("Globoplay", "GloboPlay", "com.globo.globotv", 0xFFFF2E00),
        AppCatalogItem("Apple TV+", "AppleTV", "com.apple.atve.amazon.appletv", 0xFF1C1C1E),
        AppCatalogItem("Star+", "StarPlus", "com.disney.starplus", 0xFF1F2228),
        AppCatalogItem("Paramount+", "ParamountPlus", "com.cbs.app", 0xFF0064FF),
        AppCatalogItem("Pluto TV", "PlutoTV", "tv.pluto.android", 0xFFFFEA00, textColorHex = 0xFF000000),
        AppCatalogItem("Crunchyroll", "Crunchyroll", "com.crunchyroll.crunchyroid", 0xFFF47521),
        AppCatalogItem("Twitch", "Twitch", "tv.twitch.android.app", 0xFF9146FF),
        AppCatalogItem("Spotify", "Spotify", "com.spotify.tv.android", 0xFF1DB954),
        AppCatalogItem("Deezer", "Deezer", "deezer.android.tv", 0xFFFF0055),
        AppCatalogItem("Amazon Music", "AmazonMusic", "com.amazon.mp3", 0xFF25D1DA, textColorHex = 0xFF000000),
        AppCatalogItem("Claro tv+", "ClaroTV", "com.amx.clarotv", 0xFFDA291C),
        AppCatalogItem("Vivo Play", "VivoPlay", "com.telefonica.vivoplay", 0xFF660099),
        AppCatalogItem("Kodi", "Kodi", "org.xbmc.kodi", 0xFF17B2E7),
        AppCatalogItem("VLC", "VLC", "org.videolan.vlc", 0xFFFF8800),
        AppCatalogItem("Stremio", "Stremio", "com.stremio.one", 0xFF7D5BE2),
        AppCatalogItem("Downloader", "Downloader", "com.esaba.downloader", 0xFFFF5722),
        AppCatalogItem("Silk Navegador", "AmazonBrowser", "com.amazon.cloud9", 0xFF00838F),
        AppCatalogItem("Plex", "Plex", "com.plexapp.android", 0xFFE5A00D, textColorHex = 0xFF000000),
        AppCatalogItem("TikTok", "TikTok", "com.amazon.storm.lightning.client.aosp", 0xFF000000),
        AppCatalogItem("Configurações", "settings", "com.amazon.tv.settings.v2", 0xFF374151)
    )

    val list: List<TvApp> = catalog.map {
        TvApp(it.name, it.dialName, it.backgroundColorHex, it.textColorHex)
    }

    fun find(idOrName: String): AppCatalogItem? {
        return catalog.firstOrNull {
            it.dialName.equals(idOrName, ignoreCase = true) ||
            it.packageName.equals(idOrName, ignoreCase = true) ||
            it.name.equals(idOrName, ignoreCase = true)
        }
    }

    fun colorFor(name: String): Long {
        val palette = listOf(
            0xFF00A8E1, 0xFFE50914, 0xFFFF0000, 0xFF113CCF, 0xFFFF2E00,
            0xFF9146FF, 0xFF1DB954, 0xFFF47521, 0xFF0064FF, 0xFF660099,
            0xFF00838F, 0xFFE5A00D, 0xFF17B2E7, 0xFFFF5722, 0xFF2E7D32
        )
        val hash = abs(name.lowercase().hashCode())
        return palette[hash % palette.size]
    }
}

class AppLauncher(private val wifi: WifiAccess? = null, private val http: LocalHttp? = null) {

    suspend fun fetchDeviceApps(host: String, credential: Credential? = null): List<TvApp> = withContext(Dispatchers.IO) {
        val installed = mutableListOf<TvApp>()

        // 1. Try parsing JSON if /v1/FireTV/apps returns valid content
        if (http != null) {
            try {
                val response = http.get(host, "/v1/FireTV/apps", credential, credential?.fingerprint)
                if (response.code in 200..299 && response.body.isNotBlank()) {
                    val jsonStr = response.body.trim()
                    val array = if (jsonStr.startsWith("[")) {
                        JSONArray(jsonStr)
                    } else if (jsonStr.startsWith("{")) {
                        val obj = JSONObject(jsonStr)
                        obj.optJSONArray("apps") ?: obj.optJSONArray("items") ?: JSONArray()
                    } else {
                        JSONArray()
                    }

                    for (i in 0 until array.length()) {
                        val item = array.optJSONObject(i) ?: continue
                        val id = item.optString("app_id").ifBlank {
                            item.optString("id").ifBlank {
                                item.optString("package").ifBlank {
                                    item.optString("package_name")
                                }
                            }
                        }
                        val label = item.optString("title").ifBlank {
                            item.optString("name").ifBlank {
                                item.optString("label").ifBlank { id }
                            }
                        }
                        if (id.isNotBlank()) {
                            val known = KnownTvApps.find(id) ?: KnownTvApps.find(label)
                            installed.add(
                                TvApp(
                                    name = known?.name ?: label,
                                    appId = id,
                                    backgroundColorHex = known?.backgroundColorHex ?: KnownTvApps.colorFor(label),
                                    textColorHex = known?.textColorHex ?: 0xFFFFFFFF
                                )
                            )
                        }
                    }
                    if (installed.isNotEmpty()) {
                        return@withContext installed
                    }
                }
            } catch (_: Exception) {}
        }

        // 2. DIAL App Availability Probe: check each known app via DIAL GET with Origin header
        val client = OkHttpClient.Builder()
            .apply { wifi?.let { socketFactory(it.current().socketFactory) } }
            .proxy(Proxy.NO_PROXY)
            .connectTimeout(1500, TimeUnit.MILLISECONDS)
            .readTimeout(1500, TimeUnit.MILLISECONDS)
            .build()

        coroutineScope {
            val probes = KnownTvApps.catalog.map { item ->
                async {
                    try {
                        val req = Request.Builder()
                            .url("http://$host:8009/apps/${item.dialName}")
                            .header("Origin", "package:${item.packageName}")
                            .get()
                            .build()
                        client.newCall(req).execute().use { resp ->
                            if (resp.isSuccessful || resp.code == 200) {
                                synchronized(installed) {
                                    installed.add(
                                        TvApp(item.name, item.dialName, item.backgroundColorHex, item.textColorHex)
                                    )
                                }
                            }
                        }
                    } catch (_: Exception) {}
                }
            }
            probes.awaitAll()
        }

        installed.sortedBy { it.name }
    }

    suspend fun launch(host: String, appId: String, credential: Credential? = null): Boolean = withContext(Dispatchers.IO) {
        if (!DiscoveryParser.isLocalIpv4(host)) return@withContext false
        val meta = KnownTvApps.find(appId)
        val dialName = meta?.dialName ?: appId
        val pkgName = meta?.packageName ?: appId

        val client = OkHttpClient.Builder()
            .apply { wifi?.let { socketFactory(it.current().socketFactory) } }
            .proxy(Proxy.NO_PROXY)
            .connectTimeout(3, TimeUnit.SECONDS)
            .readTimeout(3, TimeUnit.SECONDS)
            .build()

        // 1. DIAL Launch with proper Origin and text/plain content type
        try {
            val dialReq = Request.Builder()
                .url("http://$host:8009/apps/$dialName")
                .header("Origin", "package:$pkgName")
                .post("".toRequestBody("text/plain; charset=utf-8".toMediaType()))
                .build()
            client.newCall(dialReq).execute().use { resp ->
                if (resp.isSuccessful || resp.code in 200..299 || resp.code == 303) return@withContext true
            }
        } catch (_: Exception) {}

        // 2. Also try REST POST to /v1/FireTV/app/{pkgName}
        if (http != null && credential != null) {
            try {
                val resp = http.post(host, "/v1/FireTV/app/$pkgName", "", credential, credential.fingerprint)
                if (resp.code in 200..299) return@withContext true
            } catch (_: Exception) {}
        }
        false
    }
}
