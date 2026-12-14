package cloud.jplay.roam.player

import cloud.jplay.roam.data.Api
import cloud.jplay.roam.data.AppJson
import cloud.jplay.roam.data.JamView
import cloud.jplay.roam.data.Live
import cloud.jplay.roam.data.LiveEvent
import cloud.jplay.roam.data.LivePerson
import cloud.jplay.roam.data.MixRules
import cloud.jplay.roam.data.Session
import cloud.jplay.roam.data.Track
import cloud.jplay.roam.data.jamPosition
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

data class JamOptions(
    val name: String,
    val visibility: String = "home",
    val membersCanSkip: Boolean = true,
    val radio: Boolean = true,
)

data class FollowTarget(val kind: String, val id: String, val name: String)

/**
 * Jams in the app. The server runs the jam (queue, clock, radio, JPlayer); the app shows it, sends
 * what people ask for and — on the host's phone, when the jam plays here — plays it: it follows the
 * server's queue and reports what really plays. Also "listen along" with someone or a jam.
 * Port of src/lib/jam.svelte.ts and the follow part of live.svelte.ts.
 */
class JamHost(
    private val api: Api,
    private val live: Live,
    private val player: RoamPlayer,
    private val session: Session,
    private val scope: CoroutineScope,
) {
    private val _jam = MutableStateFlow<JamView?>(null)
    /** The jam this phone hosts. */
    val jam: StateFlow<JamView?> = _jam.asStateFlow()

    private val _follow = MutableStateFlow<FollowTarget?>(null)
    val follow: StateFlow<FollowTarget?> = _follow.asStateFlow()

    private class Seen(var rev: Int = 0, var jumpRev: Int = 0, var ctlRev: Int = 0, var id: String = "")

    private var seen = Seen()
    private var mirrored = ""
    private var applying = false
    private var startedHere = ""
    private var reportJob: Job? = null
    private var watchJob: Job? = null
    private var reporting = false

    private val playsHere get() = _jam.value?.let { it.output.kind == "app" && it.hostDevice == live.device } ?: false
    private val remoteHere get() = _jam.value?.let { it.output.kind == "jplayer" && it.hostDevice == live.device } ?: false

    private val remote = object : RemoteTarget {
        override fun loadFrom(index: Int, atMs: Long, autoplay: Boolean) {
            val j = _jam.value ?: return
            val t = player.state.queue.getOrNull(index) ?: return
            command(j.id, obj("type" to "jump", "index" to (j.state.offset + index), "trackId" to t.id, "position" to atMs / 1000.0))
        }

        override fun play() = withJam { command(it.id, obj("type" to "play")) }
        override fun pause() = withJam { command(it.id, obj("type" to "pause")) }
        override fun seek(ms: Long) = withJam { command(it.id, obj("type" to "seek", "position" to ms / 1000.0)) }
        override fun setVolume(v: Float) {
            val o = _jam.value?.output ?: return
            val id = o.id ?: return
            if (o.kind == "jplayer") scope.launch {
                runCatching {
                    api.fire("POST", "/jplayers/${java.net.URLEncoder.encode(id, "UTF-8")}/control", obj("action" to "volume", "value" to Math.round(v * 100)))
                }
            }
        }

        override fun resync() = sendQueue()
    }

    private fun withJam(f: (JamView) -> Unit) {
        _jam.value?.let(f)
    }

    init {
        scope.launch { live.state.collect { onState() } }
        scope.launch {
            live.events.collect { e ->
                when (e) {
                    is LiveEvent.JamEnded -> player.say("${e.by} ended the jam “${e.name}”.")
                    is LiveEvent.JamNote -> player.say(e.text)
                    LiveEvent.Hello, LiveEvent.Wake -> report()
                }
            }
        }
        // While a jam takes the host's "play this": it becomes "play now in the jam".
        player.jamTakes = { tracks ->
            val j = _jam.value
            if (j == null || applying) {
                false
            } else {
                command(j.id, buildJsonObject {
                    put("type", "add"); put("where", "now")
                    putJsonArray("tracks") { tracks.forEach { add(AppJson.encodeToJsonElement(Track.serializer(), it)) } }
                }) { ok ->
                    if (ok) player.say("Playing in ${j.name}: “${tracks[0].title}”" + if (tracks.size > 1) " and ${tracks.size - 1} more" else "")
                }
                true
            }
        }
        player.onTakeover = { stopFollow(say = false) }
        scope.launch { driftLoop() }
    }

    // ---------- commands ----------

    private fun obj(vararg pairs: Pair<String, Any>): JsonObject = buildJsonObject {
        for ((k, v) in pairs) when (v) {
            is String -> put(k, v)
            is Int -> put(k, v)
            is Long -> put(k, v)
            is Double -> put(k, v)
            is Boolean -> put(k, v)
            else -> put(k, v.toString())
        }
    }

    fun command(id: String, cmd: JsonElement, done: ((Boolean) -> Unit)? = null) {
        scope.launch {
            try {
                api.fire("POST", "/live/jams/$id/command", cmd)
                done?.invoke(true)
            } catch (e: Exception) {
                player.say(e.message ?: "That didn't work.")
                done?.invoke(false)
            }
        }
    }

    fun cmd(id: String, type: String, vararg extra: Pair<String, Any>) = command(id, obj("type" to type, *extra))

    // ---------- following the server (host) ----------

    private fun onState() {
        val mine = live.myJam
        val j = if (mine?.role == "host") mine else null
        val was = _jam.value
        _jam.value = j
        if (j == null) {
            if (was != null) stopHosting()
        } else {
            if (seen.id != j.id) {
                // Just started here: this phone already plays it. Opened again later: play what the jam plays now.
                val fresh = startedHere == j.id
                seen = Seen(0, if (fresh) j.state.jumpRev else 0, j.state.ctlRev, j.id)
                startHosting()
            }
            if (remoteHere) followRemote(j)
            else {
                if (player.remote === remote) player.detachRemote()
                if (playsHere) scope.launch { followHere(j) }
            }
            seen.rev = j.state.rev
            seen.jumpRev = j.state.jumpRev
            seen.ctlRev = j.state.ctlRev
        }
        followUpdate()
    }

    private fun queueKey(): String = player.state.let { s -> s.queue.drop(maxOf(0, s.index)).joinToString(",") { it.id } }

    private suspend fun followHere(j: JamView) {
        val s = j.state
        val cur = s.queue.getOrNull(s.index)
        if (player.state.radio != null) player.stopRadio() // the server's radio fills the jam
        applying = true
        try {
            if (cur == null) return
            // Back after a restart: same song, the jam plays on and this player stands still.
            if (seen.jumpRev == 0 && player.state.current?.id == cur.id && s.playing && !player.state.playing) {
                val at = jamPosition(j, live.skewMs)
                if (Math.abs(player.state.positionMs / 1000.0 - at) > 2) player.seek((at * 1000).toLong())
                player.play()
                mirrored = queueKey()
                return
            }
            // Someone skipped or jumped (or this phone just took over): play that song.
            if (s.jumpRev != seen.jumpRev && player.state.current?.id != cur.id) {
                player.playList(s.queue, s.index, follow = true)
                val at = jamPosition(j, live.skewMs)
                if (at > 1) player.seek((at * 1000).toLong())
                if (!s.playing) player.pause()
                mirrored = queueKey()
                report()
                return
            }
            // The queue changed (added, removed, radio): take what comes after the current song.
            if (s.rev != seen.rev || queueKey() != mirrored) {
                val k = s.queue.indexOfFirst { it.id == player.state.current?.id }
                if (k >= 0) {
                    val up = s.queue.drop(k + 1)
                    if (up.map { it.id } != player.state.queue.drop(player.state.index + 1).map { it.id }) player.replaceUpcoming(up)
                } else if (player.state.current != null) {
                    // What plays here isn't in the jam any more: the jam takes the host's queue.
                    sendQueue()
                }
                mirrored = queueKey()
            }
            // Play, pause, seek from someone else.
            if (s.ctlRev != seen.ctlRev && player.state.current?.id == cur.id) {
                val at = jamPosition(j, live.skewMs)
                if (Math.abs(player.state.positionMs / 1000.0 - at) > 2) player.seek((at * 1000).toLong())
                if (s.playing && !player.state.playing) player.play()
                if (!s.playing && player.state.playing) player.pause()
            }
        } finally {
            applying = false
        }
    }

    /** The jam plays on a JPlayer: this phone shows it and is its remote. */
    private fun followRemote(j: JamView) {
        if (player.remote !== remote) {
            if (player.remote != null) player.detachRemote()
            player.attachRemote(remote, j.output.name, sendNow = false)
        }
        applying = true
        player.mirror(j.state.queue, j.state.index, (jamPosition(j, live.skewMs) * 1000).toLong(), j.state.playing)
        mirrored = queueKey()
        applying = false
    }

    // ---------- the host's own changes and reports ----------

    private fun startHosting() {
        reportJob?.cancel()
        watchJob?.cancel()
        reportJob = scope.launch {
            while (true) {
                delay(5000)
                report()
            }
        }
        // The host changed their own queue (Now Playing, "Add to queue", played an album): the jam takes it.
        watchJob = scope.launch {
            var lastQueue: List<Track>? = null
            var lastIndex = -2
            player.ui.collect { ui ->
                if (ui.queue === lastQueue && ui.index == lastIndex) return@collect
                lastQueue = ui.queue
                lastIndex = ui.index
                val key = queueKey()
                if (applying || !playsHere || _jam.value == null || key == mirrored) return@collect
                // Moving on to the next song by itself isn't a change.
                val ids = mirrored.split(",")
                val cur = ui.current?.id
                val k = if (cur != null) ids.indexOf(cur) else -1
                if (k >= 0 && ids.drop(k).joinToString(",") == key) {
                    mirrored = key
                    return@collect
                }
                sendQueue()
            }
        }
    }

    private fun stopHosting() {
        reportJob?.cancel()
        watchJob?.cancel()
        if (player.remote === remote) player.detachRemote()
        seen = Seen()
    }

    fun report() {
        val j = _jam.value ?: return
        if (!playsHere || reporting) return
        reporting = true
        scope.launch {
            try {
                api.fire("POST", "/live/jams/${j.id}/report", buildJsonObject {
                    put("deviceId", live.device)
                    player.state.current?.id?.let { put("trackId", it) }
                    put("position", player.state.positionMs / 1000.0)
                    put("playing", player.state.playing)
                    put("label", live.outputLabel())
                })
            } catch (_: Exception) {
            } finally {
                reporting = false
            }
        }
    }

    /** The jam takes this phone's queue (the host is in charge of their own queue). */
    fun sendQueue() {
        val j = _jam.value ?: return
        val s = player.state
        val from = maxOf(0, s.index - 10)
        val queue = s.queue.drop(from).take(500)
        mirrored = queueKey()
        command(j.id, buildJsonObject {
            put("type", "replace")
            putJsonArray("queue") { queue.forEach { add(AppJson.encodeToJsonElement(Track.serializer(), it)) } }
            put("index", s.index - from)
            put("position", s.positionMs / 1000.0)
            put("playing", s.playing)
        })
    }

    // ---------- starting, ending, where it plays ----------

    suspend fun begin(o: JamOptions): String {
        val s = player.state
        val from = maxOf(0, s.index - 10)
        val seed = s.current
        val radioRules = MixRules(start = if (seed != null) "track" else "surprise", trackId = seed?.id ?: "", perArtist = 2)
        val res = api.post<StartedJam>("/live/jams", buildJsonObject {
            put("deviceId", live.device)
            put("name", o.name)
            put("visibility", o.visibility)
            put("membersCanSkip", o.membersCanSkip)
            put("radio", if (o.radio) AppJson.encodeToJsonElement(MixRules.serializer(), radioRules) else JsonNull)
            put("lib", session.value.library)
            putJsonArray("queue") { s.queue.drop(from).take(500).forEach { add(AppJson.encodeToJsonElement(Track.serializer(), it)) } }
            put("index", s.index - from)
            put("position", s.positionMs / 1000.0)
            put("playing", s.playing)
            put("label", live.outputLabel())
        })
        player.stopRadio()
        startedHere = res.id
        mirrored = queueKey()
        return res.id
    }

    suspend fun end() {
        val id = _jam.value?.id ?: live.myJam?.id ?: return
        val onJPlayer = remoteHere
        api.fire("DELETE", "/live/jams/$id")
        _jam.value = null
        stopHosting()
        if (onJPlayer) player.pause()
    }

    /** Play the jam on a JPlayer (the server drives it from then on). */
    fun toJPlayer(id: String) {
        val j = _jam.value ?: return
        if (playsHere) {
            report()
            player.pause()
        }
        cmd(j.id, "output", "kind" to "jplayer", "id" to id, "deviceId" to live.device)
    }

    /** Play the jam on this phone again. */
    fun toHere() {
        val j = _jam.value ?: return
        if (player.remote === remote) player.detachRemote()
        cmd(j.id, "output", "kind" to "app", "deviceId" to live.device, "label" to live.outputLabel())
    }

    suspend fun join(id: String) = api.fire("POST", "/live/jams/$id/join")

    suspend fun leave(id: String) {
        if (_follow.value?.kind == "jam") stopFollow(say = false)
        api.fire("POST", "/live/jams/$id/leave")
    }

    /** Add songs to the jam I'm in (host or member). */
    fun addToJam(tracks: List<Track>, where: String = "end") {
        val j = live.myJam ?: return
        if (tracks.isEmpty()) return
        command(j.id, buildJsonObject {
            put("type", "add"); put("where", where)
            putJsonArray("tracks") { tracks.forEach { add(AppJson.encodeToJsonElement(Track.serializer(), it)) } }
        }) { ok ->
            if (ok) player.say((if (where == "next") "Plays next: " else "Added: ") + "“${tracks[0].title}”" + if (tracks.size > 1) " and ${tracks.size - 1} more" else "")
        }
    }

    suspend fun updateSettings(j: JamView, name: String, visibility: String, membersCanSkip: Boolean, radio: Boolean) {
        val rules = if (radio) {
            val seed = j.state.queue.getOrNull(j.state.index)
            AppJson.encodeToJsonElement(MixRules.serializer(), MixRules(start = if (seed != null) "track" else "surprise", trackId = seed?.id ?: "", perArtist = 2))
        } else JsonPrimitive(false)
        api.fire("POST", "/live/jams/${j.id}/command", buildJsonObject {
            put("type", "settings"); put("name", name); put("visibility", visibility); put("membersCanSkip", membersCanSkip)
            put("radio", rules); put("lib", session.value.library)
        })
    }

    // ---------- listen along ----------

    private data class Target(val track: Track, val positionSec: Double, val playing: Boolean)

    private var switching = false
    private var lastSeek = 0L
    private var heldByThem = false

    private fun target(): Target? {
        val f = _follow.value ?: return null
        val st = live.state.value
        if (f.kind == "jam") {
            val j = st.jams.firstOrNull { it.id == f.id }
            val t = j?.state?.queue?.getOrNull(j.state.index)
            return if (j != null && t != null) Target(t, jamPosition(j, live.skewMs), j.state.playing) else null
        }
        val p = st.people.firstOrNull { it.id == f.id }
        return p?.track?.let { Target(it, live.positionOf(p), p.playing) }
    }

    fun startFollow(p: LivePerson) {
        if (p.track == null) return
        begin(FollowTarget("person", p.id, p.name))
    }

    fun followJam(j: JamView) = begin(FollowTarget("jam", j.id, j.name))

    private fun begin(f: FollowTarget) {
        _follow.value = f
        scope.launch {
            val t = target() ?: return@launch
            heldByThem = !t.playing
            player.playList(listOf(t.track), 0, follow = true)
            player.seek(((target()?.positionSec ?: t.positionSec) * 1000).toLong())
            if (!t.playing) player.pause()
            player.say(if (f.kind == "jam") "Hearing ${f.name} here" else "Listening along with ${f.name}")
        }
    }

    fun stopFollow(say: Boolean = true) {
        val f = _follow.value ?: return
        _follow.value = null
        if (say) player.say(if (f.kind == "jam") "Stopped hearing ${f.name} here" else "Stopped listening along with ${f.name}")
    }

    private suspend fun driftLoop() {
        while (true) {
            delay(4000)
            if (_follow.value != null) followUpdate()
        }
    }

    private fun followUpdate() {
        val f = _follow.value ?: return
        val t = target()
        if (t == null) {
            _follow.value = null
            player.say(if (f.kind == "jam") "${f.name} has ended." else "${f.name} stopped playing.")
            return
        }
        if (switching) return
        if (player.state.current?.id != t.track.id) {
            switching = true
            scope.launch {
                try {
                    player.playList(listOf(t.track), 0, follow = true)
                    val now = target()
                    if (now != null && now.track.id == t.track.id && now.positionSec > 1) player.seek((now.positionSec * 1000).toLong())
                    heldByThem = !t.playing
                    if (!t.playing) player.pause()
                } finally {
                    switching = false
                }
            }
            return
        }
        // Follow their pause and play; a pause of your own stays yours.
        val ps = player.state
        if (!t.playing && ps.playing) {
            player.pause()
            heldByThem = true
        } else if (t.playing && !ps.playing && heldByThem) {
            heldByThem = false
            player.play()
        }
        // Catch up when more than 3 s apart; not while loading, and at most every 10 s.
        if (ps.playing && !ps.buffering && Math.abs(ps.positionMs / 1000.0 - t.positionSec) > 3 && System.currentTimeMillis() - lastSeek > 10_000) {
            lastSeek = System.currentTimeMillis()
            player.seek((t.positionSec * 1000).toLong())
        }
    }
}

@kotlinx.serialization.Serializable
data class StartedJam(val id: String)
