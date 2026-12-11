package br.com.universalremote

import br.com.universalremote.core.Credential
import br.com.universalremote.network.*
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

class AppLauncherTest {

    private class MockLocalHttp(val responseBody: String) : LocalHttp {
        override suspend fun wake(host: String) {}
        override suspend fun post(host: String, path: String, body: String, credential: Credential?, expectedFingerprint: String?): LocalResponse {
            return LocalResponse(200, "{}", "fp")
        }
        override suspend fun get(host: String, path: String, credential: Credential?, expectedFingerprint: String?): LocalResponse {
            return LocalResponse(200, responseBody, "fp")
        }
    }

    @Test
    fun `parses json array of installed apps from Fire TV`() = runTest {
        val json = """
            [
                {"app_id": "com.netflix.ninja", "title": "Netflix"},
                {"app_id": "com.amazon.amazonvideo.livingroom", "title": "Prime Video"},
                {"id": "org.videolan.vlc", "name": "VLC"}
            ]
        """.trimIndent()

        // Test parsing
        val http = MockLocalHttp(json)
        val launcher = AppLauncher(http = http)
        val apps = launcher.fetchDeviceApps("192.168.1.100", Credential("tok", "fp"))

        assertEquals(3, apps.size)
        assertEquals("Netflix", apps[0].name)
        assertEquals("com.netflix.ninja", apps[0].appId)
        assertEquals("Prime Video", apps[1].name)
        assertEquals("VLC", apps[2].name)
    }

    @Test
    fun `parses json object with apps list from Fire TV`() = runTest {
        val json = """
            {
                "apps": [
                    {"package": "com.google.android.youtube.tv", "label": "YouTube"},
                    {"package_name": "com.spotify.tv.android", "title": "Spotify"}
                ]
            }
        """.trimIndent()

        val http = MockLocalHttp(json)
        val launcher = AppLauncher(http = http)
        val apps = launcher.fetchDeviceApps("192.168.1.100", Credential("tok", "fp"))

        assertEquals(2, apps.size)
        assertEquals("YouTube", apps[0].name)
        assertEquals("Spotify", apps[1].name)
    }

    @Test
    fun `known tv apps catalog contains all major streaming and utility apps`() {
        val appNames = KnownTvApps.list.map { it.name }
        assertTrue(appNames.contains("Prime Video"))
        assertTrue(appNames.contains("Netflix"))
        assertTrue(appNames.contains("YouTube"))
        assertTrue(appNames.contains("Disney+"))
        assertTrue(appNames.contains("Max"))
        assertTrue(appNames.contains("Globoplay"))
        assertTrue(appNames.contains("Spotify"))
        assertTrue(appNames.contains("Kodi"))
        assertTrue(appNames.contains("VLC"))
        assertTrue(appNames.contains("Downloader"))
        assertTrue(appNames.contains("Configurações"))
    }

    @Test
    fun `color for arbitrary app name is consistent and non-zero`() {
        val c1 = KnownTvApps.colorFor("Minha TV")
        val c2 = KnownTvApps.colorFor("Minha TV")
        assertEquals(c1, c2)
        assertNotEquals(0L, c1)
    }
}
