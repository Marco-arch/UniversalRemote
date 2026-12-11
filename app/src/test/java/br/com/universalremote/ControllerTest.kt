package br.com.universalremote

import br.com.universalremote.core.*
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

class ControllerTest {
    private val device = FireDevice("uuid:1", "192.168.1.30", "Sala")
    private val auth = Credential("secret", "fingerprint")
    private class MemoryStore : CredentialStore {
        val values = mutableMapOf<String, Credential>()
        override fun read(deviceId: String) = values[deviceId]
        override fun save(deviceId: String, credential: Credential) { values[deviceId] = credential }
        override fun forget(deviceId: String) { values.remove(deviceId) }
    }
    private inner class Fixture {
        val store = MemoryStore()
        var devices = listOf(device)
        var fail: RemoteFailure? = null
        var sends = 0
        var pinRequests = 0
        val controller = RemoteController(object : DeviceDiscovery {
            override suspend fun discover(): List<FireDevice> { fail?.let { throw it }; return devices }
        }, object : Pairing {
            override suspend fun requestPin(device: FireDevice): String { pinRequests++; fail?.let { throw it }; return auth.fingerprint }
            override suspend fun verifyPin(device: FireDevice, pin: String, fingerprint: String): Credential { fail?.let { throw it }; return auth }
        }, object : CommandSender {
            override suspend fun send(device: FireDevice, credential: Credential, key: TestKey) { fail?.let { throw it }; sends++ }
        }, store)
        val state get() = controller.state.value
        suspend fun pair() { controller.search(); controller.select(device); controller.verify("1234") }
    }

    @Test fun `empty search and Wi-Fi disconnected are distinct states`() = runTest {
        val f = Fixture(); f.devices = emptyList(); f.controller.search()
        assertEquals(Stage.EMPTY, f.state.stage)
        f.fail = RemoteFailure(Stage.DISCONNECTED, "Wi-Fi desligado")
        f.controller.search(); assertEquals(Stage.DISCONNECTED, f.state.stage)
    }
    @Test fun `pairing never claims device worked before user confirmation`() = runTest {
        val f = Fixture(); f.pair()
        assertEquals(Stage.READY, f.state.stage)
        f.controller.confirm(); assertEquals(Stage.READY, f.state.stage)
        f.controller.send(TestKey.UP); assertEquals(Stage.READY, f.state.stage)
        f.controller.confirm(); assertEquals(Stage.CONFIRMED, f.state.stage)
        assertEquals(auth, f.store.read(device.id))
    }
    @Test fun `invalid PIN is not sent and rejected PIN can be retried`() = runTest {
        val f = Fixture(); f.controller.select(device)
        f.controller.verify("12"); assertEquals(Stage.PIN, f.state.stage)
        f.fail = RemoteFailure(Stage.REJECTED, "PIN recusado")
        f.controller.verify("0000"); assertEquals(Stage.REJECTED, f.state.stage)
        assertNull(f.store.read(device.id))
        f.fail = null; f.controller.verify("1234"); assertEquals(Stage.READY, f.state.stage)
    }
    @Test fun `saved token is loaded without claiming reconnection succeeded`() = runTest {
        val f = Fixture(); f.store.save(device.id, auth); f.controller.select(device)
        assertEquals(0, f.pinRequests)
        assertEquals(Stage.READY, f.state.stage)
        assertEquals(0, f.state.commandCount)
    }
    @Test fun `revoked token is forgotten and requires fresh pairing`() = runTest {
        val f = Fixture(); f.pair(); f.fail = RemoteFailure(Stage.REJECTED, "expired")
        f.controller.send(TestKey.SELECT)
        assertEquals(Stage.DISCONNECTED, f.state.stage)
        assertNull(f.store.read(device.id))
        f.fail = null; f.controller.select(device)
        assertEquals(Stage.PIN, f.state.stage)
    }
    @Test fun `timeout disconnects and blocks further commands`() = runTest {
        val f = Fixture(); f.pair(); f.fail = RemoteFailure(Stage.DISCONNECTED, "timeout")
        f.controller.send(TestKey.UP)
        assertEquals(Stage.DISCONNECTED, f.state.stage)
        assertFalse(f.state.busy)
        f.fail = null; f.controller.send(TestKey.UP); assertEquals(0, f.sends)
    }
    @Test fun `unsupported endpoint is explicit`() = runTest {
        val f = Fixture(); f.fail = RemoteFailure(Stage.UNSUPPORTED, "incompatível")
        f.controller.select(device); assertEquals(Stage.UNSUPPORTED, f.state.stage)
    }
    @Test fun `unsupported or failed key does not kick user out of paired remote session`() = runTest {
        val f = Fixture(); f.pair()
        assertEquals(Stage.READY, f.state.stage)
        f.fail = RemoteFailure(Stage.UNSUPPORTED, "Ação não suportada")
        f.controller.send(TestKey.REWIND)
        assertEquals(Stage.READY, f.state.stage)
        assertTrue(f.state.message.contains("Ação não suportada"))

        f.fail = RemoteFailure(Stage.ERROR, "Erro temporário")
        f.controller.send(TestKey.PLAY_PAUSE)
        assertEquals(Stage.READY, f.state.stage)
    }
    @Test fun `forget removes token and active controls`() = runTest {
        val f = Fixture(); f.pair(); f.controller.forget(); f.controller.send(TestKey.UP)
        assertNull(f.store.read(device.id)); assertNull(f.state.selected); assertEquals(0, f.sends)
    }
    @Test fun `changing network clears live connection but preserves saved pairing`() = runTest {
        val f = Fixture(); f.pair(); f.controller.networkLost(); f.controller.send(TestKey.SELECT)
        assertEquals(Stage.DISCONNECTED, f.state.stage); assertEquals(0, f.sends)
        assertEquals(auth, f.store.read(device.id))
    }
    @Test fun `busy discovery ignores overlapping search`() = runTest {
        val gate = CompletableDeferred<List<FireDevice>>()
        var searches = 0
        val f = Fixture()
        val controller = RemoteController(object : DeviceDiscovery {
            override suspend fun discover(): List<FireDevice> { searches++; return gate.await() }
        }, object : Pairing {
            override suspend fun requestPin(device: FireDevice) = "fp"
            override suspend fun verifyPin(device: FireDevice, pin: String, fingerprint: String) = auth
        }, object : CommandSender { override suspend fun send(device: FireDevice, credential: Credential, key: TestKey) {} }, f.store)
        val job = launch { controller.search() }
        testScheduler.runCurrent()
        controller.search()
        assertEquals(1, searches)
        gate.complete(listOf(device, device)); job.join()
        assertEquals(1, controller.state.value.devices.size)
        assertFalse(controller.state.value.busy)
    }

    @Test fun `firetv with invalid DIRECT_AUTH credential purges it and requests PIN`() = runTest {
        val f = Fixture()
        val fireDevice = FireDevice("uuid:fire1", "192.168.1.50", "Fire TV Sala", "AFTMM", "firetv", brand = "amazon")
        f.store.save(fireDevice.id, Credential("DIRECT_AUTH", "DIRECT"))
        f.controller.select(fireDevice)
        assertEquals(Stage.PIN, f.state.stage)
        assertEquals(1, f.pinRequests)
        assertNull(f.store.read(fireDevice.id))
    }

    @Test fun `roku with DIRECT_AUTH credential loads directly without PIN`() = runTest {
        val f = Fixture()
        val rokuDevice = FireDevice("uuid:roku1", "192.168.1.60", "Roku TV", "Roku OS", "roku", brand = "roku")
        f.store.save(rokuDevice.id, Credential("DIRECT_AUTH", "DIRECT"))
        f.controller.select(rokuDevice)
        assertEquals(Stage.READY, f.state.stage)
        assertEquals(0, f.pinRequests)
        assertNotNull(f.store.read(rokuDevice.id))
    }
}
