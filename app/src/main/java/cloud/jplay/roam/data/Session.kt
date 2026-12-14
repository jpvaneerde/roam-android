package cloud.jplay.roam.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

enum class Phase { Starting, NeedsServer, LoggedOut, LoggedIn }

data class SessionState(
    val phase: Phase = Phase.Starting,
    val user: User? = null,
    val site: Site = Site(),
    val providers: List<Provider> = emptyList(),
    val identities: List<Identity> = emptyList(),
    val libraries: List<Library> = emptyList(),
    /** The library being browsed ("" = the first). */
    val library: String = "",
    val error: String? = null,
) {
    val prefs: Prefs get() = user?.prefs ?: Prefs()
}

/** Who is logged in, what the site allows, and the user's own settings. */
class Session(private val api: Api, private val store: Store) {
    private val _state = MutableStateFlow(SessionState())
    val state: StateFlow<SessionState> = _state.asStateFlow()

    val value get() = _state.value

    /** On start: is there a server, and are we still logged in? */
    suspend fun start() {
        if (store.serverUrl.isEmpty()) {
            _state.update { it.copy(phase = Phase.NeedsServer) }
            return
        }
        refresh()
    }

    suspend fun setServer(url: String): Boolean {
        var u = url.trim().trimEnd('/')
        if (u.isEmpty()) return false
        if (!u.startsWith("http://") && !u.startsWith("https://")) u = "https://$u"
        store.serverUrl = u
        return try {
            api.get<AuthInfo>("/auth/info")
            refresh()
            true
        } catch (e: ApiException) {
            store.serverUrl = ""
            _state.update { it.copy(phase = Phase.NeedsServer, error = e.message) }
            false
        }
    }

    suspend fun refresh() {
        try {
            val text = api.raw("GET", "/me")
            val me = AppJson.decodeFromString(MeResponse.serializer(), text)
            store.meCache = text
            val libs = runCatching { api.get<LibrariesResponse>("/libraries").libraries }.getOrDefault(emptyList())
            _state.update {
                it.copy(
                    phase = Phase.LoggedIn, user = me.user, site = me.site, providers = me.providers,
                    identities = me.identities, libraries = libs, error = null,
                    library = it.library.ifEmpty { me.user.prefs.library }.takeIf { id -> libs.any { l -> l.id == id } } ?: libs.firstOrNull()?.id.orEmpty(),
                )
            }
        } catch (e: ApiException) {
            if (e.status == 401) {
                val info = runCatching { api.get<AuthInfo>("/auth/info") }.getOrNull()
                _state.update { it.copy(phase = Phase.LoggedOut, user = null, site = info?.site ?: it.site, providers = info?.providers ?: emptyList(), error = null) }
            } else if (e.status == 0) {
                // Offline: use what we knew last time (downloads still play), say why.
                val cached = if (value.user == null) runCatching { AppJson.decodeFromString(MeResponse.serializer(), store.meCache.orEmpty()) }.getOrNull() else null
                _state.update {
                    if (cached != null) it.copy(
                        phase = Phase.LoggedIn, user = cached.user, site = cached.site, providers = cached.providers,
                        identities = cached.identities, error = e.message,
                    )
                    else it.copy(phase = if (it.user != null) Phase.LoggedIn else Phase.LoggedOut, error = e.message)
                }
            } else {
                _state.update { it.copy(phase = Phase.LoggedOut, error = e.message) }
            }
        }
    }

    /** What the login screen needs (branding, sign-in providers, invite check). */
    suspend fun authInfo(invite: String? = null): AuthInfo = api.get("/auth/info" + qs("invite" to invite))

    suspend fun login(email: String, password: String) {
        api.post<UserResponse>("/auth/login", buildJsonObject { put("email", email); put("password", password) })
        refresh()
        if (value.phase != Phase.LoggedIn) throw ApiException(0, value.error ?: "Couldn't log in.")
    }

    suspend fun register(email: String, name: String, password: String, invite: String) {
        api.post<UserResponse>("/auth/register", buildJsonObject {
            put("email", email); put("name", name); put("password", password); put("invite", invite)
        })
        refresh()
    }

    suspend fun logout() {
        runCatching { api.fire("POST", "/auth/logout") }
        api.jar.clear()
        store.meCache = null
        _state.update { SessionState(phase = Phase.LoggedOut, site = it.site, providers = it.providers) }
    }

    fun forgetServer() {
        api.jar.clear()
        store.meCache = null
        store.serverUrl = ""
        _state.value = SessionState(phase = Phase.NeedsServer)
    }

    fun setLibrary(id: String) = _state.update { it.copy(library = id) }

    /** Save some of the user's settings (a partial object, the server merges it). */
    suspend fun updatePrefs(patch: JsonObject) {
        val res = api.patch<UserResponse>("/me", buildJsonObject { put("prefs", patch) })
        _state.update { it.copy(user = res.user) }
    }

    suspend fun updateName(name: String) {
        val res = api.patch<UserResponse>("/me", buildJsonObject { put("name", name) })
        _state.update { it.copy(user = res.user) }
    }

    suspend fun changePassword(current: String, password: String) {
        api.fire("POST", "/me/password", buildJsonObject { put("current", current); put("password", password) })
        refresh()
    }

    suspend fun unlink(provider: String) {
        api.fire("DELETE", "/me/identities/$provider")
        refresh()
    }

    fun putJson(patchBuilder: (kotlinx.serialization.json.JsonObjectBuilder) -> Unit): JsonElement = buildJsonObject(patchBuilder)
}
