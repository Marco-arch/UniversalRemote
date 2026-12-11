package br.com.universalremote

import br.com.universalremote.core.*
import br.com.universalremote.network.*
import kotlinx.coroutines.test.runTest
import okhttp3.tls.HeldCertificate
import org.junit.Assert.*
import org.junit.Test
import java.security.cert.CertificateException

class ProtocolTest {
    private val device = FireDevice("uuid:1", "192.168.1.30", "Sala")
    private class FakeHttp : LocalHttp {
        var woke = false
        var path = ""
        var body = ""
        var credential: Credential? = null
        var pin: String? = null
        var response = LocalResponse(200, "{}", "fp")
        override suspend fun wake(host: String) { woke = true }
        override suspend fun post(host: String, path: String, body: String, credential: Credential?, expectedFingerprint: String?): LocalResponse {
            this.path = path; this.body = body; this.credential = credential; pin = expectedFingerprint
            return response
        }
    }
    @Test fun `requests PIN then pins verification and authenticated commands`() = runTest {
        val http = FakeHttp(); val protocol = FireProtocol(http)
        assertEquals("fp", protocol.requestPin(device)); assertTrue(http.woke)
        assertEquals("/v1/FireTV/pin/display", http.path)
        http.response = LocalResponse(200, "{\"description\":\"paired-token\"}", "fp")
        val auth = protocol.verifyPin(device, "0123", "fp")
        assertTrue(http.body.contains("0123")); assertEquals("fp", http.pin)
        TestKey.entries.forEach { key ->
            protocol.send(device, auth, key)
            assertEquals("/v1/FireTV?action=${key.action}", http.path)
            assertEquals(auth, http.credential); assertEquals("fp", http.pin)
        }
    }
    @Test fun `HTTP errors distinguish rejection incompatibility and server failure`() = runTest {
        val http = FakeHttp(); val protocol = FireProtocol(http)
        listOf(401 to Stage.REJECTED, 403 to Stage.REJECTED, 404 to Stage.UNSUPPORTED, 405 to Stage.UNSUPPORTED, 500 to Stage.ERROR).forEach { (code, expected) ->
            http.response = LocalResponse(code, "{}", "fp")
            try { protocol.verifyPin(device, "1234", "fp"); fail("Expected failure") }
            catch (failure: RemoteFailure) { assertEquals(expected, failure.kind) }
        }
    }
    @Test fun `refused PIN request does not offer verification without a challenge`() = runTest {
        val http = FakeHttp(); http.response = LocalResponse(403, "{}", "fp")
        try { FireProtocol(http).requestPin(device); fail("Expected failure") }
        catch (failure: RemoteFailure) { assertEquals(Stage.ERROR, failure.kind) }
    }
    @Test fun `malformed token response is never persisted as credential`() = runTest {
        val http = FakeHttp(); val protocol = FireProtocol(http)
        listOf("{}", "not-json", "{\"description\":\"\"}", "{\"description\":\"bad\\ntoken\"}").forEach { body ->
            http.response = LocalResponse(200, body, "fp")
            try { protocol.verifyPin(device, "1234", "fp"); fail("Expected failure") }
            catch (failure: RemoteFailure) { assertEquals(Stage.ERROR, failure.kind) }
        }
    }
    @Test fun `TLS pins selected device and rejects a changed certificate`() {
        val first = HeldCertificate.Builder().commonName("FireTV").build().certificate
        val changed = HeldCertificate.Builder().commonName("Other device").build().certificate
        LocalTrust(null).checkServerTrusted(arrayOf(first), "RSA")
        val trust = LocalTrust(certificateFingerprint(first))
        trust.checkServerTrusted(arrayOf(first), "RSA")
        try { trust.checkServerTrusted(arrayOf(changed), "RSA"); fail("Expected certificate rejection") }
        catch (_: CertificateException) { }
    }
}
