package br.com.universalremote

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import br.com.universalremote.core.*
import br.com.universalremote.network.*
import br.com.universalremote.storage.KeystoreCredentials
import br.com.universalremote.storage.UserSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL

class CompositeProtocol(
    private val fireProtocol: FireProtocol,
    private val vidaaProtocol: VidaaProtocol,
) : Pairing, CommandSender {
    private fun isVidaa(device: FireDevice): Boolean {
        return device.system == "vidaa" || device.system == "toshiba" || device.brand == "tos" || device.brand == "his"
    }

    override suspend fun requestPin(device: FireDevice): String {
        return if (isVidaa(device)) {
            vidaaProtocol.requestPin(device)
        } else {
            fireProtocol.requestPin(device)
        }
    }

    override suspend fun verifyPin(device: FireDevice, pin: String, fingerprint: String): Credential {
        return if (isVidaa(device)) {
            vidaaProtocol.verifyPin(device, pin, fingerprint)
        } else {
            fireProtocol.verifyPin(device, pin, fingerprint)
        }
    }

    override suspend fun send(device: FireDevice, credential: Credential, key: TestKey) {
        if (isVidaa(device)) {
            vidaaProtocol.send(device, credential, key)
        } else {
            fireProtocol.send(device, credential, key)
        }
    }
}

class RemoteViewModel(application: Application) : AndroidViewModel(application) {
    private val wifi = WifiAccess(application)
    private val http = AndroidLocalHttp(wifi)
    private val protocol = FireProtocol(http)
    private val vidaaProtocol = VidaaProtocol(application, wifi)
    private val compositeProtocol = CompositeProtocol(protocol, vidaaProtocol)
    private val store = KeystoreCredentials(application)
    private val controller = RemoteController(SsdpDiscovery(application, wifi), compositeProtocol, compositeProtocol, store)
    val state = controller.state
    val settings = UserSettings(application)
    val appLauncher = AppLauncher(wifi, http)

    private val _apps = MutableStateFlow<List<TvApp>>(emptyList())
    val apps = _apps.asStateFlow()

    private var job: Job? = null
    private val stopObserving = wifi.observe {
        viewModelScope.launch {
            job?.cancel()
            controller.networkLost()
        }
    }

    init {
        autoConnect()
    }

    fun autoConnect() = search()

    private suspend fun probeDirectDevice(host: String): FireDevice = withContext(Dispatchers.IO) {
        // 1. Check if VIDAA (Toshiba / Hisense) on port 18400
        val vidaaInfo = vidaaProtocol.resolveDeviceInfo(host)
        if (vidaaInfo != null) {
            val (mac, brand) = vidaaInfo
            val isToshiba = brand == "tos"
            return@withContext FireDevice(
                id = "tv:$host",
                host = host,
                name = if (isToshiba) "Toshiba Smart TV" else "Hisense Smart TV",
                model = if (isToshiba) "Toshiba VIDAA" else "Hisense VIDAA",
                system = "vidaa",
                mac = mac,
                brand = brand
            )
        }

        // 2. Check if Roku on port 8060
        try {
            val rokuUrl = URL("http://$host:8060/query/device-info")
            val conn = (rokuUrl.openConnection() as HttpURLConnection).apply {
                connectTimeout = 700
                readTimeout = 700
            }
            if (conn.responseCode == 200) {
                return@withContext FireDevice(
                    id = "tv:$host",
                    host = host,
                    name = "Roku TV ($host)",
                    model = "Roku OS",
                    system = "roku",
                    brand = "roku"
                )
            }
        } catch (_: Exception) {}

        // 3. Check if Fire TV (DIAL port 8009 / 8008)
        listOf(8009, 8008).forEach { port ->
            try {
                val fireUrl = URL("http://$host:$port/ssdp/device-desc.xml")
                val conn = (fireUrl.openConnection() as HttpURLConnection).apply {
                    connectTimeout = 700
                    readTimeout = 700
                }
                if (conn.responseCode == 200) {
                    val xml = conn.inputStream.bufferedReader().use { it.readText() }
                    val parsed = DiscoveryParser.device(Advertisement(host, fireUrl.toString()), xml)
                    if (parsed != null) return@withContext parsed
                }
            } catch (_: Exception) {}
        }

        // Default to Fire TV (Amazon Whisperplay protocol on port 8080)
        FireDevice(
            id = "tv:$host",
            host = host,
            name = "Fire TV ($host)",
            model = "Fire TV",
            system = "firetv",
            brand = "amazon"
        )
    }

    fun search() {
        job?.cancel()
        job = viewModelScope.launch {
            controller.search()
            val currentDevices = state.value.devices
            val paired = currentDevices.firstOrNull { store.read(it.id) != null }
            if (paired != null) {
                controller.select(paired)
                refreshApps()
            }
        }
    }

    private suspend fun handleSelectInternal(device: FireDevice) {
        when (device.brand?.lowercase() ?: device.system?.lowercase()) {
            "tos", "toshiba" -> settings.activeIrBrand = "TOSHIBA"
            "his", "hisense" -> settings.activeIrBrand = "TOSHIBA"
            "samsung" -> settings.activeIrBrand = "SAMSUNG"
            "lg" -> settings.activeIrBrand = "LG"
            "tcl" -> settings.activeIrBrand = "TCL"
            "sony" -> settings.activeIrBrand = "SONY"
            "philips" -> settings.activeIrBrand = "PHILIPS"
            "panasonic" -> settings.activeIrBrand = "PANASONIC"
            "roku" -> settings.activeIrBrand = "ROKU"
            else -> when {
                device.name.contains("toshiba", true) -> settings.activeIrBrand = "TOSHIBA"
                device.name.contains("hisense", true) -> settings.activeIrBrand = "TOSHIBA"
                device.name.contains("samsung", true) -> settings.activeIrBrand = "SAMSUNG"
                device.name.contains("lg", true) -> settings.activeIrBrand = "LG"
                device.name.contains("tcl", true) -> settings.activeIrBrand = "TCL"
                device.name.contains("sony", true) -> settings.activeIrBrand = "SONY"
                device.name.contains("philips", true) -> settings.activeIrBrand = "PHILIPS"
                device.name.contains("panasonic", true) -> settings.activeIrBrand = "PANASONIC"
                device.name.contains("roku", true) -> settings.activeIrBrand = "ROKU"
            }
        }
        controller.select(device)
        refreshApps()
    }

    fun select(device: FireDevice) {
        job?.cancel()
        job = viewModelScope.launch {
            handleSelectInternal(device)
        }
    }

    fun connectDirect(ip: String) {
        job?.cancel()
        job = viewModelScope.launch {
            val trimmed = ip.trim()
            if (DiscoveryParser.isLocalIpv4(trimmed)) {
                val probed = probeDirectDevice(trimmed)
                handleSelectInternal(probed)
            }
        }
    }

    fun verify(pin: String) = viewModelScope.launch {
        controller.verify(pin)
        refreshApps()
    }

    fun send(key: TestKey) = viewModelScope.launch { controller.send(key) }
    fun confirm() = controller.confirm()
    fun forget() {
        job?.cancel()
        controller.forget()
    }

    fun launchApp(appId: String) = viewModelScope.launch {
        val device = state.value.selected ?: return@launch
        val credential = store.read(device.id)
        if (device.system == "vidaa" || device.system == "toshiba") {
            if (credential != null) {
                vidaaProtocol.launchApp(device, credential, appId)
            }
        } else {
            http.wake(device.host)
            appLauncher.launch(device.host, appId, credential)
        }
    }

    fun refreshApps() = viewModelScope.launch {
        val device = state.value.selected
        if (device == null) {
            _apps.value = KnownTvApps.catalog.map {
                TvApp(it.name, it.dialName, it.backgroundColorHex, it.textColorHex)
            }
            return@launch
        }

        val credential = store.read(device.id)
        if (device.system == "vidaa" || device.system == "toshiba") {
            _apps.value = listOf(
                TvApp("YouTube", "youtube", 0xFFFF0000),
                TvApp("Netflix", "netflix", 0xFFE50914),
                TvApp("Prime Video", "amazon", 0xFF00A8E1),
                TvApp("Disney+", "disney", 0xFF113CCF),
                TvApp("Globoplay", "globoplay", 0xFFFF2E00),
                TvApp("Pluto TV", "plutotv", 0xFFFFEA00, textColorHex = 0xFF000000),
                TvApp("Apple TV+", "appletv", 0xFF1C1C1E),
                TvApp("Deezer", "deezer", 0xFFFF0055)
            )
            return@launch
        }

        // Always display full rich catalog for Fire TV and Smart TVs
        val catalogApps = KnownTvApps.catalog.map {
            TvApp(it.name, it.dialName, it.backgroundColorHex, it.textColorHex)
        }
        _apps.value = catalogApps

        try {
            val deviceApps = appLauncher.fetchDeviceApps(device.host, credential)
            if (deviceApps.isNotEmpty()) {
                val merged = (deviceApps + catalogApps).distinctBy { it.name.lowercase() }
                _apps.value = merged
            }
        } catch (_: Exception) {}
    }

    fun toggleSleepOrWake() = viewModelScope.launch {
        val device = state.value.selected ?: return@launch
        if (device.system == "vidaa" || device.system == "toshiba") {
            controller.send(TestKey.SLEEP)
        } else {
            http.wake(device.host)
            controller.send(TestKey.HOME)
        }
    }

    fun wakeDevice() = viewModelScope.launch {
        val device = state.value.selected ?: return@launch
        if (device.system == "vidaa" || device.system == "toshiba") {
            controller.send(TestKey.HOME)
        } else {
            http.wake(device.host)
            controller.send(TestKey.HOME)
        }
    }

    override fun onCleared() { stopObserving(); super.onCleared() }
}
