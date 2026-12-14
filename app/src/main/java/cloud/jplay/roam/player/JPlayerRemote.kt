package cloud.jplay.roam.player

import cloud.jplay.roam.data.JPlayerInfo
import cloud.jplay.roam.data.LibraryApi
import cloud.jplay.roam.data.Store
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Playing on a JPlayer (the Raspberry Pi players). Roam's server passes everything on; the JPlayer
 * plays from Plex itself, so the phone can sleep. We follow it by asking for its state every
 * couple of seconds, keep its queue topped up, and let go when someone switches it to something
 * else (radio, CD, Spotify...). Same behaviour as src/lib/jplayer.svelte.ts in the web app.
 */
class JPlayerRemote(
    private val lib: LibraryApi,
    private val player: RoamPlayer,
    private val store: Store,
    private val scope: CoroutineScope,
) : RemoteTarget {
    data class Active(val id: String, val name: String)

    private val _players = MutableStateFlow<List<JPlayerInfo>>(emptyList())
    val players: StateFlow<List<JPlayerInfo>> = _players.asStateFlow()

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()

    private val _active = MutableStateFlow<Active?>(null)
    val active: StateFlow<Active?> = _active.asStateFlow()

    /** Called before this takes over the output (a cast session ends first). */
    var beforeConnect: (() -> Unit)? = null

    private var sent = mutableListOf<String>()
    private var poller: Job? = null
    private var strayPolls = 0
    private var busy = false
    private var appending = false
    private var resyncJob: Job? = null
    private var volumeBeforeMute = 0.5f

    private companion object {
        const val BATCH = 100
    }

    suspend fun refresh(fresh: Boolean = false) {
        try {
            _players.value = lib.jplayers(fresh)
            _error.value = null
        } catch (e: Exception) {
            _error.value = e.message
        }
    }

    /** Start playing the queue on this JPlayer, from where it is. */
    fun connect(p: JPlayerInfo) {
        if (_active.value?.id == p.id) return
        beforeConnect?.invoke()
        // Switching from one JPlayer to another: stop the first one, or both keep playing.
        if (_active.value != null) disconnect(pauseThere = true)
        _active.value = Active(p.id, p.label)
        store.savedJPlayer = p.id + "\n" + p.label
        player.attachRemote(this, p.label, sendNow = player.state.current != null)
        startPolling()
    }

    /** Back to this phone. `pauseThere`: also stop the JPlayer. */
    fun disconnect(pauseThere: Boolean = true) {
        val a = _active.value ?: return
        poller?.cancel()
        if (pauseThere) control(a.id, "pause")
        _active.value = null
        sent = mutableListOf()
        store.savedJPlayer = null
        player.detachRemote()
    }

    /** After a restart: still playing our queue there? Then carry on following it. */
    suspend fun resume() {
        val saved = store.savedJPlayer?.split("\n", limit = 2) ?: return
        if (saved.size != 2 || player.state.current == null) return
        val st = runCatching { lib.jplayerState(saved[0]) }.getOrNull()
        val key = st?.key
        if (st == null || st.source != "plex" || key == null || player.state.queue.none { it.id == key }) {
            store.savedJPlayer = null
            return
        }
        _active.value = Active(saved[0], saved[1])
        player.attachRemote(this, saved[1], sendNow = false)
        val i = player.state.queue.indexOfFirst { it.id == key }
        sent = player.upcoming(i, BATCH).map { it.id }.toMutableList()
        startPolling()
    }

    private fun startPolling() {
        poller?.cancel()
        strayPolls = 0
        poller = scope.launch {
            while (true) {
                poll()
                delay(2000)
            }
        }
    }

    private suspend fun poll() {
        val a = _active.value ?: return
        if (busy) return
        val st = try {
            lib.jplayerState(a.id)
        } catch (_: Exception) {
            return // a hiccup: try again
        }
        if (_active.value != a) return
        val key = st.key
        // Someone else took the player (radio, CD, another app): let go after two checks.
        val ours = st.source == "plex" && (key == null || key in sent || player.state.queue.any { it.id == key })
        if (!ours) {
            if (++strayPolls >= 2) {
                player.say("${a.name} is playing something else now. Back on this phone.")
                disconnect(pauseThere = false)
            }
            return
        }
        strayPolls = 0
        player.remoteState((st.position * 1000).toLong(), st.state == "playing" || st.state == "loading", st.state == "loading")
        st.volume?.let { player.setVolumeQuiet((it / 100.0).toFloat()) }
        if (key != null) {
            player.remoteAt(key)
            topUp(key)
        }
    }

    private fun control(id: String, action: String, value: Double? = null) {
        scope.launch { runCatching { lib.jplayerControl(id, action, value) } }
    }

    private fun control(action: String, value: Double? = null) {
        val a = _active.value ?: return
        control(a.id, action, value)
    }

    /** Near the end of what the JPlayer has: send the next songs. */
    private suspend fun topUp(currentKey: String) {
        val a = _active.value ?: return
        if (appending) return
        val at = sent.lastIndexOf(currentKey)
        if (at < 0 || sent.size - at > 5) return
        val last = sent.lastOrNull() ?: return
        val q = player.state.queue
        val lastIndex = q.indexOfFirst { it.id == last }.let { i -> if (i >= player.state.index) i else q.indexOfLast { it.id == last } }
        val more = if (lastIndex >= 0) player.upcoming(lastIndex + 1, BATCH).map { it.id } else emptyList()
        if (more.isEmpty()) return
        appending = true
        try {
            lib.jplayerAppend(a.id, more)
            sent.addAll(more)
        } catch (_: Exception) {
            // the next poll tries again
        } finally {
            appending = false
        }
    }

    // ---------- RemoteTarget ----------

    override fun loadFrom(index: Int, atMs: Long, autoplay: Boolean) {
        val a = _active.value ?: return
        val ids = player.upcoming(index, BATCH).map { it.id }
        if (ids.isEmpty()) return
        scope.launch {
            // Already on the player (next, previous, a song further on): just jump there.
            val pos = sent.indexOf(ids[0])
            if (pos >= 0 && ids.take(sent.size - pos) == sent.subList(pos, minOf(sent.size, pos + ids.size))) {
                lib.jplayerControl(a.id, "jump", pos.toDouble())
                if (atMs > 2000) { delay(800); control("seek", atMs / 1000.0) }
                if (!autoplay) { delay(300); control("pause") }
                return@launch
            }
            busy = true
            try {
                lib.jplayerPlay(a.id, ids, 0)
                sent = ids.toMutableList()
                if (atMs > 2000) {
                    delay(800) // let it start before jumping
                    lib.jplayerControl(a.id, "seek", atMs / 1000.0)
                }
                if (!autoplay) lib.jplayerControl(a.id, "pause")
            } catch (e: Exception) {
                disconnect(pauseThere = false)
            } finally {
                busy = false
            }
        }
    }

    override fun play() = control("play")
    override fun pause() = control("pause")
    override fun seek(ms: Long) = control("seek", ms / 1000.0)

    override fun setVolume(v: Float) {
        if (v > 0) volumeBeforeMute = v
        control("volume", Math.round(v * 100).toDouble())
    }

    override fun resync() {
        resyncJob?.cancel()
        resyncJob = scope.launch {
            delay(500)
            val cur = player.state.current ?: return@launch
            val want = player.upcoming(player.state.index, BATCH).map { it.id }
            val from = sent.indexOf(cur.id)
            val have = if (from >= 0) sent.subList(from, minOf(sent.size, from + want.size)) else emptyList()
            if (want != have) loadFrom(player.state.index, player.state.positionMs, player.state.playing)
        }
    }
}
