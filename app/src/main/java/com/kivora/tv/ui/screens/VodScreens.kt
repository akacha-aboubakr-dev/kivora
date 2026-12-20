package com.kivora.tv.ui.screens

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.speech.RecognizerIntent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.saveable.rememberSaveable
import kotlinx.coroutines.delay
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.paging.cachedIn
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.paging.compose.itemKey
import com.kivora.tv.R
import com.kivora.tv.ServiceLocator
import com.kivora.tv.data.db.*
import com.kivora.tv.util.Open
import com.kivora.tv.ui.components.*
import com.kivora.tv.ui.theme.*
import com.kivora.tv.util.Fmt
import com.kivora.tv.util.Launcher
import com.kivora.tv.util.PlayRequest
import kotlinx.coroutines.launch

private val GENRES = listOf("Action", "Comedy", "Drama", "Thriller", "Horror", "Sci-Fi", "Animation", "Crime", "Documentary", "Family", "Romance", "Fantasy")

/**
 * Stremio-style browse. Default view is "Discover": continue watching, recent releases, recently added,
 * then category rows. Picking a category or any filter switches to a poster grid. The search button only
 * searches this screen's content type (movies here, series on the series screen).
 */
@Composable
fun VodBrowseScreen(series: Boolean) {
    val repo = ServiceLocator.repo
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val gate = rememberLockGate()
    val cats by repo.categories(if (series) Kind.SERIES else Kind.MOVIE).collectAsStateWithLifecycle(emptyList())
    var catId by rememberSaveable(series) { mutableLongStateOf(0) }   // 0 = discover
    var genre by rememberSaveable(series) { mutableStateOf("") }
    var sort by rememberSaveable(series) { mutableStateOf("added") }
    var minRating by rememberSaveable(series) { mutableDoubleStateOf(0.0) }
    var showFilters by rememberSaveable(series) { mutableStateOf(false) }
    var searchOpen by rememberSaveable(series) { mutableStateOf(false) }
    var query by rememberSaveable(series) { mutableStateOf("") }
    val searchFocus = remember { FocusRequester() }
    var resM by remember { mutableStateOf<List<VodEntity>>(emptyList()) }
    var resS by remember { mutableStateOf<List<SeriesEntity>>(emptyList()) }

    // a refresh recreates folders with new ids: never keep pointing at one that no longer exists
    LaunchedEffect(cats) { if (catId != 0L && cats.isNotEmpty() && cats.none { it.id == catId }) catId = 0 }
    val filtersActive = genre.isNotEmpty() || minRating > 0 || sort != "added"
    val gridMode = catId != 0L || filtersActive

    LaunchedEffect(query, series) {
        delay(250)
        if (query.trim().length >= 2) { if (series) resS = repo.searchSeries(query) else resM = repo.searchMovies(query) } else { resM = emptyList(); resS = emptyList() }
    }
    LaunchedEffect(searchOpen) { if (searchOpen) { delay(80); runCatching { searchFocus.requestFocus() } } }
    BackHandler(searchOpen) { searchOpen = false; query = "" }
    val voice = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        if (r.resultCode == Activity.RESULT_OK) r.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.let { query = it }
    }

    val movieFlow = remember(catId, genre, sort, minRating, series) {
        if (series) null else if (catId == 0L) repo.moviesFiltered(genre, minRating, 0, sort) else repo.movies(catId)
    }?.let { remember(it) { it.cachedIn(scope) } }
    val seriesFlow = remember(catId, genre, sort, minRating, series) {
        if (!series) null else if (catId == 0L) repo.seriesFiltered(genre, minRating, 0, sort) else repo.series(catId)
    }?.let { remember(it) { it.cachedIn(scope) } }
    val movies = movieFlow?.collectAsLazyPagingItems()
    val shows = seriesFlow?.collectAsLazyPagingItems()
    val count = movies?.itemCount ?: shows?.itemCount ?: 0

    fun openMovie(m: VodEntity) = gate.run(m.locked) { Open.movie(ctx, m.id) }
    fun openShow(s: SeriesEntity) = gate.run(s.locked) { Open.show(ctx, s.id) }

    Column(Modifier.fillMaxSize().padding(top = 16.dp)) {
        Row(Modifier.padding(start = 40.dp, end = 32.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Txt(stringResource(if (series) R.string.nav_series else R.string.nav_movies), ZType.Title, Modifier.padding(end = 16.dp))
            LazyRow(Modifier.weight(1f), contentPadding = PaddingValues(vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                item { Chip(stringResource(R.string.discover), catId == 0L, { catId = 0 }) }
                items(cats, key = { it.id }) { c -> Chip(c.name + if (c.locked) " 🔒" else "", catId == c.id, { gate.run(c.locked) { catId = c.id } }) }
            }
            IconBtn(Icons.Outlined.Search, "search", { searchOpen = true }, Modifier.padding(start = 12.dp), active = searchOpen)
            IconBtn(Icons.Outlined.FilterList, "filters", { showFilters = !showFilters }, Modifier.padding(start = 8.dp), active = showFilters || filtersActive)
        }
        if (showFilters) {
            LazyRow(Modifier.padding(bottom = 10.dp), contentPadding = PaddingValues(horizontal = 40.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                item { Chip(stringResource(R.string.sort_recent), sort == "added", { sort = "added" }) }
                item { Chip(stringResource(R.string.sort_year), sort == "year", { sort = "year" }) }
                item { Chip(stringResource(R.string.sort_rating), sort == "rating", { sort = "rating" }) }
                item { Chip("★ 7+", minRating >= 7, { minRating = if (minRating >= 7) 0.0 else 7.0 }) }
                items(GENRES) { g -> Chip(g, genre == g, { genre = if (genre == g) "" else g }) }
                if (filtersActive) item { Chip("✕", false, { genre = ""; sort = "added"; minRating = 0.0 }) }
            }
        }
        when {
            searchOpen -> {
                Row(Modifier.padding(horizontal = 40.dp, vertical = 4.dp), verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    ZField(stringResource(if (series) R.string.search_series else R.string.search_movies), query, { query = it }, Modifier.weight(1f), requester = searchFocus)
                    IconBtn(Icons.Outlined.Mic, "voice", {
                        runCatching { voice.launch(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)) }
                    }, size = 44.dp)
                    IconBtn(Icons.Outlined.Close, "close", { searchOpen = false; query = "" }, size = 44.dp)
                }
                Box(Modifier.fillMaxSize()) {
                    LazyVerticalGrid(GridCells.Adaptive(130.dp), contentPadding = PaddingValues(start = 44.dp, end = 32.dp, bottom = 40.dp, top = 12.dp), horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        if (!series) items(resM, key = { it.id }) { m -> PosterCard(m.name, m.poster, { openMovie(m) }, rating = m.rating, subtitle = m.year.takeIf { it > 0 }?.toString()) }
                        else items(resS, key = { it.id }) { s -> PosterCard(s.name, s.poster, { openShow(s) }, rating = s.rating, subtitle = s.year.takeIf { it > 0 }?.toString()) }
                    }
                    if (query.trim().length >= 2 && (if (series) resS.isEmpty() else resM.isEmpty())) Empty(stringResource(R.string.no_results), icon = Icons.Outlined.SearchOff)
                }
            }
            gridMode -> Box(Modifier.fillMaxSize()) {
                LazyVerticalGrid(GridCells.Adaptive(130.dp), contentPadding = PaddingValues(start = 44.dp, end = 32.dp, bottom = 40.dp, top = 8.dp), horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    if (movies != null) items(movies.itemCount, key = movies.itemKey { it.id }) { i ->
                        movies[i]?.let { m -> PosterCard(m.name, m.poster, { openMovie(m) }, rating = m.rating, subtitle = m.year.takeIf { it > 0 }?.toString()) }
                    }
                    if (shows != null) items(shows.itemCount, key = shows.itemKey { it.id }) { i ->
                        shows[i]?.let { s -> PosterCard(s.name, s.poster, { openShow(s) }, rating = s.rating, subtitle = s.year.takeIf { it > 0 }?.toString()) }
                    }
                }
                if (count == 0) Empty(stringResource(R.string.nothing_here))
            }
            else -> Discover(series, cats, ::openMovie, ::openShow)
        }
    }
    gate.Dialog()
}

/** Default Stremio-like view: recently watched first, then recent releases, then what was added lately, then categories. */
@Composable
private fun Discover(series: Boolean, cats: List<CategoryEntity>, openMovie: (VodEntity) -> Unit, openShow: (SeriesEntity) -> Unit) {
    val repo = ServiceLocator.repo
    val ctx = LocalContext.current
    val contM by repo.continueMovies().collectAsStateWithLifecycle(emptyList())
    val contS by repo.continueSeries().collectAsStateWithLifecycle(emptyList())
    val relM by repo.movieReleases().collectAsStateWithLifecycle(emptyList())
    val relS by repo.seriesReleases().collectAsStateWithLifecycle(emptyList())
    val latM by repo.latestMovies().collectAsStateWithLifecycle(emptyList())
    val latS by repo.latestSeries().collectAsStateWithLifecycle(emptyList())
    val prog by repo.movieProgress().collectAsStateWithLifecycle(emptyList())
    val progMap = remember(prog) { prog.associateBy { it.itemKey } }
    val empty = if (series) contS.isEmpty() && relS.isEmpty() && latS.isEmpty() else contM.isEmpty() && relM.isEmpty() && latM.isEmpty()

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 48.dp, top = 4.dp), verticalArrangement = Arrangement.spacedBy(22.dp)) {
        if (!series && contM.isNotEmpty()) item(key = "cm") {
            SectionRow(stringResource(R.string.continue_watching)) {
                items(contM, key = { "cm${it.id}" }) { m ->
                    val p = progMap[m.key]
                    LandscapeCard(m.name, m.backdrop.ifBlank { m.poster }, { Launcher.play(ctx, PlayRequest("movie", m.id, p?.positionMs ?: 0, title = m.name), m.url) },
                        progress = p?.let { if (it.durationMs > 0) it.positionMs.toFloat() / it.durationMs else 0f } ?: 0f, onLongClick = { openMovie(m) })
                }
            }
        }
        if (series && contS.isNotEmpty()) item(key = "cs") {
            SectionRow(stringResource(R.string.continue_watching)) { items(contS, key = { "cs${it.id}" }) { s -> LandscapeCard(s.name, s.backdrop.ifBlank { s.poster }, { openShow(s) }) } }
        }
        if (!series && relM.isNotEmpty()) item(key = "rm") {
            SectionRow(stringResource(R.string.recent_releases)) { items(relM, key = { "rm${it.id}" }) { m -> PosterCard(m.name, m.poster, { openMovie(m) }, rating = m.rating, subtitle = m.year.takeIf { it > 0 }?.toString()) } }
        }
        if (series && relS.isNotEmpty()) item(key = "rs") {
            SectionRow(stringResource(R.string.recent_releases)) { items(relS, key = { "rs${it.id}" }) { s -> PosterCard(s.name, s.poster, { openShow(s) }, rating = s.rating, subtitle = s.year.takeIf { it > 0 }?.toString()) } }
        }
        if (!series && latM.isNotEmpty()) item(key = "lm") {
            SectionRow(stringResource(R.string.latest_movies)) { items(latM, key = { "lm${it.id}" }) { m -> PosterCard(m.name, m.poster, { openMovie(m) }, rating = m.rating, subtitle = m.year.takeIf { it > 0 }?.toString()) } }
        }
        if (series && latS.isNotEmpty()) item(key = "ls") {
            SectionRow(stringResource(R.string.latest_series)) { items(latS, key = { "ls${it.id}" }) { s -> PosterCard(s.name, s.poster, { openShow(s) }, rating = s.rating, subtitle = s.year.takeIf { it > 0 }?.toString()) } }
        }
        items(cats.take(6), key = { "cat${it.id}" }) { cat ->
            if (series) {
                val row by repo.seriesRow(cat.id).collectAsStateWithLifecycle(emptyList())
                if (row.isNotEmpty()) SectionRow(cat.name) { items(row, key = { "sr${it.id}" }) { s -> PosterCard(s.name, s.poster, { openShow(s) }, rating = s.rating) } }
            } else {
                val row by repo.movieRow(cat.id).collectAsStateWithLifecycle(emptyList())
                if (row.isNotEmpty()) SectionRow(cat.name) { items(row, key = { "mr${it.id}" }) { m -> PosterCard(m.name, m.poster, { openMovie(m) }, rating = m.rating) } }
            }
        }
        if (empty && cats.isEmpty()) item(key = "empty") { Box(Modifier.fillMaxWidth().height(300.dp)) { Empty(stringResource(R.string.nothing_here)) } }
    }
}

// =================================================================== Detail screens

@Composable
private fun DetailBackdrop(image: String, poster: String, content: @Composable BoxScope.() -> Unit) {
    Box(Modifier.fillMaxSize()) {
        Img(image.ifBlank { poster }, Modifier.fillMaxSize(), w = 1280, h = 720)
        Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(listOf(Color(0xF20C0B11), Color(0xCC0C0B11), Color(0x660C0B11)))))
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Transparent, Zc.Bg))))
        content()
    }
}

@Composable
private fun MetaLine(year: Int, runtime: Int, rating: Double, genre: String) {
    val parts = listOfNotNull(year.takeIf { it > 0 }?.toString(), runtime.takeIf { it > 0 }?.let { Fmt.minutes(it) }, genre.takeIf { it.isNotBlank() })
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        if (rating > 0.1) Txt("★ " + String.format("%.1f", rating), ZType.Label, color = Zc.Amber)
        Txt(parts.joinToString("  ·  "), ZType.BodyDim)
    }
}

@Composable
fun MovieDetailScreen(id: Long) {
    val repo = ServiceLocator.repo
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var movie by remember { mutableStateOf<VodEntity?>(null) }
    var similar by remember { mutableStateOf<List<VodEntity>>(emptyList()) }
    val favKeys by repo.favoriteKeys(Kind.MOVIE).collectAsStateWithLifecycle(emptyList())
    var progress by remember { mutableStateOf<ProgressEntity?>(null) }
    val play = remember { FocusRequester() }
    LaunchedEffect(id) {
        movie = repo.vod(id)
        movie?.let { m -> progress = repo.progress(m.key); movie = repo.enrichMovie(m); similar = movie?.let { repo.similarMovies(it) } ?: emptyList() }
    }
    val m = movie ?: run { Box(Modifier.fillMaxSize(), Alignment.Center) { KivoraLogo(48.dp) }; return }
    LaunchedEffect(m.id) { runCatching { play.requestFocus() } }
    val fav = m.key in favKeys
    val resume = progress?.takeIf { !it.watched && it.positionMs > 10_000 }

    DetailBackdrop(m.backdrop, m.poster) {
        Column(Modifier.fillMaxSize().padding(start = 60.dp, top = 40.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(28.dp)) {
                FocusCard({}, Modifier.width(190.dp).aspectRatio(2f / 3f), focusedScale = 1f) { Img(m.poster, Modifier.fillMaxSize(), w = 380, h = 570) }
                Column(Modifier.width(560.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Txt(m.name, ZType.Hero, maxLines = 2)
                    MetaLine(m.year, m.runtime, m.rating, m.genre)
                    if (m.plot.isNotBlank()) Txt(m.plot, ZType.Body, maxLines = 6, color = Color(0xFFD0CFDC))
                    if (m.cast.isNotBlank()) Txt(stringResource(R.string.cast) + ": " + m.cast, ZType.BodyDim, maxLines = 2)
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(top = 6.dp)) {
                        ZButton(stringResource(if (resume != null) R.string.resume else R.string.play), {
                            Launcher.play(ctx, PlayRequest("movie", m.id, resume?.positionMs ?: 0, title = m.name), m.url)
                        }, Modifier.focusRequester(play), primary = true, icon = Icons.Outlined.PlayArrow)
                        if (resume != null) ZButton(stringResource(R.string.restart), { Launcher.play(ctx, PlayRequest("movie", m.id, 0, title = m.name), m.url) }, icon = Icons.Outlined.Replay)
                        if (m.trailer.isNotBlank()) ZButton(stringResource(R.string.trailer), { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.youtube.com/watch?v=${m.trailer}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }, icon = Icons.Outlined.Movie)
                        IconBtn(if (fav) Icons.Outlined.Favorite else Icons.Outlined.FavoriteBorder, "fav", { scope.launch { repo.toggleFavorite(Kind.MOVIE, m.key, !fav) } }, active = fav)
                        IconBtn(Icons.Outlined.CheckCircle, "watched", { scope.launch { val w = progress?.watched == true; repo.markWatched(Kind.MOVIE, m.key, "", !w); progress = repo.progress(m.key) } }, active = progress?.watched == true)
                    }
                }
            }
            if (similar.isNotEmpty()) SectionRow(stringResource(R.string.similar), Modifier.padding(top = 6.dp).offset(x = (-40).dp)) {
                items(similar, key = { it.id }) { s -> PosterCard(s.name, s.poster, { Open.movie(ctx, s.id) }, width = 110.dp, rating = s.rating) }
            }
        }
    }
}

@Composable
fun SeriesDetailScreen(id: Long) {
    val repo = ServiceLocator.repo
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var show by remember { mutableStateOf<SeriesEntity?>(null) }
    var similar by remember { mutableStateOf<List<SeriesEntity>>(emptyList()) }
    var error by remember { mutableStateOf(false) }
    val episodes by repo.episodes(id).collectAsStateWithLifecycle(emptyList())
    val favKeys by repo.favoriteKeys(Kind.SERIES).collectAsStateWithLifecycle(emptyList())
    var season by remember { mutableIntStateOf(-1) }
    val first = remember { FocusRequester() }

    LaunchedEffect(id) {
        show = repo.seriesById(id)
        show?.let { s ->
            try { repo.ensureEpisodes(s) } catch (_: Exception) { error = true }
            show = repo.enrichSeries(repo.seriesById(id) ?: s)
            similar = show?.let { repo.similarSeries(it) } ?: emptyList()
        }
    }
    val s = show ?: run { Box(Modifier.fillMaxSize(), Alignment.Center) { KivoraLogo(48.dp) }; return }
    val progress by repo.progressOfSeries(s.key).collectAsStateWithLifecycle(emptyList())
    val pmap = remember(progress) { progress.associateBy { it.itemKey } }
    val seasons = remember(episodes) { episodes.map { it.season }.distinct().sorted() }
    // resume: first unfinished episode in order
    val resumeEp = remember(episodes, pmap) { episodes.firstOrNull { pmap[it.key]?.watched != true } ?: episodes.firstOrNull() }
    LaunchedEffect(seasons) { if (season < 0 && seasons.isNotEmpty()) season = resumeEp?.season ?: seasons.first() }
    val fav = s.key in favKeys

    fun playEp(e: EpisodeEntity) = Launcher.play(ctx, PlayRequest("episode", e.id, pmap[e.key]?.positionMs ?: 0, title = s.name + " · S${e.season}E${e.episode}"), e.url)

    DetailBackdrop(s.backdrop, s.poster) {
        Row(Modifier.fillMaxSize().padding(start = 60.dp, top = 36.dp, end = 40.dp), horizontalArrangement = Arrangement.spacedBy(32.dp)) {
            Column(Modifier.width(380.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Txt(s.name, ZType.Hero, maxLines = 2)
                MetaLine(s.year, 0, s.rating, s.genre)
                if (s.plot.isNotBlank()) Txt(s.plot, ZType.Body, maxLines = 7, color = Color(0xFFD0CFDC))
                if (s.cast.isNotBlank()) Txt(stringResource(R.string.cast) + ": " + s.cast, ZType.BodyDim, maxLines = 2)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(top = 6.dp)) {
                    ZButton(stringResource(if (pmap.isNotEmpty()) R.string.resume else R.string.play), { resumeEp?.let(::playEp) }, Modifier.focusRequester(first), primary = true, icon = Icons.Outlined.PlayArrow, enabled = resumeEp != null)
                    if (s.trailer.isNotBlank()) IconBtn(Icons.Outlined.Movie, "trailer", { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.youtube.com/watch?v=${s.trailer}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) })
                    IconBtn(if (fav) Icons.Outlined.Favorite else Icons.Outlined.FavoriteBorder, "fav", { scope.launch { repo.toggleFavorite(Kind.SERIES, s.key, !fav) } }, active = fav)
                }
                if (similar.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    Txt(stringResource(R.string.similar), ZType.Section)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) { items(similar, key = { it.id }) { x -> PosterCard(x.name, x.poster, { Open.show(ctx, x.id) }, width = 84.dp) } }
                }
            }
            Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(seasons) { n -> Chip(stringResource(R.string.season_n, n), season == n, { season = n }) }
                }
                if (episodes.isEmpty()) Empty(stringResource(if (error) R.string.episodes_error else R.string.loading))
                LazyColumn(verticalArrangement = Arrangement.spacedBy(4.dp), contentPadding = PaddingValues(bottom = 40.dp)) {
                    items(episodes.filter { it.season == season }, key = { it.id }) { e ->
                        val p = pmap[e.key]
                        ListRow(false, { playEp(e) }, onLongClick = { scope.launch { repo.markWatched(Kind.SERIES, e.key, s.key, p?.watched != true) } }) {
                            Box(Modifier.width(130.dp).aspectRatio(16f / 9f).clip(RoundedCornerShape(8.dp)).background(Zc.SurfaceHi)) {
                                Img(e.image.ifBlank { s.backdrop.ifBlank { s.poster } }, Modifier.fillMaxSize(), w = 260, h = 146)
                                if (p != null && p.durationMs > 0 && !p.watched) Progress(p.positionMs.toFloat() / p.durationMs, Modifier.align(Alignment.BottomCenter).padding(6.dp))
                                if (p?.watched == true) Box(Modifier.align(Alignment.TopEnd).padding(4.dp)) { Badge("✓", Zc.Green) }
                            }
                            Column(Modifier.padding(start = 14.dp).weight(1f)) {
                                Txt("${e.episode}. ${e.title}", ZType.Label, maxLines = 1)
                                if (e.plot.isNotBlank()) Txt(e.plot, ZType.Small, maxLines = 2)
                                if (e.durationSec > 0) Txt(Fmt.minutes(e.durationSec / 60), ZType.Small)
                            }
                        }
                    }
                }
            }
        }
    }
    LaunchedEffect(resumeEp?.id) { runCatching { first.requestFocus() } }
}
