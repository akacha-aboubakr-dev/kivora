package com.kivora.tv.ui

import android.app.Activity
import android.os.SystemClock
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.*
import androidx.tv.material3.*
import com.kivora.tv.R
import com.kivora.tv.ServiceLocator
import com.kivora.tv.ui.screens.*
import com.kivora.tv.ui.theme.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

object Routes {
    const val Setup = "setup"; const val Home = "home"; const val Live = "live"; const val Epg = "epg"
    const val Movies = "movies"; const val Series = "series"; const val Favorites = "favorites"; const val Settings = "settings"
}

private data class NavEntry(val route: String, val label: Int, val icon: ImageVector)

private val entries = listOf(
    NavEntry(Routes.Home, R.string.nav_home, Icons.Outlined.Home),
    NavEntry(Routes.Live, R.string.nav_live, Icons.Outlined.LiveTv),
    NavEntry(Routes.Epg, R.string.nav_guide, Icons.Outlined.CalendarMonth),
    NavEntry(Routes.Movies, R.string.nav_movies, Icons.Outlined.Movie),
    NavEntry(Routes.Series, R.string.nav_series, Icons.Outlined.VideoLibrary),
    NavEntry(Routes.Favorites, R.string.nav_favorites, Icons.Outlined.FavoriteBorder),
    NavEntry(Routes.Settings, R.string.nav_settings, Icons.Outlined.Settings),
)

@Composable
fun KivoraRoot(initialPlaylistUri: String?) {
    val nav = rememberNavController()
    val repo = ServiceLocator.repo
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val count by repo.playlistCount.collectAsStateWithLifecycle(initialValue = -1)
    val back by nav.currentBackStackEntryAsState()
    val route = back?.destination?.route
    var splash by remember { mutableStateOf(!SplashState.played) }
    val contentFocus = remember { FocusRequester() }
    var lastBack by remember { mutableLongStateOf(0L) }
    val exitMsg = stringResource(R.string.press_back_again)

    val topLevel = entries.any { it.route == route }
    val importing by repo.importState.collectAsStateWithLifecycle()
    val locked = importing.locksApp()
    var wasLocked by remember { mutableStateOf(false) }

    fun focusContent(after: Long = 140) = scope.launch { delay(after); runCatching { contentFocus.requestFocus() } }

    fun go(r: String, moveFocus: Boolean = true) {
        nav.navigate(r) {
            popUpTo(nav.graph.findStartDestination().id) { saveState = true }
            launchSingleTop = true; restoreState = true
        }
        if (moveFocus) focusContent()
    }

    // Import finished (or error dismissed): hand the remote back to the content.
    LaunchedEffect(locked) { if (wasLocked && !locked) focusContent(200); wasLocked = locked }

    // Back: other pages -> Home; on Home, first press shows a toast, second press (within 2 s) quits.
    BackHandler(enabled = topLevel || locked) {
        if (locked) return@BackHandler
        if (route != Routes.Home) go(Routes.Home)
        else {
            val now = SystemClock.elapsedRealtime()
            if (now - lastBack < 2000) (ctx as? Activity)?.finish()
            else { lastBack = now; Toast.makeText(ctx, exitMsg, Toast.LENGTH_SHORT).show() }
        }
    }

    LaunchedEffect(count) { if (count == 0 && route != Routes.Setup && route != null) nav.navigate(Routes.Setup) { popUpTo(0) } }
    // First screen of the session takes focus so the remote works immediately.
    LaunchedEffect(count >= 0) { if (count > 0) focusContent(700) }

    Box(Modifier.fillMaxSize().background(Zc.Bg)) {
        if (count >= 0) {
            val start = if (count == 0) Routes.Setup else Routes.Home
            Row(Modifier.fillMaxSize()) {
                if (topLevel) Rail(route, onSelect = { go(it) })
                Box(Modifier.weight(1f).fillMaxHeight().focusRequester(contentFocus).focusGroup()) {
                    NavHost(nav, startDestination = start, modifier = Modifier.fillMaxSize().background(Zc.Bg)) {
                        composable(Routes.Setup) { SetupScreen(prefillUri = initialPlaylistUri, canSkip = count > 0, onDone = { nav.navigate(if (count == 0) Routes.Live else Routes.Home) { popUpTo(0) } }) }
                        composable(Routes.Home) { HomeScreen(onGoLive = { go(Routes.Live) }) }
                        composable(Routes.Live) { LiveScreen() }
                        composable(Routes.Epg) { EpgScreen() }
                        composable(Routes.Movies) { VodBrowseScreen(false) }
                        composable(Routes.Series) { VodBrowseScreen(true) }
                        composable(Routes.Favorites) { FavoritesScreen() }
                        composable(Routes.Settings) { SettingsScreen(nav) }
                    }
                }
            }
        }
        importing?.takeIf { it.locksApp() }?.let { ImportGate(it) }
        if (splash) SplashOverlay { splash = false }
    }
}

/** Fixed left rail: always visible, sits beside the content (never over it), icon + label, adapts to screen height. */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun Rail(route: String?, onSelect: (String) -> Unit) {
    val reqs = remember { entries.associate { it.route to FocusRequester() } }
    BoxWithConstraints(Modifier.width(80.dp).fillMaxHeight().background(Zc.Surface)) {
        val itemH = ((maxHeight - 76.dp) / entries.size).coerceIn(44.dp, 60.dp)
        Column(
            Modifier.fillMaxSize().padding(vertical = 8.dp)
                .focusProperties { enter = { reqs[route] ?: FocusRequester.Default } }.focusGroup(),
            verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically), horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            KivoraLogo(28.dp)
            Spacer(Modifier.height(8.dp))
            entries.forEach { e -> RailItem(e, route == e.route, itemH, Modifier.focusRequester(reqs.getValue(e.route))) { onSelect(e.route) } }
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun RailItem(e: NavEntry, selected: Boolean, height: androidx.compose.ui.unit.Dp, modifier: Modifier, onClick: () -> Unit) {
    Surface(
        onClick = onClick, modifier = modifier.width(68.dp).height(height),
        shape = ClickableSurfaceDefaults.shape(androidx.compose.foundation.shape.RoundedCornerShape(12.dp)),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = if (selected) Zc.CoralTint else Color.Transparent, contentColor = if (selected) Zc.Coral else Zc.Dim,
            focusedContainerColor = Zc.Coral, focusedContentColor = Color.White,
        ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
    ) {
        Column(Modifier.fillMaxSize(), Arrangement.Center, Alignment.CenterHorizontally) {
            Icon(e.icon, null, Modifier.size(20.dp))
            Text(stringResource(e.label), fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Clip)
        }
    }
}
