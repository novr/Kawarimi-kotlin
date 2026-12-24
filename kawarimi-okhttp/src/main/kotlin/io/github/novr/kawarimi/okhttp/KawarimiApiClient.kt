package io.github.novr.kawarimi.okhttp

import io.github.novr.kawarimi.okhttp.internal.ADMIN_PATH_SEGMENT
import io.github.novr.kawarimi.okhttp.internal.AdminJson
import java.io.IOException
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response

private const val RELOAD_HEADER = "X-Kawarimi-Reload"
private val JSON_MEDIA_TYPE = "application/json".toMediaType()

/**
 * Calls the admin API of an external KawarimiServer, `{baseUrl}/__kawarimi/...`.
 *
 * Calls block, so do not make them on the Android main thread. They throw [KawarimiApiException] if the server
 * rejects the request or its response cannot be read, and other [IOException]s if the server cannot be reached.
 *
 * @param baseUrl server URL including the path prefix of the API, for example `http://10.0.2.2:8080/v1`
 * @param client should not contain Kawarimi interceptors, which could answer, redirect or reject admin requests
 */
public class KawarimiApiClient(
    baseUrl: String,
    private val client: OkHttpClient = OkHttpClient(),
) {
    private val adminUrl: HttpUrl

    init {
        val url = requireNotNull(baseUrl.toHttpUrlOrNull()) { "Invalid baseUrl: $baseUrl" }
        require(url.query == null) { "baseUrl must not include a query" }
        require(url.fragment == null) { "baseUrl must not include a fragment" }
        adminUrl = url.newBuilder().addPathSegment(ADMIN_PATH_SEGMENT).build()
    }

    @Throws(IOException::class)
    public fun fetchSpec(): KawarimiServerSpec = get(url("spec")) { AdminJson.decodeSpec(it) }

    /** Returns all overrides, including disabled ones. */
    @Throws(IOException::class)
    public fun fetchOverrides(): List<MockOverride> = get(url("status")) { AdminJson.decodeOverrides(it) }

    @Throws(IOException::class)
    public fun fetchScenarios(): List<KawarimiServerScenario> = get(url("scenarios")) { AdminJson.decodeScenarios(it) }

    /**
     * Adds [override], or replaces the one with the same [MockOverride.rowId]. Without a `rowId`, replaces the one with
     * the same path, method, status code and example.
     *
     * @return all overrides after the change
     */
    @Throws(IOException::class)
    public fun configure(override: MockOverride): List<MockOverride> =
        mutate("configure", AdminJson.encodeOverride(override))

    /**
     * Removes the override that [configure] would replace. Does nothing if there is none.
     *
     * @return all overrides after the change
     */
    @Throws(IOException::class)
    public fun removeOverride(override: MockOverride): List<MockOverride> =
        mutate("remove", AdminJson.encodeOverride(override))

    /**
     * Resets the overrides of the server. Scenario progress and recorded requests are kept.
     *
     * @return all overrides after the change; not empty if the server restores initial overrides
     */
    @Throws(IOException::class)
    public fun reset(): List<MockOverride> = mutate("reset")

    /** Makes the server read its override and scenario files again. */
    @Throws(IOException::class)
    public fun reload(): KawarimiReloadResponse =
        execute(post("reload"), { it == 200 }) { response, body ->
            val outcome = response.header(RELOAD_HEADER)?.trim()
            val result =
                requireNotNull(KawarimiReloadResult.entries.firstOrNull { it.name.equals(outcome, ignoreCase = true) }) {
                    "Missing or unknown $RELOAD_HEADER header: $outcome"
                }
            KawarimiReloadResponse(result, AdminJson.decodeOverrides(body))
        }

    /**
     * Returns the requests recorded by the server that satisfy all given filters, oldest first.
     * Servers without a request history normally answer 404.
     *
     * @param path exact path including the path prefix, not a template
     * @param method case-insensitive
     */
    @Throws(IOException::class)
    public fun fetchRequests(
        operationId: String? = null,
        path: String? = null,
        method: String? = null,
    ): List<KawarimiServerRecordedRequest> {
        val url = url("requests").newBuilder()
        operationId?.let { url.addQueryParameter("operationId", it) }
        path?.let { url.addQueryParameter("path", it) }
        method?.let { url.addQueryParameter("method", it) }
        return get(url.build()) { AdminJson.decodeRequests(it) }
    }

    @Throws(IOException::class)
    public fun clearRequests() {
        execute(Request.Builder().url(url("requests")).delete().build(), { it == 200 }) { _, _ -> }
    }

    private fun url(route: String): HttpUrl = adminUrl.newBuilder().addPathSegment(route).build()

    private fun post(route: String, json: String? = null): Request {
        val body: RequestBody =
            json?.encodeToByteArray()?.toRequestBody(JSON_MEDIA_TYPE) ?: ByteArray(0).toRequestBody()
        return Request.Builder().url(url(route)).post(body).build()
    }

    private fun mutate(route: String, json: String? = null): List<MockOverride> =
        execute(post(route, json), { it == 200 }) { _, body -> AdminJson.decodeOverrides(body) }

    private fun <T> get(url: HttpUrl, decode: (String) -> T): T =
        execute(Request.Builder().url(url).build(), { it in 200..299 }) { _, body -> decode(body) }

    private fun <T> execute(request: Request, isSuccess: (Int) -> Boolean, decode: (Response, String) -> T): T =
        client.newCall(request).execute().use { response ->
            val body = response.body?.string().orEmpty()
            if (!isSuccess(response.code)) throw KawarimiApiException(response.code, body)
            try {
                decode(response, body)
            } catch (e: IllegalArgumentException) {
                throw KawarimiApiException(response.code, body, e)
            }
        }
}
