package io.xflow.data.meta

import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

class LinkCheckerTest {

    private lateinit var server: MockWebServer

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun `2xx is ok`() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(200))
        val result = LinkChecker().check(server.url("/ok").toString())
        assertEquals(LinkHealth.OK, result.health)
        assertEquals(200, result.httpCode)
        assertEquals("HEAD", server.takeRequest().method)
    }

    @Test
    fun `404 is broken`() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(404))
        val result = LinkChecker().check(server.url("/missing").toString())
        assertEquals(LinkHealth.BROKEN, result.health)
        assertEquals(404, result.httpCode)
    }

    @Test
    fun `head forbidden falls back to get`() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(403))
        server.enqueue(MockResponse().setResponseCode(200))
        val result = LinkChecker().check(server.url("/blocked").toString())

        assertEquals(LinkHealth.OK, result.health)
        assertEquals("HEAD", server.takeRequest().method)
        assertEquals("GET", server.takeRequest().method)
    }

    @Test
    fun `5xx is transient error not broken`() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(503))
        val result = LinkChecker().check(server.url("/down").toString())
        assertEquals(LinkHealth.ERROR, result.health)
    }

    @Test
    fun `classify treats auth and rate limits as blocked`() {
        assertEquals(LinkHealth.BLOCKED, LinkChecker.classify(401))
        assertEquals(LinkHealth.BLOCKED, LinkChecker.classify(403))
        assertEquals(LinkHealth.BLOCKED, LinkChecker.classify(429))
        assertEquals(LinkHealth.BROKEN, LinkChecker.classify(410))
        assertEquals(LinkHealth.OK, LinkChecker.classify(301))
    }
}
