package com.kivora.tv.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.*
import com.kivora.tv.R
import com.kivora.tv.ServiceLocator
import com.kivora.tv.data.db.*
import com.kivora.tv.data.repo.HeroItem
import com.kivora.tv.util.Open
import com.kivora.tv.ui.components.*
import com.kivora.tv.ui.theme.*
import com.kivora.tv.util.Launcher
import com.kivora.tv.util.PlayRequest
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

// =================================================================================== Setup

@Composable
fun SetupScreen(prefillUri: String?, canSkip: Boolean, onDone: () -> Unit) {
    val repo = ServiceLocator.repo
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var mode by remember { mutableIntStateOf(if (prefillUri != null) 1 else 0) } // 0 xtream, 1 m3u url, 2 file
    var name by remember { mutableStateOf("") }
    var url by remember { mutableStateOf(prefillUri ?: "") }
    var user by remember { mutableStateOf("") }
    var pass by remember { mutableStateOf("") }
    var epg by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var addedId by remember { mutableLongStateOf(0) }
    val progress by repo.importState.collectAsStateWithLifecycle()
    val first = remember { FocusRequester() }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            runCatching { ctx.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            url = uri.toString(); if (name.isBlank()) name = uri.lastPathSegment?.substringAfterLast('/') ?: "Playlist"
        }
    }

    LaunchedEffect(progress, addedId) { if (addedId > 0 && progress?.playlistId == addedId && progress?.done == true && progress?.error == null) onDone() }
    LaunchedEffect(progress) { progress?.takeIf { addedId > 0 && it.playlistId == addedId && it.error != null }?.let { error = it.error; busy = false; addedId = 0 } }
    LaunchedEffect(mode) { runCatching { first.requestFocus() } }

    Row(Modifier.fillMaxSize().background(Brush.horizontalGradient(listOf(Color(0xFF1A0E16), Zc.Bg))).padding(48.dp), horizontalArrangement = Arrangement.spacedBy(48.dp)) {
        Column(Modifier.weight(0.9f).fillMaxHeight(), verticalArrangement = Arrangement.Center) {
            KivoraLogo(72.dp)
            Spacer(Modifier.height(20.dp))
            Txt("Kivora", ZType.Hero.copy(fontSize = androidx.compose.ui.unit.TextUnit(44f, androidx.compose.ui.unit.TextUnitType.Sp)))
            Txt(stringResource(R.string.setup_tagline), ZType.BodyDim, Modifier.padding(top = 8.dp))
            Spacer(Modifier.height(24.dp))
            Txt(stringResource(R.string.setup_legal), ZType.Small)
        }
        Column(Modifier.weight(1.1f).fillMaxHeight().clip(RoundedCornerShape(18.dp)).background(Zc.Surface).padding(28.dp), verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically)) {
            if (busy || (addedId > 0 && progress?.error == null)) {
                // The full-screen import panel (ImportGate) shows the detailed progress; this is only the hand-over moment.
                Txt(stringResource(R.string.importing), ZType.Title)
                Txt(stringResource(R.string.stage_connect), ZType.BodyDim)
            } else {
                Txt(stringResource(R.string.add_source), ZType.Title)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Chip("Xtream", mode == 0, { mode = 0 }); Chip("M3U URL", mode == 1, { mode = 1 }); Chip(stringResource(R.string.m3u_file), mode == 2, { mode = 2 })
                }
                ZField(stringResource(R.string.field_name), name, { name = it }, requester = first)
                when (mode) {
                    0 -> {
                        ZField(stringResource(R.string.field_server), url, { url = it }, keyboard = KeyboardType.Uri)
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            ZField(stringResource(R.string.field_user), user, { user = it }, Modifier.weight(1f))
                            ZField(stringResource(R.string.field_pass), pass, { pass = it }, Modifier.weight(1f), password = true)
                        }
                    }
                    1 -> ZField("URL", url, { url = it }, keyboard = KeyboardType.Uri)
                    else -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        ZButton(stringResource(R.string.choose_file), { picker.launch(arrayOf("*/*")) }, icon = Icons.Outlined.FolderOpen)
                        Txt(url.ifBlank { "—" }, ZType.Small, maxLines = 1)
                    }
                }
                if (mode != 0) ZField(stringResource(R.string.field_epg), epg, { epg = it }, keyboard = KeyboardType.Uri)
                error?.let { Txt(it, ZType.BodyDim, color = Zc.Coral) }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    ZButton(stringResource(R.string.add), {
                        error = null
                        val ready = url.isNotBlank() && (mode != 0 || (user.isNotBlank() && pass.isNotBlank()))
                        if (!ready) { error = ctx.getString(R.string.fill_fields); return@ZButton }
                        val p = PlaylistEntity(
                            name = name.ifBlank { if (mode == 0) "Xtream" else "Playlist" }, type = if (mode == 0) SourceType.XTREAM else SourceType.M3U,
                            url = url.trim(), username = user.trim(), password = pass.trim(), epgUrl = epg.trim(),
                        )
                        busy = true
                        scope.launch {
                            try {
                                if (mode == 0) repo.testXtream(p)
                                addedId = repo.addPlaylist(p)
                            } catch (e: Exception) { error = e.message ?: "Error"; busy = false }
                        }
                    }, primary = true, icon = Icons.Outlined.Check)
                    if (canSkip) ZButton(stringResource(R.string.cancel), onDone)
                }
            }
            if (progress?.error != null && addedId > 0) {
                Txt(progress?.error ?: "", ZType.BodyDim, color = Zc.Coral)
                ZButton(stringResource(R.string.back), { busy = false; addedId = 0 })
            }
        }
    }
}

// ===================================================================================== Home

@Composable
fun HomeScreen(onGoLive: () -> Unit) {
    val repo = ServiceLocator.repo
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val gate = rememberLockGate()
    val hero by repo.featured(8).collectAsStateWithLifecycle(emptyList())
    val contM by repo.continueMovies().collectAsStateWithLifecycle(emptyList())
    val contS by repo.continueSeries().collectAsStateWithLifecycle(emptyList())
    val recent by repo.recentChannels().collectAsStateWithLifecycle(emptyList())
    val liveFirst by repo.firstChannels().collectAsStateWithLifecycle(emptyList())
    val favCh by repo.favoriteChannelsList().collectAsStateWithLifecycle(emptyList())
    val latestM by repo.latestMovies().collectAsStateWithLifecycle(emptyList())
    val latestS by repo.latestSeries().collectAsStateWithLifecycle(emptyList())
    val movieCats by repo.categories(Kind.MOVIE).collectAsStateWithLifecycle(emptyList())
    val seriesCats by repo.categories(Kind.SERIES).collectAsStateWithLifecycle(emptyList())
    val prog by repo.movieProgress().collectAsStateWithLifecycle(emptyList())
    val progMap = remember(prog) { prog.associateBy { it.itemKey } }

    fun playChannel(c: ChannelEntity) = gate.run(c.locked) { Launcher.play(ctx, PlayRequest("live", c.id, scopeCategory = c.categoryId), c.url) }
    fun playMovie(m: VodEntity) = gate.run(m.locked) { Launcher.play(ctx, PlayRequest("movie", m.id, progMap[m.key]?.positionMs ?: 0, title = m.name), m.url) }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 0.dp, top = 0.dp, bottom = 48.dp), verticalArrangement = Arrangement.spacedBy(22.dp)) {
        item(key = "hero") { Hero(hero, onDetails = { h -> when (h) { is HeroItem.Movie -> Open.movie(ctx, h.v.id); is HeroItem.Show -> Open.show(ctx, h.s.id) } }, onPlay = { h -> when (h) { is HeroItem.Movie -> playMovie(h.v); is HeroItem.Show -> Open.show(ctx, h.s.id) } }) }
        if (contM.isNotEmpty() || contS.isNotEmpty()) item(key = "cont") {
            SectionRow(stringResource(R.string.continue_watching), Modifier) {
                items(contM, key = { "m${it.id}" }) { m ->
                    val p = progMap[m.key]
                    LandscapeCard(m.name, m.backdrop.ifBlank { m.poster }, { playMovie(m) }, progress = p?.let { if (it.durationMs > 0) it.positionMs.toFloat() / it.durationMs else 0f } ?: 0f)
                }
                items(contS, key = { "s${it.id}" }) { s -> LandscapeCard(s.name, s.backdrop.ifBlank { s.poster }, { Open.show(ctx, s.id) }) }
            }
        }
        if (recent.isNotEmpty()) item(key = "recent") {
            SectionRow(stringResource(R.string.recent_channels), Modifier) { items(recent, key = { "r${it.id}" }) { c -> ChannelCard(c) { playChannel(c) } } }
        }
        if (recent.isEmpty() && favCh.isEmpty() && liveFirst.isNotEmpty()) item(key = "livefirst") {
            SectionRow(stringResource(R.string.nav_live), Modifier) { items(liveFirst, key = { "lf${it.id}" }) { c -> ChannelCard(c) { playChannel(c) } } }
        }
        if (favCh.isNotEmpty()) item(key = "favch") {
            SectionRow(stringResource(R.string.favorite_channels), Modifier) { items(favCh, key = { "f${it.id}" }) { c -> ChannelCard(c) { playChannel(c) } } }
        }
        if (latestM.isNotEmpty()) item(key = "lm") {
            SectionRow(stringResource(R.string.latest_movies), Modifier) {
                items(latestM, key = { "lm${it.id}" }) { m -> PosterCard(m.name, m.poster, { Open.movie(ctx, m.id) }, rating = m.rating, subtitle = m.year.takeIf { it > 0 }?.toString()) }
            }
        }
        if (latestS.isNotEmpty()) item(key = "ls") {
            SectionRow(stringResource(R.string.latest_series), Modifier) {
                items(latestS, key = { "ls${it.id}" }) { s -> PosterCard(s.name, s.poster, { Open.show(ctx, s.id) }, rating = s.rating, subtitle = s.year.takeIf { it > 0 }?.toString()) }
            }
        }
        items(movieCats.take(4), key = { "mc${it.id}" }) { cat ->
            val row by repo.movieRow(cat.id).collectAsStateWithLifecycle(emptyList())
            if (row.isNotEmpty()) SectionRow(cat.name, Modifier) {
                items(row, key = { "mr${it.id}" }) { m -> PosterCard(m.name, m.poster, { Open.movie(ctx, m.id) }, rating = m.rating) }
            }
        }
        items(seriesCats.take(4), key = { "sc${it.id}" }) { cat ->
            val row by repo.seriesRow(cat.id).collectAsStateWithLifecycle(emptyList())
            if (row.isNotEmpty()) SectionRow(cat.name, Modifier) {
                items(row, key = { "sr${it.id}" }) { s -> PosterCard(s.name, s.poster, { Open.show(ctx, s.id) }, rating = s.rating) }
            }
        }
        if (latestM.isEmpty() && latestS.isEmpty() && recent.isEmpty() && favCh.isEmpty() && liveFirst.isEmpty()) item("empty") {
            Box(Modifier.fillMaxWidth().height(260.dp)) { Empty(stringResource(R.string.home_empty)) }
            Row(Modifier.padding(start = 44.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                ZButton(stringResource(R.string.nav_live), { onGoLive() }, primary = true, icon = Icons.Outlined.LiveTv)
            }
        }
    }
    gate.Dialog()
}

@Composable
private fun ChannelCard(c: ChannelEntity, onClick: () -> Unit) {
    Column(Modifier.width(150.dp)) {
        FocusCard(onClick, Modifier.fillMaxWidth().aspectRatio(16f / 10f)) {
            Box(Modifier.fillMaxSize(), Alignment.Center) { ChannelLogo(c.logo, c.displayName, 64.dp) }
            if (ServiceLocator.prefs.showBadges.value && c.quality > 0) Badge(com.kivora.tv.domain.Classifier.qualityLabel(c.quality), modifier = Modifier.align(Alignment.TopEnd).padding(6.dp))
        }
        Txt(c.displayName, ZType.Label, Modifier.padding(top = 8.dp, start = 2.dp), maxLines = 1)
    }
}

@Composable
private fun Hero(items: List<HeroItem>, onDetails: (HeroItem) -> Unit, onPlay: (HeroItem) -> Unit) {
    val repo = ServiceLocator.repo
    var idx by remember { mutableIntStateOf(0) }
    LaunchedEffect(items.size) { while (items.size > 1) { delay(9000); idx = (idx + 1) % items.size } }
    val cur = items.getOrNull(idx.coerceAtMost((items.size - 1).coerceAtLeast(0)))
    LaunchedEffect(cur) {
        when (cur) { is HeroItem.Movie -> repo.enrichMovie(cur.v); is HeroItem.Show -> repo.enrichSeries(cur.s); null -> {} }
    }
    val cfg = androidx.compose.ui.platform.LocalConfiguration.current
    val heroH = (cfg.screenHeightDp * 0.5f).dp.coerceIn(260.dp, 400.dp)
    val textW = (cfg.screenWidthDp * 0.45f).dp.coerceIn(320.dp, 560.dp)
    val compact = cfg.screenHeightDp < 480
    Box(Modifier.fillMaxWidth().height(heroH)) {
        if (cur == null) {
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Zc.SurfaceHi, Zc.Bg))))
            Row(Modifier.align(Alignment.CenterStart).padding(start = 44.dp), verticalAlignment = Alignment.CenterVertically) {
                KivoraLogo(56.dp); Spacer(Modifier.width(16.dp)); Txt("Kivora", ZType.Hero)
            }
            return@Box
        }
        val (title, back, plot, meta) = when (cur) {
            is HeroItem.Movie -> listOf(cur.v.name, cur.v.backdrop.ifBlank { cur.v.poster }, cur.v.plot, listOfNotNull(cur.v.year.takeIf { it > 0 }?.toString(), cur.v.genre.takeIf { it.isNotBlank() }, cur.v.rating.takeIf { it > 0 }?.let { "★ " + String.format("%.1f", it) }).joinToString("  ·  "))
            is HeroItem.Show -> listOf(cur.s.name, cur.s.backdrop.ifBlank { cur.s.poster }, cur.s.plot, listOfNotNull(cur.s.year.takeIf { it > 0 }?.toString(), cur.s.genre.takeIf { it.isNotBlank() }, cur.s.rating.takeIf { it > 0 }?.let { "★ " + String.format("%.1f", it) }).joinToString("  ·  "))
        }
        Crossfade(back, label = "hero") { b -> Img(b, Modifier.fillMaxSize(), w = 1280, h = 720) }
        Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(listOf(Zc.Bg, Color(0xCC0C0B11), Color.Transparent))))
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Transparent, Zc.Bg))))
        Column(Modifier.align(Alignment.BottomStart).padding(start = 44.dp, end = 24.dp, bottom = 22.dp).widthIn(max = textW), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Txt(title, ZType.Hero.copy(fontSize = if (compact) 24.sp else 30.sp), maxLines = 2)
            if (meta.isNotBlank()) Txt(meta, ZType.BodyDim)
            if (plot.isNotBlank()) Txt(plot, ZType.BodyDim, maxLines = if (compact) 2 else 3)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(top = 4.dp)) {
                ZButton(stringResource(if (cur is HeroItem.Movie) R.string.play else R.string.episodes), { onPlay(cur) }, primary = true, icon = Icons.Outlined.PlayArrow)
                ZButton(stringResource(R.string.details), { onDetails(cur) }, icon = Icons.Outlined.Info)
            }
        }
        if (items.size > 1) Row(Modifier.align(Alignment.BottomEnd).padding(end = 40.dp, bottom = 26.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items.indices.forEach { i -> Box(Modifier.size(if (i == idx) 18.dp else 6.dp, 6.dp).clip(RoundedCornerShape(3.dp)).background(if (i == idx) Zc.Coral else Zc.Faint)) }
        }
    }
}
