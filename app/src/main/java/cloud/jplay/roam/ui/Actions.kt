package cloud.jplay.roam.ui

import cloud.jplay.roam.RoamApp
import cloud.jplay.roam.data.Album
import cloud.jplay.roam.data.Artist
import cloud.jplay.roam.data.MixRules
import cloud.jplay.roam.data.MixArtist
import cloud.jplay.roam.data.Radio
import cloud.jplay.roam.data.Track
import kotlinx.coroutines.launch

/** What the buttons do (play an album, start a radio...). Shared by all screens. */
object Actions {
    private val g get() = RoamApp.graph

    fun play(tracks: List<Track>, start: Int = 0) = g.player.playList(tracks, start)

    fun shuffle(tracks: List<Track>) {
        if (tracks.isEmpty()) return
        g.player.playList(tracks.shuffled(), 0)
        if (!g.player.state.shuffle) g.player.toggleShuffle()
    }

    /**
     * Back to this phone, whatever it was playing on (a JPlayer, a Chromecast, a jam's output).
     * The remote is detached here as well, not only through the session callbacks, so the screen
     * can't keep saying "Playing on ..." after a session that ended by itself.
     */
    fun playHere() {
        g.jplayer.disconnect(pauseThere = true)
        g.cast.stop()
        if (g.player.remote != null) g.player.detachRemote()
    }

    fun playNext(tracks: List<Track>) = if (g.jam.jam.value != null) g.jam.addToJam(tracks, "next") else g.player.playNext(tracks)

    fun addToQueue(tracks: List<Track>) = if (g.jam.jam.value != null) g.jam.addToJam(tracks, "end") else g.player.addToQueue(tracks)

    fun addToJam(tracks: List<Track>, where: String = "end") = g.jam.addToJam(tracks, where)

    fun shuffleLibrary() {
        g.scope.launch {
            try {
                val tracks = g.library.random(60)
                if (tracks.isNotEmpty()) g.player.playList(tracks, 0)
            } catch (e: Exception) {
                g.player.say(e.message ?: "Couldn't shuffle.")
            }
        }
    }

    fun playAlbum(a: Album, shuffled: Boolean = false) {
        g.scope.launch {
            try {
                val tracks = g.library.album(a.id).tracks
                if (shuffled) shuffle(tracks) else play(tracks)
            } catch (e: Exception) {
                g.player.say(e.message ?: "Couldn't play that.")
            }
        }
    }

    fun playArtist(a: Artist, shuffled: Boolean = true) {
        g.scope.launch {
            try {
                val albums = g.library.artist(a.id).albums
                val tracks = albums.flatMap { runCatching { g.library.album(it.id).tracks }.getOrDefault(emptyList()) }
                if (shuffled) shuffle(tracks) else play(tracks)
            } catch (e: Exception) {
                g.player.say(e.message ?: "Couldn't play that.")
            }
        }
    }

    fun radio(label: String, rules: MixRules) = g.player.startRadio(Radio(label, rules.copy(perArtist = 0)))

    fun artistRadio(a: Artist) = radio(a.name, MixRules(start = "artists", artists = listOf(MixArtist(a.id, a.name)), adventure = "mix"))
    fun artistRadio(id: String, name: String) = radio(name, MixRules(start = "artists", artists = listOf(MixArtist(id, name)), adventure = "mix"))
    fun albumRadio(a: Album) = radio(a.title, MixRules(start = "album", albumId = a.id))
    fun trackRadio(t: Track) = radio(t.title, MixRules(start = "track", trackId = t.id))
    fun genreRadio(genre: String) = radio(genre, MixRules(start = "genres", genres = listOf(genre)))
    fun moodRadio(mood: String) = radio(mood, MixRules(start = "moods", moods = listOf(mood)))
}
