package cloud.jplay.roam.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cloud.jplay.roam.RoamApp
import cloud.jplay.roam.ui.Actions
import cloud.jplay.roam.ui.components.Empty
import cloud.jplay.roam.ui.components.Nav
import cloud.jplay.roam.ui.components.PrimaryButton
import cloud.jplay.roam.ui.components.SectionTitle
import cloud.jplay.roam.ui.components.SoftButton
import cloud.jplay.roam.ui.components.TrackRow
import cloud.jplay.roam.ui.theme.palette

private fun size(bytes: Long): String = when {
    bytes >= 1_000_000_000 -> String.format(java.util.Locale.US, "%.1f GB", bytes / 1e9)
    bytes >= 1_000_000 -> String.format(java.util.Locale.US, "%.0f MB", bytes / 1e6)
    else -> "${bytes / 1000} kB"
}

/** Songs saved on this phone: they play without the server. */
@Composable
fun DownloadsScreen(nav: Nav) {
    val g = RoamApp.graph
    val items by g.downloads.items.collectAsState()
    val pending by g.downloads.pending.collectAsState()
    val progress by g.downloads.progress.collectAsState()
    val ui by g.player.ui.collectAsState()
    val tracks = items.map { it.track }

    LazyColumn(contentPadding = PaddingValues(bottom = 16.dp)) {
        item {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Downloads", style = MaterialTheme.typography.headlineSmall)
                Text(
                    if (items.isEmpty()) "Nothing saved yet. Use ⋮ on a song, or Download on an album."
                    else "${items.size} song${if (items.size == 1) "" else "s"} · ${size(g.downloads.totalBytes)} on this phone",
                    color = palette.muted,
                )
                if (items.isNotEmpty()) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PrimaryButton("Play", { Actions.play(tracks) }, icon = Icons.Filled.PlayArrow)
                    SoftButton("Shuffle", { Actions.shuffle(tracks) }, icon = Icons.Filled.Shuffle)
                    SoftButton("Remove all", { g.downloads.removeAll() }, icon = Icons.Filled.Delete)
                }
            }
        }
        if (pending.isNotEmpty()) {
            item {
                Row(Modifier.fillMaxWidth().padding(end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    SectionTitle("Downloading (${pending.size})", modifier = Modifier.weight(1f))
                    IconButton(onClick = { g.downloads.cancelPending() }) { Icon(Icons.Filled.Close, "Cancel downloads") }
                }
            }
            items(pending, key = { "p" + it.id }) { t ->
                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
                    Text(t.title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold)
                    Text(t.artist, maxLines = 1, overflow = TextOverflow.Ellipsis, color = palette.muted, style = MaterialTheme.typography.bodySmall)
                    val p = progress[t.id]
                    if (p != null) LinearProgressIndicator(progress = { p }, modifier = Modifier.fillMaxWidth().padding(top = 4.dp), color = palette.accent, trackColor = palette.line)
                }
            }
        }
        if (items.isNotEmpty()) {
            item { SectionTitle("On this phone") }
            items(items.size, key = { "d" + items[it].track.id }) { i ->
                TrackRow(items[i].track, nav, current = ui.current?.id == items[i].track.id, onPlay = { Actions.play(tracks, i) })
            }
        } else if (pending.isEmpty()) {
            item { Empty("No downloads.") }
        }
    }
}
