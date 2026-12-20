package com.kivora.tv.ui.screens

import android.app.Activity
import android.content.Intent
import android.speech.RecognizerIntent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.paging.cachedIn
import androidx.paging.compose.collectAsLazyPagingItems
import com.kivora.tv.R
import com.kivora.tv.ServiceLocator
import com.kivora.tv.data.db.*
import com.kivora.tv.domain.Classifier
import com.kivora.tv.domain.Folders
import com.kivora.tv.ui.components.*
import com.kivora.tv.ui.theme.*
import com.kivora.tv.util.Fmt
import com.kivora.tv.util.Launcher
import com.kivora.tv.util.Open
import com.kivora.tv.util.PlayRequest
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private sealed interface LiveScope {
    data object All : LiveScope
    data object Favorites : LiveScope
    data class Group(val id: Long) : LiveScope
    data class Cat(val id: Long) : LiveScope
}

@Composable
fun LiveScreen() {
    val repo = ServiceLocator.repo
    val prefs = ServiceLocator.prefs
    val ctx = LocalContext.current
    val gate = rememberLockGate()
    val scope = rememberCoroutineScope()
    val cats by repo.categories(Kind.LIVE).collectAsStateWithLifecycle(emptyList())
    val groups by repo.customGroups().collectAsStateWithLifecycle(emptyList())
    val favKeys by repo.favoriteKeys(Kind.LIVE).collectAsStateWithLifecycle(emptyList())
    val dedupe by prefs.dedupe.flow.collectAsStateWithLifecycle(prefs.dedupe.value)
    val favStr by prefs.favFolders.flow.collectAsStateWithLifecycle(prefs.favFolders.value)
    val sortMode by prefs.folderSort.flow.collectAsStateWithLifecycle(prefs.folderSort.value)
    val orderStr by prefs.folderOrder.flow.collectAsStateWithLifecycle(prefs.folderOrder.value)

    // ---- folders: favourites first by default, "All" only when the user asks for it
    val favSet = remember(favStr) { Folders.parse(favStr).toSet() }
    val sorted = remember(cats, sortMode, orderStr) { Folders.sort(cats, sortMode, Folders.parse(orderStr)) }
    val favFolders = remember(sorted, favSet) { sorted.filter { Folders.key(it) in favSet } }
    var showAll by rememberSaveable { mutableStateOf(false) }
    val allMode = showAll || favFolders.isEmpty()
    val shown = if (allMode) sorted else favFolders

    var selCode by rememberSaveable { mutableStateOf("") }      // "" = automatic (first favourite folder)
    val sel: LiveScope = when {
        selCode == "all" -> LiveScope.All
        selCode == "fav" -> LiveScope.Favorites
        selCode.startsWith("g:") -> LiveScope.Group(selCode.drop(2).toLong())
        selCode.startsWith("c:") && cats.isEmpty() -> LiveScope.All
        selCode.startsWith("c:") && cats.any { it.id == selCode.drop(2).toLong() } -> LiveScope.Cat(selCode.drop(2).toLong())
        else -> favFolders.firstOrNull()?.let { LiveScope.Cat(it.id) } ?: LiveScope.All
    }

    var focused by remember { mutableStateOf<ChannelEntity?>(null) }
    var menu by remember { mutableStateOf<ChannelEntity?>(null) }
    var catMenu by remember { mutableStateOf<CategoryEntity?>(null) }
    var sortMenu by remember { mutableStateOf(false) }
    val channelFocus = remember { FocusRequester() }
    val searchFocus = remember { FocusRequester() }

    // ---- search (this screen only looks for channels)
    var searchOpen by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    var results by remember { mutableStateOf<List<ChannelEntity>>(emptyList()) }
    LaunchedEffect(query) { delay(250); results = if (query.trim().length >= 2) repo.searchChannels(query) else emptyList() }
    LaunchedEffect(searchOpen) { if (searchOpen) { delay(80); runCatching { searchFocus.requestFocus() } } }
    BackHandler(searchOpen) { searchOpen = false; query = "" }
    val voice = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        if (r.resultCode == Activity.RESULT_OK) r.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.let { query = it }
    }

    val flow = remember(sel, dedupe, cats.isEmpty()) {
        when (val s = sel) {
            LiveScope.All -> repo.allChannels(); LiveScope.Favorites -> repo.favoriteChannels()
            is LiveScope.Group -> repo.customGroupChannels(s.id); is LiveScope.Cat -> repo.channels(s.id)
        }.cachedIn(scope)
    }
    val items = flow.collectAsLazyPagingItems()

    // first load: put the cursor on the first channel (once), so the remote works straight away
    var focusedOnce by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(items.itemCount > 0) { if (items.itemCount > 0 && !focusedOnce && !searchOpen) { focusedOnce = true; delay(60); runCatching { channelFocus.requestFocus() } } }

    fun moveFolder(c: CategoryEntity, delta: Int) {
        val i = shown.indexOf(c); val n = shown.getOrNull(i + delta) ?: return
        val keys = sorted.map(Folders::key).toMutableList()
        val a = keys.indexOf(Folders.key(c)); val b = keys.indexOf(Folders.key(n))
        keys[a] = Folders.key(n); keys[b] = Folders.key(c)
        prefs.folderOrder.value = Folders.join(keys)
    }
    fun toggleFavFolder(c: CategoryEntity) {
        val k = Folders.key(c)
        prefs.favFolders.value = Folders.join(if (k in favSet) Folders.parse(favStr) - k else Folders.parse(favStr) + k)
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val catW = (maxWidth * 0.22f).coerceIn(176.dp, 250.dp)
        val chW = (maxWidth * 0.40f).coerceIn(300.dp, 460.dp)
        Row(Modifier.fillMaxSize()) {
            // ---- folders
            LazyColumn(Modifier.width(catW).fillMaxHeight().background(Zc.Surface).padding(vertical = 16.dp, horizontal = 8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                item(key = "hdr") {
                    Column(Modifier.padding(bottom = 8.dp)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Chip(stringResource(R.string.folders_favorites), !allMode, { showAll = false })
                            Chip(stringResource(R.string.folders_all), allMode, { showAll = true })
                        }
                        Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            IconBtn(Icons.Outlined.Search, "search", { searchOpen = true }, size = 36.dp, active = searchOpen)
                            IconBtn(Icons.Outlined.Sort, "sort", { sortMenu = true }, size = 36.dp)
                            IconBtn(Icons.Outlined.Dashboard, "multiview", { Open.multiView(ctx) }, size = 36.dp)
                        }
                    }
                }
                item(key = "all") { CatRow(stringResource(R.string.all_channels), null, sel == LiveScope.All, Icons.Outlined.GridView) { selCode = "all" } }
                item(key = "fav") { CatRow(stringResource(R.string.nav_favorites), favKeys.size, sel == LiveScope.Favorites, Icons.Outlined.FavoriteBorder) { selCode = "fav" } }
                items(groups, key = { "g${it.id}" }) { g -> CatRow(g.name, null, sel == LiveScope.Group(g.id), Icons.Outlined.FolderOpen, onLong = { scope.launch { repo.deleteGroup(g.id) } }) { selCode = "g:${g.id}" } }
                if (allMode && favFolders.isEmpty() && cats.isNotEmpty()) item(key = "hint") { Txt(stringResource(R.string.folders_hint), ZType.Small, Modifier.padding(8.dp)) }
                items(shown, key = { "c${it.id}" }) { c ->
                    CatRow(c.name, c.count, sel == LiveScope.Cat(c.id), if (c.locked) Icons.Outlined.Lock else Icons.Outlined.Tv, fav = Folders.key(c) in favSet, onLong = { catMenu = c }) {
                        gate.run(c.locked) { selCode = "c:${c.id}"; prefs.lastCategory.value = c.id }
                    }
                }
            }
            // ---- channels (or search results)
            Column(Modifier.width(chW).fillMaxHeight().padding(vertical = 16.dp)) {
                if (searchOpen) {
                    Row(Modifier.padding(horizontal = 12.dp, vertical = 4.dp), verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ZField(stringResource(R.string.search_channels), query, { query = it }, Modifier.weight(1f), requester = searchFocus)
                        IconBtn(Icons.Outlined.Mic, "voice", {
                            runCatching { voice.launch(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)) }
                        }, size = 44.dp)
                        IconBtn(Icons.Outlined.Close, "close", { searchOpen = false; query = "" }, size = 44.dp)
                    }
                    Box(Modifier.fillMaxSize()) {
                        if (query.trim().length >= 2 && results.isEmpty()) Empty(stringResource(R.string.no_results), icon = Icons.Outlined.SearchOff)
                        LazyColumn(contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            items(results, key = { it.id }) { c ->
                                ChannelRow(c, c.key in favKeys, Modifier, onFocus = { focused = c }, onLong = { menu = c }) {
                                    gate.run(c.locked) { prefs.lastChannel.value = c.id; Launcher.play(ctx, PlayRequest("live", c.id, scopeCategory = c.categoryId), c.url) }
                                }
                            }
                        }
                    }
                } else Box(Modifier.fillMaxSize()) {
                    if (items.itemCount == 0) Empty(stringResource(R.string.no_channels), icon = Icons.Outlined.LiveTv)
                    val state = rememberLazyListState()
                    LazyColumn(state = state, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        items(items.itemCount, key = { items.peek(it)?.id ?: -it.toLong() }) { i ->
                            val c = items[i]
                            if (c != null) ChannelRow(
                                c, c.key in favKeys, Modifier.then(if (i == 0) Modifier.focusRequester(channelFocus) else Modifier),
                                onFocus = { focused = c },
                                onLong = { menu = c },
                            ) { gate.run(c.locked) { prefs.lastChannel.value = c.id; Launcher.play(ctx, PlayRequest("live", c.id, scopeCategory = c.categoryId), c.url) } }
                        }
                    }
                }
            }
            // ---- info
            ChannelInfoPanel(focused, favKeys, Modifier.weight(1f).fillMaxHeight().padding(20.dp), onMenu = { menu = it })
        }
    }
    menu?.let { ChannelMenu(it) { menu = null } }
    catMenu?.let { c ->
        val isFav = Folders.key(c) in favSet
        ActionMenu(c.name, buildList {
            add(stringResource(if (isFav) R.string.folder_unfav else R.string.folder_fav) to { toggleFavFolder(c) })
            if (sortMode == "custom") {
                add(stringResource(R.string.folder_up) to { moveFolder(c, -1) })
                add(stringResource(R.string.folder_down) to { moveFolder(c, 1) })
            }
            add(stringResource(if (c.locked) R.string.unlock else R.string.lock) to { scope.launch { repo.setCategoryLocked(c.id, !c.locked) } })
            add(stringResource(R.string.hide) to { scope.launch { repo.setCategoryHidden(c.id, true) } })
        }) { catMenu = null }
    }
    if (sortMenu) {
        fun label(code: String, res: Int) = (if (sortMode == code) "✓  " else "     ") + ctx.getString(res)
        ActionMenu(stringResource(R.string.sort_folders), listOf(
            label("provider", R.string.sort_provider) to { prefs.folderSort.value = "provider" },
            label("az", R.string.sort_az) to { prefs.folderSort.value = "az" },
            label("custom", R.string.sort_custom) to {
                if (prefs.folderOrder.value.isBlank()) prefs.folderOrder.value = Folders.join(cats.map(Folders::key))
                prefs.folderSort.value = "custom"
            },
        )) { sortMenu = false }
    }
    gate.Dialog()
}

@Composable
private fun CatRow(label: String, count: Int?, selected: Boolean, icon: androidx.compose.ui.graphics.vector.ImageVector, fav: Boolean = false, onLong: (() -> Unit)? = null, onClick: () -> Unit) {
    ListRow(selected, onClick, onLongClick = onLong) {
        androidx.tv.material3.Icon(icon, null, Modifier.size(18.dp), tint = if (selected) Zc.Coral else Zc.Dim)
        Txt(label, ZType.Body, Modifier.padding(start = 10.dp).weight(1f), maxLines = 1, color = if (selected) Color.White else Zc.Dim)
        if (fav) androidx.tv.material3.Icon(Icons.Outlined.Star, null, Modifier.padding(end = 4.dp).size(14.dp), tint = Zc.Amber)
        if (count != null && count > 0) Txt(count.toString(), ZType.Small)
    }
}

@Composable
private fun ChannelRow(c: ChannelEntity, fav: Boolean, modifier: Modifier, onFocus: () -> Unit, onLong: () -> Unit, onClick: () -> Unit) {
    val repo = ServiceLocator.repo
    var now by remember(c.id) { mutableStateOf<EpgEntity?>(null) }
    LaunchedEffect(c.id) { now = if (c.epgId.isBlank()) null else repo.nowNext(c).first }
    ListRow(false, onClick, modifier, onLongClick = onLong, onFocus = onFocus) {
        if (c.number > 0) Txt(c.number.toString(), ZType.Small, Modifier.width(30.dp))
        ChannelLogo(c.logo, c.displayName, 44.dp)
        Column(Modifier.padding(start = 12.dp).weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Txt(c.displayName, ZType.Label, Modifier.weight(1f, false), maxLines = 1)
                if (c.quality > 0 && ServiceLocator.prefs.showBadges.value) Badge(Classifier.qualityLabel(c.quality), Zc.Faint, Modifier.padding(start = 6.dp))
                if (c.catchupDays > 0) Badge("⟲", Zc.Faint, Modifier.padding(start = 4.dp))
            }
            val n = now
            if (n != null) {
                Txt(n.title, ZType.Small, maxLines = 1)
                Progress(((System.currentTimeMillis() - n.start).toFloat() / (n.end - n.start).coerceAtLeast(1)), Modifier.padding(top = 3.dp, end = 12.dp), 2.dp)
            }
        }
        if (c.locked) androidx.tv.material3.Icon(Icons.Outlined.Lock, null, Modifier.size(16.dp), tint = Zc.Dim)
        if (fav) androidx.tv.material3.Icon(Icons.Outlined.Favorite, null, Modifier.size(16.dp), tint = Zc.Coral)
    }
}

@Composable
private fun ChannelInfoPanel(ch: ChannelEntity?, favKeys: List<String>, modifier: Modifier, onMenu: (ChannelEntity) -> Unit) {
    val repo = ServiceLocator.repo
    val ctx = LocalContext.current
    var progs by remember { mutableStateOf<List<EpgEntity>>(emptyList()) }
    var fallback by remember { mutableStateOf<List<com.kivora.tv.data.remote.XtreamApi.ShortEpg>>(emptyList()) }
    var sheet by remember { mutableStateOf<EpgEntity?>(null) }
    LaunchedEffect(ch?.id) {
        progs = emptyList(); fallback = emptyList()
        if (ch == null) return@LaunchedEffect
        delay(200)
        val now = System.currentTimeMillis()
        progs = repo.programsFor(ch, now - 3_600_000, now + 8 * 3_600_000).filter { it.end > now }.take(8)
        if (progs.isEmpty() && ch.remoteId.isNotBlank()) fallback = repo.shortEpgFallback(ch)
    }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (ch == null) { Empty(stringResource(R.string.select_channel), icon = Icons.Outlined.Tv); return@Column }
        Row(verticalAlignment = Alignment.CenterVertically) {
            ChannelLogo(ch.logo, ch.displayName, 64.dp)
            Column(Modifier.padding(start = 14.dp)) {
                Txt(ch.displayName, ZType.Title, maxLines = 2)
                Txt(listOfNotNull(Classifier.qualityLabel(ch.quality), ch.country.takeIf { it.isNotBlank() }, if (ch.catchupDays > 0) "Replay ${ch.catchupDays}d" else null).joinToString("  ·  "), ZType.Small)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ZButton(stringResource(R.string.watch_now), { ServiceLocator.prefs.lastChannel.value = ch.id; Launcher.play(ctx, PlayRequest("live", ch.id, scopeCategory = ch.categoryId), ch.url) }, primary = true, icon = Icons.Outlined.PlayArrow)
            ZButton(stringResource(R.string.options), { onMenu(ch) }, icon = Icons.Outlined.MoreHoriz)
        }
        Txt(stringResource(R.string.programme), ZType.Section, Modifier.padding(top = 8.dp))
        val now = System.currentTimeMillis()
        LazyColumn(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            items(progs, key = { it.id }) { p ->
                val live = p.start <= now
                ListRow(live, { sheet = p }) {
                    Txt(Fmt.time(p.start), ZType.Small, Modifier.width(48.dp), color = if (live) Zc.Coral else Zc.Dim)
                    Column(Modifier.weight(1f)) {
                        Txt(p.title, ZType.Body, maxLines = 1)
                        if (live) Progress(((now - p.start).toFloat() / (p.end - p.start).coerceAtLeast(1)), Modifier.padding(top = 3.dp), 2.dp)
                    }
                }
            }
            items(fallback) { p -> Row(Modifier.padding(12.dp, 6.dp)) { Txt(Fmt.time(p.start), ZType.Small, Modifier.width(48.dp)); Txt(p.title, ZType.Body, maxLines = 1) } }
            if (progs.isEmpty() && fallback.isEmpty()) item { Txt(stringResource(R.string.no_epg), ZType.BodyDim, Modifier.padding(8.dp)) }
        }
    }
    sheet?.let { ProgramActions(ch!!, it) { sheet = null } }
}
