package com.kivora.tv.data.repo

import android.content.Context
import androidx.paging.*
import com.kivora.tv.data.db.*
import com.kivora.tv.data.remote.Tmdb
import com.kivora.tv.data.remote.XtreamApi
import com.kivora.tv.domain.Classifier
import com.kivora.tv.util.Diag
import com.kivora.tv.util.Prefs
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject

data class SearchResults(
    val channels: List<ChannelEntity> = emptyList(),
    val movies: List<VodEntity> = emptyList(),
    val series: List<SeriesEntity> = emptyList(),
    val programs: List<EpgEntity> = emptyList(),
) { val isEmpty get() = channels.isEmpty() && movies.isEmpty() && series.isEmpty() && programs.isEmpty() }

class Repo(
    val ctx: Context, val db: AppDatabase, val prefs: Prefs,
    val importer: Importer, val epgImporter: EpgImporter, private val scope: CoroutineScope,
) {
    private val importLock = Mutex()
    val importState get() = importer.state
    val epgBusy get() = epgImporter.busy

    val profileId: Long get() = prefs.activeProfile.value
    val profileIdFlow: Flow<Long> get() = prefs.activeProfile.flow

    suspend fun ensureProfile() {
        val list = db.user().profilesList()
        if (list.isEmpty()) prefs.activeProfile.value = db.user().insertProfile(ProfileEntity(name = "Kivora"))
        else if (list.none { it.id == prefs.activeProfile.value }) prefs.activeProfile.value = list.first().id
    }

    // ------------------------------------------------------------------------------- sources

    val playlists: Flow<List<PlaylistEntity>> = db.playlists().observe()
    val playlistCount: Flow<Int> = db.playlists().count()

    suspend fun addPlaylist(p: PlaylistEntity): Long = db.playlists().insert(p).also { refresh(it) }
    suspend fun updatePlaylist(p: PlaylistEntity) = db.playlists().update(p)
    suspend fun deletePlaylist(id: Long) = withContext(Dispatchers.IO) {
        db.channels().deleteFor(id); db.vods().deleteFor(id); db.series().deleteFor(id)
        db.series().deleteOrphanEpisodes(); db.categories().deleteFor(id); db.playlists().delete(id)
        Diag.log("source $id deleted by the user")
    }

    /** Validates Xtream credentials before saving. */
    suspend fun testXtream(p: PlaylistEntity) = withContext(Dispatchers.IO) { XtreamApi(p).account() }

    fun refresh(id: Long) { scope.launch { refreshAndWait(id) } }

    fun dismissImport() = importer.dismiss()

    // ---------------------------------------------------------------------- guardian (data safety)

    private val backupFile get() = java.io.File(ctx.filesDir, "sources_backup.json")

    private fun writeBackup(list: List<PlaylistEntity>) = runCatching {
        val a = JSONArray()
        list.forEach { p -> a.put(JSONObject().put("id", p.id).put("name", p.name).put("type", p.type.name).put("url", p.url).put("user", p.username).put("pass", p.password)
            .put("epg", p.epgUrl).put("ua", p.userAgent).put("enabled", p.enabled)) }
        backupFile.writeText(a.toString())
    }

    private suspend fun restoreBackup(): Int = runCatching {
        if (!backupFile.exists()) return 0
        val a = JSONArray(backupFile.readText()); var n = 0
        for (i in 0 until a.length()) {
            val o = a.getJSONObject(i)
            db.playlists().insert(PlaylistEntity(id = o.getLong("id"), name = o.getString("name"), type = SourceType.valueOf(o.getString("type")), url = o.getString("url"),
                username = o.optString("user"), password = o.optString("pass"), epgUrl = o.optString("epg"), userAgent = o.optString("ua"), enabled = o.optBoolean("enabled", true)))
            n++
        }
        n
    }.getOrDefault(0)

    /**
     * Run once at launch:
     *  1. sources vanished but a backup exists -> restore them;
     *  2. keep the backup in sync from now on;
     *  3. a source that once loaded fine but now holds no content -> rebuild it (with the progress screen);
     *  4. stale data -> refresh quietly in the background (never at night, never blocking).
     */
    suspend fun guard() {
        var list = db.playlists().all()
        Diag.log("launch: ${list.size} source(s)")
        if (list.isEmpty()) {
            val n = restoreBackup()
            if (n > 0) { Diag.log("sources were missing -> restored $n from backup"); list = db.playlists().all() }
        }
        scope.launch { db.playlists().observe().collect { writeBackup(it) } }
        for (p in list.filter { it.enabled }) {
            val empty = db.channels().countFor(p.id) + db.vods().countFor(p.id) + db.series().countFor(p.id) == 0
            if (empty && (p.status.startsWith("OK") || p.lastUpdated == 0L || p.status.isBlank())) {
                Diag.log("\"${p.name}\" has no content -> rebuilding")
                refreshAndWait(p.id, blocking = true)
            }
        }
        val hours = prefs.autoUpdateHours.value
        if (hours > 0) {
            kotlinx.coroutines.delay(20_000)
            val now = System.currentTimeMillis()
            for (p in db.playlists().enabled()) if (p.lastUpdated > 0 && now - p.lastUpdated >= hours * 3_600_000L) {
                Diag.log("\"${p.name}\" is stale -> background refresh")
                refreshAndWait(p.id, blocking = false)
            }
        }
    }

    /** [blocking]: the UI shows a full-screen progress and locks until done/error. Background updates pass false. */
    suspend fun refreshAndWait(id: Long, blocking: Boolean = true) = importLock.withLock {
        val p = db.playlists().get(id) ?: return@withLock
        try {
            val epg = importer.import(p, blocking)
            epgImporter.refresh(epg, p.userAgent)
        } catch (_: Exception) { /* surfaced through importState/status */ }
    }

    fun refreshAll() { scope.launch { db.playlists().enabled().forEach { refreshAndWait(it.id) } } }
    fun refreshEpg() {
        scope.launch {
            importLock.withLock {
                val urls = db.playlists().enabled().flatMap { p ->
                    listOfNotNull(p.epgUrl.takeIf { it.isNotBlank() }) + if (p.type == SourceType.XTREAM) listOf(XtreamApi(p).xmltvUrl()) else emptyList()
                }.distinct()
                epgImporter.refresh(urls)
            }
        }
    }

    // ------------------------------------------------------------------------------ browse

    private fun <T : Any> pager(size: Int = 50, factory: () -> PagingSource<Int, T>): Flow<PagingData<T>> =
        Pager(PagingConfig(pageSize = size, prefetchDistance = size, enablePlaceholders = false, maxSize = size * 8, initialLoadSize = size)) { factory() }.flow

    fun categories(kind: Kind) = db.categories().observe(kind)
    fun allCategories(kind: Kind) = db.categories().observeAll(kind)

    fun channels(cat: Long) = pager { if (prefs.dedupe.value) db.channels().byCategoryDeduped(cat) else db.channels().byCategory(cat) }
    fun allChannels() = pager { db.channels().all() }
    fun favoriteChannels() = pager { db.channels().favorites(profileId) }
    fun customGroupChannels(gid: Long) = pager { db.channels().byCustomGroup(gid) }
    fun epgChannels(cat: Long) = pager(30) { db.channels().epgByCategory(cat) }
    fun recentChannels(n: Int = 20) = profileIdFlow.flatMapLatest { db.channels().recent(it, n) }
    fun firstChannels(n: Int = 30) = db.channels().firstFlow(n)
    fun favoriteChannelsList() = profileIdFlow.flatMapLatest { db.channels().favoritesFlow(it) }

    fun movies(cat: Long) = pager { db.vods().byCategory(cat) }
    fun series(cat: Long) = pager { db.series().byCategory(cat) }
    fun moviesFiltered(genre: String, minRating: Double, year: Int, sort: String) = pager { db.vods().filtered(genre, minRating, year, sort) }
    fun seriesFiltered(genre: String, minRating: Double, year: Int, sort: String) = pager { db.series().filtered(genre, minRating, year, sort) }
    fun movieRow(cat: Long, n: Int = 30) = db.vods().row(cat, n)
    fun seriesRow(cat: Long, n: Int = 30) = db.series().row(cat, n)
    fun latestMovies(n: Int = 30) = db.vods().latest(n)
    fun latestSeries(n: Int = 30) = db.series().latest(n)
    fun movieReleases(n: Int = 30) = db.vods().releases(n)
    fun seriesReleases(n: Int = 30) = db.series().releases(n)
    fun featured(n: Int = 8) = combine(db.vods().featured(n), db.series().featured(n)) { m, s -> (m.map { HeroItem.Movie(it) } + s.map { HeroItem.Show(it) }).shuffled().take(n) }
    fun years() = db.vods().years()
    fun favoriteMovies() = profileIdFlow.flatMapLatest { db.vods().favorites(it) }
    fun favoriteSeries() = profileIdFlow.flatMapLatest { db.series().favorites(it) }
    fun continueMovies() = profileIdFlow.flatMapLatest { db.vods().continueWatching(it, 20) }
    fun continueSeries() = profileIdFlow.flatMapLatest { db.series().continueWatching(it, 20) }
    val liveCount = db.channels().count()

    suspend fun channel(id: Long) = db.channels().get(id)
    suspend fun vod(id: Long) = db.vods().get(id)
    suspend fun seriesById(id: Long) = db.series().get(id)
    suspend fun episode(id: Long) = db.series().episode(id)
    fun episodes(sid: Long) = db.series().episodes(sid)
    suspend fun similarMovies(v: VodEntity) = v.genre.substringBefore(',').trim().takeIf { it.isNotBlank() }?.let { db.vods().similar(v.id, it, 20) } ?: emptyList()
    suspend fun similarSeries(s: SeriesEntity) = s.genre.substringBefore(',').trim().takeIf { it.isNotBlank() }?.let { db.series().similar(s.id, it, 20) } ?: emptyList()

    // ---------------------------------------------------------------------------- zapping

    suspend fun neighbour(current: ChannelEntity, next: Boolean, scopeCat: Long = current.categoryId): ChannelEntity? {
        val d = db.channels()
        val id = if (next) d.nextInCat(scopeCat, current.id) ?: d.firstInCat(scopeCat) else d.prevInCat(scopeCat, current.id) ?: d.lastInCat(scopeCat)
        return id?.let { d.get(it) }
    }
    suspend fun channelByNumber(n: Int) = db.channels().byNumber(n)

    // --------------------------------------------------------------------------------- EPG

    suspend fun nowNext(ch: ChannelEntity, now: Long = System.currentTimeMillis()): Pair<EpgEntity?, EpgEntity?> {
        if (ch.epgId.isBlank()) return null to null
        return db.epg().nowFor(ch.epgId, now) to db.epg().nextFor(ch.epgId, now)
    }
    suspend fun nowMap(channels: List<ChannelEntity>, now: Long = System.currentTimeMillis()): Map<String, EpgEntity> {
        val ids = channels.map { it.epgId }.filter { it.isNotBlank() }.distinct()
        if (ids.isEmpty()) return emptyMap()
        return ids.chunked(500).flatMap { db.epg().nowForIds(it, now) }.associateBy { it.epgId }
    }
    suspend fun guide(ids: List<String>, from: Long, to: Long): Map<String, List<EpgEntity>> {
        if (ids.isEmpty()) return emptyMap()
        return db.epg().rangeFor(ids, from, to).groupBy { it.epgId }
    }
    suspend fun programsFor(ch: ChannelEntity, from: Long, to: Long) = if (ch.epgId.isBlank()) emptyList() else db.epg().range(ch.epgId, from, to)

    /** Falls back to Xtream short EPG when XMLTV has nothing for a channel. */
    suspend fun shortEpgFallback(ch: ChannelEntity): List<XtreamApi.ShortEpg> = withContext(Dispatchers.IO) {
        val p = db.playlists().get(ch.playlistId) ?: return@withContext emptyList()
        if (p.type != SourceType.XTREAM || ch.remoteId.isBlank()) emptyList() else XtreamApi(p).shortEpg(ch.remoteId)
    }

    // -------------------------------------------------------------------- favourites & progress

    fun favoriteKeys(kind: Kind) = profileIdFlow.flatMapLatest { db.user().favoriteKeys(it, kind) }
    suspend fun toggleFavorite(kind: Kind, key: String, on: Boolean) {
        if (on) db.user().addFavorite(FavoriteEntity(profileId, kind, key)) else db.user().removeFavorite(profileId, kind, key)
    }

    suspend fun saveProgress(kind: Kind, key: String, parent: String, pos: Long, dur: Long) {
        val watched = dur > 0 && pos >= dur * 0.92
        db.user().saveProgress(ProgressEntity(profileId, key, kind, parent, if (watched) 0 else pos, dur, watched))
    }
    suspend fun progress(key: String) = db.user().progress(profileId, key)
    fun progressOfSeries(parent: String) = profileIdFlow.flatMapLatest { db.user().progressOfParent(it, parent) }
    fun movieProgress() = profileIdFlow.flatMapLatest { db.user().movieProgress(it) }
    suspend fun markWatched(kind: Kind, key: String, parent: String, watched: Boolean) {
        if (watched) db.user().saveProgress(ProgressEntity(profileId, key, kind, parent, 0, 0, true)) else db.user().clearProgress(profileId, key)
    }

    // ----------------------------------------------------------------------- item preferences

    private suspend fun pref(key: String) = db.user().pref(key) ?: ItemPrefEntity(key)
    suspend fun setChannelHidden(key: String, h: Boolean) { db.user().savePref(pref(key).copy(hidden = h)); db.channels().setHidden(key, h) }
    suspend fun setChannelLocked(key: String, l: Boolean) { db.user().savePref(pref(key).copy(locked = l)); db.channels().setLocked(key, l) }
    suspend fun renameChannel(key: String, n: String) { db.user().savePref(pref(key).copy(customName = n)); db.channels().setCustomName(key, n) }
    suspend fun setChannelNumber(key: String, n: Int) { db.user().savePref(pref(key).copy(number = n)); db.channels().setNumber(key, n) }
    suspend fun setCategoryHidden(id: Long, h: Boolean) = db.categories().setHidden(id, h)
    suspend fun setCategoryLocked(id: Long, l: Boolean) = db.categories().setLocked(id, l)
    suspend fun moveCategory(list: List<CategoryEntity>, from: Int, to: Int) {
        val l = list.toMutableList(); if (from !in l.indices || to !in l.indices) return
        l.add(to, l.removeAt(from)); l.forEachIndexed { i, c -> db.categories().setSort(c.id, i) }
    }

    fun customGroups() = profileIdFlow.flatMapLatest { db.user().groups(it) }
    suspend fun createGroup(name: String) = db.user().insertGroup(CustomGroupEntity(profileId = profileId, name = name))
    suspend fun deleteGroup(id: Long) { db.user().clearGroup(id); db.user().deleteGroup(id) }
    suspend fun toggleInGroup(gid: Long, key: String, on: Boolean) = if (on) db.user().addToGroup(CustomGroupItemEntity(gid, key)) else db.user().removeFromGroup(gid, key)
    suspend fun groupsOf(key: String) = db.user().groupsOf(key)

    // ------------------------------------------------------------------------- profiles / PIN

    val profiles = db.user().profiles()
    suspend fun addProfile(name: String, color: Long, pin: String, kids: Boolean) = db.user().insertProfile(ProfileEntity(name = name, color = color, pin = pin, kids = kids))
    suspend fun deleteProfile(id: Long) { db.user().deleteProfile(id); ensureProfile() }
    suspend fun profile(id: Long) = db.user().profile(id)
    fun checkPin(pin: String) = prefs.pin.value.isBlank() || prefs.pin.value == pin

    // ---------------------------------------------------------------------------- enrichment

    suspend fun enrichMovie(v: VodEntity): VodEntity = withContext(Dispatchers.IO) {
        if (v.enriched || !prefs.tmdb.value) return@withContext v
        val info = (if (v.tmdbId > 0) Tmdb.details(false, v.tmdbId) else Tmdb.lookup(false, v.name, v.year))
        if (info == null) { db.vods().markEnriched(v.id); return@withContext v.copy(enriched = true) }
        db.vods().enrich(v.id, info.plot.ifBlank { v.plot }, info.backdrop, info.poster.takeIf { v.poster.isBlank() } ?: "", info.rating.takeIf { it > 0 } ?: v.rating,
            info.genres, info.cast, info.trailerKey, info.runtime, info.tmdbId, info.year)
        db.vods().get(v.id) ?: v
    }

    suspend fun enrichSeries(s: SeriesEntity): SeriesEntity = withContext(Dispatchers.IO) {
        if (s.enriched || !prefs.tmdb.value) return@withContext s
        val info = (if (s.tmdbId > 0) Tmdb.details(true, s.tmdbId) else Tmdb.lookup(true, s.name, s.year))
        if (info == null) { db.series().markEnriched(s.id); return@withContext s.copy(enriched = true) }
        db.series().enrich(s.id, info.plot.ifBlank { s.plot }, info.backdrop, info.poster.takeIf { s.poster.isBlank() } ?: "", info.rating.takeIf { it > 0 } ?: s.rating,
            info.genres, info.cast.ifBlank { s.cast }, info.trailerKey, info.tmdbId, info.year)
        db.series().get(s.id) ?: s
    }

    /** Xtream series list episodes lazily to keep the import fast. */
    suspend fun ensureEpisodes(s: SeriesEntity) = withContext(Dispatchers.IO) {
        if (s.episodesLoaded) return@withContext
        val p = db.playlists().get(s.playlistId) ?: return@withContext
        if (p.type != SourceType.XTREAM) return@withContext
        val api = XtreamApi(p)
        val info = api.seriesInfo(s.remoteId)
        db.series().deleteEpisodes(s.id)
        db.series().insertEpisodes(info.episodes.map {
            EpisodeEntity(seriesId = s.id, season = it.season, episode = it.num, title = it.title, url = api.episodeUrl(it.id, it.ext), remoteId = it.id,
                ext = it.ext, plot = it.plot, image = it.image, durationSec = it.durationSec, key = "e|${s.key}|${it.season}|${it.num}")
        })
        db.series().markLoaded(s.id)
    }

    // ------------------------------------------------------------------------------- search

    // Per-screen searches: each screen only looks inside its own content type.
    suspend fun searchChannels(q: String): List<ChannelEntity> = withContext(Dispatchers.IO) { Classifier.ftsQuery(q)?.let { db.channels().search(it, 300) } ?: emptyList() }
    suspend fun searchMovies(q: String): List<VodEntity> = withContext(Dispatchers.IO) { Classifier.ftsQuery(q)?.let { db.vods().search(it, 300) } ?: emptyList() }
    suspend fun searchSeries(q: String): List<SeriesEntity> = withContext(Dispatchers.IO) { Classifier.ftsQuery(q)?.let { db.series().search(it, 300) } ?: emptyList() }

    suspend fun search(q: String): SearchResults = withContext(Dispatchers.IO) {
        val fts = Classifier.ftsQuery(q) ?: return@withContext SearchResults()
        coroutineScope {
            val c = async { db.channels().search(fts, 40) }
            val m = async { db.vods().search(fts, 40) }
            val s = async { db.series().search(fts, 40) }
            val e = async { if (q.length >= 3) db.epg().search(q.trim(), System.currentTimeMillis(), 20) else emptyList() }
            SearchResults(c.await(), m.await(), s.await(), e.await())
        }
    }

    // ------------------------------------------------------------------------- backup/restore

    suspend fun exportBackup(): String = withContext(Dispatchers.IO) {
        val o = JSONObject()
        o.put("version", 1)
        o.put("playlists", JSONArray().also { a -> db.playlists().all().forEach { p ->
            a.put(JSONObject().put("name", p.name).put("type", p.type.name).put("url", p.url).put("user", p.username).put("pass", p.password).put("epg", p.epgUrl).put("ua", p.userAgent))
        } })
        o.put("profiles", JSONArray().also { a -> db.user().profilesList().forEach { a.put(JSONObject().put("id", it.id).put("name", it.name).put("color", it.color).put("pin", it.pin).put("kids", it.kids)) } })
        val favs = JSONArray(); val prog = JSONArray()
        db.user().profilesList().forEach { pr ->
            db.user().favoritesOf(pr.id).forEach { favs.put(JSONObject().put("p", pr.id).put("k", it.kind.name).put("key", it.itemKey)) }
            db.user().progressOf(pr.id).forEach { prog.put(JSONObject().put("p", pr.id).put("key", it.itemKey).put("k", it.kind.name).put("parent", it.parentKey).put("pos", it.positionMs).put("dur", it.durationMs).put("w", it.watched)) }
        }
        o.put("favorites", favs); o.put("progress", prog)
        o.put("prefs", JSONArray().also { a -> db.user().prefs().forEach { a.put(JSONObject().put("key", it.key).put("hidden", it.hidden).put("locked", it.locked).put("name", it.customName).put("num", it.number)) } })
        val sp = JSONObject(); prefs.sp.all.forEach { (k, v) -> if (k != "activeProfile" && k != "lastChannel" && k != "lastCategory" && k != "tmdbKey") sp.put(k, v) }
        o.put("settings", sp)
        o.toString(1)
    }

    suspend fun importBackup(text: String) = withContext(Dispatchers.IO) {
        val o = JSONObject(text)
        val idMap = HashMap<Long, Long>()
        val existing = db.user().profilesList()
        o.optJSONArray("profiles")?.let { a -> for (i in 0 until a.length()) {
            val j = a.getJSONObject(i)
            val match = existing.firstOrNull { it.name == j.getString("name") }
            idMap[j.getLong("id")] = match?.id ?: db.user().insertProfile(ProfileEntity(name = j.getString("name"), color = j.optLong("color", 0xFFF43F5E), pin = j.optString("pin"), kids = j.optBoolean("kids")))
        } }
        o.optJSONArray("playlists")?.let { a -> val have = db.playlists().all().map { it.url to it.username }.toSet(); for (i in 0 until a.length()) {
            val j = a.getJSONObject(i)
            if ((j.getString("url") to j.optString("user")) in have) continue
            addPlaylist(PlaylistEntity(name = j.getString("name"), type = SourceType.valueOf(j.getString("type")), url = j.getString("url"), username = j.optString("user"), password = j.optString("pass"), epgUrl = j.optString("epg"), userAgent = j.optString("ua")))
        } }
        o.optJSONArray("favorites")?.let { a -> for (i in 0 until a.length()) { val j = a.getJSONObject(i); val pid = idMap[j.getLong("p")] ?: continue
            db.user().addFavorite(FavoriteEntity(pid, Kind.valueOf(j.getString("k")), j.getString("key"))) } }
        o.optJSONArray("progress")?.let { a -> for (i in 0 until a.length()) { val j = a.getJSONObject(i); val pid = idMap[j.getLong("p")] ?: continue
            db.user().saveProgress(ProgressEntity(pid, j.getString("key"), Kind.valueOf(j.getString("k")), j.optString("parent"), j.optLong("pos"), j.optLong("dur"), j.optBoolean("w"))) } }
        o.optJSONArray("prefs")?.let { a -> for (i in 0 until a.length()) { val j = a.getJSONObject(i)
            db.user().savePref(ItemPrefEntity(j.getString("key"), j.optBoolean("hidden"), j.optBoolean("locked"), j.optString("name"), j.optInt("num"))) } }
        o.optJSONObject("settings")?.let { s ->
            val e = prefs.sp.edit()
            s.keys().forEach { k -> when (val v = s.get(k)) { is Boolean -> e.putBoolean(k, v); is Int -> e.putInt(k, v); is Long -> e.putLong(k, v); is String -> e.putString(k, v) } }
            e.apply()
        }
        ensureProfile()
    }
}

sealed interface HeroItem {
    data class Movie(val v: VodEntity) : HeroItem
    data class Show(val s: SeriesEntity) : HeroItem
}
