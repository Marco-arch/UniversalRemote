package br.com.universalremote.core

import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withTimeout

class RemoteController(
    private val discovery: DeviceDiscovery,
    private val pairing: Pairing,
    private val commands: CommandSender,
    private val store: CredentialStore,
) {
    private val mutable = MutableStateFlow(RemoteState())
    val state = mutable.asStateFlow()
    private var fingerprint: String? = null
    private var credential: Credential? = null

    suspend fun search() = operation {
        credential = null; fingerprint = null
        mutable.value = RemoteState(Stage.SEARCHING, busy = true, message = "Buscando Smart TVs na rede Wi-Fi…")
        val devices = deduplicate(discovery.discover())
        mutable.value = RemoteState(
            stage = if (devices.isEmpty()) Stage.EMPTY else Stage.DEVICES,
            devices = devices,
            message = if (devices.isEmpty()) "Nenhuma Smart TV respondeu. Verifique se o celular está no mesmo Wi-Fi da TV e mantenha a TV ligada."
            else "Escolha sua TV para conectar via Wi-Fi."
        )
    }

    suspend fun select(device: FireDevice) = operation {
        Log.d("UniversalRemote", "RemoteController.select: id=${device.id}, name=${device.name}, host=${device.host}, system=${device.system}")
        credential = null; fingerprint = null
        mutable.value = mutable.value.copy(stage = Stage.CONNECTING, selected = device, busy = true, commandCount = 0, message = "Preparando conexão…")
        val saved = store.read(device.id)
        val isInvalidDirectAuth = saved != null && saved.token == "DIRECT_AUTH" && device.system != "roku"
        if (saved != null && !isInvalidDirectAuth) {
            Log.d("UniversalRemote", "RemoteController.select: Found saved credential! Stage=READY")
            credential = saved
            mutable.value = mutable.value.copy(stage = Stage.READY, busy = false, message = "Pareamento salvo carregado. Envie um comando para testar a reconexão.")
        } else {
            if (isInvalidDirectAuth) {
                store.forget(device.id)
            }
            try {
                withTimeout(7000) {
                    Log.d("UniversalRemote", "RemoteController.select: Requesting PIN for ${device.name}")
                    val fp = pairing.requestPin(device)
                    Log.d("UniversalRemote", "RemoteController.select: requestPin returned fp=$fp")
                    if (fp == "NO_PIN_NEEDED") {
                        val direct = Credential("DIRECT_AUTH", "DIRECT")
                        store.save(device.id, direct)
                        val msg = "Conectado à ${device.name}! Teste os comandos e observe a TV."
                        mutable.value = mutable.value.copy(stage = Stage.READY, busy = false, message = msg)
                    } else {
                        fingerprint = fp
                        mutable.value = mutable.value.copy(stage = Stage.PIN, busy = false, message = "Digite o PIN exibido na TV. Pareie apenas na sua rede de confiança.")
                        Log.d("UniversalRemote", "RemoteController.select: Stage is now PIN!")
                    }
                }
            } catch (t: TimeoutCancellationException) {
                Log.e("UniversalRemote", "RemoteController.select: Timeout requesting PIN", t)
                mutable.value = mutable.value.copy(
                    stage = Stage.DEVICES,
                    busy = false,
                    message = "A TV ${device.name} demorou para responder. Verifique se ela está ligada na mesma rede Wi-Fi."
                )
            } catch (failure: Exception) {
                Log.e("UniversalRemote", "RemoteController.select: Failure requesting PIN: ${failure.message}", failure)
                currentCoroutineContext().ensureActive()
                val remote = failure as? RemoteFailure
                val stage = remote?.kind ?: Stage.ERROR
                val message = remote?.message ?: failure.localizedMessage ?: "Falha ao conectar."
                mutable.value = mutable.value.copy(stage = stage, busy = false, message = message)
            }
        }
    }

    suspend fun verify(pin: String) = operation {
        Log.d("UniversalRemote", "RemoteController.verify: pin=$pin")
        if (mutable.value.stage !in setOf(Stage.PIN, Stage.REJECTED)) return@operation
        if (!pin.matches(Regex("[0-9]{4}"))) {
            mutable.value = mutable.value.copy(message = "Digite os quatro números do PIN.")
            return@operation
        }
        val device = mutable.value.selected ?: return@operation
        val expected = fingerprint ?: return@operation
        mutable.value = mutable.value.copy(busy = true, message = "Verificando PIN...")
        try {
            withTimeout(12000) {
                val verified = pairing.verifyPin(device, pin, expected)
                store.save(device.id, verified)
                credential = verified
                Log.d("UniversalRemote", "RemoteController.verify: Verified successfully! Stage=READY")
                mutable.value = mutable.value.copy(stage = Stage.READY, busy = false, message = "PIN aceito. Teste os comandos na TV.")
            }
        } catch (_: TimeoutCancellationException) {
            Log.e("UniversalRemote", "RemoteController.verify: Timeout")
            mutable.value = mutable.value.copy(
                stage = Stage.PIN,
                busy = false,
                message = "Tempo esgotado ao verificar o PIN. Tente digitar novamente."
            )
        } catch (e: Exception) {
            Log.e("UniversalRemote", "RemoteController.verify error: ${e.message}", e)
            mutable.value = mutable.value.copy(
                stage = Stage.REJECTED,
                busy = false,
                message = "PIN recusado ou erro de validação. Tente novamente."
            )
        }
    }

    suspend fun send(key: TestKey) {
        Log.d("UniversalRemote", "RemoteController.send: key=$key, stage=${mutable.value.stage}")
        if (mutable.value.stage !in setOf(Stage.READY, Stage.CONFIRMED)) return
        val device = mutable.value.selected ?: return
        val auth = credential ?: return
        try {
            Log.d("UniversalRemote", "RemoteController.send: sending $key to ${device.host}")
            commands.send(device, auth, key)
            mutable.value = mutable.value.copy(
                commandCount = mutable.value.commandCount + 1,
                message = if (mutable.value.stage == Stage.CONFIRMED) "Comando enviado." else "Comando aceito pelo serviço. Confira se a TV respondeu."
            )
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (failure: Exception) {
            Log.e("UniversalRemote", "RemoteController.send error", failure)
            currentCoroutineContext().ensureActive()
            val remote = failure as? RemoteFailure
            val stage = remote?.kind ?: Stage.ERROR
            if (stage == Stage.REJECTED && credential != null) {
                mutable.value.selected?.let { store.forget(it.id) }
                credential = null; fingerprint = null
                mutable.value = mutable.value.copy(stage = Stage.DISCONNECTED, busy = false,
                    message = "Pareamento expirou ou foi recusado. Selecione o aparelho para solicitar outro PIN.")
            } else if (stage == Stage.DISCONNECTED) {
                credential = null; fingerprint = null
                mutable.value = mutable.value.copy(stage = Stage.DISCONNECTED, busy = false,
                    message = remote?.message ?: "Conexão com a TV interrompida. Selecione o aparelho para reconectar.")
            } else {
                val currentStage = mutable.value.stage
                val targetStage = if (currentStage in setOf(Stage.READY, Stage.CONFIRMED)) currentStage else stage
                mutable.value = mutable.value.copy(
                    stage = targetStage,
                    busy = false,
                    message = remote?.message ?: "Não foi possível concluir a ação no aparelho. Tente novamente."
                )
            }
        }
    }

    fun confirm() {
        if (mutable.value.stage == Stage.READY && mutable.value.commandCount > 0 && !mutable.value.busy)
            mutable.value = mutable.value.copy(stage = Stage.CONFIRMED, message = "Funcionamento confirmado por você neste aparelho.")
    }

    fun forget() {
        Log.d("UniversalRemote", "RemoteController.forget called")
        try {
            mutable.value.selected?.let { store.forget(it.id) }
            store.clear()
        } catch (_: Exception) {}
        credential = null; fingerprint = null
        mutable.value = mutable.value.copy(stage = Stage.DEVICES, selected = null, busy = false, commandCount = 0,
            message = "Pareamento removido deste celular. Selecione o aparelho para parear novamente.")
    }

    fun networkLost() {
        credential = null; fingerprint = null
        mutable.value = mutable.value.copy(stage = Stage.DISCONNECTED, busy = false, commandCount = 0,
            message = "A conexão Wi-Fi mudou ou foi perdida. Busque o aparelho novamente.")
    }

    private suspend fun operation(block: suspend () -> Unit) {
        if (mutable.value.busy) return
        try { block() }
        catch (cancel: CancellationException) {
            mutable.value = mutable.value.copy(busy = false)
            throw cancel
        }
        catch (failure: Exception) {
            currentCoroutineContext().ensureActive()
            val remote = failure as? RemoteFailure
            val stage = remote?.kind ?: Stage.ERROR
            if (stage == Stage.REJECTED && credential != null) {
                mutable.value.selected?.let { store.forget(it.id) }
                credential = null; fingerprint = null
                mutable.value = mutable.value.copy(stage = Stage.DISCONNECTED, busy = false,
                    message = "Pareamento expirou ou foi recusado. Selecione o aparelho para solicitar outro PIN.")
            } else mutable.value = mutable.value.copy(stage = stage, busy = false, message = remote?.message ?: "Não foi possível concluir a operação. Tente novamente.")
        }
    }
}
