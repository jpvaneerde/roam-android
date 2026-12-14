@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package cloud.jplay.roam.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Speaker
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cloud.jplay.roam.RoamApp
import cloud.jplay.roam.data.JamView
import cloud.jplay.roam.data.formatSeconds
import cloud.jplay.roam.data.jamPosition
import cloud.jplay.roam.player.JamOptions
import cloud.jplay.roam.ui.components.Chip
import cloud.jplay.roam.ui.components.Cover
import cloud.jplay.roam.ui.components.Empty
import cloud.jplay.roam.ui.components.ErrorNotice
import cloud.jplay.roam.ui.components.MenuItem
import cloud.jplay.roam.ui.components.Nav
import cloud.jplay.roam.ui.components.PrimaryButton
import cloud.jplay.roam.ui.components.SectionTitle
import cloud.jplay.roam.ui.components.SoftButton
import cloud.jplay.roam.ui.theme.palette
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun JamScreen(nav: Nav) {
    val g = RoamApp.graph
    val live by g.live.state.collectAsState()
    val mine = live.jams.firstOrNull { it.role != "none" }
    if (mine != null) MyJam(mine, nav) else JamList(nav)
}

@Composable
private fun JamList(nav: Nav) {
    val g = RoamApp.graph
    val live by g.live.state.collectAsState()
    val scope = rememberCoroutineScope()
    var start by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    LazyColumn(contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 16.dp)) {
        item {
            Text("Listening together", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(16.dp))
            Text("A jam is one queue everyone adds to. Start one from what you're playing, or join one.", color = palette.muted, modifier = Modifier.padding(horizontal = 16.dp))
            Row(Modifier.padding(16.dp)) { PrimaryButton("Start a jam", { start = true }, icon = Icons.Filled.Group) }
            error?.let { ErrorNotice(it) }
            SectionTitle("Open jams")
        }
        if (live.jams.isEmpty()) item { Empty("No jams right now.") }
        itemsIndexed(live.jams, key = { _, j -> j.id }) { _, j ->
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Cover(j.state.queue.getOrNull(j.state.index)?.thumb, 52.dp, px = 128)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(j.name, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("${j.host.name} · ${j.members.size + 1} listening" + (j.output.name.takeIf { it.isNotEmpty() }?.let { " · on $it" } ?: ""), color = palette.muted, style = MaterialTheme.typography.bodySmall)
                    j.state.queue.getOrNull(j.state.index)?.let { Text("${it.title} · ${it.artist}", color = palette.muted, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall) }
                }
                SoftButton("Join", { scope.launch { try { g.jam.join(j.id) } catch (e: Exception) { error = e.message } } })
            }
        }
        if (live.people.isNotEmpty()) item { PeopleShelf(live.people, nav) }
    }
    if (start) StartJamDialog(onDismiss = { start = false }) { opts ->
        start = false
        scope.launch { try { g.jam.begin(opts) } catch (e: Exception) { error = e.message } }
    }
}

@Composable
private fun StartJamDialog(initial: JamView? = null, onDismiss: () -> Unit, onOk: (JamOptions) -> Unit) {
    val g = RoamApp.graph
    var name by remember { mutableStateOf(initial?.name ?: "${g.session.value.user?.name?.substringBefore(' ').orEmpty()}'s jam") }
    var everyone by remember { mutableStateOf(initial?.visibility == "everyone") }
    var skip by remember { mutableStateOf(initial?.membersCanSkip ?: true) }
    var radio by remember { mutableStateOf(initial?.radio ?: true) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "Start a jam" else "Jam settings") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(name, { name = it.take(50) }, label = { Text("Name") }, singleLine = true)
                Row(verticalAlignment = Alignment.CenterVertically) { Text("Anyone with an account can join", Modifier.weight(1f)); Switch(everyone, { everyone = it }) }
                Row(verticalAlignment = Alignment.CenterVertically) { Text("Others may skip, pause and seek", Modifier.weight(1f)); Switch(skip, { skip = it }) }
                Row(verticalAlignment = Alignment.CenterVertically) { Text("Radio keeps it going", Modifier.weight(1f)); Switch(radio, { radio = it }) }
                if (!everyone) Text("Otherwise only people at home can join.", color = palette.muted, style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = { TextButton(onClick = { onOk(JamOptions(name.ifBlank { "Jam" }, if (everyone) "everyone" else "home", skip, radio)) }) { Text(if (initial == null) "Start" else "Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun MyJam(j: JamView, nav: Nav) {
    val g = RoamApp.graph
    val scope = rememberCoroutineScope()
    val follow by g.jam.follow.collectAsState()
    val isHost = j.role == "host"
    val canControl = isHost || j.membersCanSkip
    var settings by remember { mutableStateOf(false) }
    var picker by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val now by produceState(System.currentTimeMillis()) { while (true) { value = System.currentTimeMillis(); delay(500) } }
    val cur = j.state.queue.getOrNull(j.state.index)
    val pos = jamPosition(j, g.live.skewMs, now)

    LazyColumn(contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 16.dp)) {
        item {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(j.name, style = MaterialTheme.typography.headlineSmall)
                Text("Hosted by ${j.host.name} · " + (listOf(j.host.name) + j.members.map { it.name }).joinToString(", "), color = palette.muted, style = MaterialTheme.typography.bodySmall)
                Text(if (j.output.kind == "jplayer") "Playing on ${j.output.name}" else if (j.hostOnline) "Playing on the host's phone" else "The host's app is quiet", color = palette.accent2)
                if (j.estimated) Text("The host's app is quiet: the song shown is worked out from the songs' lengths.", color = palette.muted, style = MaterialTheme.typography.bodySmall)
                j.problem?.let { ErrorNotice(it) }
                error?.let { ErrorNotice(it) }
            }
        }
        item {
            if (cur != null) Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Cover(cur.thumb, 64.dp, px = 200)
                    Spacer(Modifier.width(12.dp))
                    Column {
                        Text(cur.title, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(cur.artist, color = palette.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("${formatSeconds(pos)} / ${formatSeconds(cur.duration / 1000)}", color = palette.muted, style = MaterialTheme.typography.bodySmall)
                    }
                }
                LinearProgressIndicator(
                    progress = { if (cur.duration > 0) (pos * 1000 / cur.duration).toFloat().coerceIn(0f, 1f) else 0f },
                    modifier = Modifier.fillMaxWidth(), color = palette.accent, trackColor = palette.line,
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { g.jam.cmd(j.id, "previous") }, enabled = canControl) { Icon(Icons.Filled.SkipPrevious, "Previous") }
                    IconButton(onClick = { g.jam.cmd(j.id, if (j.state.playing) "pause" else "play") }, enabled = canControl) {
                        Icon(if (j.state.playing) Icons.Filled.Pause else Icons.Filled.PlayArrow, "Play/pause", Modifier.size(36.dp))
                    }
                    IconButton(onClick = { g.jam.cmd(j.id, "skip") }, enabled = canControl) { Icon(Icons.Filled.SkipNext, "Next") }
                }
            }
        }
        item {
            Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!isHost) {
                    if (follow?.id == j.id) SoftButton("Stop hearing here", { g.jam.stopFollow() }, icon = Icons.Filled.Headphones)
                    else SoftButton("Hear it here", { g.jam.followJam(j) }, icon = Icons.Filled.Headphones)
                    SoftButton("Leave", { scope.launch { try { g.jam.leave(j.id) } catch (e: Exception) { error = e.message } } })
                } else {
                    if (g.session.value.site.jplayer.on) SoftButton("Play on…", { picker = true }, icon = Icons.Filled.Speaker)
                    if (j.output.kind == "jplayer") SoftButton("Play it here", { g.jam.toHere() })
                    SoftButton("Settings", { settings = true }, icon = Icons.Filled.Settings)
                    SoftButton("End", { scope.launch { try { g.jam.end() } catch (e: Exception) { error = e.message } } })
                }
            }
            Text("Add songs with ⋮ on any song: “Add to jam” and “Play next”.", color = palette.muted, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(16.dp))
            SectionTitle("Up next")
        }
        val offset = j.state.offset
        itemsIndexed(j.state.queue, key = { i, t -> t.id + "#" + i }) { i, t ->
            if (i <= j.state.index) return@itemsIndexed
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Cover(t.thumb, 40.dp, px = 128)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(t.title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold)
                    Text(t.by?.let { "Added by ${it.name}" } ?: t.artist, maxLines = 1, overflow = TextOverflow.Ellipsis, color = palette.muted, style = MaterialTheme.typography.bodySmall)
                }
                if (canControl) IconButton(onClick = { g.jam.cmd(j.id, "jump", "index" to (offset + i), "trackId" to t.id) }) { Icon(Icons.Filled.PlayArrow, "Play now", tint = palette.accent2) }
                if (isHost) {
                    IconButton(onClick = { g.jam.cmd(j.id, "move", "from" to (offset + i), "to" to (offset + i - 1)) }, enabled = i > j.state.index + 1) { Icon(Icons.Filled.ArrowUpward, "Up", Modifier.size(20.dp)) }
                    IconButton(onClick = { g.jam.cmd(j.id, "move", "from" to (offset + i), "to" to (offset + i + 1)) }, enabled = i < j.state.queue.size - 1) { Icon(Icons.Filled.ArrowDownward, "Down", Modifier.size(20.dp)) }
                }
                if (isHost || t.by?.id == g.session.value.user?.id || j.membersCanSkip) {
                    IconButton(onClick = { g.jam.cmd(j.id, "remove", "index" to (offset + i), "trackId" to t.id) }) { Icon(Icons.Filled.Close, "Remove", Modifier.size(20.dp), tint = palette.muted) }
                }
            }
        }
    }

    if (settings) StartJamDialog(initial = j, onDismiss = { settings = false }) { o ->
        settings = false
        scope.launch { try { g.jam.updateSettings(j, o.name, o.visibility, o.membersCanSkip, o.radio) } catch (e: Exception) { error = e.message } }
    }
    if (picker) {
        val players by g.jplayer.players.collectAsState()
        LaunchedEffect(Unit) { g.jplayer.refresh(fresh = true) }
        ModalBottomSheet(onDismissRequest = { picker = false }, containerColor = palette.bg2) {
            Column(Modifier.navigationBarsPadding()) {
                Text("Play the jam on", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(20.dp))
                for (p in players) MenuItem(Icons.Filled.Speaker, p.label + if (!p.online) " (offline)" else "") {
                    if (p.online) { g.jam.toJPlayer(p.id); picker = false }
                }
                if (players.isEmpty()) Text("No JPlayers found.", color = palette.muted, modifier = Modifier.padding(20.dp))
            }
        }
    }
}

