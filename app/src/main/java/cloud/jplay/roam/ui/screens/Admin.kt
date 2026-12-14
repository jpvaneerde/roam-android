@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package cloud.jplay.roam.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import cloud.jplay.roam.RoamApp
import cloud.jplay.roam.data.AdminUsersResponse
import cloud.jplay.roam.data.InviteResponse
import cloud.jplay.roam.data.InviteView
import cloud.jplay.roam.data.InvitesResponse
import cloud.jplay.roam.ui.components.ErrorNotice
import cloud.jplay.roam.ui.components.Loading
import cloud.jplay.roam.ui.components.PrimaryButton
import cloud.jplay.roam.ui.components.Show
import cloud.jplay.roam.ui.components.SoftButton
import cloud.jplay.roam.ui.components.load
import cloud.jplay.roam.ui.theme.palette
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

@Composable
fun AdminScreen() {
    val g = RoamApp.graph
    val s by g.session.state.collectAsState()
    val admin = s.user?.isAdmin == true
    val tabs = if (admin) listOf("People", "Invites", "Site") else listOf("Invites")
    var tab by remember { mutableStateOf(0) }
    Column {
        TabRow(selectedTabIndex = tab, containerColor = palette.bg, contentColor = palette.accent2) {
            tabs.forEachIndexed { i, t -> Tab(selected = tab == i, onClick = { tab = i }, text = { Text(t) }) }
        }
        when (tabs[tab]) {
            "People" -> PeopleTab()
            "Invites" -> InvitesTab(admin)
            else -> SiteTab()
        }
    }
}

@Composable
private fun PeopleTab() {
    val g = RoamApp.graph
    val scope = rememberCoroutineScope()
    val users = load(Unit) { g.api.get<AdminUsersResponse>("/admin/users").users }
    var error by remember { mutableStateOf<String?>(null) }
    var confirm by remember { mutableStateOf<String?>(null) }
    val me = g.session.value.user?.id
    Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        error?.let { ErrorNotice(it) }
        users.Show { list ->
            for (u in list) Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(u.name + if (u.role == "admin") "  · admin" else "" + if (u.disabled != 0) "  · turned off" else "", fontWeight = FontWeight.SemiBold)
                Text(u.email, color = palette.muted, style = MaterialTheme.typography.bodySmall)
                if (u.id != me) Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    SoftButton(if (u.role == "admin") "Make user" else "Make admin", {
                        scope.launch { try { g.api.fire("PATCH", "/admin/users/${u.id}", buildJsonObject { put("role", if (u.role == "admin") "user" else "admin") }); users.reload() } catch (e: Exception) { error = e.message } }
                    })
                    SoftButton(if (u.disabled != 0) "Turn on" else "Turn off", {
                        scope.launch { try { g.api.fire("PATCH", "/admin/users/${u.id}", buildJsonObject { put("disabled", u.disabled == 0) }); users.reload() } catch (e: Exception) { error = e.message } }
                    })
                    SoftButton("Delete", { confirm = u.id })
                }
            }
        }
    }
    confirm?.let { id ->
        AlertDialog(
            onDismissRequest = { confirm = null },
            title = { Text("Delete this person?") },
            text = { Text("Their account, queue and mixes are removed for good.") },
            confirmButton = { TextButton(onClick = { confirm = null; scope.launch { try { g.api.fire("DELETE", "/admin/users/$id"); users.reload() } catch (e: Exception) { error = e.message } } }) { Text("Delete", color = palette.danger) } },
            dismissButton = { TextButton(onClick = { confirm = null }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun InvitesTab(admin: Boolean) {
    val g = RoamApp.graph
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val list = load(Unit) { g.api.get<InvitesResponse>("/invites" + if (admin) "?all=1" else "").invites }
    var email by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var created by remember { mutableStateOf<InviteView?>(null) }

    fun copy(text: String) {
        (ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("Roam invite", text))
        g.player.say("Copied")
    }

    Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Invite someone", style = MaterialTheme.typography.titleLarge)
        OutlinedTextField(email, { email = it }, label = { Text("Their email (optional)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(note, { note = it.take(100) }, label = { Text("Note (optional)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        PrimaryButton("Create invite", {
            scope.launch {
                try {
                    created = g.api.post<InviteResponse>("/invites", buildJsonObject {
                        if (email.isNotBlank()) put("email", email.trim())
                        if (note.isNotBlank()) put("note", note.trim())
                    }).invite
                    email = ""; note = ""
                    list.reload()
                } catch (e: Exception) { error = e.message }
            }
        })
        error?.let { ErrorNotice(it) }
        created?.let { c ->
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Code: ${c.code}", fontWeight = FontWeight.Bold, color = palette.accent2)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    SoftButton("Copy code", { copy(c.code) })
                    SoftButton("Copy link", { copy(c.link) })
                }
            }
        }
        Text("Invites", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(top = 12.dp))
        list.Show { items ->
            for (i in items) Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("${i.code}  ·  ${i.status}", fontWeight = FontWeight.SemiBold)
                Text(listOfNotNull(i.email, i.note, i.usedBy?.let { "used by $it" }).joinToString(" · "), color = palette.muted, style = MaterialTheme.typography.bodySmall)
                if (i.status == "open") Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    SoftButton("Copy link", { copy(i.link) })
                    SoftButton("Withdraw", { scope.launch { try { g.api.fire("DELETE", "/invites/${i.code}"); list.reload() } catch (e: Exception) { error = e.message } } })
                }
            }
        }
    }
}

private fun JsonObject.str(vararg path: String): String? {
    var cur: JsonElement? = this
    for (p in path) cur = (cur as? JsonObject)?.get(p)
    return (cur as? JsonPrimitive)?.contentOrNull
}

private fun JsonObject.flag(vararg path: String): Boolean {
    var cur: JsonElement? = this
    for (p in path) cur = (cur as? JsonObject)?.get(p)
    return (cur as? JsonPrimitive)?.booleanOrNull ?: false
}

@Composable
private fun SiteTab() {
    val g = RoamApp.graph
    val scope = rememberCoroutineScope()
    var settings by remember { mutableStateOf<JsonObject?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var info by remember { mutableStateOf<String?>(null) }
    val loaded = load(Unit) { g.api.get<JsonObject>("/admin/settings") }

    val current = settings ?: loaded.result?.getOrNull()?.get("settings")?.jsonObject
    if (loaded.result == null) { Loading(); return }
    if (current == null) { ErrorNotice(loaded.result?.exceptionOrNull()?.message ?: "Couldn't load the settings.", onRetry = loaded.reload); return }

    fun patch(group: String, key: String, value: JsonElement) {
        scope.launch {
            try {
                val res = g.api.patch<JsonObject>("/admin/settings", buildJsonObject { put(group, buildJsonObject { put(key, value) }) })
                settings = res["settings"]?.jsonObject
                g.session.refresh()
                error = null
            } catch (e: Exception) { error = e.message }
        }
    }

    var plexUrl by remember(current.str("plex", "url")) { mutableStateOf(current.str("plex", "url").orEmpty()) }
    var plexToken by remember { mutableStateOf("") }
    var hub by remember(current.str("jplayer", "hubUrl")) { mutableStateOf(current.str("jplayer", "hubUrl").orEmpty()) }
    var homeNets by remember(current.str("social", "homeNetworks")) { mutableStateOf(current.str("social", "homeNetworks").orEmpty()) }
    var brandName by remember(current.str("branding", "name")) { mutableStateOf(current.str("branding", "name").orEmpty()) }
    var brandPrefix by remember(current.str("branding", "prefix")) { mutableStateOf(current.str("branding", "prefix").orEmpty()) }
    var tagline by remember(current.str("branding", "tagline")) { mutableStateOf(current.str("branding", "tagline").orEmpty()) }

    Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
        error?.let { ErrorNotice(it) }
        info?.let { Text(it, color = palette.accent2, modifier = Modifier.padding(16.dp)) }

        Section("Music server (Plex)") {
            OutlinedTextField(plexUrl, { plexUrl = it }, label = { Text("Plex address, e.g. http://192.168.1.10:32400") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(plexToken, { plexToken = it }, label = { Text(if (current.flag("plex", "hasToken")) "Plex token (leave empty to keep)" else "Plex token") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SoftButton("Test", {
                    scope.launch {
                        info = try {
                            val r = g.api.post<JsonObject>("/admin/plex/test", buildJsonObject { put("url", plexUrl); put("token", plexToken) })
                            if (r.flag("ok")) "Connected to ${r["server"]?.jsonObject?.str("name") ?: "Plex"}." else (r.str("error") ?: "Couldn't connect.")
                        } catch (e: Exception) { e.message }
                    }
                })
                PrimaryButton("Save", {
                    scope.launch {
                        try {
                            val res = g.api.patch<JsonObject>("/admin/settings", buildJsonObject { put("plex", buildJsonObject { put("url", plexUrl); put("token", plexToken) }) })
                            settings = res["settings"]?.jsonObject
                            plexToken = ""
                            info = "Saved."
                            g.session.refresh()
                        } catch (e: Exception) { error = e.message }
                    }
                })
            }
            Text("Signing in with Plex (PIN) and picking libraries are on the web admin page.", color = palette.muted, style = MaterialTheme.typography.bodySmall)
        }

        Section("Look of the site") {
            OutlinedTextField(brandPrefix, { brandPrefix = it.take(8) }, label = { Text("Logo prefix (plain part)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(brandName, { brandName = it.take(24) }, label = { Text("Logo name (accent part)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(tagline, { tagline = it.take(120) }, label = { Text("Tagline") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            PrimaryButton("Save logo words", {
                scope.launch {
                    try {
                        val res = g.api.patch<JsonObject>("/admin/settings", buildJsonObject { put("branding", buildJsonObject { put("prefix", brandPrefix); put("name", brandName); put("tagline", tagline) }) })
                        settings = res["settings"]?.jsonObject
                        g.session.refresh()
                    } catch (e: Exception) { error = e.message }
                }
            })
        }

        Section("Features") {
            for ((key, label) in listOf(
                "search" to "Search", "recentlyPlayed" to "Recently played", "turntable" to "Turntable now-playing", "lyrics" to "Lyrics",
                "browseSongs" to "Songs page and filters", "genres" to "Genres page", "mixes" to "Mixes and radio", "cast" to "Casting",
            )) ToggleRow(label, current.flag("features", key)) { patch("features", key, JsonPrimitive(it)) }
            ToggleRow("Look up missing lyrics at LRCLIB", current.flag("lyrics", "lrclib")) { patch("lyrics", "lrclib", JsonPrimitive(it)) }
            ToggleRow("Listening together (people, listen along, jams)", current.flag("social", "enabled")) { patch("social", "enabled", JsonPrimitive(it)) }
            ToggleRow("Everyone may invite", current.flag("access", "usersCanInvite")) { patch("access", "usersCanInvite", JsonPrimitive(it)) }
        }

        Section("Streaming") {
            ToggleRow("Allow original files (FLAC passes straight through)", current.flag("streaming", "allowOriginal")) { patch("streaming", "allowOriginal", JsonPrimitive(it)) }
            ToggleRow("Allow downloads", current.flag("streaming", "allowDownload")) { patch("streaming", "allowDownload", JsonPrimitive(it)) }
            ChoiceRow("Default quality", listOf("low" to "Low", "medium" to "Medium", "high" to "High", "original" to "Original"), current.str("streaming", "defaultQuality") ?: "high") { patch("streaming", "defaultQuality", JsonPrimitive(it)) }
            ChoiceRow("Converted format", listOf("mp3" to "MP3", "aac" to "AAC", "opus" to "Opus"), current.str("streaming", "format") ?: "mp3") { patch("streaming", "format", JsonPrimitive(it)) }
        }

        Section("JPlayers and home") {
            OutlinedTextField(hub, { hub = it }, label = { Text("JPlayer hub address (empty = off)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            ChoiceRow("Who may play on them", listOf("admins" to "Only admins", "everyone" to "Everyone"), current.str("jplayer", "who") ?: "admins") { patch("jplayer", "who", JsonPrimitive(it)) }
            OutlinedTextField(homeNets, { homeNets = it }, label = { Text("Home networks, e.g. 192.168.1.0/24") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            PrimaryButton("Save", {
                scope.launch {
                    try {
                        val res = g.api.patch<JsonObject>("/admin/settings", buildJsonObject {
                            put("jplayer", buildJsonObject { put("hubUrl", hub) })
                            put("social", buildJsonObject { put("homeNetworks", homeNets) })
                        })
                        settings = res["settings"]?.jsonObject
                        g.session.refresh()
                        info = "Saved."
                    } catch (e: Exception) { error = e.message }
                }
            })
        }
        Text("Single sign-on (Google, Microsoft) and a few more options are on the web admin page.", color = palette.muted, modifier = Modifier.padding(16.dp), style = MaterialTheme.typography.bodySmall)
    }
}

