@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package cloud.jplay.roam.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Radio
import androidx.compose.material.icons.filled.Save
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cloud.jplay.roam.RoamApp
import cloud.jplay.roam.data.GeneratedMix
import cloud.jplay.roam.data.MixArtist
import cloud.jplay.roam.data.MixRules
import cloud.jplay.roam.data.PRESETS
import cloud.jplay.roam.data.describeRules
import cloud.jplay.roam.data.lengthLabel
import cloud.jplay.roam.ui.Actions
import cloud.jplay.roam.ui.components.Chip
import cloud.jplay.roam.ui.components.Cover
import cloud.jplay.roam.ui.components.Empty
import cloud.jplay.roam.ui.components.ErrorNotice
import cloud.jplay.roam.ui.components.Loading
import cloud.jplay.roam.ui.components.Nav
import cloud.jplay.roam.ui.components.PrimaryButton
import cloud.jplay.roam.ui.components.SectionTitle
import cloud.jplay.roam.ui.components.Show
import cloud.jplay.roam.ui.components.SoftButton
import cloud.jplay.roam.ui.components.TrackRow
import cloud.jplay.roam.ui.components.load
import cloud.jplay.roam.ui.theme.palette
import kotlinx.coroutines.launch

@Composable
fun MixesScreen(nav: Nav) {
    val g = RoamApp.graph
    val scope = rememberCoroutineScope()
    val mixes = load(Unit) { g.library.mixes() }
    LazyColumn(contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 16.dp)) {
        item {
            Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Mixes", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
                PrimaryButton("New mix", { nav.route("mixbuilder") }, icon = Icons.Filled.Add)
            }
            Text("Playlists made from a few choices, picked fresh every time you play them.", color = palette.muted, modifier = Modifier.padding(horizontal = 16.dp))
            SectionTitle("Quick mixes")
        }
        items(PRESETS, key = { it.id }) { p ->
            Row(Modifier.fillMaxWidth().clickable { Actions.radio(p.name, p.rules) }.padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(p.name, fontWeight = FontWeight.SemiBold)
                    Text(p.blurb, color = palette.muted, style = MaterialTheme.typography.bodySmall)
                }
                IconButton(onClick = { nav.route("mixbuilder?preset=${p.id}") }) { Icon(Icons.Filled.Edit, "Tweak", tint = palette.muted) }
                IconButton(onClick = { Actions.radio(p.name, p.rules) }) { Icon(Icons.Filled.Radio, "Radio", tint = palette.accent2) }
            }
        }
        item { SectionTitle("Your mixes") }
        item {
            mixes.Show { list ->
                if (list.isEmpty()) Empty("No saved mixes yet. Make one with “New mix”.")
                Column {
                    for (m in list) Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Cover(m.covers.firstOrNull(), 56.dp, px = 128)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(m.name, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(describeRules(m.rules), color = palette.muted, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
                        }
                        IconButton(onClick = { nav.route("mixbuilder?mix=${m.id}") }) { Icon(Icons.Filled.Edit, "Edit", tint = palette.muted) }
                        IconButton(onClick = { scope.launch { runCatching { g.library.deleteMix(m.id) }; mixes.reload() } }) { Icon(Icons.Filled.Delete, "Delete", tint = palette.muted) }
                        IconButton(onClick = {
                            scope.launch {
                                try {
                                    val r = g.library.generateSaved(m.id)
                                    if (r.tracks.isEmpty()) g.player.say("That mix found no songs.") else Actions.play(r.tracks)
                                } catch (e: Exception) {
                                    g.player.say(e.message ?: "Couldn't make that mix.")
                                }
                            }
                        }) { Icon(Icons.Filled.PlayArrow, "Play", tint = palette.accent2) }
                    }
                }
            }
        }
    }
}

private val DECADES = listOf(1950, 1960, 1970, 1980, 1990, 2000, 2010, 2020)

@Composable
fun MixBuilderScreen(mixId: String, presetId: String, nav: Nav, onDone: () -> Unit) {
    val g = RoamApp.graph
    val s by g.session.state.collectAsState()
    val scope = rememberCoroutineScope()
    var rules by remember { mutableStateOf(PRESETS.firstOrNull { it.id == presetId }?.rules ?: MixRules()) }
    var name by remember { mutableStateOf(PRESETS.firstOrNull { it.id == presetId }?.name ?: "") }
    var loadedFor by remember { mutableStateOf("") }
    var preview by remember { mutableStateOf<GeneratedMix?>(null) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var artistQuery by remember { mutableStateOf("") }
    var artistHits by remember { mutableStateOf<List<MixArtist>>(emptyList()) }
    val options = load(s.library) { g.library.filters("album") }

    // Editing a saved mix: load its rules once.
    LaunchedEffect(mixId) {
        if (mixId.isNotEmpty() && loadedFor != mixId) {
            loadedFor = mixId
            g.library.mixes().firstOrNull { it.id == mixId }?.let { rules = it.rules; name = it.name }
        }
    }
    LaunchedEffect(artistQuery) {
        if (artistQuery.length < 2) { artistHits = emptyList(); return@LaunchedEffect }
        kotlinx.coroutines.delay(300)
        artistHits = runCatching { g.library.search(artistQuery).artists.take(6).map { MixArtist(it.id, it.name) } }.getOrDefault(emptyList())
    }

    fun make() {
        busy = true
        error = null
        scope.launch {
            try { preview = g.library.generate(rules) } catch (e: Exception) { error = e.message }
            busy = false
        }
    }

    val o = options.result?.getOrNull()
    LazyColumn(contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item { Text(if (mixId.isEmpty()) "New mix" else "Edit mix", style = MaterialTheme.typography.headlineSmall) }
        item { Text(describeRules(rules), color = palette.accent2) }

        item { Text("1. Start from", fontWeight = FontWeight.Bold) }
        item {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                for ((id, label) in listOf("surprise" to "Anything", "artists" to "Artists", "genres" to "Genres", "moods" to "Moods", "favourites" to "Favourites")) {
                    Chip(label, selected = rules.start == id, onClick = { rules = rules.copy(start = id) })
                }
            }
        }
        if (rules.start == "artists") {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        for (a in rules.artists) Chip("${a.name}  ✕", selected = true, onClick = { rules = rules.copy(artists = rules.artists - a) })
                    }
                    OutlinedTextField(artistQuery, { artistQuery = it }, label = { Text("Add an artist") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    for (h in artistHits) Text(h.name, modifier = Modifier.fillMaxWidth().clickable {
                        if (rules.artists.none { it.id == h.id }) rules = rules.copy(artists = rules.artists + h)
                        artistQuery = ""
                    }.padding(8.dp))
                }
            }
        }
        if (rules.start == "genres" && o != null) item {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                for (v in o.genre) Chip(v, selected = v in rules.genres, onClick = { rules = rules.copy(genres = if (v in rules.genres) rules.genres - v else rules.genres + v) })
            }
        }
        if (rules.start == "moods" && o != null) item {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                for (v in o.mood) Chip(v, selected = v in rules.moods, onClick = { rules = rules.copy(moods = if (v in rules.moods) rules.moods - v else rules.moods + v) })
            }
        }

        item { Text("2. How adventurous", fontWeight = FontWeight.Bold) }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for ((id, label) in listOf("familiar" to "Familiar", "mix" to "Mix it up", "discover" to "Discover")) Chip(label, selected = rules.adventure == id, onClick = { rules = rules.copy(adventure = id) })
            }
        }

        item { Text("3. Era", fontWeight = FontWeight.Bold) }
        item {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                val ds = (o?.decade?.takeIf { it.isNotEmpty() } ?: DECADES)
                for (d in ds) Chip("${d}s", selected = d in rules.decades, onClick = { rules = rules.copy(decades = if (d in rules.decades) rules.decades - d else rules.decades + d) })
            }
        }

        item { Text("4. Length: ${lengthLabel(rules.minutes)}", fontWeight = FontWeight.Bold) }
        item {
            val steps = listOf(15, 30, 45, 60, 90, 120, 180, 240)
            Slider(
                value = steps.indexOf(steps.minByOrNull { Math.abs(it - rules.minutes) } ?: 60).toFloat(),
                onValueChange = { rules = rules.copy(minutes = steps[it.toInt().coerceIn(0, steps.size - 1)]) },
                valueRange = 0f..(steps.size - 1).toFloat(), steps = steps.size - 2,
                colors = SliderDefaults.colors(thumbColor = palette.accent, activeTrackColor = palette.accent, inactiveTrackColor = palette.line),
            )
        }

        item { Text("More options", fontWeight = FontWeight.Bold) }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Same artist at most", color = palette.muted)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for ((n, label) in listOf(1 to "1×", 2 to "2×", 3 to "3×", 5 to "5×", 0 to "No limit")) Chip(label, selected = rules.perArtist == n, onClick = { rules = rules.copy(perArtist = n) })
                }
                Text("Leave out what I played in the last", color = palette.muted)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for ((n, label) in listOf(0 to "Don't", 1 to "Day", 7 to "Week", 30 to "Month")) Chip(label, selected = rules.skipRecentDays == n, onClick = { rules = rules.copy(skipRecentDays = n) })
                }
                Text("Order", color = palette.muted)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for ((id, label) in listOf("shuffle" to "Shuffled", "oldest" to "Oldest first", "newest" to "Newest first")) Chip(label, selected = rules.order == id, onClick = { rules = rules.copy(order = id) })
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Only 4★ and up", modifier = Modifier.weight(1f))
                    Switch(rules.favouritesOnly, { rules = rules.copy(favouritesOnly = it) })
                }
            }
        }

        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PrimaryButton(if (busy) "Picking…" else "Preview", { make() }, enabled = !busy)
                SoftButton("Play now", {
                    scope.launch {
                        try {
                            val r = g.library.generate(rules)
                            if (r.tracks.isEmpty()) error = "No songs matched. Try wider choices." else Actions.play(r.tracks)
                        } catch (e: Exception) { error = e.message }
                    }
                }, enabled = !busy, icon = Icons.Filled.PlayArrow)
            }
        }
        item { error?.let { ErrorNotice(it) } }
        if (busy) item { Loading() }

        val p = preview
        if (p != null) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("${p.tracks.size} songs, ${lengthLabel((p.tracks.sumOf { it.duration } / 60000).toInt())}", fontWeight = FontWeight.Bold)
                    OutlinedTextField(name, { name = it.take(60) }, label = { Text("Name this mix") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        PrimaryButton("Save", {
                            scope.launch {
                                try {
                                    g.library.saveMix(name.ifBlank { "My mix" }, rules, p.covers, mixId.ifEmpty { null })
                                    g.player.say("Mix saved")
                                    onDone()
                                } catch (e: Exception) { error = e.message }
                            }
                        }, icon = Icons.Filled.Save)
                        if (s.user?.isAdmin == true) SoftButton("Save to Plex", {
                            scope.launch {
                                try {
                                    g.library.mixToPlex(name.ifBlank { "Roam mix" }, p.tracks.map { it.id })
                                    g.player.say("Saved as a Plex playlist")
                                } catch (e: Exception) { error = e.message }
                            }
                        })
                    }
                }
            }
            itemsIndexed(p.tracks, key = { i, t -> t.id + i }) { i, t ->
                TrackRow(t, nav, onPlay = { Actions.play(p.tracks, i) })
            }
        }
    }
}
