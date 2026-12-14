package cloud.jplay.roam.data

import android.content.Context
import android.content.SharedPreferences
import java.util.UUID

/** Small things kept on the phone: which server, who we are as a device, cookies. */
class Store(context: Context) {
    val prefs: SharedPreferences = context.getSharedPreferences("roam", Context.MODE_PRIVATE)

    var serverUrl: String
        get() = prefs.getString("server", "") ?: ""
        set(v) = prefs.edit().putString("server", v.trim().trimEnd('/')).apply()

    /** Identifies this phone to the live channel (like the web app's roam.device). */
    val deviceId: String
        get() = prefs.getString("device", null) ?: ("d-" + UUID.randomUUID()).also { prefs.edit().putString("device", it).apply() }

    var localQueue: String?
        get() = prefs.getString("queue", null)
        set(v) = prefs.edit().putString("queue", v).apply()

    var savedJPlayer: String?
        get() = prefs.getString("jplayer", null)
        set(v) = prefs.edit().putString("jplayer", v).apply()

    /** The last /me answer, so the app can open (and play downloads) without the server. */
    var meCache: String?
        get() = prefs.getString("me", null)
        set(v) = prefs.edit().putString("me", v).apply()
}
