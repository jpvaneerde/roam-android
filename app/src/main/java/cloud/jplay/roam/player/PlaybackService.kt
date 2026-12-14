@file:OptIn(androidx.media3.common.util.UnstableApi::class)

package cloud.jplay.roam.player

import android.app.PendingIntent
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.media3.common.util.BitmapLoader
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
        session = MediaSession.Builder(this, graph.player.exo)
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
