@file:OptIn(androidx.media3.common.util.UnstableApi::class)

package cloud.jplay.roam.player

import android.app.PendingIntent
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.util.BitmapLoader
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import cloud.jplay.roam.MainActivity
import cloud.jplay.roam.RoamApp
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.MoreExecutors
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.Callable
import java.util.concurrent.Executors

/** Keeps the music playing in the background, with the notification and lock-screen controls. */
class PlaybackService : MediaSessionService() {
    private var session: MediaSession? = null

    override fun onCreate() {
        super.onCreate()
        val graph = RoamApp.graph
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        session = MediaSession.Builder(this, RoamSessionPlayer(graph.player, graph.scope))
            .setSessionActivity(open)
            .setBitmapLoader(OkHttpBitmapLoader(graph.api.client))
            .build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    override fun onTaskRemoved(rootIntent: Intent?) {
        val p = session?.player
        if (p == null || !p.playWhenReady || p.mediaItemCount == 0) stopSelf()
    }

    override fun onDestroy() {
        // The player belongs to the app (RoamApp.graph), only the session goes away.
        session?.release()
        session = null
        super.onDestroy()
    }
}

/** Cover art for the notification comes from Roam's server, which needs our login cookie. */
class OkHttpBitmapLoader(private val client: OkHttpClient) : BitmapLoader {
    private val executor = MoreExecutors.listeningDecorator(Executors.newFixedThreadPool(2))

    override fun supportsMimeType(mimeType: String): Boolean = mimeType.startsWith("image/")

    override fun decodeBitmap(data: ByteArray): ListenableFuture<Bitmap> =
        executor.submit(Callable<Bitmap> { BitmapFactory.decodeByteArray(data, 0, data.size) ?: error("Not an image") })

    override fun loadBitmap(uri: Uri): ListenableFuture<Bitmap> =
        executor.submit(Callable<Bitmap> {
            client.newCall(Request.Builder().url(uri.toString()).build()).execute().use { res ->
                val bytes = res.body?.bytes() ?: error("Empty picture")
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: error("Not an image")
            }
        })
}

/**
 * What the notification and lock screen see and control. Normally that is the ExoPlayer, but while
 * the sound plays on a JPlayer the ExoPlayer is silent and stale, so here the state comes from the
 * app's own player state instead, and the buttons act on the app's player (which tells the JPlayer).
 */
class RoamSessionPlayer(private val rp: RoamPlayer, scope: CoroutineScope) : ForwardingPlayer(rp.exo) {
    private val listeners = mutableSetOf<Player.Listener>()
    private val remote get() = rp.remote != null

    init {
        scope.launch {
            rp.ui.map { Triple(it.remoteName != null, it.current?.id, it.playing) }.distinctUntilChanged().collect { (isRemote, _, _) ->
                if (isRemote) tell()
            }
        }
        scope.launch {
            rp.ui.map { it.remoteName != null }.distinctUntilChanged().collect { tell() }
        }
    }

    /** Let the session re-read everything. */
    private fun tell() {
        val flags = Player.Events(
            androidx.media3.common.FlagSet.Builder()
                .addAll(
                    Player.EVENT_PLAY_WHEN_READY_CHANGED, Player.EVENT_IS_PLAYING_CHANGED, Player.EVENT_MEDIA_ITEM_TRANSITION,
                    Player.EVENT_MEDIA_METADATA_CHANGED, Player.EVENT_PLAYBACK_STATE_CHANGED, Player.EVENT_AVAILABLE_COMMANDS_CHANGED,
                    Player.EVENT_TIMELINE_CHANGED,
                ).build(),
        )
        val playing = playWhenReady
        for (l in listeners.toList()) {
            l.onPlayWhenReadyChanged(playing, Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
            l.onIsPlayingChanged(isPlaying)
            l.onMediaMetadataChanged(mediaMetadata)
            l.onAvailableCommandsChanged(availableCommands)
            l.onEvents(this, flags)
        }
    }

    override fun addListener(listener: Player.Listener) {
        listeners.add(listener)
        super.addListener(listener)
    }

    override fun removeListener(listener: Player.Listener) {
        listeners.remove(listener)
        super.removeListener(listener)
    }

    private val remoteItem: MediaItem? get() = rp.state.current?.let { rp.mediaItem(it) }

    override fun getAvailableCommands(): Player.Commands =
        super.getAvailableCommands().buildUpon()
            .addAll(Player.COMMAND_PLAY_PAUSE, Player.COMMAND_SEEK_TO_NEXT, Player.COMMAND_SEEK_TO_PREVIOUS, Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM)
            .build()

    override fun isCommandAvailable(command: Int) = availableCommands.contains(command)

    override fun getPlayWhenReady() = if (remote) rp.state.playing else super.getPlayWhenReady()
    override fun isPlaying() = if (remote) rp.state.playing else super.isPlaying()
    override fun getPlaybackState() = if (remote && rp.state.current != null) Player.STATE_READY else super.getPlaybackState()
    override fun getCurrentMediaItem(): MediaItem? = if (remote) remoteItem else super.getCurrentMediaItem()
    override fun getMediaMetadata(): MediaMetadata = if (remote) (remoteItem?.mediaMetadata ?: MediaMetadata.EMPTY) else super.getMediaMetadata()
    override fun getCurrentPosition() = if (remote) rp.state.positionMs else super.getCurrentPosition()
    override fun getContentPosition() = currentPosition
    override fun getDuration(): Long =
        if (remote) rp.state.current?.duration?.toLong()?.takeIf { it > 0 } ?: C.TIME_UNSET else super.getDuration()
    override fun getContentDuration() = duration
    override fun getBufferedPosition() = if (remote) currentPosition else super.getBufferedPosition()

    // The buttons always go through the app's player: it knows about shuffle, radio and the JPlayer.
    override fun play() = rp.play()
    override fun pause() = rp.pause()
    override fun setPlayWhenReady(playWhenReady: Boolean) = if (playWhenReady) rp.play() else rp.pause()
    override fun seekToNext() = rp.next()
    override fun seekToNextMediaItem() = rp.next()
    override fun seekToPrevious() = rp.previous()
    override fun seekToPreviousMediaItem() = rp.previous()
    override fun seekTo(positionMs: Long) = rp.seek(positionMs)
    override fun seekTo(mediaItemIndex: Int, positionMs: Long) =
        if (mediaItemIndex == rp.state.index) rp.seek(positionMs) else { rp.jumpTo(mediaItemIndex); }
}
