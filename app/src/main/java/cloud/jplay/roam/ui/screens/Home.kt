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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.filled.Shuffle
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
import cloud.jplay.roam.data.LivePerson
import cloud.jplay.roam.data.PRESETS
import cloud.jplay.roam.ui.Actions
import cloud.jplay.roam.ui.components.AlbumRow
import cloud.jplay.roam.ui.components.Chip
import cloud.jplay.roam.ui.components.Cover
import cloud.jplay.roam.ui.components.Nav
import cloud.jplay.roam.ui.components.PrimaryButton
import cloud.jplay.roam.ui.components.SectionTitle
import cloud.jplay.roam.ui.components.SoftButton
import cloud.jplay.roam.ui.components.Show
import cloud.jplay.roam.ui.components.load
import cloud.jplay.roam.ui.theme.palette
import java.time.LocalTime
import kotlinx.coroutines.launch

@Composable
fun HomeScreen(nav: Nav) {
    val g = RoamApp.graph
    val s by g.session.state.collectAsState()
    val live by g.live.state.collectAsState()
    val home = load(s.library) { g.library.home() }
    val genres = load(s.library) { if (s.site.features.genres) g.library.filters("album").genre else emptyList() }
    val mixes = load(s.site.features.mixes) { if (s.site.features.mixes) g.library.mixes() else emptyList() }
    val hour = LocalTime.now().hour
    val greeting = when { hour < 6 -> "Late night listening"; hour < 12 -> "Good morning"; hour < 18 -> "Good afternoon"; else -> "Good evening" }

    Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 16.dp)) {
        Text("$greeting, ${s.user?.name?.substringBefore(' ').orEmpty()}", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(16.dp))
        Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PrimaryButton("Shuffle everything", { Actions.shuffleLibrary() }, icon = Icons.Filled.Shuffle)
            if (s.site.social.enabled) {
                val mine = live.jams.firstOrNull { it.role != "none" }
                SoftButton(mine?.name ?: "Start a jam", { nav.route("jam") }, icon = Icons.Filled.Group)
            }
        }

        if (s.prefs.savedViews.isNotEmpty()) {
            FlowRow(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                for (v in s.prefs.savedViews) Chip("★ ${v.name}", onClick = { openSavedView(v.path, nav) })
            }
        }

        if (s.site.social.enabled && live.people.isNotEmpty()) PeopleShelf(live.people, nav)

        home.Show { h ->
            if (h.recentlyPlayed.isNotEmpty()) {
                SectionTitle("Recently played")
                AlbumRow(h.recentlyPlayed, s.prefs.coverShape, nav)
            }
            if (s.site.features.mixes) {
                SectionTitle("Mixes", action = "All mixes", onAction = { nav.route("mixes") })
                LazyRow(contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(PRESETS, key = { it.id }) { p ->
                        MixTile(p.name, p.blurb, emptyList()) { Actions.radio(p.name, p.rules) }
                    }
                    val saved = mixes.result?.getOrNull().orEmpty()
                    items(saved, key = { it.id }) { m ->
                        MixTile(m.name, "Saved mix", m.covers) {
                            g.scope.launchPlay { g.library.generateSaved(m.id).tracks }
                        }
                    }
                }
            }
            val gs = genres.result?.getOrNull().orEmpty()
            if (gs.isNotEmpty()) {
                SectionTitle("Genres", action = "More", onAction = { nav.route("genres") })
                FlowRow(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (genre in gs.take(14)) Chip(genre, onClick = { nav.browse("albums", "genre=${java.net.URLEncoder.encode(genre, "UTF-8")}") })
                }
            }
            if (h.recentlyAdded.isNotEmpty()) {
                SectionTitle("Recently added", action = "All albums", onAction = { nav.browse("albums", "") })
                AlbumRow(h.recentlyAdded, s.prefs.coverShape, nav)
            }
        }
    }
}

/** A saved view is an in-app path like /albums?genre=Rock. */
fun openSavedView(path: String, nav: Nav) {
    val kind = Regex("^/(albums|artists|songs|genres)").find(path)?.groupValues?.get(1) ?: return
    val query = path.substringAfter('?', "")
    if (kind == "genres") nav.route("genres") else nav.browse(kind, query)
}

@Composable
fun MixTile(name: String, blurb: String, covers: List<String>, onClick: () -> Unit) {
    Column(
        Modifier.width(150.dp).clickable(onClick = onClick),
    ) {
        Box2(covers)
        Text(name, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
        Text(blurb, color = palette.muted, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
    }
}

/** A mix's picture: the first cover, or a plain tile. */
@Composable
private fun Box2(covers: List<String>) {
    Cover(covers.firstOrNull(), 150.dp)
}

@Composable
fun PeopleShelf(people: List<LivePerson>, nav: Nav) {
    val g = RoamApp.graph
    SectionTitle("Listening now")
    Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        for (p in people) {
            val t = p.track ?: continue
            Row(
                Modifier.fillMaxWidth().clickable { g.jam.startFollow(p) }.padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Cover(t.thumb, 44.dp, px = 128)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(p.name + if (p.output.isNotEmpty()) " · on ${p.output}" else "", fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("${t.title} · ${t.artist}", color = palette.muted, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
                }
                Text(if (p.playing) "Listen along" else "Paused", color = if (p.playing) palette.accent2 else palette.muted, style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}

/** Fetch tracks, then play them (used by saved mixes). */
fun kotlinx.coroutines.CoroutineScope.launchPlay(fetch: suspend () -> List<cloud.jplay.roam.data.Track>) {
    launch {
        try {
            val tracks = fetch()
            if (tracks.isEmpty()) RoamApp.graph.player.say("That mix found no songs.") else Actions.play(tracks)
        } catch (e: Exception) {
            RoamApp.graph.player.say(e.message ?: "Couldn't make that mix.")
        }
    }
}
