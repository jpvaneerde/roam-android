package cloud.jplay.roam.player

import android.content.Context
import android.net.Uri
import androidx.mediarouter.media.MediaControlIntent
import androidx.mediarouter.media.MediaRouteSelector
import androidx.mediarouter.media.MediaRouter
import cloud.jplay.roam.data.LibraryApi
import cloud.jplay.roam.data.Track
import com.google.android.gms.cast.MediaInfo
import com.google.android.gms.cast.MediaMetadata
import com.google.android.gms.cast.MediaQueueItem
import com.google.android.gms.cast.MediaSeekOptions
import com.google.android.gms.cast.MediaStatus
import com.google.android.gms.cast.framework.CastContext
import com.google.android.gms.cast.framework.CastSession
import com.google.android.gms.cast.framework.SessionManagerListener
import com.google.android.gms.cast.framework.media.RemoteMediaClient
import com.google.android.gms.common.images.WebImage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.json.JSONObject

/**
 * Google Cast (Chromecast, Nest speakers, TVs with Cast). The device plays a queue of signed song
 * links by itself, so the phone can sleep; the app keeps that queue topped up and follows along.
 * Port of src/lib/cast.svelte.ts, on Google's Default Media Receiver.
 */
class CastRemote(
    private val context: Context,
    private val lib: LibraryApi,
    private val player: RoamPlayer,
    private val jplayer: JPlayerRemote,
    private val scope: CoroutineScope,
) : RemoteTarget {
    data class Device(val id: String, val name: String, val route: MediaRouter.RouteInfo)

    private val _supported = MutableStateFlow(false)
    /** Google Play services and the Cast framework are there. */
    val supported: StateFlow<Boolean> = _supported.asStateFlow()

    private val _devices = MutableStateFlow<List<Device>>(emptyList())
    val devices: StateFlow<List<Device>> = _devices.asStateFlow()

    private val _active = MutableStateFlow<String?>(null)
    /** Name of the device we are casting to. */
    val active: StateFlow<String?> = _active.asStateFlow()

    private var ctx: CastContext? = null
    private var router: MediaRouter? = null
    private var selector: MediaRouteSelector? = null
    private var session: CastSession? = null
    private var client: RemoteMediaClient? = null

    private var loaded = mutableListOf<String>()
    private val modes = HashMap<String, String>()
    private var loading = false
    private var appending = false
    private var startedOk = false
    private var warned = false
    private var watchdog: Job? = null
    private var resyncJob: Job? = null

    private companion object {
        const val WINDOW = 15
    }

    fun init() {
        if (ctx != null) return
        try {
            val c = CastContext.getSharedInstance(context)
            ctx = c
            router = MediaRouter.getInstance(context)
            selector = c.mergedSelector ?: MediaRouteSelector.Builder()
                .addControlCategory(com.google.android.gms.cast.CastMediaControlIntent.categoryForCast(com.google.android.gms.cast.CastMediaControlIntent.DEFAULT_MEDIA_RECEIVER_APPLICATION_ID))
                .build()
            c.sessionManager.addSessionManagerListener(sessions, CastSession::class.java)
            _supported.value = true
            // A session that survived an app restart: follow it.
            c.sessionManager.currentCastSession?.let { started(it, resumed = true) }
        } catch (e: Throwable) {
            _supported.value = false
        }
    }

    // ---------- finding devices ----------

    private val routeCallback = object : MediaRouter.Callback() {
        override fun onRouteAdded(router: MediaRouter, route: MediaRouter.RouteInfo) = refreshDevices()
        override fun onRouteRemoved(router: MediaRouter, route: MediaRouter.RouteInfo) = refreshDevices()
        override fun onRouteChanged(router: MediaRouter, route: MediaRouter.RouteInfo) = refreshDevices()
    }

    fun startDiscovery() {
        init()
        val r = router ?: return
        val s = selector ?: return
        r.addCallback(s, routeCallback, MediaRouter.CALLBACK_FLAG_REQUEST_DISCOVERY or MediaRouter.CALLBACK_FLAG_PERFORM_ACTIVE_SCAN)
        refreshDevices()
    }

    fun stopDiscovery() {
        router?.removeCallback(routeCallback)
    }

    private fun refreshDevices() {
        val r = router ?: return
        val s = selector ?: return
        _devices.value = r.routes
            .filter { it.matchesSelector(s) && !it.isDefaultOrBluetooth }
            .map { Device(it.id, it.name, it) }
            .sortedBy { it.name.lowercase() }
    }

    /** Pick a device: the session starts by itself and [started] follows it. */
    fun connect(device: Device) {
        init()
        device.route.select()
    }

    fun stop() {
        ctx?.sessionManager?.endCurrentSession(true)
        // The session may be gone already (so no "ended" will come): let go of it here too.
        if (player.remote === this) ended()
    }

    // ---------- the session ----------

    private val sessions = object : SessionManagerListener<CastSession> {
        override fun onSessionStarted(s: CastSession, sessionId: String) = started(s, resumed = false)
        override fun onSessionResumed(s: CastSession, wasSuspended: Boolean) = started(s, resumed = true)
        override fun onSessionEnded(s: CastSession, error: Int) = ended()
        override fun onSessionStarting(s: CastSession) = Unit
        override fun onSessionStartFailed(s: CastSession, error: Int) {
            player.say("Couldn't connect to that device.")
        }
        override fun onSessionEnding(s: CastSession) = Unit
        override fun onSessionResuming(s: CastSession, sessionId: String) = Unit
        override fun onSessionResumeFailed(s: CastSession, error: Int) = ended()
        override fun onSessionSuspended(s: CastSession, reason: Int) = Unit
    }

    private val callback = object : RemoteMediaClient.Callback() {
        override fun onStatusUpdated() = sync()
        override fun onQueueStatusUpdated() = sync()
        override fun onMetadataUpdated() = sync()
    }

    private fun started(s: CastSession, resumed: Boolean) {
        val c = s.remoteMediaClient ?: return
        if (session === s && client === c) return
        client?.unregisterCallback(callback)
        session = s
        client = c
        c.registerCallback(callback)
        val name = s.castDevice?.friendlyName ?: "Cast device"
        _active.value = name
        if (jplayer.active.value != null) jplayer.disconnect(pauseThere = true)
        val ours = resumed && c.mediaInfo?.customData?.optBoolean("roam") == true
        player.attachRemote(this, name, sendNow = !ours)
        if (ours) {
            val cur = c.mediaInfo?.customData?.optString("trackId").orEmpty()
            val i = player.state.queue.indexOfFirst { it.id == cur }
            if (i >= 0) loaded = player.upcoming(i, WINDOW).map { it.id }.toMutableList()
            sync()
        }
    }

    private fun ended() {
        watchdog?.cancel()
        client?.unregisterCallback(callback)
        client = null
        session = null
        loaded = mutableListOf()
        _active.value = null
        // Someone else (a JPlayer) may already have taken over the output.
        if (player.remote === this) player.detachRemote()
    }

    /** The device told us how it's doing. */
    private fun sync() {
        val c = client ?: return
        if (player.remote !== this) return
        val st = c.playerState
        if (st == MediaStatus.PLAYER_STATE_PLAYING || st == MediaStatus.PLAYER_STATE_BUFFERING || st == MediaStatus.PLAYER_STATE_PAUSED) startedOk = true
        if (st == MediaStatus.PLAYER_STATE_IDLE && c.idleReason == MediaStatus.IDLE_REASON_ERROR) failed()
        val busy = st == MediaStatus.PLAYER_STATE_BUFFERING || st == MediaStatus.PLAYER_STATE_LOADING
        player.remoteState(c.approximateStreamPosition, st == MediaStatus.PLAYER_STATE_PLAYING || busy, busy)
        val id = c.mediaInfo?.customData?.optString("trackId").orEmpty()
        if (id.isNotEmpty()) {
            player.remoteAt(id)
            scope.launch { topUp() }
        }
    }

    /** Keep the position moving between status updates. */
    private val ticker: Job = scope.launch {
        while (true) {
            delay(1000)
            val c = client
            if (c != null && player.remote === this@CastRemote && c.isPlaying) {
                player.remoteState(c.approximateStreamPosition, true, false)
            }
        }
    }

    private fun failed() {
        if (warned) return
        warned = true
        player.say("${_active.value ?: "The cast device"} couldn't play the song. It downloads it from Roam by itself, so Roam's address must work from your home network (Chromecasts use Google's DNS, 8.8.8.8).")
    }

    private fun watch() {
        watchdog?.cancel()
        startedOk = false
        warned = false
        watchdog = scope.launch {
            delay(15_000)
            if (_active.value != null && !startedOk) failed()
        }
    }

    // ---------- building the queue ----------

    private suspend fun items(tracks: List<Track>): List<MediaQueueItem> {
        val byId = lib.playBatch(tracks.map { it.id }, tracks.map { it.thumb.orEmpty() }).associateBy { it.id }
        return tracks.mapNotNull { t ->
            val info = byId[t.id] ?: return@mapNotNull null
            modes[t.id] = info.mode
            val md = MediaMetadata(MediaMetadata.MEDIA_TYPE_MUSIC_TRACK)
            md.putString(MediaMetadata.KEY_TITLE, t.title)
            md.putString(MediaMetadata.KEY_ARTIST, t.artist)
            md.putString(MediaMetadata.KEY_ALBUM_TITLE, t.album)
            t.index?.let { md.putInt(MediaMetadata.KEY_TRACK_NUMBER, it) }
            info.art?.let { md.addImage(WebImage(Uri.parse(it))) }
            val mi = MediaInfo.Builder(info.url)
                .setStreamType(MediaInfo.STREAM_TYPE_BUFFERED)
                .setContentType(info.contentType)
                .setMetadata(md)
                .setStreamDuration(t.duration.toLong())
                .setCustomData(JSONObject().put("roam", true).put("trackId", t.id))
                .build()
            MediaQueueItem.Builder(mi).setAutoplay(true).setPreloadTime(15.0).build()
        }
    }

    // ---------- RemoteTarget ----------

    override fun loadFrom(index: Int, atMs: Long, autoplay: Boolean) {
        val c = client ?: return
        val tracks = player.upcoming(index, WINDOW)
        if (tracks.isEmpty()) return
        loading = true
        scope.launch {
            try {
                val items = items(tracks)
                if (items.isEmpty()) error("Nothing to cast.")
                val start = if (atMs > 0 && modes[tracks[0].id] == "direct") atMs else 0L
                watch()
                c.queueLoad(items.toTypedArray(), 0, MediaStatus.REPEAT_MODE_REPEAT_OFF, start, null)
                loaded = tracks.map { it.id }.toMutableList()
                if (!autoplay) c.pause()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                watchdog?.cancel()
                player.say("Casting failed: ${e.message ?: "unknown error"}")
            } finally {
                loading = false
            }
        }
    }

    /** Near the end of what the device holds: add the next songs. */
    private suspend fun topUp() {
        val c = client ?: return
        if (loading || appending) return
        val cur = player.state.current?.id ?: return
        val at = loaded.lastIndexOf(cur)
        if (at < 0 || loaded.size - at > 4) return
        val last = loaded.lastOrNull() ?: return
        val q = player.state.queue
        val lastIndex = q.indexOfFirst { it.id == last }.let { i -> if (i >= player.state.index) i else q.indexOfLast { it.id == last } }
        val next = if (lastIndex >= 0) player.upcoming(lastIndex + 1, WINDOW) else emptyList()
        if (next.isEmpty()) return
        appending = true
        try {
            val items = items(next)
            if (items.isNotEmpty()) {
                c.queueInsertItems(items.toTypedArray(), MediaQueueItem.INVALID_ITEM_ID, null)
                loaded.addAll(next.map { it.id })
                if (loaded.size > 200) loaded = loaded.takeLast(100).toMutableList()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // the next update tries again
        } finally {
            appending = false
        }
    }

    override fun play() {
        client?.play()
    }

    override fun pause() {
        client?.pause()
    }

    override fun seek(ms: Long) {
        val c = client ?: return
        val cur = player.state.current ?: return
        if (modes[cur.id] == "transcode") {
            // A converted stream can't jump; start it again from there.
            player.say("This song is converted while it plays, so it can't jump while casting.")
            loadFrom(player.state.index, 0, true)
            return
        }
        c.seek(MediaSeekOptions.Builder().setPosition(ms).build())
    }

    override fun setVolume(v: Float) {
        runCatching { session?.volume = v.toDouble() }
    }

    /** The queue changed: if what the device holds is now wrong, load it again from where it is. */
    override fun resync() {
        resyncJob?.cancel()
        resyncJob = scope.launch {
            delay(400)
            if (_active.value == null) return@launch
            val cur = player.state.current
            if (cur == null) {
                client?.stop()
                return@launch
            }
            val want = player.upcoming(player.state.index, if (loaded.isEmpty()) WINDOW else loaded.size).map { it.id }
            val from = loaded.indexOf(cur.id)
            val have = if (from >= 0) loaded.subList(from, minOf(loaded.size, from + want.size)) else emptyList()
            if (want != have) loadFrom(player.state.index, player.state.positionMs, player.state.playing)
        }
    }
}
