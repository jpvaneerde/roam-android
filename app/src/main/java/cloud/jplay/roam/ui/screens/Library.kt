@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package cloud.jplay.roam.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Radio
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cloud.jplay.roam.RoamApp
import cloud.jplay.roam.data.SearchResult
import cloud.jplay.roam.data.formatTime
import cloud.jplay.roam.ui.Actions
import cloud.jplay.roam.ui.components.AlbumCard
import cloud.jplay.roam.ui.components.AlbumRow
import cloud.jplay.roam.ui.components.ArtistCard
import cloud.jplay.roam.ui.components.Chip
import cloud.jplay.roam.ui.components.Cover
import cloud.jplay.roam.ui.components.Empty
import cloud.jplay.roam.ui.components.Loading
import cloud.jplay.roam.ui.components.Nav
import cloud.jplay.roam.ui.components.PrimaryButton
import cloud.jplay.roam.ui.components.SectionTitle
import cloud.jplay.roam.ui.components.Show
import cloud.jplay.roam.ui.components.SoftButton
import cloud.jplay.roam.ui.components.TrackRow
import cloud.jplay.roam.ui.components.coverShape
import cloud.jplay.roam.ui.components.load
import cloud.jplay.roam.ui.theme.palette
import kotlinx.coroutines.delay

@Composable
fun AlbumScreen(id: String, nav: Nav) {
    val g = RoamApp.graph
    val s by g.session.state.collectAsState()
    val ui by g.player.ui.collectAsState()
    val data = load(id) { g.library.album(id) }
    data.Show { r ->
        val a = r.album
        val tracks = r.tracks
        val multiDisc = tracks.map { it.disc ?: 1 }.distinct().size > 1
        LazyColumn {
            item {
                Column(Modifier.fillMaxWidth().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Cover(a.thumb, 240.dp, shape = coverShape(s.prefs.coverShape), px = 600)
                    Text(a.title, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(top = 12.dp))
                    Text(
                        a.artist, color = palette.accent2, fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.clickable(enabled = a.artistId != null) { a.artistId?.let(nav.artist) },
                    )
                    val facts = listOfNotNull(
                        a.year?.toString(),
                        "${tracks.size} songs",
                        formatTime(tracks.sumOf { it.duration }),
                        a.label,
                    ).joinToString(" · ")
                    Text(facts, color = palette.muted, style = MaterialTheme.typography.bodySmall)
                    if (a.genres.isNotEmpty()) {
                        FlowRow(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            for (genre in a.genres) Chip(genre, onClick = { nav.browse("albums", "genre=${java.net.URLEncoder.encode(genre, "UTF-8")}") })
                        }
                    }
                    Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        PrimaryButton("Play", { Actions.play(tracks) }, icon = Icons.Filled.PlayArrow)
                        SoftButton("Shuffle", { Actions.shuffle(tracks) }, icon = Icons.Filled.Shuffle)
                        if (s.site.features.mixes) SoftButton("Radio", { Actions.albumRadio(a) }, icon = Icons.Filled.Radio)
                    }
                    if (s.site.streaming.allowDownload || tracks.any { g.downloads.has(it.id) }) {
                        val saved by g.downloads.items.collectAsState()
                        val allSaved = tracks.isNotEmpty() && tracks.all { t -> saved.any { it.track.id == t.id } }
                        Row(Modifier.padding(top = 8.dp)) {
                            if (allSaved) SoftButton("Remove download", { tracks.forEach { g.downloads.remove(it.id) } }, icon = Icons.Filled.Download)
                            else SoftButton("Download", { g.downloads.enqueue(tracks) }, icon = Icons.Filled.Download)
                        }
                    }
                    if (!a.summary.isNullOrBlank()) Text(a.summary, color = palette.muted, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 12.dp), maxLines = 6, overflow = TextOverflow.Ellipsis)
                }
            }
            itemsIndexed(tracks, key = { i, t -> t.id + i }) { i, t ->
                if (multiDisc && (i == 0 || tracks[i - 1].disc != t.disc)) {
                    Text("Disc ${t.disc ?: 1}", color = palette.muted, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 16.dp, top = 12.dp, bottom = 4.dp))
                }
                TrackRow(t, nav, number = t.index ?: (i + 1), current = ui.current?.id == t.id, onPlay = { Actions.play(tracks, i) })
            }
        }
    }
}

@Composable
fun ArtistScreen(id: String, nav: Nav) {
    val g = RoamApp.graph
    val s by g.session.state.collectAsState()
    val data = load(id) { g.library.artist(id) }
    data.Show { r ->
        val a = r.artist
        LazyColumn {
            item {
                Column(Modifier.fillMaxWidth().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Cover(a.thumb, 180.dp, shape = CircleShape, px = 450)
                    Text(a.name, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(top = 12.dp))
                    if (a.genres.isNotEmpty()) {
                        FlowRow(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            for (genre in a.genres) Chip(genre, onClick = { nav.browse("albums", "genre=${java.net.URLEncoder.encode(genre, "UTF-8")}") })
                        }
                    }
                    Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        PrimaryButton("Shuffle", { Actions.playArtist(a) }, icon = Icons.Filled.Shuffle)
                        if (s.site.features.mixes) SoftButton("Radio", { Actions.artistRadio(a) }, icon = Icons.Filled.Radio)
                    }
                    if (!a.summary.isNullOrBlank()) Text(a.summary, color = palette.muted, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 12.dp), maxLines = 8, overflow = TextOverflow.Ellipsis)
                }
            }
            item { SectionTitle("Albums") }
            item {
                val rows = r.albums.chunked(2)
                Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    for (row in rows) Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        for (al in row) AlbumCard(al, 160.dp, s.prefs.coverShape, onClick = { nav.album(al.id) })
                    }
                }
            }
        }
    }
}

@Composable
fun GenresScreen(nav: Nav) {
    val g = RoamApp.graph
    val s by g.session.state.collectAsState()
    val data = load(s.library) { g.library.filters("album") }
    val radios = s.site.features.mixes
    data.Show { o ->
        LazyColumn(contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 16.dp)) {
            item { Text("Genres & more", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(16.dp)) }
            item {
                SectionTitle("Genres")
                if (o.genre.isEmpty()) Empty("Plex has no genres for this library.")
                FlowRow(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (genre in o.genre) Row(verticalAlignment = Alignment.CenterVertically) {
                        Chip(genre, onClick = { nav.browse("albums", "genre=${java.net.URLEncoder.encode(genre, "UTF-8")}") })
                        if (radios) Icon(Icons.Filled.Radio, "$genre radio", tint = palette.accent2, modifier = Modifier.padding(start = 4.dp).size(22.dp).clickable { Actions.genreRadio(genre) })
                    }
                }
            }
            if (o.decade.isNotEmpty()) item {
                SectionTitle("Decades")
                FlowRow(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (d in o.decade) Chip("${d}s", onClick = { nav.browse("albums", "decade=$d") })
                }
            }
            for ((field, title, values) in listOf(Triple("style", "Styles", o.style), Triple("mood", "Moods", o.mood), Triple("label", "Labels", o.label), Triple("country", "Countries", o.country))) {
                if (values.isEmpty()) continue
                item {
                    SectionTitle(title)
                    FlowRow(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        for (v in values.take(120)) Row(verticalAlignment = Alignment.CenterVertically) {
                            Chip(v, onClick = { nav.browse("albums", "$field=${java.net.URLEncoder.encode(v, "UTF-8")}") })
                            if (field == "mood" && radios) Icon(Icons.Filled.Radio, "$v radio", tint = palette.accent2, modifier = Modifier.padding(start = 4.dp).size(22.dp).clickable { Actions.moodRadio(v) })
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun SearchScreen(nav: Nav) {
    val g = RoamApp.graph
    val s by g.session.state.collectAsState()
    var text by remember { mutableStateOf("") }
    var term by remember { mutableStateOf("") }
    LaunchedEffect(text) {
        delay(350)
        term = text.trim()
    }
    val result = produceState<Result<SearchResult>?>(null, term, s.library) {
        value = null
        if (term.length < 2) {
            value = Result.success(SearchResult())
        } else {
            value = try { Result.success(g.library.search(term)) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { Result.failure(e) }
        }
    }.value

    Column {
        OutlinedTextField(
            text, { text = it }, singleLine = true, placeholder = { Text("Artists, albums, songs") },
            leadingIcon = { Icon(Icons.Filled.Search, null) },
            modifier = Modifier.fillMaxWidth().padding(12.dp), shape = androidx.compose.foundation.shape.RoundedCornerShape(12.dp),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions(onSearch = { term = text.trim() }),
        )
        when {
            result == null -> Loading()
            result.isFailure -> cloud.jplay.roam.ui.components.ErrorNotice(result.exceptionOrNull()?.message ?: "Search failed.")
            else -> {
                val r = result.getOrThrow()
                if (term.length >= 2 && r.artists.isEmpty() && r.albums.isEmpty() && r.tracks.isEmpty()) Empty("Nothing found for “$term”.")
                LazyColumn {
                    if (r.artists.isNotEmpty()) item {
                        SectionTitle("Artists")
                        LazyRow(contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            items(r.artists, key = { it.id }) { a -> ArtistCard(a, 100.dp, onClick = { nav.artist(a.id) }) }
                        }
                    }
                    if (r.albums.isNotEmpty()) item {
                        SectionTitle("Albums")
                        AlbumRow(r.albums, s.prefs.coverShape, nav)
                    }
                    if (r.tracks.isNotEmpty()) {
                        item { SectionTitle("Songs") }
                        itemsIndexed(r.tracks, key = { i, t -> t.id + i }) { i, t ->
                            TrackRow(t, nav, showAlbum = true, onPlay = { Actions.play(r.tracks, i) })
                        }
                    }
                }
            }
        }
    }
}

