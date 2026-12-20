package com.kivora.tv.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.paging.cachedIn
import androidx.paging.compose.collectAsLazyPagingItems
import com.kivora.tv.R
import com.kivora.tv.ServiceLocator
import com.kivora.tv.data.db.*
import com.kivora.tv.ui.components.*
import com.kivora.tv.ui.theme.*
import com.kivora.tv.util.Fmt
import com.kivora.tv.util.Launcher
import com.kivora.tv.util.PlayRequest
import kotlinx.coroutines.launch

private val DP_PER_MIN = 4.5f
private const val HOURS = 30

@Composable
fun EpgScreen() {
    val repo = ServiceLocator.repo
    val prefs = ServiceLocator.prefs
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val cats by repo.categories(Kind.LIVE).collectAsStateWithLifecycle(emptyList())
    var catId by remember { mutableLongStateOf(prefs.lastCategory.value) }
    LaunchedEffect(cats) { if (cats.isNotEmpty() && cats.none { it.id == catId }) catId = cats.first().id }
    val items = remember(catId) { repo.epgChannels(catId).cachedIn(scope) }.collectAsLazyPagingItems()

    val now = remember { System.currentTimeMillis() }
    val windowStart = remember { (now - 4 * 3_600_000L) / 1_800_000L * 1_800_000L }
    val windowEnd = windowStart + HOURS * 3_600_000L
    val totalWidth = (HOURS * 60 * DP_PER_MIN).dp
    val hScroll = rememberScrollState()
    LaunchedEffect(Unit) { hScroll.scrollTo(with(density) { ((now - windowStart) / 60_000f * DP_PER_MIN - 20f).dp.roundToPx() }.coerceAtLeast(0)) }
    var sheet by remember { mutableStateOf<Pair<ChannelEntity, EpgEntity>?>(null) }
    val busy by repo.epgBusy.collectAsStateWithLifecycle()

    Column(Modifier.fillMaxSize().padding(top = 16.dp)) {
        Row(Modifier.padding(end = 24.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            LazyRow(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(cats, key = { it.id }) { c -> Chip(c.name, c.id == catId, { catId = c.id }) }
            }
            ZButton(stringResource(R.string.now), { scope.launch { hScroll.animateScrollTo(with(density) { ((System.currentTimeMillis() - windowStart) / 60_000f * DP_PER_MIN - 20f).dp.roundToPx() }.coerceAtLeast(0)) } }, Modifier.padding(start = 12.dp))
            ZButton(if (busy) stringResource(R.string.updating) else stringResource(R.string.refresh), { repo.refreshEpg() }, Modifier.padding(start = 8.dp), enabled = !busy)
        }
        // time header
        Row(Modifier.fillMaxWidth().height(28.dp)) {
            Spacer(Modifier.width(170.dp))
            Box(Modifier.weight(1f).horizontalScroll(hScroll, enabled = false)) {
                Box(Modifier.width(totalWidth)) {
                    var t = windowStart
                    while (t < windowEnd) {
                        val x = ((t - windowStart) / 60_000f * DP_PER_MIN).dp
                        Txt(Fmt.time(t), ZType.Small, Modifier.offset(x = x + 6.dp).align(Alignment.CenterStart))
                        t += 1_800_000L
                    }
                }
            }
        }
        Box(Modifier.fillMaxSize()) {
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                items(items.itemCount, key = { items.peek(it)?.id ?: -it.toLong() }) { i ->
                    val ch = items[i]
                    if (ch != null) EpgRow(ch, windowStart, windowEnd, totalWidth, hScroll) { p -> sheet = ch to p }
                }
            }
            if (items.itemCount == 0) Empty(stringResource(R.string.no_channels))
        }
    }
    sheet?.let { (c, p) -> ProgramActions(c, p) { sheet = null } }
}

@Composable
private fun EpgRow(ch: ChannelEntity, ws: Long, we: Long, totalWidth: Dp, scroll: androidx.compose.foundation.ScrollState, onProgram: (EpgEntity) -> Unit) {
    val repo = ServiceLocator.repo
    val ctx = LocalContext.current
    val progs by produceState(emptyList<EpgEntity>(), ch.epgId) { value = if (ch.epgId.isBlank()) emptyList() else repo.programsFor(ch, ws, we) }
    val now = System.currentTimeMillis()
    Row(Modifier.fillMaxWidth().height(58.dp)) {
        FocusCard(
            { Launcher.play(ctx, PlayRequest("live", ch.id, scopeCategory = ch.categoryId), ch.url) }, Modifier.width(166.dp).fillMaxHeight(),
            shape = RoundedCornerShape(8.dp), focusedScale = 1f,
        ) {
            Row(Modifier.fillMaxSize().padding(6.dp), verticalAlignment = Alignment.CenterVertically) {
                ChannelLogo(ch.logo, ch.displayName, 38.dp)
                Txt(ch.displayName, ZType.Label, Modifier.padding(start = 8.dp), maxLines = 2)
            }
        }
        Spacer(Modifier.width(4.dp))
        Box(Modifier.weight(1f).fillMaxHeight().horizontalScroll(scroll)) {
            Box(Modifier.width(totalWidth).fillMaxHeight().drawBehind {
                val x = ((now - ws) / 60_000f * DP_PER_MIN).dp.toPx()
                drawLine(Zc.Coral, Offset(x, 0f), Offset(x, size.height), 2f)
            }) {
                if (progs.isEmpty()) Box(Modifier.fillMaxHeight().width(320.dp).clip(RoundedCornerShape(8.dp)).background(Zc.Surface).padding(12.dp), Alignment.CenterStart) { Txt(stringResource(R.string.no_epg), ZType.Small) }
                progs.forEach { p ->
                    val s = maxOf(p.start, ws); val e = minOf(p.end, we)
                    val x = ((s - ws) / 60_000f * DP_PER_MIN).dp
                    val w = (((e - s) / 60_000f * DP_PER_MIN).dp - 3.dp).coerceAtLeast(12.dp)
                    val live = p.start <= now && p.end > now
                    FocusCard({ onProgram(p) }, Modifier.offset(x = x).width(w).fillMaxHeight(), shape = RoundedCornerShape(8.dp), focusedScale = 1f,
                        container = if (live) Zc.CoralTint else Zc.Surface) {
                        Column(Modifier.fillMaxSize().padding(horizontal = 8.dp, vertical = 6.dp), verticalArrangement = Arrangement.Center) {
                            Txt(p.title, ZType.Label, maxLines = 1, color = if (p.end < now) Zc.Faint else Color.White)
                            Txt(Fmt.time(p.start) + " – " + Fmt.time(p.end), ZType.Small, maxLines = 1)
                        }
                    }
                }
            }
        }
    }
}
