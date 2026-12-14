package cloud.jplay.roam.data

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import cloud.jplay.roam.RoamApp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import okhttp3.Request
import java.io.File

@Serializable
data class Downloaded(val track: Track, val file: String, val bytes: Long = 0, val at: Long = 0)

/**
 * Songs saved on the phone, so they play without the server or a network. They are the original
 * files from Roam's /download route, which the admin can turn off. A foreground service keeps the
 * work going while the app is in the background.
 */
class Downloads(
    private val context: Context,
    private val api: Api,
    private val scope: CoroutineScope,
    private val say: (String) -> Unit,
) {
    private val dir: File = (context.getExternalFilesDir("music") ?: File(context.filesDir, "music")).also { it.mkdirs() }
    private val indexFile = File(context.filesDir, "downloads.json")

    private val _items = MutableStateFlow(readIndex())
    /** What is on the phone, newest first. */
    val items: StateFlow<List<Downloaded>> = _items.asStateFlow()

    private val _pending = MutableStateFlow<List<Track>>(emptyList())
    /** Waiting or in progress, in order. */
    val pending: StateFlow<List<Track>> = _pending.asStateFlow()

    private val _progress = MutableStateFlow<Map<String, Float>>(emptyMap())
    val progress: StateFlow<Map<String, Float>> = _progress.asStateFlow()

    private var worker: Job? = null
    @Volatile private var cancelled = false

    val totalBytes: Long get() = _items.value.sumOf { it.bytes }

    fun has(id: String) = _items.value.any { it.track.id == id }

    fun file(id: String): File? =
        _items.value.firstOrNull { it.track.id == id }?.let { File(dir, it.file) }?.takeIf { it.exists() }

    fun enqueue(tracks: List<Track>) {
        val fresh = tracks.distinctBy { it.id }.filter { t -> !has(t.id) && _pending.value.none { it.id == t.id } }
        if (fresh.isEmpty()) {
            say("Already on this phone.")
            return
        }
        cancelled = false
        _pending.update { it + fresh }
        ContextCompat.startForegroundService(context, Intent(context, DownloadService::class.java))
        if (worker?.isActive != true) worker = scope.launch(Dispatchers.IO) { run() }
        say("Downloading ${fresh.size} song${if (fresh.size == 1) "" else "s"}…")
    }

    fun cancelPending() {
        cancelled = true
        _pending.value = emptyList()
    }

    fun remove(id: String) {
        val d = _items.value.firstOrNull { it.track.id == id } ?: return
        File(dir, d.file).delete()
        _items.update { l -> l.filter { it.track.id != id } }
        writeIndex()
    }

    fun removeAll() {
        _items.value.forEach { File(dir, it.file).delete() }
        _items.value = emptyList()
        writeIndex()
    }

    private suspend fun run() {
        var failed = 0
        while (!cancelled) {
            val next = _pending.value.firstOrNull() ?: break
            try {
                fetch(next)
            } catch (e: CancellationException) {
                throw e
            } catch (e: ApiException) {
                if (e.status == 403) {
                    say(e.message ?: "Downloads are turned off.")
                    cancelPending()
                    break
                }
                failed++
            } catch (e: Exception) {
                failed++
            }
            _pending.update { l -> l.filter { it.id != next.id } }
            _progress.update { it - next.id }
        }
        if (failed > 0) say("$failed song${if (failed == 1) "" else "s"} couldn't be downloaded.")
        else if (!cancelled) say("Downloads finished.")
    }

    private fun fetch(t: Track) {
        val req = Request.Builder().url("${api.base}/api/download/${java.net.URLEncoder.encode(t.id, "UTF-8")}").build()
        api.client.newCall(req).execute().use { res ->
            if (!res.isSuccessful) throw ApiException(res.code, if (res.code == 403) "Downloads are turned off." else "Couldn't download ${t.title} (${res.code}).")
            val body = res.body ?: throw ApiException(0, "Empty answer.")
            val ext = Regex("""filename\*?=(?:UTF-8'')?"?([^";]+)""").find(res.header("Content-Disposition").orEmpty())
                ?.groupValues?.get(1)?.substringAfterLast('.', "")?.lowercase()?.takeIf { it.length in 2..5 && it.all { c -> c.isLetterOrDigit() } } ?: "audio"
            val name = t.id.replace(Regex("[^A-Za-z0-9_-]"), "_") + "." + ext
            val part = File(dir, "$name.part")
            val total = body.contentLength()
            var done = 0L
            var shown = 0L
            body.byteStream().use { input ->
                part.outputStream().use { out ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        if (cancelled) throw CancellationException("cancelled")
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        done += n
                        if (total > 0 && done - shown > 256 * 1024) {
                            shown = done
                            _progress.update { it + (t.id to (done.toFloat() / total)) }
                        }
                    }
                }
            }
            val target = File(dir, name)
            target.delete()
            if (!part.renameTo(target)) throw ApiException(0, "Couldn't save the file.")
            _items.update { l -> listOf(Downloaded(t, name, target.length(), System.currentTimeMillis())) + l.filter { it.track.id != t.id } }
            writeIndex()
        }
    }

    private fun readIndex(): List<Downloaded> = try {
        if (indexFile.exists()) AppJson.decodeFromString(ListSerializer(Downloaded.serializer()), indexFile.readText()).filter { File(dir, it.file).exists() } else emptyList()
    } catch (_: Exception) {
        emptyList()
    }

    private fun writeIndex() {
        try {
            indexFile.writeText(AppJson.encodeToString(ListSerializer(Downloaded.serializer()), _items.value))
        } catch (_: Exception) {
        }
    }
}

/** The notification that keeps downloading alive in the background. */
class DownloadService : Service() {
    private var job: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("downloads", "Downloads", NotificationManager.IMPORTANCE_LOW))
        ServiceCompat.startForeground(this, 41, notification("Downloading…"), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        job = RoamApp.graph.scope.launch {
            RoamApp.graph.downloads.pending.collect { list ->
                if (list.isEmpty()) stopSelf()
                else nm.notify(41, notification("Downloading ${list.size} song${if (list.size == 1) "" else "s"}"))
            }
        }
    }

    private fun notification(text: String): Notification =
        NotificationCompat.Builder(this, "downloads")
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle("Roam")
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .build()

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int) = START_NOT_STICKY

    override fun onDestroy() {
        job?.cancel()
        super.onDestroy()
    }
}
