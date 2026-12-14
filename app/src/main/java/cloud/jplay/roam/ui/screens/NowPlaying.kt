@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package cloud.jplay.roam.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddToQueue
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.Cast
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Lyrics
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.QueueMusic
import androidx.compose.material.icons.filled.Radio
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.RepeatOne
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Speaker
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cloud.jplay.roam.RoamApp
import cloud.jplay.roam.data.formatTime
import cloud.jplay.roam.player.Repeat
import cloud.jplay.roam.ui.Actions
import cloud.jplay.roam.ui.components.Chip
import cloud.jplay.roam.ui.components.Cover
import cloud.jplay.roam.ui.components.Loading
import cloud.jplay.roam.ui.components.MenuItem
import cloud.jplay.roam.ui.components.Nav
import cloud.jplay.roam.ui.components.Record
import cloud.jplay.roam.ui.components.SoftButton
import cloud.jplay.roam.ui.components.coverShape
import cloud.jplay.roam.ui.components.load
import cloud.jplay.roam.ui.theme.palette
import coil.compose.AsyncImage
import kotlinx.coroutines.launch

@Composable
fun NowPlayingScreen(nav: Nav, onClose: () -> Unit) {
    val g = RoamApp.graph
    val ui by g.player.ui.collectAsState()
    val s by g.session.state.collectAsState()
    val t = ui.current
    var showQueue by remember { mutableStateOf(false) }
    var showPlayOn by remember { mutableStateOf(false) }
    var showSleep by remember { mutableStateOf(false) }
    var showLyrics by remember(t?.id) { mutableStateOf(s.prefs.lyricsOpen && s.site.features.lyrics) }
    var drag by remember { mutableStateOf<Float?>(null) }
    val turntable = s.prefs.nowPlaying == "turntable" && s.site.features.turntable

    Box(Modifier.fillMaxSize().background(palette.bg)) {
        if (s.prefs.backdrop && t?.thumb != null) {
            AsyncImage(
                model = g.api.art(t.thumb, 300), contentDescription = null, contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize().alpha(0.22f),
            )
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(palette.bg.copy(alpha = 0.2f), palette.bg))))
        }
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onClose) { Icon(Icons.Filled.ExpandMore, "Close", Modifier.size(30.dp)) }
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        ui.remoteName?.let { "Playing on $it" } ?: ui.radio?.let { "${it.label} radio" } ?: "Now playing",
                        color = if (ui.remoteName != null || ui.radio != null) palette.accent2 else palette.muted, style = MaterialTheme.typography.labelLarge,
                    )
                }
                IconButton(onClick = { showQueue = true }) { Icon(Icons.Filled.QueueMusic, "Queue") }
            }

            if (t == null) {
                Box(Modifier.fillMaxWidth().height(300.dp), contentAlignment = Alignment.Center) { Text("Nothing playing", color = palette.muted) }
                return@Column
            }

            Box(Modifier.fillMaxWidth().padding(vertical = 12.dp), contentAlignment = Alignment.Center) {
                if (turntable) Record(t.thumb, ui.playing, 280.dp)
                else Cover(t.thumb, 280.dp, shape = coverShape(s.prefs.coverShape), px = 900)
            }

            Text(
                t.title, style = MaterialTheme.typography.headlineSmall, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().clickable(enabled = t.albumId != null) { t.albumId?.let { onClose(); nav.album(it) } },
            )
            Text(
                t.artist, color = palette.accent2, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.fillMaxWidth().clickable(enabled = t.artistId != null) { t.artistId?.let { onClose(); nav.artist(it) } },
            )
            Text(t.album, color = palette.muted, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center, style = MaterialTheme.typography.bodySmall, modifier = Modifier.fillMaxWidth())

            // Seek bar
            val dur = t.duration.coerceAtLeast(1.0).toFloat()
            val pos = (drag ?: ui.positionMs.toFloat()).coerceIn(0f, dur)
            Slider(
                value = pos, onValueChange = { drag = it },
                onValueChangeFinished = { drag?.let { g.player.seek(it.toLong()) }; drag = null },
                valueRange = 0f..dur,
                colors = SliderDefaults.colors(thumbColor = palette.accent, activeTrackColor = palette.accent, inactiveTrackColor = palette.line),
            )
            Row(Modifier.fillMaxWidth()) {
                Text(formatTime(pos.toDouble()), color = palette.muted, style = MaterialTheme.typography.bodySmall)
                Spacer(Modifier.weight(1f))
                Text(formatTime(t.duration), color = palette.muted, style = MaterialTheme.typography.bodySmall)
            }

            // Transport
            Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { g.player.toggleShuffle() }) { Icon(Icons.Filled.Shuffle, "Shuffle", tint = if (ui.shuffle) palette.accent2 else palette.muted) }
                IconButton(onClick = { g.player.previous() }) { Icon(Icons.Filled.SkipPrevious, "Previous", Modifier.size(34.dp)) }
                Box(
                    Modifier.size(68.dp).clip(CircleShape).background(palette.accent).clickable { g.player.toggle() },
                    contentAlignment = Alignment.Center,
                ) {
                    if (ui.buffering && ui.playing) CircularProgressIndicator(color = palette.accentInk, strokeWidth = 3.dp, modifier = Modifier.size(34.dp))
                    else Icon(if (ui.playing) Icons.Filled.Pause else Icons.Filled.PlayArrow, if (ui.playing) "Pause" else "Play", tint = palette.accentInk, modifier = Modifier.size(38.dp))
                }
                IconButton(onClick = { g.player.next() }) { Icon(Icons.Filled.SkipNext, "Next", Modifier.size(34.dp)) }
                IconButton(onClick = { g.player.cycleRepeat() }) {
                    Icon(if (ui.repeat == Repeat.One) Icons.Filled.RepeatOne else Icons.Filled.Repeat, "Repeat", tint = if (ui.repeat != Repeat.Off) palette.accent2 else palette.muted)
                }
            }

            if (ui.remoteName != null) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.VolumeUp, null, tint = palette.muted)
                    Slider(
                        value = ui.volume, onValueChange = { g.player.setVolume(it) }, modifier = Modifier.weight(1f),
                        colors = SliderDefaults.colors(thumbColor = palette.accent, activeTrackColor = palette.accent, inactiveTrackColor = palette.line),
                    )
                }
            }

            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                if (s.site.features.lyrics) IconButton(onClick = { showLyrics = !showLyrics }) { Icon(Icons.Filled.Lyrics, "Lyrics", tint = if (showLyrics) palette.accent2 else palette.muted) }
                if (s.site.features.cast || (s.site.jplayer.on && (s.site.jplayer.who == "everyone" || s.user?.isAdmin == true))) {
                    IconButton(onClick = { showPlayOn = true }) { Icon(Icons.Filled.Speaker, "Play on", tint = if (ui.remoteName != null) palette.accent2 else palette.muted) }
                }
                IconButton(onClick = { showSleep = true }) {
                    Icon(Icons.Filled.Bedtime, "Sleep timer", tint = if (ui.sleepMinutesLeft != null || ui.sleepAtSongEnd) palette.accent2 else palette.muted)
                }
                if (ui.radio != null) IconButton(onClick = { g.player.stopRadio() }) { Icon(Icons.Filled.Radio, "Stop radio", tint = palette.accent2) }
                else if (s.site.features.mixes) IconButton(onClick = { Actions.trackRadio(t) }) { Icon(Icons.Filled.Radio, "Start radio", tint = palette.muted) }
            }
            ui.sleepMinutesLeft?.let { Text("Sleep in $it min", color = palette.accent2, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth(), style = MaterialTheme.typography.bodySmall) }
            if (ui.sleepAtSongEnd) Text("Pauses at the end of this song", color = palette.accent2, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth(), style = MaterialTheme.typography.bodySmall)

            if (showLyrics) LyricsPanel(t.id, ui.positionMs, s.prefs.lyricsSize) { g.player.seek(it) }
            Spacer(Modifier.height(24.dp))
        }
    }

    if (showQueue) QueueSheet(onDismiss = { showQueue = false })
    if (showPlayOn) PlayOnSheet(onDismiss = { showPlayOn = false })
    if (showSleep) SleepSheet(onDismiss = { showSleep = false })
}

@Composable
fun LyricsPanel(trackId: String, positionMs: Long, size: String, onSeek: (Long) -> Unit) {
    val g = RoamApp.graph
    val data = load(trackId) { g.library.lyrics(trackId) }
    val fontSize = when (size) { "s" -> 15.sp; "l" -> 24.sp; else -> 19.sp }
    val r = data.result
    Column(Modifier.fillMaxWidth().padding(top = 8.dp)) {
        when {
            r == null -> Loading()
            r.isFailure -> Text("Couldn't load lyrics.", color = palette.muted)
            else -> {
                val l = r.getOrNull()
                if (l == null || (l.lines.isNullOrEmpty() && l.text.isBlank())) {
                    Text("No lyrics for this song.", color = palette.muted, modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center)
                } else if (!l.lines.isNullOrEmpty()) {
                    val lines = l.lines ?: emptyList()
                    val active = lines.indexOfLast { it.t <= positionMs + 250 }.coerceAtLeast(-1)
                    val state = rememberLazyListState()
                    LaunchedEffect(active) { if (active >= 0) state.animateScrollToItem(maxOf(0, active - 2)) }
                    LazyColumn(state = state, modifier = Modifier.fillMaxWidth().height(320.dp)) {
                        itemsIndexed(lines) { i, line ->
                            Text(
                                line.text.ifBlank { "♪" }, fontSize = fontSize, fontWeight = FontWeight.Bold,
                                color = if (i == active) palette.text else palette.muted.copy(alpha = 0.7f),
                                modifier = Modifier.fillMaxWidth().clickable { onSeek(line.t.toLong()) }.padding(vertical = 6.dp),
                                textAlign = TextAlign.Center,
                            )
                        }
                    }
                } else {
                    Text(l.text, fontSize = fontSize, color = palette.text, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().height(320.dp).verticalScroll(rememberScrollState()))
                }
            }
        }
    }
}

@Composable
private fun QueueSheet(onDismiss: () -> Unit) {
    val g = RoamApp.graph
    val ui by g.player.ui.collectAsState()
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = palette.bg2) {
        Column(Modifier.navigationBarsPadding()) {
            Row(Modifier.padding(horizontal = 20.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Queue (${ui.queue.size})", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                Chip("Clear", onClick = { g.player.clearQueue(); onDismiss() })
            }
            val state = rememberLazyListState(initialFirstVisibleItemIndex = maxOf(0, ui.index - 1))
            LazyColumn(state = state, modifier = Modifier.height(480.dp)) {
                itemsIndexed(ui.queue, key = { i, t -> t.id + "#" + i }) { i, t ->
                    val current = i == ui.index
                    Row(
                        Modifier.fillMaxWidth().clickable { g.player.jumpTo(i) }.background(if (current) palette.accent.copy(alpha = 0.12f) else palette.bg2).padding(horizontal = 16.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Cover(t.thumb, 40.dp, px = 128)
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(t.title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold, color = if (current) palette.accent2 else palette.text)
                            Text(t.artist, maxLines = 1, overflow = TextOverflow.Ellipsis, color = palette.muted, style = MaterialTheme.typography.bodySmall)
                        }
                        if (!current) {
                            IconButton(onClick = { g.player.move(i, i - 1) }, enabled = i > 0) { Icon(Icons.Filled.ArrowUpward, "Move up", Modifier.size(20.dp), tint = palette.muted) }
                            IconButton(onClick = { g.player.move(i, i + 1) }, enabled = i < ui.queue.size - 1) { Icon(Icons.Filled.ArrowDownward, "Move down", Modifier.size(20.dp), tint = palette.muted) }
                            IconButton(onClick = { g.player.removeAt(i) }) { Icon(Icons.Filled.Close, "Remove", Modifier.size(20.dp), tint = palette.muted) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SleepSheet(onDismiss: () -> Unit) {
    val g = RoamApp.graph
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = palette.bg2) {
        Column(Modifier.navigationBarsPadding()) {
            Text("Sleep timer", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
            for (m in listOf(15, 30, 45, 60, 90)) MenuItem(Icons.Filled.Bedtime, "$m minutes") { g.player.setSleepTimer(m); onDismiss() }
            MenuItem(Icons.Filled.Bedtime, "End of this song") { g.player.setSleepTimer(null, atSongEnd = true); onDismiss() }
            MenuItem(Icons.Filled.Close, "Off") { g.player.setSleepTimer(null); onDismiss() }
        }
    }
}

@Composable
private fun PlayOnSheet(onDismiss: () -> Unit) {
    val g = RoamApp.graph
    val players by g.jplayer.players.collectAsState()
    val active by g.jplayer.active.collectAsState()
    val error by g.jplayer.error.collectAsState()
    val scope = rememberCoroutineScope()
    val castOn = g.session.value.site.features.cast
    val jpOn = g.session.value.site.jplayer.on && (g.session.value.site.jplayer.who == "everyone" || g.session.value.user?.isAdmin == true)
    val castSupported by g.cast.supported.collectAsState()
    val castDevices by g.cast.devices.collectAsState()
    val castActive by g.cast.active.collectAsState()
    LaunchedEffect(Unit) { if (jpOn) g.jplayer.refresh(fresh = true) }
    DisposableEffect(castOn) {
        if (castOn) g.cast.startDiscovery()
        onDispose { if (castOn) g.cast.stopDiscovery() }
    }
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = palette.bg2) {
        Column(Modifier.navigationBarsPadding().verticalScroll(rememberScrollState())) {
            Row(Modifier.padding(horizontal = 20.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Play on", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                IconButton(onClick = { scope.launch { g.jplayer.refresh(fresh = true) } }) { Icon(Icons.Filled.Refresh, "Refresh") }
            }
            MenuItem(Icons.Filled.Speaker, "This phone" + if (active == null && castActive == null) "  ✓" else "") {
                g.jplayer.disconnect(pauseThere = true)
                g.cast.stop()
                onDismiss()
            }
            HorizontalDivider(color = palette.line)
            error?.let { Text(it, color = palette.danger, modifier = Modifier.padding(20.dp)) }
            for (p in if (jpOn) players else emptyList()) {
                MenuItem(Icons.Filled.Speaker, buildString {
                    append(p.label)
                    if (!p.online) append(" (offline)")
                    else if (p.title != null) append(" · ").append(if (p.playing) "playing " else "").append(p.title)
                    if (active?.id == p.id) append("  ✓")
                }) {
                    if (p.online) {
                        g.jplayer.connect(p)
                        onDismiss()
                    }
                }
            }
            if (jpOn && players.isEmpty() && error == null) Text("No JPlayers found.", color = palette.muted, modifier = Modifier.padding(20.dp))
            if (castOn && castSupported) {
                HorizontalDivider(color = palette.line)
                Text("Cast", color = palette.muted, modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
                for (d in castDevices) MenuItem(Icons.Filled.Cast, d.name + if (castActive != null && castActive == d.name) "  ✓" else "") {
                    g.cast.connect(d)
                    onDismiss()
                }
                if (castDevices.isEmpty()) Text("Looking for Chromecasts and Google speakers on your Wi-Fi…", color = palette.muted, modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
            }
            Spacer(Modifier.height(12.dp))
        }
    }
}

