package io.github.novr.kawarimi.core

import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class KawarimiRequestHistoryStoreTest {
    @Test
    fun dropsTheOldestEntries() {
        val store = KawarimiRequestHistoryStore(maxEntries = 2)
        listOf("/v1/items/1", "/v1/items/2", "/v1/items/3").forEach { store.record(request(path = it)) }
        assertEquals(listOf("/v1/items/2", "/v1/items/3"), store.requests().map { it.path })
    }

    @Test
    fun keeps500EntriesByDefaultAndAtLeastOne() {
        val default = KawarimiRequestHistoryStore()
        val clamped = KawarimiRequestHistoryStore(maxEntries = 0)
        repeat(501) {
            default.record(request(path = "/v1/items/$it"))
            clamped.record(request(path = "/v1/items/$it"))
        }
        assertEquals(500, default.requests().size)
        assertEquals("/v1/items/1", default.requests().first().path)
        assertEquals(listOf("/v1/items/500"), clamped.requests().map { it.path })
    }

    @Test
    fun filtersAreCombinedAndOnlyMethodIgnoresCase() {
        val store = KawarimiRequestHistoryStore()
        val get = request("GET", "/v1/items", "listItems").also(store::record)
        val post = request("POST", "/v1/items", "createItem").also(store::record)
        val pets = request("GET", "/v1/pets", null).also(store::record)
        assertEquals(listOf(get, pets), store.requests(method = "get"))
        assertEquals(listOf(get, post), store.requests(path = "/v1/items"))
        assertEquals(listOf(post), store.requests(ruleId = "createItem", path = "/v1/items", method = "POST"))
        assertTrue(store.requests(ruleId = "listItems", method = "POST").isEmpty())
        assertTrue(store.requests(path = "/V1/items").isEmpty())
    }

    @Test
    fun clearDoesNotChangeReturnedLists() {
        val store = KawarimiRequestHistoryStore()
        store.record(request())
        val before = store.requests()
        store.clear()
        assertEquals(1, before.size)
        assertTrue(store.requests().isEmpty())
    }

    @Test
    fun redactsCredentialsAndLowercasesHeaderNames() {
        val store = KawarimiRequestHistoryStore()
        val secrets = listOf("Authorization", "PROXY-Authorization", "Cookie", "set-cookie")
        store.record(request().copy(headers = secrets.associateWith { "secret" } + ("Accept" to "text/plain")))
        assertEquals(
            secrets.associate { it.lowercase() to "[redacted]" } + ("accept" to "text/plain"),
            store.requests().single().headers,
        )
    }

    @Test
    fun concurrentUseKeepsTheLimit() {
        val store = KawarimiRequestHistoryStore(maxEntries = 50)
        val executor = Executors.newFixedThreadPool(8)
        val tasks =
            (0 until 400).map {
                executor.submit {
                    store.record(request(path = "/v1/items/$it"))
                    assertTrue(store.requests().size <= 50)
                }
            }
        tasks.forEach { it.get(10, TimeUnit.SECONDS) }
        executor.shutdown()
        assertEquals(50, store.requests().distinctBy { it.path }.size)
    }

    private fun request(method: String = "GET", path: String = "/v1/items", ruleId: String? = "listItems") =
        RecordedRequest(
            id = UUID.randomUUID(),
            timestampMillis = 0,
            method = method,
            host = "api.example.com",
            path = path,
            queryItems = emptyList(),
            headers = emptyMap(),
            body = null,
            matchedRuleId = ruleId,
            action = RecordedProxyAction.MOCK,
            responseStatusCode = 200,
        )
}
