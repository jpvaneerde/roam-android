@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.ExperimentalFoundationApi::class)

package cloud.jplay.roam.ui.components

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Album
import androidx.compose.material.icons.filled.AddToQueue
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PlaylistAdd
import androidx.compose.material.icons.filled.QueueMusic
import androidx.compose.material.icons.filled.Radio
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import cloud.jplay.roam.RoamApp
import cloud.jplay.roam.data.Album
import cloud.jplay.roam.data.Artist
import cloud.jplay.roam.data.Track
import cloud.jplay.roam.data.formatTime
import cloud.jplay.roam.ui.Actions
import cloud.jplay.roam.ui.theme.palette

/** What a track's menu can open (navigation lives in the root composable). */
class Nav(
    val album: (String) -> Unit,
    val artist: (String) -> Unit,
    val browse: (kind: String, query: String) -> Unit,
    val route: (String) -> Unit,
    val openNowPlaying: () -> Unit,
)

@Composable
fun TrackRow(
    track: Track,
    nav: Nav,
    modifier: Modifier = Modifier,
    number: Int? = null,
    showCover: Boolean = true,
    showAlbum: Boolean = false,
    current: Boolean = false,
    onPlay: () -> Unit,
    extraMenu: List<Pair<String, () -> Unit>> = emptyList(),
) {
    var menu by remember { mutableStateOf(false) }
    Row(
        modifier.fillMaxWidth().combinedClickable(onClick = onPlay, onLongClick = { menu = true }).padding(horizontal = 16.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (number != null) {
            Text(
                number.toString(), color = if (current) palette.accent2 else palette.muted, modifier = Modifier.width(30.dp),
                style = MaterialTheme.typography.bodyMedium,
            )
        } else if (showCover) {
            Cover(track.thumb, 46.dp, px = 128)
            Spacer(Modifier.width(12.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(track.title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold, color = if (current) palette.accent2 else palette.text)
            val sub = buildString {
                if (track.artist.isNotEmpty()) append(track.artist)
                if (showAlbum && track.album.isNotEmpty()) append(" · ").append(track.album)
            }
            if (sub.isNotEmpty()) Text(sub, maxLines = 1, overflow = TextOverflow.Ellipsis, color = palette.muted, style = MaterialTheme.typography.bodySmall)
            track.why?.let { Text(it, maxLines = 1, overflow = TextOverflow.Ellipsis, color = palette.accent2, style = MaterialTheme.typography.labelSmall) }
            track.by?.let { Text("Added by ${it.name}", maxLines = 1, color = palette.muted, style = MaterialTheme.typography.labelSmall) }
        }
        Text(formatTime(track.duration), color = palette.muted, style = MaterialTheme.typography.bodySmall)
        IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, "More", tint = palette.muted) }
    }
    if (menu) TrackMenu(track, nav, onDismiss = { menu = false }, extra = extraMenu)
}

@Composable
fun MenuItem(icon: ImageVector, text: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = palette.muted, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(16.dp))
        Text(text)
    }
}

/** The long-press menu of a song. */
@Composable
fun TrackMenu(track: Track, nav: Nav, onDismiss: () -> Unit, extra: List<Pair<String, () -> Unit>> = emptyList()) {
    val g = RoamApp.graph
    val inJam = g.live.myJam != null
    val canRadio = g.session.value.site.features.mixes
    val saved by g.downloads.items.collectAsState()
    val onPhone = saved.any { it.track.id == track.id }
    val canDownload = g.session.value.site.streaming.allowDownload || onPhone
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = palette.bg2) {
        Column(Modifier.navigationBarsPadding()) {
            Row(Modifier.padding(horizontal = 20.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Cover(track.thumb, 48.dp, px = 128)
                Spacer(Modifier.width(12.dp))
                Column {
                    Text(track.title, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(track.artist, color = palette.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            HorizontalDivider(color = palette.line)
            MenuItem(Icons.Filled.PlayArrow, "Play") { onDismiss(); Actions.play(listOf(track)) }
            MenuItem(Icons.Filled.SkipNext, if (inJam) "Play next in jam" else "Play next") { onDismiss(); Actions.playNext(listOf(track)) }
            MenuItem(Icons.Filled.AddToQueue, if (inJam) "Add to jam" else "Add to queue") { onDismiss(); Actions.addToQueue(listOf(track)) }
            if (canRadio) MenuItem(Icons.Filled.Radio, "Start radio") { onDismiss(); Actions.trackRadio(track) }
            if (canDownload) MenuItem(Icons.Filled.Download, if (onPhone) "Remove download" else "Download") {
                onDismiss()
                if (onPhone) g.downloads.remove(track.id) else g.downloads.enqueue(listOf(track))
            }
            track.albumId?.let { id -> MenuItem(Icons.Filled.Album, "Go to album") { onDismiss(); nav.album(id) } }
            track.artistId?.let { id -> MenuItem(Icons.Filled.Person, "Go to artist") { onDismiss(); nav.artist(id) } }
            for ((label, action) in extra) MenuItem(Icons.Filled.QueueMusic, label) { onDismiss(); action() }
        }
    }
}

/** Album in a grid or a row. */
@Composable
fun AlbumCard(album: Album, size: Dp, shape: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Column(modifier.width(size).clickable(onClick = onClick)) {
        Cover(album.thumb, size, shape = coverShape(shape))
        Text(album.title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 6.dp))
        Text(
            listOfNotNull(album.artist.takeIf { it.isNotEmpty() }, album.year?.toString()).joinToString(" · "),
            maxLines = 1, overflow = TextOverflow.Ellipsis, color = palette.muted, style = MaterialTheme.typography.bodySmall,
        )
    }
}

@Composable
fun ArtistCard(artist: Artist, size: Dp, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Column(modifier.width(size).clickable(onClick = onClick), horizontalAlignment = Alignment.CenterHorizontally) {
        Cover(artist.thumb, size, shape = CircleShape)
        Text(artist.name, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 6.dp))
    }
}

@Composable
fun AlbumRow(albums: List<Album>, shape: String, nav: Nav) {
    LazyRow(contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        items(albums, key = { it.id }) { a -> AlbumCard(a, 140.dp, shape, onClick = { nav.album(a.id) }) }
    }
}

@Composable
fun Chip(text: String, selected: Boolean = false, onClick: (() -> Unit)? = null, modifier: Modifier = Modifier) {
    val bg = if (selected) palette.accent else palette.card
    val fg = if (selected) palette.accentInk else palette.text
    Box(
        modifier.clip(RoundedCornerShape(50)).background(bg).let { if (onClick != null) it.clickable(onClick = onClick) else it }
            .padding(horizontal = 14.dp, vertical = 8.dp),
    ) { Text(text, color = fg, style = MaterialTheme.typography.labelLarge, maxLines = 1) }
}

