package cloud.jplay.roam.data

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

// The JSON that Roam's server speaks (see server/sources/types.ts and src/lib/server.ts in jpvaneerde/roam).

@Serializable
data class Artist(
    val id: String,
    val name: String,
    val thumb: String? = null,
    val summary: String? = null,
    val genres: List<String> = emptyList(),
)

@Serializable
data class Album(
    val id: String,
    val title: String,
    val artist: String = "",
    val artistId: String? = null,
    val year: Int? = null,
    val thumb: String? = null,
    val addedAt: Double? = null,
    val trackCount: Int? = null,
    val genres: List<String> = emptyList(),
    val label: String? = null,
    val summary: String? = null,
)

@Serializable
data class TrackBy(val id: String, val name: String)

@Serializable
data class Track(
    val id: String,
    val title: String,
    val artist: String = "",
    val album: String = "",
    val albumId: String? = null,
    val artistId: String? = null,
    val index: Int? = null,
    val disc: Int? = null,
    /** Milliseconds. */
    val duration: Double = 0.0,
    val thumb: String? = null,
    val codec: String? = null,
    val bitrate: Double? = null,
    val container: String? = null,
    val year: Int? = null,
    val plays: Int? = null,
    val rating: Double? = null,
    /** Why a mix or radio picked it. */
    val why: String? = null,
    /** Who added it to a jam. */
    val by: TrackBy? = null,
)

@Serializable
data class Page<T>(val items: List<T> = emptyList(), val total: Int = 0)

@Serializable
data class SearchResult(
    val artists: List<Artist> = emptyList(),
    val albums: List<Album> = emptyList(),
    val tracks: List<Track> = emptyList(),
)

@Serializable
data class Library(val id: String, val title: String)

@Serializable
data class LibrariesResponse(val libraries: List<Library> = emptyList())

@Serializable
data class HomeResponse(
    val recentlyAdded: List<Album> = emptyList(),
    val recentlyPlayed: List<Album> = emptyList(),
)

@Serializable
data class ArtistResponse(val artist: Artist, val albums: List<Album> = emptyList())

@Serializable
data class AlbumResponse(val album: Album, val tracks: List<Track> = emptyList())

@Serializable
data class TracksResponse(val tracks: List<Track> = emptyList())

@Serializable
data class FilterOptions(
    val genre: List<String> = emptyList(),
    val style: List<String> = emptyList(),
    val mood: List<String> = emptyList(),
    val label: List<String> = emptyList(),
    val country: List<String> = emptyList(),
    val decade: List<Int> = emptyList(),
)

@Serializable
data class LyricLine(val t: Double, val text: String)

@Serializable
data class Lyrics(val lines: List<LyricLine>? = null, val text: String = "", val source: String = "")

@Serializable
data class LyricsResponse(val lyrics: Lyrics? = null)

@Serializable
data class PlayInfo(
    val url: String,
    val mode: String = "direct",
    val quality: String = "",
    val codec: String? = null,
    val bitrate: Double? = null,
    val sourceCodec: String? = null,
    val sourceBitrate: Double? = null,
)

// ---------- accounts, site, prefs ----------

@Serializable
data class SavedView(val name: String, val path: String)

@Serializable
data class Prefs(
    val theme: String = "",
    val accent: String = "",
    val density: String = "comfortable",
    val gridSize: String = "m",
    val coverShape: String = "square",
    val startPage: String = "home",
    val albumSort: String = "added",
    val quality: String = "",
    val mobileQuality: String = "",
    val preload: Boolean = true,
    val rememberQueue: Boolean = true,
    val nowPlaying: String = "turntable",
    val backdrop: Boolean = true,
    val shortcuts: Boolean = true,
    val library: String = "",
    val lyricsOpen: Boolean = false,
    val lyricsSize: String = "m",
    val share: String = "home",
    val savedViews: List<SavedView> = emptyList(),
)

@Serializable
data class User(
    val id: String,
    val email: String,
    val name: String,
    val role: String = "user",
    val hasPassword: Boolean = true,
    val canInvite: Boolean = false,
    val prefs: Prefs = Prefs(),
    val createdAt: Double = 0.0,
) {
    val isAdmin get() = role == "admin"
}

@Serializable
data class Branding(
    val name: String = "Roam",
    val prefix: String = "J",
    val tagline: String = "",
    val defaultTheme: String = "dark",
    val accent: String = "#10b981",
)

@Serializable
data class Bitrates(val low: Int = 96, val medium: Int = 160, val high: Int = 256)

@Serializable
data class Streaming(
    val allowOriginal: Boolean = true,
    val defaultQuality: String = "high",
    val bitrates: Bitrates = Bitrates(),
    val format: String = "mp3",
    val allowDownload: Boolean = false,
)

@Serializable
data class Features(
    val search: Boolean = true,
    val recentlyPlayed: Boolean = true,
    val turntable: Boolean = true,
    val lyrics: Boolean = true,
    val browseSongs: Boolean = true,
    val genres: Boolean = true,
    val mixes: Boolean = true,
    val cast: Boolean = true,
)

@Serializable
data class JPlayerSite(val on: Boolean = false, val who: String = "admins")

@Serializable
data class SocialSite(val enabled: Boolean = false)

@Serializable
data class AccessSite(val usersCanInvite: Boolean = false)

@Serializable
data class Site(
    val branding: Branding = Branding(),
    val streaming: Streaming = Streaming(),
    val features: Features = Features(),
    val access: AccessSite = AccessSite(),
    val lyrics: JsonObject? = null,
    val jplayer: JPlayerSite = JPlayerSite(),
    val social: SocialSite = SocialSite(),
    val configured: Boolean = false,
)

@Serializable
data class Provider(val id: String, val label: String)

@Serializable
data class InviteCheck(
    val valid: Boolean = false,
    val message: String? = null,
    val from: String? = null,
    val email: String? = null,
)

@Serializable
data class AuthInfo(
    val site: Site = Site(),
    val providers: List<Provider> = emptyList(),
    val invite: InviteCheck? = null,
    val bootstrap: Boolean = false,
)

@Serializable
data class Identity(val provider: String, val email: String? = null)

@Serializable
data class MeResponse(
    val user: User,
    val identities: List<Identity> = emptyList(),
    val providers: List<Provider> = emptyList(),
    val site: Site = Site(),
)

@Serializable
data class UserResponse(val user: User)

// ---------- mixes ----------

@Serializable
data class MixArtist(val id: String, val name: String)

@Serializable
data class MixRules(
    val start: String = "surprise",
    val artists: List<MixArtist> = emptyList(),
    val genres: List<String> = emptyList(),
    val moods: List<String> = emptyList(),
    val trackId: String = "",
    val albumId: String = "",
    val adventure: String = "mix",
    val decades: List<Int> = emptyList(),
    val minutes: Int = 60,
    val perArtist: Int = 3,
    val skipRecentDays: Int = 0,
    val order: String = "shuffle",
    val favouritesOnly: Boolean = false,
)

@Serializable
data class Mix(
    val id: String,
    val name: String,
    val rules: MixRules = MixRules(),
    val covers: List<String> = emptyList(),
    val updatedAt: Double = 0.0,
)

@Serializable
data class MixesResponse(val mixes: List<Mix> = emptyList())

@Serializable
data class MixResponse(val mix: Mix)

@Serializable
data class GeneratedMix(val tracks: List<Track> = emptyList(), val covers: List<String> = emptyList())

@Serializable
data class SavedMixGenerated(val mix: Mix, val tracks: List<Track> = emptyList())

@Serializable
data class Radio(val label: String, val rules: MixRules)

// ---------- JPlayers ----------

@Serializable
data class JPlayerInfo(
    val id: String,
    val name: String,
    val room: String = "",
    val online: Boolean = false,
    val source: String? = null,
    val playing: Boolean = false,
    val title: String? = null,
    val artist: String? = null,
) {
    val label get() = if (room.isNotEmpty() && room != name) "$name ($room)" else name
}

@Serializable
data class JPlayersResponse(val players: List<JPlayerInfo> = emptyList())

@Serializable
data class JPlayerState(
    val source: String? = null,
    val state: String = "",
    val key: String? = null,
    val position: Double = 0.0,
    val duration: Double = 0.0,
    val queueIndex: Int? = null,
    val volume: Double? = null,
)

// ---------- listening together ----------

@Serializable
data class LivePerson(
    val id: String,
    val name: String,
    val track: Track? = null,
    val position: Double = 0.0,
    val playing: Boolean = false,
    val output: String = "",
    val home: Boolean = false,
    val age: Double = 0.0,
    val jam: JamRef? = null,
)

@Serializable
data class JamRef(val id: String, val name: String)

@Serializable
data class JamOutput(val kind: String = "app", val id: String? = null, val name: String = "")

@Serializable
data class JamState(
    val queue: List<Track> = emptyList(),
    val offset: Int = 0,
    val index: Int = -1,
    val playing: Boolean = false,
    val pos: Double = 0.0,
    val posAt: Double = 0.0,
    val rev: Int = 0,
    val jumpRev: Int = 0,
    val ctlRev: Int = 0,
)

@Serializable
data class JamView(
    val id: String,
    val name: String,
    val host: TrackBy,
    val visibility: String = "home",
    val membersCanSkip: Boolean = true,
    val members: List<TrackBy> = emptyList(),
    val role: String = "none",
    val hostDevice: String = "",
    val hostOnline: Boolean = false,
    val output: JamOutput = JamOutput(),
    val radio: Boolean = false,
    val problem: String? = null,
    val estimated: Boolean = false,
    val state: JamState = JamState(),
)

@Serializable
data class LiveState(
    val home: Boolean = false,
    val people: List<LivePerson> = emptyList(),
    val jams: List<JamView> = emptyList(),
)

// ---------- admin ----------

@Serializable
data class AdminUser(
    val id: String,
    val email: String,
    val name: String,
    val role: String = "user",
    val disabled: Int = 0,
    val createdAt: Double = 0.0,
    val lastLoginAt: Double? = null,
)

@Serializable
data class AdminUsersResponse(val users: List<AdminUser> = emptyList())

@Serializable
data class InviteView(
    val code: String,
    val link: String = "",
    val email: String? = null,
    val note: String? = null,
    val createdAt: Double = 0.0,
    val expiresAt: Double = 0.0,
    val usedAt: Double? = null,
    val usedBy: String? = null,
    val createdBy: String? = null,
    val status: String = "open",
)

@Serializable
data class InvitesResponse(val invites: List<InviteView> = emptyList())

@Serializable
data class InviteResponse(val invite: InviteView)

@Serializable
data class OkResponse(val ok: Boolean = true)

@Serializable
data class SavedQueue(
    val tracks: List<Track> = emptyList(),
    val index: Int = 0,
    val position: Double = 0.0,
    val shuffle: Boolean = false,
    val repeat: String = "off",
    val unshuffled: List<String>? = null,
    val radio: Radio? = null,
    val savedAt: Double = 0.0,
)

@Serializable
data class QueueResponse(val queue: SavedQueue? = null, val updatedAt: Double = 0.0)

// A filter set for Albums / Artists / Songs, mirrored in the query string like the web app does.
data class BrowseQuery(
    val sort: String? = null,
    val dir: String? = null,
    val params: Map<String, String> = emptyMap(),
)

// ---------- casting ----------

@Serializable
data class BatchItem(
    val id: String,
    val url: String,
    val contentType: String = "audio/mpeg",
    val mode: String = "direct",
    val art: String? = null,
)

@Serializable
data class BatchResponse(val items: List<BatchItem> = emptyList())
