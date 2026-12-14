package cloud.jplay.roam.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.serializer
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

val AppJson = Json {
    ignoreUnknownKeys = true
    coerceInputValues = true
    explicitNulls = false
    encodeDefaults = true
}

class ApiException(val status: Int, message: String) : Exception(message)

/** Keeps Roam's login cookie across restarts. */
class PersistentCookieJar(private val store: Store) : CookieJar {
    private val key = "cookies"
    private var cookies: MutableList<Cookie> = load()

    @Synchronized
    private fun load(): MutableList<Cookie> {
        val raw = store.prefs.getStringSet(key, emptySet()) ?: emptySet()
        val out = mutableListOf<Cookie>()
        for (line in raw) {
            val parts = line.split("\n", limit = 2)
            if (parts.size != 2) continue
            val url = "https://${parts[0]}/".toHttpUrlOrNull() ?: continue
            Cookie.parse(url, parts[1])?.let { out.add(it) }
        }
        return out
    }

    @Synchronized
    private fun persist() {
        val now = System.currentTimeMillis()
        cookies.removeAll { it.expiresAt < now }
        store.prefs.edit().putStringSet(key, cookies.map { it.domain + "\n" + it.toString() }.toSet()).apply()
    }

    @Synchronized
    override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
        for (c in cookies) {
            this.cookies.removeAll { it.name == c.name && it.domain == c.domain && it.path == c.path }
            if (c.expiresAt >= System.currentTimeMillis()) this.cookies.add(c)
        }
        persist()
    }

    @Synchronized
    override fun loadForRequest(url: HttpUrl): List<Cookie> {
        val now = System.currentTimeMillis()
        return cookies.filter { it.expiresAt >= now && it.matches(url) }
    }

    @Synchronized
    fun clear() {
        cookies.clear()
        persist()
    }

    /** Add cookies read from the WebView after a single-sign-on login. */
    @Synchronized
    fun addFromHeader(url: HttpUrl, header: String) {
        val list = header.split(";").mapNotNull { part ->
            val p = part.trim()
            if (p.isEmpty()) null else Cookie.parse(url, "$p; Path=/; Max-Age=${90 * 86400}")
        }
        saveFromResponse(url, list)
    }

    @Synchronized
    fun hasSession(url: HttpUrl) = loadForRequest(url).any { it.name == "roam" || it.name == "__Host-roam" }
}

/** Talks to the Roam server's /api. */
class Api(val store: Store) {
    val jar = PersistentCookieJar(store)

    val client: OkHttpClient = OkHttpClient.Builder()
        .cookieJar(jar)
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build()

    /** The same, without a read timeout: for the live channel (Server-Sent Events). */
    val liveClient: OkHttpClient = client.newBuilder().readTimeout(0, TimeUnit.MILLISECONDS).build()

    @PublishedApi internal val jsonType = "application/json".toMediaType()

    val base: String get() = store.serverUrl

    fun url(path: String): String = "$base/api$path"

    /** A full address from a path the server gave us ("/api/art?..."). */
    fun absolute(path: String): String = if (path.startsWith("http")) path else base + path

    fun art(ref: String?, sizePx: Int = 300): String? {
        if (ref.isNullOrEmpty() || base.isEmpty()) return null
        return "$base/api/art?p=${java.net.URLEncoder.encode(ref, "UTF-8")}&s=$sizePx"
    }

    fun streamUrl(trackId: String, quality: String, offsetSec: Int = 0): String {
        val q = if (quality.isNotEmpty()) "q=$quality" else ""
        val t = if (offsetSec > 0) "t=$offsetSec" else ""
        val query = listOf(q, t).filter { it.isNotEmpty() }.joinToString("&")
        return "$base/api/stream/${java.net.URLEncoder.encode(trackId, "UTF-8")}${if (query.isNotEmpty()) "?$query" else ""}"
    }

    private suspend fun Call.await(): Response = suspendCancellableCoroutine { cont ->
        enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (cont.isActive) cont.resumeWithException(ApiException(0, "Can't reach the server. Check your connection."))
            }

            override fun onResponse(call: Call, response: Response) {
                cont.resume(response)
            }
        })
        cont.invokeOnCancellation { cancel() }
    }

    suspend fun raw(method: String, path: String, body: RequestBody? = null): String = withContext(Dispatchers.IO) {
        if (base.isEmpty()) throw ApiException(0, "Enter the address of your Roam server first.")
        val req = Request.Builder().url(url(path)).method(method, body ?: if (method == "GET" || method == "HEAD") null else "{}".toRequestBody(jsonType)).build()
        client.newCall(req).await().use { res ->
            val text = res.body?.string().orEmpty()
            if (!res.isSuccessful) {
                val msg = runCatching { AppJson.parseToJsonElement(text).jsonObject["error"]?.jsonPrimitive?.contentOrNull }.getOrNull()
                throw ApiException(res.code, msg ?: "Request failed (${res.code})")
            }
            text
        }
    }

    suspend inline fun <reified T> get(path: String): T = AppJson.decodeFromString(serializer<T>(), raw("GET", path))

    suspend inline fun <reified T> send(method: String, path: String, body: JsonElement? = null): T {
        val rb = (body?.toString() ?: "{}").toRequestBody(jsonType)
        return AppJson.decodeFromString(serializer<T>(), raw(method, path, rb))
    }

    suspend inline fun <reified T> post(path: String, body: JsonElement? = null): T = send("POST", path, body)
    suspend inline fun <reified T> put(path: String, body: JsonElement): T = send("PUT", path, body)
    suspend inline fun <reified T> patch(path: String, body: JsonElement): T = send("PATCH", path, body)
    suspend inline fun <reified T> delete(path: String): T = send("DELETE", path, null)

    /** For calls whose answer we don't read. */
    suspend fun fire(method: String, path: String, body: JsonElement? = null) {
        raw(method, path, (body?.toString() ?: "{}").toRequestBody(jsonType))
    }
}

fun qs(vararg pairs: Pair<String, Any?>): String {
    val parts = pairs.filter { it.second != null && it.second.toString().isNotEmpty() }
        .map { "${it.first}=${java.net.URLEncoder.encode(it.second.toString(), "UTF-8")}" }
    return if (parts.isEmpty()) "" else "?" + parts.joinToString("&")
}

fun qs(map: Map<String, String>): String = qs(*map.entries.map { it.key to it.value }.toTypedArray())

fun obj(vararg pairs: Pair<String, JsonElement>): JsonObject = buildJsonObject { pairs.forEach { (k, v) -> put(k, v) } }

fun str(s: String) = JsonPrimitive(s)
fun num(n: Number) = JsonPrimitive(n)
fun bool(b: Boolean) = JsonPrimitive(b)
