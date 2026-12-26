package com.marquee.core

import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PlexClientTest {
    private val server = MockWebServer().apply { start() }
    private val client = PlexClient(OkHttpClient(), "client-1", server.url("/"))
    private fun reply(body: String) = server.enqueue(MockResponse().setBody(body))
    private fun shared(owned: Boolean) = PlexServer("m1", "Den", owned, "server-token", emptyList())

    @AfterTest fun stop() = server.shutdown()

    @Test fun signIn() {
        reply("""{"id":5,"code":"abc","authToken":null}""")
        val pin = client.createPin()
        assertEquals("strong=true", server.takeRequest().body.readUtf8())
        assertTrue(client.signInUrl(pin).startsWith("https://app.plex.tv/auth#?clientID=client-1&code=abc"))
        reply("""{"id":5,"code":"abc","authToken":null}""")
        assertNull(client.checkPin(pin))
        reply("""{"id":5,"code":"abc","authToken":"T"}""")
        assertEquals("T", client.checkPin(pin))
    }

    @Test fun onlyEncryptedAddressesHomeFirstRelayLast() {
        reply(
            """[{"name":"Den","clientIdentifier":"m1","provides":"server","owned":false,"accessToken":"s","connections":[
              {"uri":"https://relay","relay":true},{"uri":"https://away"},{"uri":"https://home","local":true},{"uri":"http://plain","local":true}]},
              {"name":"Phone","clientIdentifier":"p","provides":"client,player","accessToken":"s"}]""",
        )
        assertEquals(listOf("https://home", "https://away", "https://relay"), client.servers("T").single().addresses)
    }

    private val episode = """"Metadata":[{"ratingKey":"9","title":"Pilot","index":1,"parentIndex":2,
        "Media":[{"Part":[{"key":"/library/parts/1/2/file.mkv","file":"D:\\tv\\Lucy S02E01.mkv","size":42}]}]}]"""
    private val show = PlexItem("3", MediaKind.SHOW, "Lucy", 1962, "", null, null, null)

    @Test fun sharedServersNeedTheOwnersPermissionToDownload() {
        reply("""{"MediaContainer":{$episode}}""")
        val refused = client.videos(server.url("/"), shared(false), show)
        assertFalse(refused.mayDownload)
        assertEquals("Lucy S02E01.mkv", refused.videos.single().fileName)
        assertEquals(2, refused.videos.single().season)
        assertEquals("server-token", server.takeRequest().getHeader("X-Plex-Token"))
        reply("""{"MediaContainer":{"allowSync":true,$episode}}""")
        assertTrue(client.videos(server.url("/"), shared(false), show).mayDownload)
        reply("""{"MediaContainer":{$episode}}""")
        assertTrue(client.videos(server.url("/"), shared(true), show).mayDownload)
    }

    @Test fun fileUrlStaysOnTheServer() {
        assertEquals("/library/parts/1/f.mkv", client.fileUrl(server.url("/"), "/library/parts/1/f.mkv").encodedPath)
        assertFailsWith<IllegalArgumentException> { client.fileUrl(server.url("/"), "https://elsewhere.example/f.mkv") }
    }
}
