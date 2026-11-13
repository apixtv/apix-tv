package com.apix.app

import com.apix.app.ui.Home.Movies.data.*
import com.apix.app.ui.Home.Movies.engine.MovieEngine3Client
import com.apix.app.ui.Home.Movies.engine.MovieEngine3Config
import kotlinx.coroutines.runBlocking
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Test

class MovieEngine3ClientTest {
    private val item = ApixItem(id = "tmdb:movie:278", title = "Example", tmdbId = 278)
    private val workers = listOf("https://first.test/", "https://second.test/", "https://third.test/")
    private val complete = """{"ok":true,"workerStatus":"complete","results":[{"sourceId":"a","sourceName":"A","status":"partial","config":{"url":"https://media.test/a.m3u8","headers":{"Referer":"https://source.test/"},"variants":[{"url":"https://media.test/4k.m3u8","name":"4K","quality":2160},{"url":"https://media.test/720.m3u8","quality":720}]}}]}"""
    private fun client(seen: MutableList<String>, reply: (Int) -> Pair<Int, String>): MovieEngine3Client {
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            seen.add(chain.request().url.host)
            val (code, body) = reply(seen.size)
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(code).message("test")
                .body(body.toResponseBody("application/json".toMediaType())).build()
        }.build()
        return MovieEngine3Client(http)
    }
    @Test fun disabledMakesNoRequests() = runBlocking {
        val seen = mutableListOf<String>()
        val result = client(seen) { 200 to complete }.resolve(MovieEngine3Config(enabled = false, workers = workers), item, null, null, {}, {})
        assertTrue(seen.isEmpty()); assertEquals("disabled", result.stoppedBy)
    }
    @Test fun partialSuccessStopsBeforeSecondWorkerAndPreservesQualities() = runBlocking {
        val seen = mutableListOf<String>(); val links = mutableListOf<ExtractorLink>()
        client(seen) { 200 to complete }.resolve(MovieEngine3Config(enabled = true, workers = workers), item, null, null, { links.add(it) }, {})
        assertEquals(listOf("first.test"), seen)
        assertEquals(listOf(2160, 720), links.map { it.quality })
        assertEquals("https://source.test/", links.first().headers["Referer"])
    }
    @Test fun temporaryFailureRetriesSameWorkerOnceThenContinuesInOrder() = runBlocking {
        val seen = mutableListOf<String>()
        client(seen) { index -> if (index < 3) 503 to "{}" else 200 to complete }
            .resolve(MovieEngine3Config(enabled = true, workers = workers), item, null, null, {}, {})
        assertEquals(listOf("first.test", "first.test", "second.test"), seen)
    }
    @Test fun exhaustedQuotaMovesDirectlyAndKeepsPartialResults() = runBlocking {
        val seen = mutableListOf<String>(); val links = mutableListOf<ExtractorLink>()
        client(seen) { index -> if (index == 1) 429 to complete.replace("complete", "exhausted") else 200 to complete.replace("\"a\"", "\"b\"") }
            .resolve(MovieEngine3Config(enabled = true, workers = workers), item, null, null, { links.add(it) }, {})
        assertEquals(listOf("first.test", "second.test"), seen)
        assertEquals(4, links.size)
    }
    @Test fun invalidJsonRetriesOnlyOnce() = runBlocking {
        val seen = mutableListOf<String>()
        client(seen) { index -> 200 to if (index < 3) "not-json" else complete }
            .resolve(MovieEngine3Config(enabled = true, workers = workers), item, null, null, {}, {})
        assertEquals(listOf("first.test", "first.test", "second.test"), seen)
    }
}