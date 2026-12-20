package com.kivora.tv.ui.screens

import android.app.Activity
import android.content.Intent
import android.speech.RecognizerIntent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.kivora.tv.R
import com.kivora.tv.ServiceLocator
import com.kivora.tv.data.db.*
import com.kivora.tv.data.repo.SearchResults
import com.kivora.tv.player.PlayerFactory
import com.kivora.tv.util.Open
import com.kivora.tv.ui.components.*
import com.kivora.tv.ui.theme.*
import com.kivora.tv.util.Fmt
import com.kivora.tv.util.Launcher
import com.kivora.tv.util.PlayRequest
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

// ================================================================================= Favorites

@Composable
fun FavoritesScreen() {
    val repo = ServiceLocator.repo
    val ctx = LocalContext.current
    val channels by repo.favoriteChannelsList().collectAsStateWithLifecycle(emptyList())
    val movies by repo.favoriteMovies().collectAsStateWithLifecycle(emptyList())
    val shows by repo.favoriteSeries().collectAsStateWithLifecycle(emptyList())
    val gate = rememberLockGate()
    var menu by remember { mutableStateOf<ChannelEntity?>(null) }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = 28.dp, bottom = 48.dp), verticalArrangement = Arrangement.spacedBy(24.dp)) {
        item { Txt(stringResource(R.string.nav_favorites), ZType.Title, Modifier.padding(start = 40.dp)) }
        if (channels.isEmpty() && movies.isEmpty() && shows.isEmpty()) item { Box(Modifier.fillMaxWidth().height(300.dp)) { Empty(stringResource(R.string.no_favorites), icon = Icons.Outlined.FavoriteBorder) } }
        if (channels.isNotEmpty()) item {
            SectionRow(stringResource(R.string.nav_live)) {
                items(channels, key = { it.id }) { c ->
                    Column(Modifier.width(150.dp)) {
                        FocusCard({ gate.run(c.locked) { Launcher.play(ctx, PlayRequest("live", c.id, scopeCategory = c.categoryId), c.url) } }, Modifier.fillMaxWidth().aspectRatio(16f / 10f), onLongClick = { menu = c }) {
                            Box(Modifier.fillMaxSize(), Alignment.Center) { ChannelLogo(c.logo, c.displayName, 64.dp) }
                        }
                        Txt(c.displayName, ZType.Label, Modifier.padding(top = 8.dp), maxLines = 1)
                    }
                }
            }
        }
        if (movies.isNotEmpty()) item { SectionRow(stringResource(R.string.nav_movies)) { items(movies, key = { it.id }) { m -> PosterCard(m.name, m.poster, { Open.movie(ctx, m.id) }, rating = m.rating) } } }
        if (shows.isNotEmpty()) item { SectionRow(stringResource(R.string.nav_series)) { items(shows, key = { it.id }) { s -> PosterCard(s.name, s.poster, { Open.show(ctx, s.id) }, rating = s.rating) } } }
    }
    menu?.let { ChannelMenu(it) { menu = null } }
    gate.Dialog()
}

// ================================================================================== MultiView

@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun MultiViewScreen(onExit: () -> Unit) {
    val repo = ServiceLocator.repo
    val ctx = LocalContext.current
    val ids = MultiViewState.ids
    var channels by remember { mutableStateOf<List<ChannelEntity>>(emptyList()) }
    var audioIdx by remember { mutableIntStateOf(0) }
    var adding by remember { mutableStateOf(false) }
    LaunchedEffect(ids.toList()) { channels = ids.mapNotNull { repo.channel(it) } }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        if (channels.isEmpty()) {
            Column(Modifier.fillMaxSize(), Arrangement.Center, Alignment.CenterHorizontally) {
                Empty(stringResource(R.string.multiview_empty), Modifier.height(200.dp), Icons.Outlined.GridView)
                ZButton(stringResource(R.string.add_channel), { adding = true }, primary = true, icon = Icons.Outlined.Add)
            }
        } else {
            val cols = if (channels.size == 1) 1 else 2
            val rows = (channels.size + cols - 1) / cols
            Column(Modifier.fillMaxSize().padding(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                for (r in 0 until rows) Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    for (c in 0 until cols) {
                        val idx = r * cols + c
                        val ch = channels.getOrNull(idx)
                        if (ch == null) Spacer(Modifier.weight(1f)) else MultiTile(ch, idx == audioIdx, Modifier.weight(1f).fillMaxHeight(),
                            onFocus = { audioIdx = idx },
                            onOk = { Launcher.play(ctx, PlayRequest("live", ch.id, scopeCategory = ch.categoryId), ch.url) },
                            onRemove = { ids.remove(ch.id) })
                    }
                }
            }
            Row(Modifier.align(Alignment.TopEnd).padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (ids.size < 4) IconBtn(Icons.Outlined.Add, "add", { adding = true })
                IconBtn(Icons.Outlined.Close, "close", onExit)
            }
        }
    }
    if (adding) ChannelPicker({ adding = false }) { c -> if (c.id !in ids && ids.size < 4) ids.add(c.id) }
}

@Composable
private fun MultiTile(ch: ChannelEntity, audio: Boolean, modifier: Modifier, onFocus: () -> Unit, onOk: () -> Unit, onRemove: () -> Unit) {
    val ctx = LocalContext.current
    var focused by remember { mutableStateOf(false) }
    val player = remember(ch.id) { PlayerFactory.create(ctx, lowLatency = true).also { it.setMediaItem(PlayerFactory.mediaItem(ch.url)); it.prepare(); it.playWhenReady = true } }
    LaunchedEffect(audio) { player.volume = if (audio) 1f else 0f }
    DisposableEffect(ch.id) { onDispose { player.release() } }
    Box(
        modifier.clip(RoundedCornerShape(6.dp)).border(if (focused) 3.dp else 0.dp, Zc.Coral, RoundedCornerShape(6.dp))
            .onFocusChanged { focused = it.isFocused; if (it.isFocused) onFocus() }
            .onKeyEvent { e ->
                if (e.type == KeyEventType.KeyUp && (e.key == Key.DirectionCenter || e.key == Key.Enter)) { onOk(); true }
                else if (e.type == KeyEventType.KeyUp && (e.key == Key.Menu || e.key == Key.Delete || e.key == Key.Backspace)) { onRemove(); true } else false
            }.focusable()
    ) {
        AndroidView({ PlayerView(it).apply { useController = false; resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT; this.player = player; setKeepContentOnPlayerReset(true) } }, Modifier.fillMaxSize())
        Row(Modifier.align(Alignment.BottomStart).background(Color(0x99000000)).padding(horizontal = 8.dp, vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
            if (audio) Icon0(Icons.Outlined.VolumeUp)
            Txt(ch.displayName, ZType.Small, color = Color.White, maxLines = 1)
        }
    }
}

@Composable private fun Icon0(i: androidx.compose.ui.graphics.vector.ImageVector) = androidx.tv.material3.Icon(i, null, Modifier.size(14.dp).padding(end = 4.dp), tint = Zc.Coral)

/** Quick channel search used by multi-view. */
@Composable
fun ChannelPicker(onDismiss: () -> Unit, onPick: (ChannelEntity) -> Unit) {
    val repo = ServiceLocator.repo
    var q by remember { mutableStateOf("") }
    var list by remember { mutableStateOf<List<ChannelEntity>>(emptyList()) }
    val fr = remember { FocusRequester() }
    LaunchedEffect(q) { delay(200); list = if (q.length >= 2) repo.search(q).channels else emptyList() }
    ZDialog(stringResource(R.string.add_channel), onDismiss, 520.dp) {
        ZField(stringResource(R.string.search_hint), q, { q = it }, requester = fr)
        LazyColumn(Modifier.heightIn(max = 280.dp)) {
            items(list, key = { it.id }) { c -> ListRow(false, { onPick(c); onDismiss() }) { ChannelLogo(c.logo, c.displayName, 32.dp); Txt(c.displayName, ZType.Body, Modifier.padding(start = 10.dp), maxLines = 1) } }
        }
    }
    LaunchedEffect(Unit) { runCatching { fr.requestFocus() } }
}
