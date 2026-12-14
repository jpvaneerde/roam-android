@file:OptIn(
    androidx.compose.foundation.layout.ExperimentalLayoutApi::class,
    androidx.compose.material3.ExperimentalMaterial3Api::class,
)

package cloud.jplay.roam.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.Sort
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.text.KeyboardOptions
import cloud.jplay.roam.RoamApp
import cloud.jplay.roam.data.Album
import cloud.jplay.roam.data.Artist
import cloud.jplay.roam.data.BrowseQuery
import cloud.jplay.roam.data.Page
import cloud.jplay.roam.data.Track
import cloud.jplay.roam.data.qs
import cloud.jplay.roam.ui.Actions
import cloud.jplay.roam.ui.components.AlbumCard
import cloud.jplay.roam.ui.components.ArtistCard
import cloud.jplay.roam.ui.components.Chip
import cloud.jplay.roam.ui.components.Empty
import cloud.jplay.roam.ui.components.ErrorNotice
import cloud.jplay.roam.ui.components.Loading
import cloud.jplay.roam.ui.components.Nav
import cloud.jplay.roam.ui.components.PrimaryButton
import cloud.jplay.roam.ui.components.SoftButton
import cloud.jplay.roam.ui.components.TrackRow
import cloud.jplay.roam.ui.theme.palette
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** Loads a long list a page at a time (infinite scrolling). */
class Pager<T>(private val scope: CoroutineScope, private val fetch: suspend (Int) -> Page<T>) {
    val items = mutableStateListOf<T>()
    var total by mutableIntStateOf(-1)
        private set
    var loading by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set

    val done get() = total >= 0 && items.size >= total

    fun loadMore() {
        if (loading || done) return
        loading = true
        error = null
        scope.launch {
            try {
                val p = fetch(items.size)
                items.addAll(p.items)
                total = if (p.items.isEmpty()) items.size else p.total
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                error = e.message
            } finally {
                loading = false
            }
        }
    }
}

private val SORTS = mapOf(
    "albums" to listOf("added" to "Date added", "title" to "Title", "artist" to "Artist", "year" to "Year", "released" to "Release date", "plays" to "Most played", "lastPlayed" to "Last played", "rating" to "Rating", "random" to "Random"),
    "artists" to listOf("name" to "Name", "added" to "Date added", "plays" to "Most played", "lastPlayed" to "Last played", "rating" to "Rating", "random" to "Random"),
    "songs" to listOf("title" to "Title", "artist" to "Artist", "album" to "Album", "year" to "Year", "added" to "Date added", "plays" to "Most played", "lastPlayed" to "Last played", "rating" to "Rating", "duration" to "Length", "random" to "Random"),
)
private val DESC_BY_DEFAULT = setOf("added", "year", "released", "plays", "lastPlayed", "rating", "duration")

private val LIST_FIELDS = listOf("genre" to "Genres", "style" to "Styles", "mood" to "Moods", "label" to "Labels", "country" to "Countries", "decade" to "Decades")

private fun parseQs(q: String): Map<String, String> =
    q.split('&').filter { it.contains('=') }.associate {
        val (k, v) = it.split('=', limit = 2)
        java.net.URLDecoder.decode(k, "UTF-8") to java.net.URLDecoder.decode(v, "UTF-8")
    }

@Composable
fun BrowseScreen(kind: String, initialQs: String, nav: Nav) {
    val g = RoamApp.graph
    val s by g.session.state.collectAsState()
    val scope = rememberCoroutineScope()
    val sorts = SORTS[kind] ?: SORTS.getValue("albums")
    val defaultSort = when (kind) { "albums" -> s.prefs.albumSort.ifEmpty { "added" }; "artists" -> "name"; else -> "title" }

    val params = remember(kind, initialQs) { mutableStateMapOf<String, String>().apply { putAll(parseQs(initialQs).filterKeys { it != "sort" && it != "dir" }) } }
    var sort by remember(kind, initialQs) { mutableStateOf(parseQs(initialQs)["sort"] ?: defaultSort) }
    var dir by remember(kind, initialQs) { mutableStateOf(parseQs(initialQs)["dir"]) }
    var showFilters by remember { mutableStateOf(false) }
    var showSave by remember { mutableStateOf(false) }
    var sortMenu by remember { mutableStateOf(false) }
    var text by remember(kind, initialQs) { mutableStateOf(params["q"] ?: "") }

    // Typing in the search box filters after a short pause.
    LaunchedEffect(text) {
        delay(400)
        if (text.isBlank()) params.remove("q") else params["q"] = text.trim()
    }

    val key = "$kind|${s.library}|$sort|$dir|" + params.entries.sortedBy { it.key }.joinToString("&") { "${it.key}=${it.value}" }
    val pager: Pager<Any> = remember(key) {
        val q = BrowseQuery(sort, dir, params.toMap())
        @Suppress("UNCHECKED_CAST")
        Pager<Any>(scope) { start ->
            when (kind) {
                "artists" -> g.library.artists(start, 60, q) as Page<Any>
                "songs" -> g.library.tracks(start, 60, q) as Page<Any>
                else -> g.library.albums(start, 60, q) as Page<Any>
            }
        }
    }
    LaunchedEffect(pager) { pager.loadMore() }

    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                text, { text = it }, singleLine = true, placeholder = { Text("Search ${kind}") }, modifier = Modifier.weight(1f),
                shape = androidx.compose.foundation.shape.RoundedCornerShape(12.dp),
            )
            Box {
                IconButton(onClick = { sortMenu = true }) { Icon(Icons.Filled.Sort, "Sort") }
                DropdownMenu(expanded = sortMenu, onDismissRequest = { sortMenu = false }) {
                    for ((id, label) in sorts) DropdownMenuItem(
                        text = { Text(label, color = if (id == sort) palette.accent2 else palette.text) },
                        onClick = { sort = id; dir = null; sortMenu = false },
                    )
                }
            }
            val desc = dir == "desc" || (dir == null && sort in DESC_BY_DEFAULT)
            IconButton(onClick = { dir = if (desc) "asc" else "desc" }) {
                Icon(if (desc) Icons.Filled.ArrowDownward else Icons.Filled.ArrowUpward, if (desc) "Descending" else "Ascending")
            }
            IconButton(onClick = { showFilters = true }) { Icon(Icons.Filled.FilterList, "Filters", tint = if (params.keys.any { it != "q" }) palette.accent2 else palette.text) }
            IconButton(onClick = { showSave = true }) { Icon(Icons.Filled.Bookmark, "Save this view") }
        }

        val active = params.entries.filter { it.key != "q" }
        if (active.isNotEmpty()) {
            FlowRow(Modifier.padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                for ((k, v) in active) Chip("${filterLabel(k)}: ${filterValue(k, v)}  ✕", selected = true, onClick = { params.remove(k) })
            }
        }

        when (kind) {
            "songs" -> SongList(pager, nav)
            "artists" -> ArtistGrid(pager, nav)
            else -> AlbumGrid(pager, nav, s.prefs.gridSize, s.prefs.coverShape)
        }
    }

    if (showFilters) FilterSheet(kind, params, onDismiss = { showFilters = false })
    if (showSave) SaveViewDialog(kind, sort, dir, params.toMap(), onDismiss = { showSave = false })
}

private fun filterLabel(k: String) = when (k) {
    "artist" -> "Artist"; "album" -> "Album"; "genre" -> "Genre"; "style" -> "Style"; "mood" -> "Mood"; "label" -> "Label"
    "country" -> "Country"; "decade" -> "Decade"; "yearFrom" -> "From"; "yearTo" -> "To"; "played" -> "Played"
    "rating" -> "Rating"; "addedDays" -> "Added"; else -> k
}

private fun filterValue(k: String, v: String) = when (k) {
    "decade" -> v.split(',').joinToString(", ") { "${it}s" }
    "played" -> if (v == "unplayed") "never" else "yes"
    "rating" -> "$v★+"
    "addedDays" -> "last $v days"
    else -> v.replace(",", ", ")
}

@Composable
private fun <T> EndOfList(pager: Pager<T>, lastVisible: () -> Int) {
    LaunchedEffect(pager) {
        snapshotFlow { lastVisible() }.collect { last -> if (last >= pager.items.size - 12) pager.loadMore() }
    }
}

@Composable
private fun AlbumGrid(pager: Pager<Any>, nav: Nav, gridSize: String, shape: String) {
    val state = rememberLazyGridState()
    val min = when (gridSize) { "s" -> 100.dp; "l" -> 180.dp; else -> 140.dp }
    EndOfList(pager) { state.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0 }
    LazyVerticalGrid(
        GridCells.Adaptive(min), state = state, contentPadding = PaddingValues(12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        items(pager.items.size, key = { (pager.items[it] as? Album)?.id ?: it }) { i ->
            val a = pager.items[i] as? Album ?: return@items
            AlbumCard(a, min, shape, onClick = { nav.album(a.id) }, modifier = Modifier.fillMaxWidth())
        }
        footer(pager)
    }
}

@Composable
private fun ArtistGrid(pager: Pager<Any>, nav: Nav) {
    val state = rememberLazyGridState()
    EndOfList(pager) { state.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0 }
    LazyVerticalGrid(
        GridCells.Adaptive(110.dp), state = state, contentPadding = PaddingValues(12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        items(pager.items.size, key = { (pager.items[it] as? Artist)?.id ?: it }) { i ->
            val a = pager.items[i] as? Artist ?: return@items
            ArtistCard(a, 110.dp, onClick = { nav.artist(a.id) })
        }
        footer(pager)
    }
}

private fun androidx.compose.foundation.lazy.grid.LazyGridScope.footer(pager: Pager<Any>) {
    item(span = { GridItemSpan(maxLineSpan) }) {
        when {
            pager.error != null -> ErrorNotice(pager.error ?: "", onRetry = { pager.loadMore() })
            pager.loading -> Loading()
            pager.total == 0 -> Empty("Nothing found. Try other filters.")
        }
    }
}

@Composable
private fun SongList(pager: Pager<Any>, nav: Nav) {
    val state = rememberLazyListState()
    EndOfList(pager) { state.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0 }
    LazyColumn(state = state) {
        itemsIndexed(pager.items, key = { i, t -> ((t as? Track)?.id ?: "") + i }) { i, t ->
            val track = t as? Track ?: return@itemsIndexed
            TrackRow(track, nav, showAlbum = true, onPlay = { Actions.play(pager.items.filterIsInstance<Track>(), i) })
        }
        item {
            when {
                pager.error != null -> ErrorNotice(pager.error ?: "", onRetry = { pager.loadMore() })
                pager.loading -> Loading()
                pager.total == 0 -> Empty("Nothing found. Try other filters.")
            }
        }
    }
}

@Composable
private fun SaveViewDialog(kind: String, sort: String, dir: String?, params: Map<String, String>, onDismiss: () -> Unit) {
    val g = RoamApp.graph
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Save this view") },
        text = {
            Column {
                Text("It shows up on your home page.", color = palette.muted)
                OutlinedTextField(name, { name = it.take(40) }, label = { Text("Name") }, singleLine = true)
            }
        },
        confirmButton = {
            TextButton(enabled = name.isNotBlank(), onClick = {
                val q = qs(buildMap { put("sort", sort); dir?.let { put("dir", it) }; putAll(params) })
                val path = "/$kind$q"
                val existing = g.session.value.prefs.savedViews.filter { it.name != name.trim() }
                scope.launch {
                    try {
                        g.session.updatePrefs(buildJsonObject {
                            put("savedViews", buildJsonArray {
                                for (v in existing) add(buildJsonObject { put("name", v.name); put("path", v.path) })
                                add(buildJsonObject { put("name", name.trim()); put("path", path) })
                            })
                        })
                        g.player.say("Saved “${name.trim()}” on your home page")
                    } catch (e: Exception) {
                        g.player.say(e.message ?: "Couldn't save.")
                    }
                }
                onDismiss()
            }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** Pick filters: any of several genres, styles, moods..., years, played, rating, recently added. */
@Composable
private fun FilterSheet(kind: String, params: MutableMap<String, String>, onDismiss: () -> Unit) {
    val g = RoamApp.graph
    val s by g.session.state.collectAsState()
    val opts = cloud.jplay.roam.ui.components.load(kind, s.library) { g.library.filters(if (kind == "songs") "track" else kind.removeSuffix("s")) }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = palette.bg2) {
        Column(Modifier.verticalScroll(rememberScrollState()).navigationBarsPadding().padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Filters", style = MaterialTheme.typography.titleLarge)
            if (kind != "artists") {
                OutlinedTextField(params["artist"] ?: "", { if (it.isBlank()) params.remove("artist") else params["artist"] = it }, label = { Text("Artist contains") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            }
            if (kind == "songs") {
                OutlinedTextField(params["album"] ?: "", { if (it.isBlank()) params.remove("album") else params["album"] = it }, label = { Text("Album contains") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            }
            val o = opts.result?.getOrNull()
            if (opts.result == null) Loading()
            if (o != null) {
                for ((field, title) in LIST_FIELDS) {
                    if (field == "label" && kind != "albums") continue
                    val values: List<String> = when (field) {
                        "genre" -> o.genre; "style" -> o.style; "mood" -> o.mood; "label" -> o.label; "country" -> o.country
                        else -> o.decade.map { it.toString() }
                    }
                    if (values.isEmpty()) continue
                    val picked = params[field]?.split(',')?.filter { it.isNotEmpty() }.orEmpty()
                    Text(title, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        for (v in values.take(150)) Chip(if (field == "decade") "${v}s" else v, selected = v in picked, onClick = {
                            val next = if (v in picked) picked - v else picked + v
                            if (next.isEmpty()) params.remove(field) else params[field] = next.joinToString(",")
                        })
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(params["yearFrom"] ?: "", { if (it.isBlank()) params.remove("yearFrom") else params["yearFrom"] = it.filter(Char::isDigit).take(4) }, label = { Text("Year from") }, singleLine = true, modifier = Modifier.weight(1f), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                OutlinedTextField(params["yearTo"] ?: "", { if (it.isBlank()) params.remove("yearTo") else params["yearTo"] = it.filter(Char::isDigit).take(4) }, label = { Text("to") }, singleLine = true, modifier = Modifier.weight(1f), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
            }
            Text("Played", fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Chip("Any", selected = params["played"] == null, onClick = { params.remove("played") })
                Chip("Played", selected = params["played"] == "played", onClick = { params["played"] = "played" })
                Chip("Never played", selected = params["played"] == "unplayed", onClick = { params["played"] = "unplayed" })
            }
            Text("Rating", fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Chip("Any", selected = params["rating"] == null, onClick = { params.remove("rating") })
                for (r in 1..5) Chip("$r★+", selected = params["rating"] == r.toString(), onClick = { params["rating"] = r.toString() })
            }
            Text("Added", fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Chip("Any time", selected = params["addedDays"] == null, onClick = { params.remove("addedDays") })
                for ((d, label) in listOf("7" to "Week", "30" to "Month", "90" to "3 months", "365" to "Year")) Chip(label, selected = params["addedDays"] == d, onClick = { params["addedDays"] = d })
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SoftButton("Clear all", onClick = { val q = params["q"]; params.clear(); q?.let { params["q"] = it } })
                PrimaryButton("Done", onClick = onDismiss)
            }
        }
    }
}

