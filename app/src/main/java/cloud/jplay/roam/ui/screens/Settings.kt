@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package cloud.jplay.roam.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import cloud.jplay.roam.RoamApp
import cloud.jplay.roam.ui.components.Chip
import cloud.jplay.roam.ui.components.ErrorNotice
import cloud.jplay.roam.ui.components.PrimaryButton
import cloud.jplay.roam.ui.components.SoftButton
import cloud.jplay.roam.ui.theme.palette
import cloud.jplay.roam.ui.theme.parseHex
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

private val ACCENTS = listOf(
    "" to Color(0xFF10B981), "#3b82f6" to Color(0xFF3B82F6), "#8b5cf6" to Color(0xFF8B5CF6), "#ec4899" to Color(0xFFEC4899),
    "#ef4444" to Color(0xFFEF4444), "#f97316" to Color(0xFFF97316), "#f59e0b" to Color(0xFFF59E0B), "#14b8a6" to Color(0xFF14B8A6),
)

@Composable
fun Section(title: String, content: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, style = MaterialTheme.typography.titleLarge)
        content()
    }
}

@Composable
fun ChoiceRow(label: String, options: List<Pair<String, String>>, selected: String, onSelect: (String) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(label, color = palette.muted)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            for ((id, text) in options) Chip(text, selected = id == selected, onClick = { onSelect(id) })
        }
    }
}

@Composable
fun ToggleRow(label: String, checked: Boolean, hint: String? = null, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(label)
            if (hint != null) Text(hint, color = palette.muted, style = MaterialTheme.typography.bodySmall)
        }
        Switch(checked, onChange)
    }
}

@Composable
fun SettingsScreen() {
    val g = RoamApp.graph
    val s by g.session.state.collectAsState()
    val p = s.prefs
    val scope = rememberCoroutineScope()
    var error by remember { mutableStateOf<String?>(null) }

    fun save(key: String, value: JsonElement) {
        scope.launch {
            try { g.session.updatePrefs(buildJsonObject { put(key, value) }) } catch (e: Exception) { error = e.message }
        }
    }
    fun saveS(key: String, v: String) = save(key, JsonPrimitive(v))
    fun saveB(key: String, v: Boolean) = save(key, JsonPrimitive(v))

    var name by remember(s.user?.name) { mutableStateOf(s.user?.name ?: "") }
    var current by remember { mutableStateOf("") }
    var newPw by remember { mutableStateOf("") }
    var pwMsg by remember { mutableStateOf<String?>(null) }
    var hex by remember(p.accent) { mutableStateOf(p.accent) }

    Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
        Text("Settings", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(16.dp))
        error?.let { ErrorNotice(it) }

        Section("You") {
            Text(s.user?.email ?: "", color = palette.muted)
            OutlinedTextField(name, { name = it.take(40) }, label = { Text("Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            if (name.trim() != s.user?.name && name.isNotBlank()) PrimaryButton("Save name", { scope.launch { try { g.session.updateName(name.trim()) } catch (e: Exception) { error = e.message } } })
            OutlinedTextField(current, { current = it }, label = { Text(if (s.user?.hasPassword == true) "Current password" else "No password yet") }, singleLine = true, enabled = s.user?.hasPassword == true, visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())
            OutlinedTextField(newPw, { newPw = it }, label = { Text("New password (10+ characters)") }, singleLine = true, visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())
            SoftButton("Change password", {
                scope.launch {
                    pwMsg = try { g.session.changePassword(current, newPw); current = ""; newPw = ""; "Password changed." } catch (e: Exception) { e.message }
                }
            }, enabled = newPw.length >= 10)
            pwMsg?.let { Text(it, color = palette.accent2) }
            if (s.identities.isNotEmpty()) {
                Text("Linked sign-ins", color = palette.muted)
                for (i in s.identities) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("${s.providers.firstOrNull { it.id == i.provider }?.label ?: i.provider}  ${i.email.orEmpty()}", Modifier.weight(1f))
                    SoftButton("Unlink", { scope.launch { try { g.session.unlink(i.provider) } catch (e: Exception) { error = e.message } } })
                }
            }
        }

        Section("Look") {
            ChoiceRow("Theme", listOf("" to "Site default", "dark" to "Dark", "light" to "Light", "retro" to "Retro", "auto" to "Follow phone"), p.theme) { saveS("theme", it) }
            Text("Accent colour", color = palette.muted)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                for ((id, color) in ACCENTS) Box(
                    Modifier.size(38.dp).clip(CircleShape).background(color)
                        .border(if (p.accent == id) 3.dp else 0.dp, palette.text, CircleShape).clickable { saveS("accent", id) },
                )
            }
            OutlinedTextField(hex, { hex = it.take(7) }, label = { Text("Or any colour, e.g. #22c55e") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            if (hex != p.accent && (hex.isEmpty() || parseHex(hex) != null)) SoftButton("Use this colour", { saveS("accent", hex.lowercase()) })
            ChoiceRow("Cover size", listOf("s" to "Small", "m" to "Medium", "l" to "Large"), p.gridSize) { saveS("gridSize", it) }
            ChoiceRow("Cover shape", listOf("square" to "Square", "rounded" to "Rounded", "record" to "Round"), p.coverShape) { saveS("coverShape", it) }
        }

        Section("Playing") {
            val qualities = listOf("" to "Site default", "low" to "Low", "medium" to "Medium", "high" to "High") + if (s.site.streaming.allowOriginal) listOf("original" to "Original") else emptyList()
            ChoiceRow("Quality on Wi-Fi", qualities, p.quality) { saveS("quality", it) }
            ChoiceRow("Quality on mobile data", qualities, p.mobileQuality) { saveS("mobileQuality", it) }
            ChoiceRow("Now playing", listOf("turntable" to "Turntable", "cover" to "Big cover"), p.nowPlaying) { saveS("nowPlaying", it) }
            ToggleRow("Blurred cover behind now playing", p.backdrop) { saveB("backdrop", it) }
            ToggleRow("Open lyrics by themselves", p.lyricsOpen) { saveB("lyricsOpen", it) }
            ChoiceRow("Lyrics size", listOf("s" to "Small", "m" to "Medium", "l" to "Large"), p.lyricsSize) { saveS("lyricsSize", it) }
            ToggleRow("Remember my queue", p.rememberQueue, "It follows you between your devices.") { saveB("rememberQueue", it) }
        }

        Section("Browsing") {
            ChoiceRow("Start page", listOf("home" to "Home", "albums" to "Albums", "artists" to "Artists"), p.startPage) { saveS("startPage", it) }
            ChoiceRow(
                "Albums sorted by",
                listOf("added" to "Date added", "title" to "Title", "artist" to "Artist", "year" to "Year", "plays" to "Most played", "rating" to "Rating", "random" to "Random"),
                p.albumSort,
            ) { saveS("albumSort", it) }
            if (s.libraries.size > 1) ChoiceRow("Library", s.libraries.map { it.id to it.title }, s.library) { g.session.setLibrary(it); saveS("library", it) }
        }

        if (s.site.social.enabled) Section("Listening together") {
            ChoiceRow(
                "Who sees what I play",
                listOf("home" to "People at home", "always" to "Everyone", "off" to "Nobody"), p.share,
            ) { saveS("share", it) }
        }

        if (p.savedViews.isNotEmpty()) Section("Saved views") {
            for (v in p.savedViews) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(v.name, Modifier.weight(1f))
                SoftButton("Remove", {
                    save("savedViews", buildJsonArray { for (x in p.savedViews) if (x != v) add(buildJsonObject { put("name", x.name); put("path", x.path) }) })
                })
            }
        }

        Section("Server") {
            Text(g.api.base, color = palette.muted)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SoftButton("Log out", { scope.launch { g.session.logout() } })
                SoftButton("Use another server", { g.session.forgetServer() })
            }
            Text("Roam for Android 0.1.0", color = palette.muted, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Normal)
        }
    }
}
