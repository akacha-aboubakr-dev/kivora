package com.kivora.tv.data.repo

import android.content.Context
import android.net.Uri
import androidx.room.withTransaction
import com.kivora.tv.data.db.*
import com.kivora.tv.data.parse.M3uParser
import com.kivora.tv.data.remote.*
import com.kivora.tv.R
import com.kivora.tv.domain.Classifier
import com.kivora.tv.util.Prefs
import kotlinx.coroutines.Dispatchers
import com.kivora.tv.util.Diag
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

data class ImportProgress(
    val playlistId: Long, val stage: String, val count: Int = 0, val done: Boolean = false, val error: String? = null,
    val fraction: Float = 0f, val name: String = "", val blocking: Boolean = true,
    val live: Int = 0, val movies: Int = 0, val series: Int = 0, val bytes: Long = 0, val part: Int = 0,
)

/** Smooth 0..1 curve for sources whose total size is unknown: grows fast at first, never reaches 1. */
private fun asym(x: Float) = 1f - 1f / (1f + x)

/** Downloads a source to disk first, then writes it to Room in large batches inside one transaction. */
class Importer(private val ctx: Context, private val db: AppDatabase, private val prefs: Prefs) {
    val state = MutableStateFlow<ImportProgress?>(null)
    private val adultRe = Regex("\\bxxx\\b|adult|porn|erotic|[+]18|18[+]|\\bsex|playboy|hustler|brazzers|for adults")

    private var curName = ""; private var curBlocking = true
    private var live = 0; private var movies = 0; private var series = 0; private var bytes = 0L; private var part = 0

    private var oldLive = 0; private var m3uN = 0

    /** Never replace a working library with an empty or truncated answer from the server. */
    private fun sanity(newTotal: Int, newLive: Int?) {
        if (newTotal == 0) throw IOException(ctx.getString(R.string.imp_empty))
        if (newLive != null && oldLive > 100 && newLive < oldLive * 0.4) throw IOException(ctx.getString(R.string.imp_shrunk, newLive, oldLive))
    }

    private fun emit(pid: Long, stage: String, fraction: Float, count: Int? = null, done: Boolean = false, error: String? = null) {
        state.value = ImportProgress(pid, stage, count ?: (live + movies + series), done, error, fraction.coerceIn(0f, 1f), curName, curBlocking, live, movies, series, bytes, part)
    }

    /** Clears a finished/failed state (used when the user dismisses the error panel). */
    fun dismiss() { state.value = null }

    /** [blocking] = the UI locks until the import ends (first import, manual refresh); background refreshes stay silent. */
    suspend fun import(p: PlaylistEntity, blocking: Boolean = true): List<String> = withContext(Dispatchers.IO) {
        m3uN = 0
        curName = p.name; curBlocking = blocking; live = 0; movies = 0; series = 0; bytes = 0; part = 0
        oldLive = db.channels().countFor(p.id)
        Diag.log("import start \"${p.name}\" (${p.type}) blocking=$blocking, existing channels=$oldLive")
        val tmp = File(ctx.cacheDir, "import_${p.id}").apply { deleteRecursively(); mkdirs() }
        var epgUrls: List<String> = emptyList()
        try {
            emit(p.id, "connect", 0.01f)
            var account: XtreamAccount? = null
            when (p.type) {
                SourceType.M3U -> epgUrls = importM3u(p, tmp)
                SourceType.XTREAM -> { account = importXtream(p, tmp); epgUrls = listOf(XtreamApi(p).xmltvUrl()) }
            }
            emit(p.id, "finalize", 0.96f)
            val ch = db.channels()
            ch.applyHidden(p.id); ch.applyLocked(p.id); ch.applyNames(p.id); ch.applyNumbers(p.id)
            db.vods().applyHidden(p.id); db.series().applyHidden(p.id)
            db.categories().recountLive(p.id); db.categories().recountMovies(p.id); db.categories().recountSeries(p.id)
            db.categories().deleteEmpty(p.id)
            db.playlists().update(
                p.copy(
                    lastUpdated = System.currentTimeMillis(), status = "OK",
                    expiry = account?.expiry ?: p.expiry, maxConnections = account?.maxConnections ?: p.maxConnections,
                )
            )
            emit(p.id, "done", 1f, count = ch.countFor(p.id), done = true)
            Diag.log("import OK \"${p.name}\": ${ch.countFor(p.id)} channels, ${db.vods().countFor(p.id)} movies, ${db.series().countFor(p.id)} series")
        } catch (e: Exception) {
            Diag.log("import FAILED \"${p.name}\": ${e.message} (previous library kept)")
            db.playlists().get(p.id)?.let { db.playlists().update(it.copy(status = "ERROR: ${e.message}")) }
            emit(p.id, "error", state.value?.fraction ?: 0f, count = 0, done = true, error = e.message ?: e.javaClass.simpleName)
            throw e
        } finally {
            tmp.deleteRecursively()
        }
        (epgUrls + listOfNotNull(p.epgUrl.takeIf { it.isNotBlank() })).distinct()
    }

    // ----------------------------------------------------------------------------------------- M3U

    private suspend fun importM3u(p: PlaylistEntity, dir: File): List<String> {
        val file = File(dir, "list.m3u")
        emit(p.id, "download", 0.03f)
        fetchLocalOrRemote(p.url, file, p.userAgent) { b -> bytes = b; emit(p.id, "download", 0.03f + 0.52f * asym(b / 8_000_000f), count = 0) }
        var headerEpg = emptyList<String>()
        db.withTransaction {
            wipe(p.id)
            val sink = Sink(p)
            file.bufferedReader(Charsets.UTF_8, 128 * 1024).use { r ->
                var n = 0
                for (e in M3uParser.entries(r, onHeader = { headerEpg = it.epgUrls })) {
                    sink.addM3u(e)
                    m3uN = n + 1
                    if (++n % 2000 == 0) emit(p.id, "parse", 0.56f + 0.38f * asym(n / 30_000f), count = n)
                }
            }
            sink.flush()
            sanity(m3uN, null)
        }
        return headerEpg
    }

    private suspend fun fetchLocalOrRemote(url: String, dest: File, ua: String, onBytes: (Long) -> Unit = {}) {
        if (url.startsWith("http://") || url.startsWith("https://")) Http.download(url, dest, ua.ifBlank { prefs.userAgent.value }, onBytes)
        else {
            val uri = if (url.startsWith("/")) Uri.fromFile(File(url)) else Uri.parse(url)
            ctx.contentResolver.openInputStream(uri)?.use { i -> dest.outputStream().use { o -> i.copyTo(o) } }
                ?: throw IOException("Cannot open $url")
        }
    }

    // ---------------------------------------------------------------------------------------- Xtream

    private suspend fun importXtream(p: PlaylistEntity, dir: File): XtreamAccount {
        val api = XtreamApi(p)
        emit(p.id, "connect", 0.02f)
        val account = api.account()
        if (account.status.isNotBlank() && !account.status.equals("Active", true))
            throw IOException("Account ${account.status}")
        val files = listOf("get_live_categories", "get_live_streams", "get_vod_categories", "get_vod_streams", "get_series_categories", "get_series")
        var done = 0L; var lastEmit = 0L
        files.forEachIndexed { i, a ->
            part = i / 2
            emit(p.id, "download", 0.04f + 0.5f * (i / 6f))
            try {
                api.fetchTo(a, File(dir, "$a.json")) { b ->
                    if (b - lastEmit > 262_144) { lastEmit = b; bytes = done + b; emit(p.id, "download", 0.04f + 0.5f * ((i + asym(b / 8_000_000f)) / 6f)) }
                }
            } catch (e: Exception) { if (i < 2) throw e else File(dir, "$a.json").writeText("[]") }
            done += File(dir, "$a.json").length(); lastEmit = 0; bytes = done
        }
        val fmt = prefs.liveFormat.value
        db.withTransaction {
            wipe(p.id)
            val sink = Sink(p)
            val liveCats = HashMap<String, String>(); val vodCats = HashMap<String, String>(); val serCats = HashMap<String, String>()
            api.readArray(File(dir, "get_live_categories.json")).forEach { liveCats[it.str("category_id")] = it.str("category_name") }
            api.readArray(File(dir, "get_vod_categories.json")).forEach { vodCats[it.str("category_id")] = it.str("category_name") }
            api.readArray(File(dir, "get_series_categories.json")).forEach { serCats[it.str("category_id")] = it.str("category_name") }
            // keep provider's category order
            liveCats.values.forEach { sink.cat(Kind.LIVE, it) }
            vodCats.values.forEach { sink.cat(Kind.MOVIE, it) }
            serCats.values.forEach { sink.cat(Kind.SERIES, it) }

            part = 0
            for (o in api.readArray(File(dir, "get_live_streams.json"))) {
                val id = o.str("stream_id"); val name = o.str("name")
                val cat = sink.cat(Kind.LIVE, liveCats[o.str("category_id")] ?: "Live")
                val archive = o.int("tv_archive") == 1
                sink.addChannel(
                    cat, name, api.liveUrl(id, fmt), o.str("stream_icon"), o.str("epg_channel_id"), id, o.int("num").let { 0 },
                    if (archive) o.int("tv_archive_duration").coerceAtLeast(1) else 0, if (archive) api.catchupTemplate(id) else "",
                )
                if (++live % 1000 == 0) emit(p.id, "parse", 0.56f + 0.16f * asym(live / 20_000f))
            }
            part = 1; emit(p.id, "parse", 0.72f)
            for (o in api.readArray(File(dir, "get_vod_streams.json"))) {
                val id = o.str("stream_id"); val name = o.str("name")
                val cat = sink.cat(Kind.MOVIE, vodCats[o.str("category_id")] ?: "Movies")
                val ext = o.str("container_extension")
                sink.addVod(
                    cat, name, api.movieUrl(id, ext), o.str("stream_icon"), id, ext,
                    o.dbl("rating").takeIf { it > 0 } ?: o.dbl("rating_5based") * 2, o.long("added") * 1000, o.int("tmdb"), o.int("year"),
                )
                if (++movies % 1000 == 0) emit(p.id, "parse", 0.72f + 0.16f * asym(movies / 20_000f))
            }
            part = 2; emit(p.id, "parse", 0.88f)
            for (o in api.readArray(File(dir, "get_series.json"))) {
                val id = o.str("series_id"); val name = o.str("name")
                val cat = sink.cat(Kind.SERIES, serCats[o.str("category_id")] ?: "Series")
                sink.addSeriesXtream(
                    cat, name, id, o.str("cover"), o.str("plot"), o.str("cast"), o.str("genre"), o.dbl("rating"),
                    (o["backdrop_path"] as? kotlinx.serialization.json.JsonArray)?.firstOrNull()?.let { (it as? kotlinx.serialization.json.JsonPrimitive)?.content } ?: "",
                    o.long("last_modified") * 1000, o.str("releaseDate").take(4).toIntOrNull() ?: o.str("year").toIntOrNull() ?: 0,
                )
                if (++series % 500 == 0) emit(p.id, "parse", 0.88f + 0.07f * asym(series / 5_000f))
            }
            sink.flush()
            sanity(live + movies + series, live)
        }
        return account
    }

    private suspend fun wipe(pid: Long) {
        db.channels().deleteFor(pid); db.vods().deleteFor(pid); db.series().deleteFor(pid)
        db.series().deleteOrphanEpisodes(); db.categories().deleteFor(pid)
    }

    // ------------------------------------------------------------------------------------------ sink

    private inner class Sink(val p: PlaylistEntity) {
        private val cats = HashMap<String, Long>()
        private var catOrder = 0
        private val channels = ArrayList<ChannelEntity>(2048)
        private val vods = ArrayList<VodEntity>(2048)
        private var chIdx = 0; private var vIdx = 0; private var sIdx = 0
        private val seriesIds = HashMap<String, Long>()
        private val pendingEpisodes = ArrayList<EpisodeEntity>(2048)
        private val epCounter = HashMap<String, Int>()
        private val hideAdult = prefs.hideAdult.value

        suspend fun cat(kind: Kind, rawName: String): Long {
            val name = rawName.ifBlank { "Other" }
            val k = "${kind.name}|$name"
            cats[k]?.let { return it }
            val adult = adultRe.containsMatchIn(name.lowercase())
            val id = db.categories().insert(
                CategoryEntity(
                    playlistId = p.id, kind = kind, name = Classifier.cleanTitle(name).ifBlank { name }, remoteId = name,
                    country = Classifier.country(name, name), sortIdx = catOrder++, hidden = adult && hideAdult, locked = adult,
                )
            )
            cats[k] = id; return id
        }

        suspend fun addM3u(e: com.kivora.tv.data.parse.M3uEntry) {
            val kind = Classifier.kindOf(e.url, e.group, e.name)
            val group = e.group.ifBlank { when (kind) { Kind.LIVE -> "Live"; Kind.MOVIE -> "Movies"; Kind.SERIES -> "Series" } }
            val cat = cat(kind, group)
            when (kind) {
                Kind.LIVE -> addChannel(cat, e.name, e.url, e.logo, e.tvgId, "", e.number, e.catchupDays, e.catchupSource)
                Kind.MOVIE -> addVod(cat, e.name, e.url, e.logo, "", Classifier.extension(e.url), 0.0, 0, 0, 0)
                Kind.SERIES -> addSeriesEpisodeM3u(cat, e)
            }
        }

        suspend fun addChannel(cat: Long, rawName: String, url: String, logo: String, epgId: String, remote: String, number: Int, catchupDays: Int, catchupSrc: String) {
            val clean = Classifier.cleanTitle(rawName)
            val country = Classifier.country(rawName, "")
            channels += ChannelEntity(
                playlistId = p.id, categoryId = cat, key = Classifier.channelKey(p.id, epgId.lowercase(), clean, remote),
                name = clean, cleanName = Classifier.normalize(clean), baseName = Classifier.baseName(rawName), logo = logo, url = url,
                remoteId = remote, epgId = epgId.lowercase(), number = number, quality = Classifier.quality(rawName),
                country = country, lang = Classifier.lang(country), catchupDays = catchupDays, catchupSource = catchupSrc, sortIdx = chIdx++,
            )
            if (channels.size >= 2000) flushChannels()
        }

        suspend fun addVod(cat: Long, rawName: String, url: String, poster: String, remote: String, ext: String, rating: Double, added: Long, tmdb: Int, yearHint: Int) {
            val year = yearHint.takeIf { it > 0 } ?: Classifier.year(rawName)
            val clean = Classifier.titleWithoutYear(Classifier.cleanTitle(rawName))
            vods += VodEntity(
                playlistId = p.id, categoryId = cat, key = Classifier.vodKey(p.id, clean, year, remote),
                name = clean, cleanName = Classifier.normalize(clean), year = year, poster = poster, url = url, remoteId = remote,
                ext = ext, rating = rating, tmdbId = tmdb, addedAt = added.takeIf { it > 0 } ?: System.currentTimeMillis() - vIdx, sortIdx = vIdx++,
            )
            if (vods.size >= 2000) flushVods()
        }

        suspend fun addSeriesXtream(cat: Long, rawName: String, remote: String, cover: String, plot: String, cast: String, genre: String, rating: Double, backdrop: String, added: Long, year: Int) {
            val clean = Classifier.titleWithoutYear(Classifier.cleanTitle(rawName))
            val e = SeriesEntity(
                playlistId = p.id, categoryId = cat, key = "s|${p.id}|x$remote", name = clean, cleanName = Classifier.normalize(clean),
                year = year.takeIf { it > 0 } ?: Classifier.year(rawName), poster = cover, backdrop = backdrop, remoteId = remote,
                rating = rating, plot = plot, genre = genre, cast = cast, addedAt = added.takeIf { it > 0 } ?: System.currentTimeMillis() - sIdx, sortIdx = sIdx++,
            )
            pendingSeries += e
            if (pendingSeries.size >= 1000) flushSeries()
        }
        private val pendingSeries = ArrayList<SeriesEntity>(1024)
        private suspend fun flushSeries() {
            if (pendingSeries.isEmpty()) return
            db.series().insertAll(ArrayList(pendingSeries)); pendingSeries.clear()
        }

        suspend fun addSeriesEpisodeM3u(cat: Long, e: com.kivora.tv.data.parse.M3uEntry) {
            val info = Classifier.episodeInfo(e.name)
            val title = Classifier.titleWithoutYear(info?.series ?: Classifier.cleanTitle(e.name))
            val skey = Classifier.seriesKey(p.id, title)
            var sid = seriesIds[skey]
            if (sid == null) {
                val se = SeriesEntity(
                    playlistId = p.id, categoryId = cat, key = skey, name = title, cleanName = Classifier.normalize(title),
                    year = Classifier.year(e.name), poster = e.logo, addedAt = System.currentTimeMillis() - sIdx, sortIdx = sIdx++, episodesLoaded = true,
                )
                sid = db.series().insertAll(listOf(se)).first()
                seriesIds[skey] = sid
            }
            val season = info?.season ?: 1
            val ep = info?.episode ?: (epCounter.merge(skey, 1) { a, b -> a + b } ?: 1)
            pendingEpisodes += EpisodeEntity(
                seriesId = sid, season = season, episode = ep, title = Classifier.cleanTitle(e.name),
                url = e.url, ext = Classifier.extension(e.url), image = e.logo, key = "e|${p.id}|${Classifier.normalize(title)}|$season|$ep",
            )
            if (pendingEpisodes.size >= 2000) { db.series().insertEpisodes(ArrayList(pendingEpisodes)); pendingEpisodes.clear() }
        }

        private suspend fun flushChannels() { if (channels.isNotEmpty()) { db.channels().insertAll(ArrayList(channels)); channels.clear() } }
        private suspend fun flushVods() { if (vods.isNotEmpty()) { db.vods().insertAll(ArrayList(vods)); vods.clear() } }
        suspend fun flush() {
            flushChannels(); flushVods(); flushSeries()
            if (pendingEpisodes.isNotEmpty()) { db.series().insertEpisodes(ArrayList(pendingEpisodes)); pendingEpisodes.clear() }
        }
    }
}
