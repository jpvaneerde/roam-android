@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package cloud.jplay.roam.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Album
import androidx.compose.material.icons.filled.AdminPanelSettings
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.Logout
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.People
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.QueueMusic
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import cloud.jplay.roam.RoamApp
import cloud.jplay.roam.data.Phase
import cloud.jplay.roam.ui.components.Cover
import cloud.jplay.roam.ui.components.Logo
import cloud.jplay.roam.ui.components.Nav
import cloud.jplay.roam.ui.screens.AdminScreen
import cloud.jplay.roam.ui.screens.AlbumScreen
import cloud.jplay.roam.ui.screens.ArtistScreen
import cloud.jplay.roam.ui.screens.BrowseScreen
import cloud.jplay.roam.ui.screens.DownloadsScreen
import cloud.jplay.roam.ui.screens.GenresScreen
import cloud.jplay.roam.ui.screens.HomeScreen
import cloud.jplay.roam.ui.screens.JamScreen
import cloud.jplay.roam.ui.screens.LoginScreen
import cloud.jplay.roam.ui.screens.MixBuilderScreen
import cloud.jplay.roam.ui.screens.MixesScreen
import cloud.jplay.roam.ui.screens.NowPlayingScreen
import cloud.jplay.roam.ui.screens.RegisterScreen
import cloud.jplay.roam.ui.screens.SearchScreen
import cloud.jplay.roam.ui.screens.ServerScreen
import cloud.jplay.roam.ui.screens.SettingsScreen
import cloud.jplay.roam.ui.theme.RoamTheme
import cloud.jplay.roam.ui.theme.palette
import kotlinx.coroutines.launch
import java.net.URLDecoder
import java.net.URLEncoder

@Composable
fun RoamRoot() {
    val g = RoamApp.graph
    val s by g.session.state.collectAsState()
    val theme = s.prefs.theme.ifEmpty { s.site.branding.defaultTheme }
    val accent = s.prefs.accent.ifEmpty { s.site.branding.accent }
    RoamTheme(theme, accent) {
        Surface(Modifier.fillMaxSize(), color = palette.bg) {
            when (s.phase) {
                Phase.Starting -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Logo(s.site.branding.prefix, s.site.branding.name, 44.dp, animated = true) }
                Phase.NeedsServer -> ServerScreen()
                Phase.LoggedOut -> {
                    var register by remember { mutableStateOf(false) }
                    if (register) RegisterScreen(onBack = { register = false }) else LoginScreen(onRegister = { register = true })
                }
                Phase.LoggedIn -> MainScaffold()
            }
        }
    }
}

private data class Tab(val route: String, val label: String, val icon: ImageVector)

private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

@Composable
fun MainScaffold() {
    val g = RoamApp.graph
    val s by g.session.state.collectAsState()
    val ui by g.player.ui.collectAsState()
    val nav = rememberNavController()
    val snack = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    var showNow by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) { g.player.messages.collect { snack.showSnackbar(it) } }

    val start = remember {
        when (s.prefs.startPage) {
            "albums" -> "browse/albums"
            "artists" -> "browse/artists"
            else -> "home"
        }
    }

    val navApi = remember(nav) {
        Nav(
            album = { nav.navigate("album/${enc(it)}") },
            artist = { nav.navigate("artist/${enc(it)}") },
            browse = { kind, q -> nav.navigate("browse/$kind?qs=${enc(q)}") },
            route = { nav.navigate(it) },
            openNowPlaying = { showNow = true },
        )
    }

    val tabs = buildList {
        add(Tab("home", "Home", Icons.Filled.Home))
        add(Tab("browse/albums", "Albums", Icons.Filled.Album))
        add(Tab("browse/artists", "Artists", Icons.Filled.Mic))
        if (s.site.features.search) add(Tab("search", "Search", Icons.Filled.Search))
        if (s.site.features.mixes) add(Tab("mixes", "Mixes", Icons.Filled.Tune))
    }

    BackHandler(enabled = showNow) { showNow = false }

    Box(Modifier.fillMaxSize()) {
        Scaffold(
            containerColor = palette.bg,
            snackbarHost = { SnackbarHost(snack) },
            topBar = {
                TopAppBar(
                    title = { Logo(s.site.branding.prefix, s.site.branding.name, 26.dp) },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = palette.bg),
                    actions = {
                        if (s.libraries.size > 1) LibraryPicker()
                        Box {
                            IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, "Menu") }
                            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                                if (s.site.features.browseSongs) MenuEntry("Songs", Icons.Filled.MusicNote) { menu = false; nav.navigate("browse/songs") }
                                if (s.site.features.genres) MenuEntry("Genres & more", Icons.Filled.LibraryMusic) { menu = false; nav.navigate("genres") }
                                if (s.site.social.enabled) MenuEntry("Jam", Icons.Filled.Group) { menu = false; nav.navigate("jam") }
                                MenuEntry("Downloads", Icons.Filled.Download) { menu = false; nav.navigate("downloads") }
                                MenuEntry("Settings", Icons.Filled.Settings) { menu = false; nav.navigate("settings") }
                                if (s.user?.isAdmin == true || s.user?.canInvite == true) MenuEntry("Admin & invites", Icons.Filled.AdminPanelSettings) { menu = false; nav.navigate("admin") }
                                MenuEntry("Log out", Icons.Filled.Logout) { menu = false; scope.launch { g.session.logout() } }
                            }
                        }
                    },
                )
            },
            bottomBar = {
                Column {
                    if (ui.current != null) MiniPlayer(onOpen = { showNow = true })
                    NavigationBar(containerColor = palette.bg2) {
                        val entry by nav.currentBackStackEntryAsState()
                        val route = entry?.destination?.route.orEmpty()
                        for (t in tabs) {
                            val selected = route == t.route || route.startsWith(t.route + "?") || (t.route == "browse/albums" && route.startsWith("browse/albums"))
                            NavigationBarItem(
                                selected = selected,
                                onClick = {
                                    nav.navigate(t.route) {
                                        popUpTo(nav.graph.findStartDestination().id) { saveState = false }
                                        launchSingleTop = true
                                    }
                                },
                                icon = { Icon(t.icon, t.label) },
                                label = { Text(t.label) },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = palette.accent2, selectedTextColor = palette.accent2,
                                    unselectedIconColor = palette.muted, unselectedTextColor = palette.muted,
                                    indicatorColor = palette.accent.copy(alpha = 0.18f),
                                ),
                            )
                        }
                    }
                }
            },
        ) { pad ->
            NavHost(nav, startDestination = start, modifier = Modifier.padding(pad)) {
                composable("home") { HomeScreen(navApi) }
                composable(
                    "browse/{kind}?qs={qs}",
                    arguments = listOf(navArgument("kind") { type = NavType.StringType }, navArgument("qs") { type = NavType.StringType; defaultValue = "" }),
                ) { e ->
                    val kind = e.arguments?.getString("kind") ?: "albums"
                    val qs = e.arguments?.getString("qs")?.let { URLDecoder.decode(it, "UTF-8") }.orEmpty()
                    BrowseScreen(kind, qs, navApi)
                }
                composable("genres") { GenresScreen(navApi) }
                composable("album/{id}", arguments = listOf(navArgument("id") { type = NavType.StringType })) { e ->
                    AlbumScreen(URLDecoder.decode(e.arguments?.getString("id").orEmpty(), "UTF-8"), navApi)
                }
                composable("artist/{id}", arguments = listOf(navArgument("id") { type = NavType.StringType })) { e ->
                    ArtistScreen(URLDecoder.decode(e.arguments?.getString("id").orEmpty(), "UTF-8"), navApi)
                }
                composable("search") { SearchScreen(navApi) }
                composable("mixes") { MixesScreen(navApi) }
                composable(
                    "mixbuilder?mix={mix}&preset={preset}",
                    arguments = listOf(
                        navArgument("mix") { type = NavType.StringType; defaultValue = "" },
                        navArgument("preset") { type = NavType.StringType; defaultValue = "" },
                    ),
                ) { e -> MixBuilderScreen(e.arguments?.getString("mix").orEmpty(), e.arguments?.getString("preset").orEmpty(), navApi) { nav.popBackStack() } }
                composable("downloads") { DownloadsScreen(navApi) }
                composable("jam") { JamScreen(navApi) }
                composable("settings") { SettingsScreen() }
                composable("admin") { AdminScreen() }
            }
        }

        AnimatedVisibility(
            visible = showNow,
            enter = slideInVertically { it },
            exit = slideOutVertically { it },
        ) {
            NowPlayingScreen(navApi, onClose = { showNow = false })
        }
    }
}

@Composable
private fun MenuEntry(text: String, icon: ImageVector, onClick: () -> Unit) {
    DropdownMenuItem(text = { Text(text) }, leadingIcon = { Icon(icon, null) }, onClick = onClick)
}

@Composable
private fun LibraryPicker() {
    val g = RoamApp.graph
    val s by g.session.state.collectAsState()
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) { Icon(Icons.Filled.LibraryMusic, "Library") }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            for (l in s.libraries) DropdownMenuItem(
                text = { Text(l.title, fontWeight = if (l.id == s.library) FontWeight.Bold else FontWeight.Normal) },
                onClick = { open = false; g.session.setLibrary(l.id) },
            )
        }
    }
}

@Composable
fun MiniPlayer(onOpen: () -> Unit) {
    val g = RoamApp.graph
    val ui by g.player.ui.collectAsState()
    val t = ui.current ?: return
    Column(Modifier.fillMaxWidth().background(palette.bg2).clickable(onClick = onOpen)) {
        val progress = if (t.duration > 0) (ui.positionMs / t.duration).toFloat().coerceIn(0f, 1f) else 0f
        LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth().height(2.dp), color = palette.accent, trackColor = palette.line)
        Row(Modifier.padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Cover(t.thumb, 44.dp, px = 128)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(t.title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold)
                Text(
                    (ui.remoteName?.let { "On $it · " } ?: "") + t.artist,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, color = if (ui.remoteName != null) palette.accent2 else palette.muted,
                    style = androidx.compose.material3.MaterialTheme.typography.bodySmall,
                )
            }
            IconButton(onClick = { g.player.toggle() }) {
                Icon(if (ui.playing) Icons.Filled.Pause else Icons.Filled.PlayArrow, if (ui.playing) "Pause" else "Play", Modifier.size(30.dp))
            }
            IconButton(onClick = { g.player.next() }, enabled = ui.hasNext || ui.repeat != cloud.jplay.roam.player.Repeat.Off) { Icon(Icons.Filled.SkipNext, "Next") }
        }
    }
}

