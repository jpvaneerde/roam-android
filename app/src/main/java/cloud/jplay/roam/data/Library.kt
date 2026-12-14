package cloud.jplay.roam.data



import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

/** All the music-library calls in one place. */
class LibraryApi(private val api: Api, private val session: Session) {
    private val lib get() = session.value.library

    suspend fun home(): HomeResponse = api.get("/home" + qs("lib" to lib))

    suspend fun albums(start: Int, size: Int, q: BrowseQuery): Page<Album> = api.get("/albums" + browse(start, size, q))
    suspend fun artists(start: Int, size: Int, q: BrowseQuery): Page<Artist> = api.get("/artists" + browse(start, size, q))
    suspend fun tracks(start: Int, size: Int, q: BrowseQuery): Page<Track> = api.get("/tracks" + browse(start, size, q))

    private fun browse(start: Int, size: Int, q: BrowseQuery): String {
        val m = linkedMapOf<String, String>()
        m["lib"] = lib
        m["start"] = start.toString()
        m["size"] = size.toString()
        q.sort?.let { m["sort"] = it }
        q.dir?.let { m["dir"] = it }
        m.putAll(q.params)
        return qs(m)
    }

    suspend fun filters(kind: String): FilterOptions = api.get("/filters" + qs("kind" to kind, "lib" to lib))
    suspend fun album(id: String): AlbumResponse = api.get("/albums/$id")
    suspend fun artist(id: String): ArtistResponse = api.get("/artists/$id")
    suspend fun search(q: String): SearchResult = api.get("/search" + qs("q" to q, "lib" to lib))
    suspend fun random(size: Int = 50): List<Track> = api.get<TracksResponse>("/random" + qs("size" to size, "lib" to lib)).tracks
    suspend fun lyrics(trackId: String): Lyrics? = api.get<LyricsResponse>("/lyrics/$trackId").lyrics
    suspend fun playInfo(trackId: String, quality: String): PlayInfo = api.get("/play/$trackId" + qs("q" to quality))

    /** Signed, full links for a cast device (it has no login cookie). */
    suspend fun playBatch(ids: List<String>, thumbs: List<String>): List<BatchItem> =
        api.post<BatchResponse>("/play/batch", buildJsonObject {
            put("ids", kotlinx.serialization.json.JsonArray(ids.map { kotlinx.serialization.json.JsonPrimitive(it) }))
            put("thumbs", kotlinx.serialization.json.JsonArray(thumbs.map { kotlinx.serialization.json.JsonPrimitive(it) }))
            put("q", "cast")
        }).items

    suspend fun reportPlay(track: Track) {
        api.fire("POST", "/plays", buildJsonObject { put("trackId", track.id); put("albumId", track.albumId) })
    }

    // ---------- mixes ----------

    suspend fun mixes(): List<Mix> = api.get<MixesResponse>("/mixes").mixes

    suspend fun generate(rules: MixRules): GeneratedMix =
        api.post("/mixes/generate", buildJsonObject {
            put("rules", AppJson.encodeToJsonElement(MixRules.serializer(), rules))
            put("lib", lib)
        })

    suspend fun radioBatch(rules: MixRules, exclude: List<String>, size: Int = 20): List<Track> =
        api.post<TracksResponse>("/mixes/radio", buildJsonObject {
            put("rules", AppJson.encodeToJsonElement(MixRules.serializer(), rules))
            put("lib", lib)
            put("size", size)
            putJsonArray("exclude") { exclude.takeLast(1000).forEach { add(JsonPrimitive(it)) } }
        }).tracks

    suspend fun saveMix(name: String, rules: MixRules, covers: List<String>, id: String? = null): Mix {
        val body = buildJsonObject {
            put("name", name)
            put("rules", AppJson.encodeToJsonElement(MixRules.serializer(), rules))
            putJsonArray("covers") { covers.take(4).forEach { add(JsonPrimitive(it)) } }
        }
        return if (id == null) api.post<MixResponse>("/mixes", body).mix else api.put<MixResponse>("/mixes/$id", body).mix
    }

    suspend fun deleteMix(id: String) = api.fire("DELETE", "/mixes/$id")

    suspend fun generateSaved(id: String): SavedMixGenerated =
        api.post("/mixes/$id/generate", buildJsonObject { put("lib", lib) })

    suspend fun mixToPlex(name: String, ids: List<String>) {
        api.fire("POST", "/mixes/to-plex", buildJsonObject {
            put("name", name)
            putJsonArray("trackIds") { ids.forEach { add(JsonPrimitive(it)) } }
        })
    }

    // ---------- queue that follows you ----------

    suspend fun savedQueue(): SavedQueue? = runCatching { api.get<QueueResponse>("/queue").queue }.getOrNull()

    suspend fun saveQueue(q: SavedQueue) {
        api.fire("PUT", "/queue", AppJson.encodeToJsonElement(SavedQueue.serializer(), q))
    }

    // ---------- JPlayers ----------

    suspend fun jplayers(fresh: Boolean = false): List<JPlayerInfo> =
        api.get<JPlayersResponse>("/jplayers" + if (fresh) "?fresh=1" else "").players

    suspend fun jplayerState(id: String): JPlayerState = api.get("/jplayers/${enc(id)}/state")

    suspend fun jplayerPlay(id: String, trackIds: List<String>, index: Int = 0) {
        api.fire("POST", "/jplayers/${enc(id)}/play", buildJsonObject {
            putJsonArray("trackIds") { trackIds.forEach { add(JsonPrimitive(it)) } }
            put("index", index)
        })
    }

    suspend fun jplayerAppend(id: String, trackIds: List<String>) {
        api.fire("POST", "/jplayers/${enc(id)}/append", buildJsonObject {
            putJsonArray("trackIds") { trackIds.forEach { add(JsonPrimitive(it)) } }
        })
    }

    suspend fun jplayerControl(id: String, action: String, value: Double? = null) {
        api.fire("POST", "/jplayers/${enc(id)}/control", buildJsonObject {
            put("action", action)
            if (value != null) put("value", value)
        })
    }

    private fun enc(s: String) = java.net.URLEncoder.encode(s, "UTF-8")
}

