package br.com.universalremote.network

import br.com.universalremote.core.*
import org.json.JSONObject

data class LocalResponse(val code: Int, val body: String, val fingerprint: String)
interface LocalHttp {
    suspend fun wake(host: String)
    suspend fun post(host: String, path: String, body: String, credential: Credential? = null, expectedFingerprint: String? = null): LocalResponse
    suspend fun get(host: String, path: String, credential: Credential? = null, expectedFingerprint: String? = null): LocalResponse = LocalResponse(200, "[]", "")
    suspend fun postDirect(url: String): Boolean = false
}

class FireProtocol(private val http: LocalHttp) : Pairing, CommandSender {
    override suspend fun requestPin(device: FireDevice): String {
        if (device.system == "roku") {
            return "NO_PIN_NEEDED"
        }
        http.wake(device.host)
        try {
            val response = http.post(device.host, "/v1/FireTV/pin/display", JSONObject().put("friendlyName", "Controle Smart TV").toString())
            if (response.code == 401 || response.code == 403)
                throw RemoteFailure(Stage.ERROR, "O serviço recusou a solicitação de PIN. Não foi possível iniciar o pareamento neste aparelho.")
            checkResponse(response)
            return response.fingerprint
        } catch (e: RemoteFailure) {
            if (device.system == "roku") {
                return "NO_PIN_NEEDED"
            }
            throw e
        }
    }

    override suspend fun verifyPin(device: FireDevice, pin: String, fingerprint: String): Credential {
        if (fingerprint == "NO_PIN_NEEDED" || pin == "DIRECT") {
            return Credential("DIRECT_AUTH", "DIRECT")
        }
        val response = http.post(device.host, "/v1/FireTV/pin/verify", JSONObject().put("pin", pin).toString(), expectedFingerprint = fingerprint)
        checkResponse(response)
        val token = runCatching { JSONObject(response.body).optString("description") }.getOrNull()
        if (token.isNullOrBlank() || token.length > 4096 || token.any { it.code < 33 || it.code > 126 })
            throw RemoteFailure(Stage.ERROR, "O aparelho não retornou um token de pareamento reconhecido.")
        return Credential(token, response.fingerprint)
    }

    override suspend fun send(device: FireDevice, credential: Credential, key: TestKey) {
        if (credential.token == "DIRECT_AUTH" || device.system == "roku" || device.system == "toshiba") {
            if (device.system == "roku") {
                val rokuKey = when (key) {
                    TestKey.UP -> "Up"
                    TestKey.DOWN -> "Down"
                    TestKey.LEFT -> "Left"
                    TestKey.RIGHT -> "Right"
                    TestKey.SELECT -> "Select"
                    TestKey.BACK -> "Back"
                    TestKey.HOME -> "Home"
                    TestKey.MENU -> "Info"
                    TestKey.PLAY_PAUSE -> "Play"
                    TestKey.REWIND -> "Rev"
                    TestKey.FAST_FORWARD -> "Fwd"
                    TestKey.VOLUME_UP -> "VolumeUp"
                    TestKey.VOLUME_DOWN -> "VolumeDown"
                    TestKey.MUTE -> "VolumeMute"
                    TestKey.SLEEP -> "PowerOff"
                }
                http.postDirect("http://${device.host}:8060/keypress/$rokuKey")
            } else {
                if (key == TestKey.SLEEP || key == TestKey.HOME) {
                    http.wake(device.host)
                }
            }
            return
        }

        val primaryPath = "/v1/FireTV?action=${key.action}"
        val response = http.post(device.host, primaryPath, "", credential, credential.fingerprint)
        if (response.code in 200..299) return

        if (response.code in listOf(404, 405, 501)) {
            val fallbackPath = when (key) {
                TestKey.PLAY_PAUSE -> "/v1/media?action=play"
                TestKey.REWIND -> "/v1/media?action=rewind"
                TestKey.FAST_FORWARD -> "/v1/media?action=fast_forward"
                else -> null
            }
            if (fallbackPath != null) {
                val fallbackResponse = http.post(device.host, fallbackPath, "", credential, credential.fingerprint)
                if (fallbackResponse.code in 200..299) return
            }
        }
        checkResponse(response)
    }

    private fun checkResponse(response: LocalResponse) {
        when (response.code) {
            in 200..299 -> Unit
            401, 403 -> throw RemoteFailure(Stage.REJECTED, "PIN recusado ou expirado. Confira o código ou solicite um novo PIN.")
            404, 405, 501 -> throw RemoteFailure(Stage.UNSUPPORTED, "Aparelho ou app atual não respondeu a esta ação.")
            else -> throw RemoteFailure(Stage.ERROR, "A Smart TV respondeu com erro (${response.code}). Tente novamente.")
        }
    }
}
