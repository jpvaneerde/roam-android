package cloud.jplay.roam.data

import cloud.jplay.roam.player.RoamPlayer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.longOrNull
import okhttp3.Request
import okhttp3.Response
import okhttp3.sse.EventSource
import okhttp3.sse.EventSourceListener
import okhttp3.sse.EventSources

sealed class LiveEvent {
    object Hello : LiveEvent()
    object Wake : LiveEvent()
    data class JamNote(val text: String) : LiveEvent()
    data class JamEnded(val name: String, val by: String) : LiveEvent()
}

/** Where a jam's song is now, in seconds (the jam's clock is the server's). */
fun jamPosition(j: JamView, skewMs: Long, nowMs: Long = System.currentTimeMillis()): Double {
    val s = j.state
    val cur = s.queue.getOrNull(s.index)
    val p = if (s.playing) s.pos + (nowMs + skewMs - s.posAt) / 1000.0 else s.pos
    val limit = cur?.duration?.takeIf { it > 0 }?.let { it / 1000.0 }
    return maxOf(0.0, if (limit != null) minOf(p, limit) else p)
}

/**
 * Listening together: one Server-Sent Events connection to /api/live while the app is open, plus
 * what this phone plays, reported so others can see it.
 */
class Live(
    private val api: Api,
    private val store: Store,
    private val session: Session,
    private val player: RoamPlayer,
    private val scope: CoroutineScope,
) {
    val device: String get() = store.deviceId

    private val _state = MutableStateFlow(LiveState())
    val state: StateFlow<LiveState> = _state.asStateFlow()

    private val _connected = MutableStateFlow(false)
    val connected: StateFlow<Boolean> = _connected.asStateFlow()

    private val _events = MutableSharedFlow<LiveEvent>(extraBufferCapacity = 16)
    val events: SharedFlow<LiveEvent> = _events.asSharedFlow()

    /** Server time minus ours. */
    @Volatile var skewMs: Long = 0
        private set

    @Volatile var receivedAt: Long = 0
        private set

    private var source: EventSource? = null
    private var running = false
    private var reconnect: Job? = null
    private var reporter: Job? = null
    private var lastSent = ""

    /** The label for where sound goes, set by whoever outputs it elsewhere. */
    var outputLabel: () -> String = { player.state.remoteName ?: "" }

    val myJam: JamView? get() = _state.value.jams.firstOrNull { it.role != "none" }

    fun start() {
        if (running || !session.value.site.social.enabled) return
        running = true
        connect()
        reporter = scope.launch {
            var lastKey = ""
            var ticks = 0
            while (running) {
                delay(1000)
                val s = player.state
                val key = "${s.current?.id}|${s.playing}|${outputLabel()}"
                ticks++
                if (key != lastKey) {
                    lastKey = key
                    ticks = 0
                    report()
                } else if (ticks >= 15 && s.current != null) {
                    ticks = 0
                    report(force = true)
                }
            }
        }
    }

    fun stop() {
        running = false
        reconnect?.cancel()
        reporter?.cancel()
        source?.cancel()
        source = null
        _connected.value = false
        _state.value = LiveState()
    }

    /** Back in the foreground: reconnect if the phone dropped the connection. */
    fun wake() {
        if (!running) {
            start()
            return
        }
        if (!_connected.value) {
            source?.cancel()
            connect()
        }
        scope.launch {
            delay(300)
            report(force = true)
            _events.tryEmit(LiveEvent.Wake)
        }
    }

    private fun connect() {
        if (!running) return
        val req = Request.Builder()
            .url(api.url("/live?device=${java.net.URLEncoder.encode(device, "UTF-8")}"))
            .header("Accept", "text/event-stream")
            .build()
        source = EventSources.createFactory(api.liveClient).newEventSource(req, object : EventSourceListener() {
            override fun onOpen(eventSource: EventSource, response: Response) {
                _connected.value = true
            }

            override fun onEvent(eventSource: EventSource, id: String?, type: String?, data: String) {
                scope.launch { handle(type ?: "message", data) }
            }

            override fun onClosed(eventSource: EventSource) {
                _connected.value = false
                retry()
            }

            override fun onFailure(eventSource: EventSource, t: Throwable?, response: Response?) {
                _connected.value = false
                // 404: listening together is off. 401: logged out. Don't hammer the server.
                if (response?.code == 401 || response?.code == 404) {
                    running = false
                    return
                }
                retry()
            }
        })
    }

    private fun retry() {
        if (!running) return
        reconnect?.cancel()
        reconnect = scope.launch {
            delay(3000)
            connect()
        }
    }

    private suspend fun handle(type: String, data: String) {
        when (type) {
            "hello" -> {
                val o = AppJson.parseToJsonElement(data).jsonObject
                o["serverTime"]?.jsonPrimitive?.longOrNull?.let { skewMs = it - System.currentTimeMillis() }
                report(force = true)
                _events.emit(LiveEvent.Hello)
            }
            "state" -> {
                _state.value = AppJson.decodeFromString(LiveState.serializer(), data)
                receivedAt = System.currentTimeMillis()
            }
            "jam-note" -> {
                val o = AppJson.parseToJsonElement(data).jsonObject
                _events.emit(LiveEvent.JamNote(o["text"]?.jsonPrimitive?.content ?: ""))
            }
            "jam-ended" -> {
                val o = AppJson.parseToJsonElement(data).jsonObject
                _events.emit(LiveEvent.JamEnded(o["name"]?.jsonPrimitive?.content ?: "", o["by"]?.jsonPrimitive?.content ?: ""))
            }
        }
    }

    /** What this phone plays now (others see it on their Home screen). */
    suspend fun report(force: Boolean = false) {
        if (!running) return
        val s = player.state
        val t = s.current
        val key = "${t?.id}|${s.playing}|${outputLabel()}"
        if (!force && key == lastSent) return
        lastSent = key
        val body = buildJsonObject {
            put("deviceId", device)
            if (t != null) put("track", AppJson.encodeToJsonElement(Track.serializer(), t))
            put("position", s.positionMs / 1000.0)
            put("playing", s.playing)
            put("output", outputLabel())
        }
        runCatching { api.fire("POST", "/live/presence", body) }
    }

    /** Someone's position right now, from the last report. */
    fun positionOf(p: LivePerson): Double =
        p.position + if (p.playing) (p.age + (System.currentTimeMillis() - receivedAt)) / 1000.0 else 0.0
}
