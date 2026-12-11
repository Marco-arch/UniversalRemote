package br.com.universalremote.core

data class FireDevice(
    val id: String,
    val host: String,
    val name: String,
    val model: String? = null,
    val system: String? = null,
    val mac: String? = null,
    val brand: String? = null,
) {
    val modelLabel: String get() = model ?: "Smart TV — modelo não identificado"
}

enum class TestKey(val action: String, val label: String) {
    UP("dpad_up", "Cima"),
    DOWN("dpad_down", "Baixo"),
    LEFT("dpad_left", "Esquerda"),
    RIGHT("dpad_right", "Direita"),
    SELECT("select", "OK"),
    BACK("back", "Voltar"),
    HOME("home", "Início"),
    MENU("menu", "Menu"),
    PLAY_PAUSE("play_pause", "Play/Pause"),
    REWIND("rewind", "Voltar 10s"),
    FAST_FORWARD("fast_forward", "Avançar 10s"),
    VOLUME_UP("volume_up", "Vol +"),
    VOLUME_DOWN("volume_down", "Vol -"),
    MUTE("mute", "Mudo"),
    SLEEP("sleep", "Repouso"),
}

data class Credential(val token: String, val fingerprint: String)
enum class Stage { IDLE, SEARCHING, EMPTY, DEVICES, CONNECTING, PIN, READY, CONFIRMED, REJECTED, DISCONNECTED, UNSUPPORTED, ERROR }

data class RemoteState(
    val stage: Stage = Stage.IDLE,
    val devices: List<FireDevice> = emptyList(),
    val selected: FireDevice? = null,
    val message: String = "Conecte o celular e a TV à mesma rede Wi-Fi.",
    val busy: Boolean = false,
    val commandCount: Int = 0,
)

class RemoteFailure(val kind: Stage, override val message: String) : Exception(message)

interface DeviceDiscovery { suspend fun discover(): List<FireDevice> }
interface DeviceIdentifier { fun identify(advertisement: Advertisement, descriptionXml: String): FireDevice? }
interface CredentialStore {
    fun read(deviceId: String): Credential?
    fun save(deviceId: String, credential: Credential)
    fun forget(deviceId: String)
    fun clear() {}
}
interface Pairing {
    suspend fun requestPin(device: FireDevice): String
    suspend fun verifyPin(device: FireDevice, pin: String, fingerprint: String): Credential
}
interface CommandSender { suspend fun send(device: FireDevice, credential: Credential, key: TestKey) }

fun deduplicate(devices: List<FireDevice>): List<FireDevice> {
    val result = mutableListOf<FireDevice>()
    devices.forEach { next ->
        val index = result.indexOfFirst { it.id == next.id || it.host == next.host }
        if (index < 0) result += next
        else {
            val previous = result[index]
            result[index] = next.copy(
                model = next.model ?: previous.model,
                system = next.system ?: previous.system,
                mac = next.mac ?: previous.mac,
                brand = next.brand ?: previous.brand
            )
        }
    }
    return result.sortedBy { it.name.lowercase() }
}
