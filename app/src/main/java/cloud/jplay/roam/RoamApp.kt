package cloud.jplay.roam

import android.app.Application
import cloud.jplay.roam.data.Api
import cloud.jplay.roam.data.Live
import cloud.jplay.roam.data.LibraryApi
import cloud.jplay.roam.data.Downloads
import cloud.jplay.roam.data.Phase
import cloud.jplay.roam.data.Session
import cloud.jplay.roam.data.Store
import cloud.jplay.roam.player.CastRemote
import cloud.jplay.roam.player.JPlayerRemote
import cloud.jplay.roam.player.JamHost
import cloud.jplay.roam.player.RoamPlayer
import coil.ImageLoader
import coil.ImageLoaderFactory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/** Everything the app shares, created once. */
class Graph(app: Application) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    val store = Store(app)
    val api = Api(store)
    val session = Session(api, store)
    val library = LibraryApi(api, session)
    val player = RoamPlayer(app, api, library, session, store, scope)
    val downloads = Downloads(app, api, scope) { player.say(it) }
    val live = Live(api, store, session, player, scope)
    val jplayer = JPlayerRemote(library, player, store, scope)
    val cast = CastRemote(app, library, player, jplayer, scope)
    val jam = JamHost(api, live, player, session, scope)

    init {
        player.localFile = { downloads.file(it) }
        jplayer.beforeConnect = { cast.stop() }
        live.outputLabel = { jplayer.active.value?.name ?: player.state.remoteName ?: "" }
        scope.launch {
            session.start()
            session.state.map { it.phase }.distinctUntilChanged().collect { phase ->
                when (phase) {
                    Phase.LoggedIn -> {
                        player.restore()
                        jplayer.resume()
                        live.start()
                    }
                    Phase.LoggedOut, Phase.NeedsServer -> {
                        live.stop()
                        jplayer.disconnect(pauseThere = false)
                        cast.stop()
                        player.reset()
                    }
                    Phase.Starting -> Unit
                }
            }
        }
    }
}

class RoamApp : Application(), ImageLoaderFactory {
    companion object {
        lateinit var graph: Graph
            private set
    }

    override fun onCreate() {
        super.onCreate()
        graph = Graph(this)
    }

    /** Covers come from Roam's server, so they need our login cookie. */
    override fun newImageLoader(): ImageLoader =
        ImageLoader.Builder(this).okHttpClient(graph.api.client).crossfade(true).build()
}
