@file:OptIn(androidx.media3.common.util.UnstableApi::class)

package cloud.jplay.roam.player

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.core.net.toUri
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import cloud.jplay.roam.data.Api
import cloud.jplay.roam.data.LibraryApi
import cloud.jplay.roam.data.Radio
import cloud.jplay.roam.data.SavedQueue
import cloud.jplay.roam.data.Session
import cloud.jplay.roam.data.Store
import cloud.jplay.roam.data.Track
import cloud.jplay.roam.data.AppJson
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class Repeat { Off, All, One }

data class PlayerUi(
    val queue: List<Track> = emptyList(),
    val index: Int = -1,
    val playing: Boolean = false,
    val buffering: Boolean = false,
    val positionMs: Long = 0,
    val shuffle: Boolean = false,
    val repeat: Repeat = Repeat.Off,
    val radio: Radio? = null,
    /** Set while the sound plays on a JPlayer (or a jam on one). */
    val remoteName: String? = null,
    val volume: Float = 0.5f,
    val sleepMinutesLeft: Int? = null,
    val sleepAtSongEnd: Boolean = false,
) {
    val current: Track? get() = queue.getOrNull(index)
    val hasNext get() = index in 0 until queue.size - 1
}

/** What a remote output (a JPlayer, a jam on a JPlayer) must be able to do. */
interface RemoteTarget {
    fun loadFrom(index: Int, atMs: Long, autoplay: Boolean)
    fun play()
    fun pause()
    fun seek(ms: Long)
    fun setVolume(v: Float)
    /** The queue changed in the app: bring the remote in line. */
    fun resync()
}

/**
 * The player: one ExoPlayer for the whole session (so it keeps playing in the background through
 * [PlaybackService]), the queue, shuffle/repeat, radio, remote outputs and the sleep timer.
 * All calls on the main thread.
 */
class RoamPlayer(
    private val context: Context,
    private val api: Api,
    private val library: LibraryApi,
    private val session: Session,
    private val store: Store,
    private val scope: CoroutineScope,
) {
    val exo: ExoPlayer = ExoPlayer.Builder(context)
        .setMediaSourceFactory(DefaultMediaSourceFactory(OkHttpDataSource.Factory(api.client)))
        .setAudioAttributes(
            AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(),
            true,
        )
        .setHandleAudioBecomingNoisy(true)
        .setWakeMode(C.WAKE_MODE_NETWORK)
        .build()

    private val _ui = MutableStateFlow(PlayerUi())
    val ui: StateFlow<PlayerUi> = _ui.asStateFlow()
    val state get() = _ui.value

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val messages: SharedFlow<String> = _messages.asSharedFlow()

    var remote: RemoteTarget? = null
        private set

    /** A song that is saved on the phone plays from there. */
    var localFile: ((String) -> java.io.File?)? = null

    /** When set and it returns true, "play this" is handled by a jam instead (see JamHost). */
    var jamTakes: ((List<Track>) -> Boolean)? = null

    /** Something else started playing here (listening along ends). */
    var onTakeover: (() -> Unit)? = null

    private var unshuffled: List<String>? = null
    private var reportedFor: String? = null
    private var offsetFor: String? = null
    private var offsetMs: Long = 0
    private val transcoded = HashMap<String, Boolean>()
    private var topUpBusy = false
    private var saveJob: Job? = null
    private var sleepJob: Job? = null
    private var followMode = false

    init {
        exo.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (remote == null) _ui.update { it.copy(playing = isPlaying) }
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (remote == null) _ui.update { it.copy(buffering = playbackState == Player.STATE_BUFFERING) }
                if (playbackState == Player.STATE_ENDED && remote == null) _ui.update { it.copy(playing = false) }
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                if (remote != null) return
                val i = exo.currentMediaItemIndex
                val t = state.queue.getOrNull(i)
                if (t != null && offsetFor != t.id) {
                    offsetFor = null
                    offsetMs = 0
                }
                _ui.update { it.copy(index = if (i >= 0) i else it.index, positionMs = offsetMs) }
                t?.let { checkMode(it) }
                if (reason != Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED) {
                    reportedFor = null
                    topUpRadio()
                    scheduleSave()
                    if (state.sleepAtSongEnd && reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO) {
                        _ui.update { it.copy(sleepAtSongEnd = false) }
                    }
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                _messages.tryEmit("Couldn't play “${state.current?.title ?: "this song"}”: ${error.errorCodeName}")
                // Move on rather than stand still.
                if (exo.hasNextMediaItem()) {
                    exo.seekToNextMediaItem()
                    exo.prepare()
                    exo.play()
                }
            }
        })
        scope.launch { ticker() }
    }

    // ---------- position and plays ----------

    private suspend fun ticker() {
        while (true) {
            delay(500)
            if (remote != null) continue
            val cur = state.current ?: continue
            val pos = exo.currentPosition + if (offsetFor == cur.id) offsetMs else 0
            if (pos != state.positionMs) _ui.update { it.copy(positionMs = pos) }
            if (exo.isPlaying && reportedFor != cur.id && (pos >= cur.duration / 2 || pos >= 240_000)) {
                reportedFor = cur.id
                scope.launch { runCatching { library.reportPlay(cur) } }
            }
        }
    }

    // ---------- quality and stream addresses ----------

    private fun onMobileData(): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
        return caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) && !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
    }

    /** "" = the site's default. */
    fun quality(): String {
        val p = session.value.prefs
        return (if (onMobileData() && p.mobileQuality.isNotEmpty()) p.mobileQuality else p.quality)
    }

    fun mediaItem(t: Track, offsetSec: Int = 0): MediaItem {
        val meta = MediaMetadata.Builder()
            .setTitle(t.title)
            .setArtist(t.artist)
            .setAlbumTitle(t.album)
            .setArtworkUri(api.art(t.thumb, 600)?.toUri())
            .build()
        return MediaItem.Builder()
            .setMediaId(t.id)
            .setUri(localFile?.invoke(t.id)?.takeIf { offsetSec == 0 }?.let { android.net.Uri.fromFile(it).toString() } ?: api.streamUrl(t.id, quality(), offsetSec))
            .setMediaMetadata(meta)
            .build()
    }

    /** Does the server convert this song (then seeking means asking for it again from a time)? */
    private fun checkMode(t: Track) {
        if (transcoded.containsKey(t.id)) return
        if (localFile?.invoke(t.id) != null) {
            transcoded[t.id] = false
            return
        }
        scope.launch {
            runCatching { library.playInfo(t.id, quality()) }.onSuccess { transcoded[t.id] = it.mode == "transcode" }
        }
    }

    // ---------- starting and queue edits ----------

    /** Play these tracks from `start`. */
    fun playList(tracks: List<Track>, start: Int = 0, autoplay: Boolean = true, follow: Boolean = false, keepRadio: Boolean = false) {
        if (tracks.isEmpty()) return
        if (!follow) {
            if (jamTakes?.invoke(tracks.drop(start)) == true) return
            onTakeover?.invoke()
        }
        followMode = follow
        val i = start.coerceIn(0, tracks.size - 1)
        unshuffled = null
        offsetFor = null
        offsetMs = 0
        reportedFor = null
        _ui.update { it.copy(queue = tracks, index = i, positionMs = 0, shuffle = false, radio = if (keepRadio) it.radio else null) }
        if (remote != null) {
            remote?.loadFrom(i, 0, autoplay)
        } else {
            exo.setMediaItems(tracks.map { mediaItem(it) }, i, 0)
            exo.prepare()
            exo.playWhenReady = autoplay
        }
        checkMode(tracks[i])
        scheduleSave()
    }

    fun playNext(tracks: List<Track>) {
        if (tracks.isEmpty()) return
        if (state.queue.isEmpty()) return playList(tracks)
        val at = state.index + 1
        _ui.update { it.copy(queue = it.queue.toMutableList().apply { addAll(at, tracks) }) }
        if (remote == null) exo.addMediaItems(at, tracks.map { mediaItem(it) }) else remote?.resync()
        _messages.tryEmit("Plays next: “${tracks[0].title}”" + if (tracks.size > 1) " and ${tracks.size - 1} more" else "")
        scheduleSave()
    }

    fun addToQueue(tracks: List<Track>) {
        if (tracks.isEmpty()) return
        if (state.queue.isEmpty()) return playList(tracks)
        _ui.update { it.copy(queue = it.queue + tracks) }
        if (remote == null) exo.addMediaItems(tracks.map { mediaItem(it) }) else remote?.resync()
        _messages.tryEmit("Added to queue: “${tracks[0].title}”" + if (tracks.size > 1) " and ${tracks.size - 1} more" else "")
        scheduleSave()
    }

    fun removeAt(i: Int) {
        val q = state.queue
        if (i !in q.indices || i == state.index) return
        _ui.update { it.copy(queue = q.toMutableList().apply { removeAt(i) }, index = if (i < it.index) it.index - 1 else it.index) }
        if (remote == null) exo.removeMediaItem(i) else remote?.resync()
        scheduleSave()
    }

    fun move(from: Int, to: Int) {
        val q = state.queue
        if (from !in q.indices || to !in q.indices || from == to) return
        val cur = state.current
        val list = q.toMutableList()
        list.add(to, list.removeAt(from))
        _ui.update { it.copy(queue = list, index = list.indexOfFirst { t -> t.id == cur?.id }.takeIf { x -> x >= 0 } ?: it.index) }
        if (remote == null) exo.moveMediaItem(from, to) else remote?.resync()
        scheduleSave()
    }

    fun clearQueue() {
        exo.stop()
        exo.clearMediaItems()
        remote?.pause()
        _ui.update { it.copy(queue = emptyList(), index = -1, positionMs = 0, playing = false, radio = null) }
        unshuffled = null
        scheduleSave()
    }

    /** Swap what comes after the current song (a jam's queue changed). */
    fun replaceUpcoming(tracks: List<Track>) {
        val i = state.index
        if (i < 0) return
        val q = state.queue
        _ui.update { it.copy(queue = q.take(i + 1) + tracks) }
        if (remote == null) {
            val after = exo.mediaItemCount - (i + 1)
            if (after > 0) exo.removeMediaItems(i + 1, exo.mediaItemCount)
            if (tracks.isNotEmpty()) exo.addMediaItems(tracks.map { mediaItem(it) })
        }
    }

    /** Show a queue that plays somewhere else (a jam on a JPlayer): no sound here. */
    fun mirror(queue: List<Track>, index: Int, positionMs: Long, playing: Boolean) {
        if (exo.isPlaying) exo.pause()
        _ui.update { it.copy(queue = queue, index = index, positionMs = positionMs, playing = playing, buffering = false) }
    }

    fun jumpTo(i: Int) {
        if (i !in state.queue.indices) return
        onTakeover?.invoke()
        if (remote != null) {
            _ui.update { it.copy(index = i, positionMs = 0) }
            remote?.loadFrom(i, 0, true)
        } else {
            exo.seekTo(i, 0)
            exo.playWhenReady = true
        }
    }

    // ---------- transport ----------

    fun play() {
        if (remote != null) {
            remote?.play()
            _ui.update { it.copy(playing = true) }
        } else {
            if (exo.playbackState == Player.STATE_IDLE) exo.prepare()
            if (exo.playbackState == Player.STATE_ENDED) exo.seekTo(0)
            exo.play()
        }
    }

    fun pause() {
        if (remote != null) {
            remote?.pause()
            _ui.update { it.copy(playing = false) }
        } else exo.pause()
    }

    fun toggle() = if (state.playing) pause() else play()

    fun next() {
        val s = state
        if (s.queue.isEmpty()) return
        onTakeover?.invoke()
        val i = s.index + 1
        when {
            i < s.queue.size -> jumpTo(i)
            s.repeat == Repeat.All -> jumpTo(0)
            else -> seek(s.current?.duration?.toLong() ?: 0)
        }
    }

    fun previous() {
        val s = state
        if (s.queue.isEmpty()) return
        onTakeover?.invoke()
        if (s.positionMs > 3000 || s.index <= 0) seek(0) else jumpTo(s.index - 1)
    }

    fun seek(ms: Long) {
        val cur = state.current ?: return
        val to = ms.coerceAtLeast(0)
        _ui.update { it.copy(positionMs = to) }
        if (remote != null) {
            remote?.seek(to)
            return
        }
        if (transcoded[cur.id] == true) {
            // A converted stream can't seek: ask the server to start it again from there.
            offsetFor = cur.id
            offsetMs = to
            val i = exo.currentMediaItemIndex
            val wasPlaying = exo.playWhenReady
            exo.replaceMediaItem(i, mediaItem(cur, (to / 1000).toInt()))
            exo.prepare()
            exo.playWhenReady = wasPlaying
        } else {
            exo.seekTo(to)
        }
    }

    fun setVolume(v: Float) {
        _ui.update { it.copy(volume = v) }
        remote?.setVolume(v)
    }

    /** The remote told us its volume: show it, don't send it back. */
    fun setVolumeQuiet(v: Float) = _ui.update { it.copy(volume = v) }

    fun say(text: String) {
        _messages.tryEmit(text)
    }

    fun toggleShuffle() {
        val s = state
        val i = s.index
        if (s.queue.isEmpty() || i < 0) {
            _ui.update { it.copy(shuffle = !it.shuffle) }
            return
        }
        val rest = s.queue.drop(i + 1)
        if (!s.shuffle) {
            unshuffled = s.queue.map { it.id }
            replaceUpcoming(rest.shuffled())
            _ui.update { it.copy(shuffle = true) }
        } else {
            val order = unshuffled ?: emptyList()
            replaceUpcoming(rest.sortedBy { t -> order.indexOf(t.id).let { if (it < 0) Int.MAX_VALUE else it } })
            unshuffled = null
            _ui.update { it.copy(shuffle = false) }
        }
        remote?.resync()
        scheduleSave()
    }

    fun cycleRepeat() {
        val next = when (state.repeat) { Repeat.Off -> Repeat.All; Repeat.All -> Repeat.One; Repeat.One -> Repeat.Off }
        _ui.update { it.copy(repeat = next) }
        exo.repeatMode = when (next) { Repeat.Off -> Player.REPEAT_MODE_OFF; Repeat.All -> Player.REPEAT_MODE_ALL; Repeat.One -> Player.REPEAT_MODE_ONE }
        scheduleSave()
    }

    // ---------- sleep timer ----------

    fun setSleepTimer(minutes: Int?, atSongEnd: Boolean = false) {
        sleepJob?.cancel()
        exo.pauseAtEndOfMediaItems = atSongEnd
        _ui.update { it.copy(sleepMinutesLeft = minutes, sleepAtSongEnd = atSongEnd) }
        if (minutes == null) return
        sleepJob = scope.launch {
            var left = minutes
            while (left > 0) {
                delay(60_000)
                left--
                _ui.update { it.copy(sleepMinutesLeft = left) }
            }
            pause()
            _ui.update { it.copy(sleepMinutesLeft = null) }
        }
    }

    // ---------- radio ----------

    fun startRadio(radio: Radio) {
        scope.launch {
            try {
                val first = library.radioBatch(radio.rules, emptyList(), 15)
                if (first.isEmpty()) {
                    _messages.tryEmit("The radio found no songs. Try another start.")
                    return@launch
                }
                playList(first, 0)
                _ui.update { it.copy(radio = radio) }
                _messages.tryEmit("${radio.label} radio")
            } catch (e: Exception) {
                _messages.tryEmit(e.message ?: "Couldn't start the radio.")
            }
        }
    }

    fun stopRadio() = _ui.update { it.copy(radio = null) }

    private fun topUpRadio() {
        val radio = state.radio ?: return
        if (topUpBusy || state.queue.size - state.index - 1 > 6) return
        topUpBusy = true
        scope.launch {
            try {
                val more = library.radioBatch(radio.rules, state.queue.map { it.id }, 20)
                if (more.isNotEmpty() && state.radio != null) {
                    _ui.update { it.copy(queue = it.queue + more) }
                    if (remote == null) exo.addMediaItems(more.map { mediaItem(it) }) else remote?.resync()
                }
            } catch (_: Exception) {
            } finally {
                topUpBusy = false
            }
        }
    }

    // ---------- remote outputs (JPlayer, jams on a JPlayer) ----------

    fun attachRemote(target: RemoteTarget, name: String, sendNow: Boolean) {
        if (exo.isPlaying) exo.pause()
        remote = target
        _ui.update { it.copy(remoteName = name) }
        if (sendNow && state.current != null) target.loadFrom(state.index, state.positionMs, state.playing || true)
    }

    fun detachRemote() {
        if (remote == null) return
        remote = null
        _ui.update { it.copy(remoteName = null) }
        // Carry on here from where the remote was, paused.
        val s = state
        if (s.queue.isNotEmpty() && s.index >= 0) {
            exo.setMediaItems(s.queue.map { mediaItem(it) }, s.index, s.positionMs)
            exo.prepare()
            exo.playWhenReady = false
        }
    }

    /** A remote tells us how it's doing. */
    fun remoteState(positionMs: Long, playing: Boolean, buffering: Boolean) {
        _ui.update { it.copy(positionMs = positionMs, playing = playing, buffering = buffering) }
    }

    /** The remote moved on to another song (by key). */
    fun remoteAt(key: String) {
        val i = state.queue.indexOfFirst { it.id == key }
        if (i >= 0 && i != state.index) {
            reportedFor = null
            _ui.update { it.copy(index = i, positionMs = 0) }
            topUpRadio()
            scheduleSave()
        }
    }

    fun upcoming(from: Int, count: Int): List<Track> = state.queue.drop(from.coerceAtLeast(0)).take(count)

    // ---------- remembering the queue ----------

    private fun snapshot() = SavedQueue(
        tracks = state.queue,
        index = state.index,
        position = state.positionMs.toDouble(),
        shuffle = state.shuffle,
        repeat = state.repeat.name.lowercase(),
        unshuffled = unshuffled,
        radio = state.radio,
        savedAt = System.currentTimeMillis().toDouble(),
    )

    private fun scheduleSave() {
        if (session.value.prefs.rememberQueue.not() || followMode) return
        saveJob?.cancel()
        saveJob = scope.launch {
            delay(2000)
            val snap = snapshot()
            runCatching { store.localQueue = AppJson.encodeToString(SavedQueue.serializer(), snap) }
            runCatching { library.saveQueue(snap) }
        }
    }

    /** Called when the app goes to the background, so the position isn't lost. */
    fun saveNow() {
        if (state.queue.isEmpty() || !session.value.prefs.rememberQueue) return
        val snap = snapshot()
        runCatching { store.localQueue = AppJson.encodeToString(SavedQueue.serializer(), snap) }
        scope.launch { runCatching { library.saveQueue(snap) } }
    }

    /** On start-up: the newest of this phone's queue and the one saved on the server. */
    suspend fun restore() {
        if (!session.value.prefs.rememberQueue || state.queue.isNotEmpty()) return
        val local = store.localQueue?.let { runCatching { AppJson.decodeFromString(SavedQueue.serializer(), it) }.getOrNull() }
        val remoteQ = library.savedQueue()
        val pick = listOfNotNull(local, remoteQ).filter { it.tracks.isNotEmpty() }.maxByOrNull { it.savedAt } ?: return
        if (state.queue.isNotEmpty()) return
        val i = pick.index.coerceIn(0, pick.tracks.size - 1)
        unshuffled = pick.unshuffled
        _ui.update {
            it.copy(
                queue = pick.tracks, index = i, positionMs = pick.position.toLong(), shuffle = pick.shuffle,
                repeat = when (pick.repeat) { "all" -> Repeat.All; "one" -> Repeat.One; else -> Repeat.Off },
                radio = pick.radio,
            )
        }
        exo.setMediaItems(pick.tracks.map { mediaItem(it) }, i, pick.position.toLong())
        exo.repeatMode = when (state.repeat) { Repeat.Off -> Player.REPEAT_MODE_OFF; Repeat.All -> Player.REPEAT_MODE_ALL; Repeat.One -> Player.REPEAT_MODE_ONE }
        exo.prepare()
        exo.playWhenReady = false
    }

    /** Logging out: stop and forget. */
    fun reset() {
        exo.stop()
        exo.clearMediaItems()
        remote = null
        unshuffled = null
        transcoded.clear()
        _ui.value = PlayerUi()
        store.localQueue = null
    }
}
