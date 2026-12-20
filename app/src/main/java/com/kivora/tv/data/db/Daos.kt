package com.kivora.tv.data.db

import androidx.paging.PagingSource
import androidx.room.*
import kotlinx.coroutines.flow.Flow

@Dao
interface PlaylistDao {
    @Query("SELECT * FROM playlists ORDER BY id") fun observe(): Flow<List<PlaylistEntity>>
    @Query("SELECT * FROM playlists WHERE enabled=1") suspend fun enabled(): List<PlaylistEntity>
    @Query("SELECT * FROM playlists ORDER BY id") suspend fun all(): List<PlaylistEntity>
    @Query("SELECT * FROM playlists WHERE id=:id") suspend fun get(id: Long): PlaylistEntity?
    @Insert suspend fun insert(p: PlaylistEntity): Long
    @Update suspend fun update(p: PlaylistEntity)
    @Query("DELETE FROM playlists WHERE id=:id") suspend fun delete(id: Long)
    @Query("SELECT COUNT(*) FROM playlists") fun count(): Flow<Int>
}

@Dao
interface CategoryDao {
    @Insert suspend fun insert(c: CategoryEntity): Long
    @Insert suspend fun insertAll(c: List<CategoryEntity>)
    @Query("DELETE FROM categories WHERE playlistId=:pid") suspend fun deleteFor(pid: Long)
    @Query("""SELECT * FROM categories WHERE kind=:kind AND hidden=0 ORDER BY sortIdx, name""")
    fun observe(kind: Kind): Flow<List<CategoryEntity>>
    @Query("SELECT * FROM categories WHERE kind=:kind ORDER BY sortIdx, name") fun observeAll(kind: Kind): Flow<List<CategoryEntity>>
    @Query("SELECT * FROM categories WHERE id=:id") suspend fun get(id: Long): CategoryEntity?
    @Query("UPDATE categories SET hidden=:h WHERE id=:id") suspend fun setHidden(id: Long, h: Boolean)
    @Query("UPDATE categories SET locked=:l WHERE id=:id") suspend fun setLocked(id: Long, l: Boolean)
    @Query("UPDATE categories SET sortIdx=:i WHERE id=:id") suspend fun setSort(id: Long, i: Int)
    @Query("UPDATE categories SET count=(SELECT COUNT(*) FROM channels WHERE categoryId=categories.id) WHERE playlistId=:pid AND kind='LIVE'")
    suspend fun recountLive(pid: Long)
    @Query("UPDATE categories SET count=(SELECT COUNT(*) FROM vods WHERE categoryId=categories.id) WHERE playlistId=:pid AND kind='MOVIE'")
    suspend fun recountMovies(pid: Long)
    @Query("UPDATE categories SET count=(SELECT COUNT(*) FROM series WHERE categoryId=categories.id) WHERE playlistId=:pid AND kind='SERIES'")
    suspend fun recountSeries(pid: Long)
    @Query("DELETE FROM categories WHERE playlistId=:pid AND count=0") suspend fun deleteEmpty(pid: Long)
}

@Dao
interface ChannelDao {
    @Insert suspend fun insertAll(l: List<ChannelEntity>)
    @Query("DELETE FROM channels WHERE playlistId=:pid") suspend fun deleteFor(pid: Long)
    @Query("SELECT * FROM channels WHERE id=:id") suspend fun get(id: Long): ChannelEntity?
    @Query("SELECT * FROM channels WHERE key=:key LIMIT 1") suspend fun getByKey(key: String): ChannelEntity?

    @Query("SELECT * FROM channels WHERE categoryId=:cat AND hidden=0 ORDER BY CASE WHEN number>0 THEN number ELSE 100000 END, sortIdx")
    fun byCategory(cat: Long): PagingSource<Int, ChannelEntity>

    @Query("""SELECT * FROM channels WHERE id IN (
        SELECT id FROM channels WHERE categoryId=:cat AND hidden=0 GROUP BY baseName HAVING quality=MAX(quality))
        ORDER BY CASE WHEN number>0 THEN number ELSE 100000 END, sortIdx""")
    fun byCategoryDeduped(cat: Long): PagingSource<Int, ChannelEntity>

    @Query("""SELECT c.* FROM channels c JOIN categories g ON g.id=c.categoryId
        WHERE c.hidden=0 AND g.hidden=0 ORDER BY CASE WHEN c.number>0 THEN c.number ELSE 100000 END, g.sortIdx, c.sortIdx""")
    fun all(): PagingSource<Int, ChannelEntity>

    @Query("""SELECT c.* FROM channels c WHERE c.hidden=0 AND c.key IN
        (SELECT itemKey FROM favorites WHERE profileId=:pid AND kind='LIVE') ORDER BY c.name""")
    fun favorites(pid: Long): PagingSource<Int, ChannelEntity>

    @Query("""SELECT c.* FROM channels c WHERE c.hidden=0 AND c.key IN
        (SELECT itemKey FROM favorites WHERE profileId=:pid AND kind='LIVE') ORDER BY c.name""")
    fun favoritesFlow(pid: Long): Flow<List<ChannelEntity>>

    @Query("""SELECT c.* FROM channels c WHERE c.hidden=0 AND c.key IN
        (SELECT groupItems.channelKey FROM custom_group_items groupItems WHERE groupItems.groupId=:gid) ORDER BY c.name""")
    fun byCustomGroup(gid: Long): PagingSource<Int, ChannelEntity>

    @Query("""SELECT c.* FROM channels c JOIN progress p ON p.itemKey=c.key AND p.kind='LIVE'
        WHERE p.profileId=:pid AND c.hidden=0 ORDER BY p.updatedAt DESC LIMIT :n""")
    fun recent(pid: Long, n: Int): Flow<List<ChannelEntity>>

    @Query("""SELECT c.* FROM channels c JOIN channels_fts f ON c.id=f.rowid
        WHERE channels_fts MATCH :q AND c.hidden=0 LIMIT :n""")
    suspend fun search(q: String, n: Int): List<ChannelEntity>

    @Query("SELECT * FROM channels WHERE categoryId=:cat AND hidden=0 ORDER BY CASE WHEN number>0 THEN number ELSE 100000 END, sortIdx LIMIT :n OFFSET :off")
    suspend fun page(cat: Long, n: Int, off: Int): List<ChannelEntity>

    @Query("SELECT * FROM channels WHERE hidden=0 AND (number=:num) LIMIT 1") suspend fun byNumber(num: Int): ChannelEntity?
    @Query("SELECT c.* FROM channels c JOIN categories g ON g.id=c.categoryId WHERE c.hidden=0 AND g.hidden=0 ORDER BY g.sortIdx, c.sortIdx LIMIT :n") fun firstFlow(n: Int): Flow<List<ChannelEntity>>
    @Query("SELECT * FROM channels WHERE epgId=:epg LIMIT 1") suspend fun byEpg(epg: String): ChannelEntity?
    @Query("SELECT * FROM channels WHERE hidden=0 ORDER BY id LIMIT 1") suspend fun first(): ChannelEntity?
    @Query("SELECT id FROM channels WHERE hidden=0 AND id>:id ORDER BY id LIMIT 1") suspend fun nextId(id: Long): Long?
    @Query("SELECT id FROM channels WHERE hidden=0 AND id<:id ORDER BY id DESC LIMIT 1") suspend fun prevId(id: Long): Long?
    @Query("SELECT id FROM channels WHERE categoryId=:cat AND hidden=0 AND id>:id ORDER BY id LIMIT 1") suspend fun nextInCat(cat: Long, id: Long): Long?
    @Query("SELECT id FROM channels WHERE categoryId=:cat AND hidden=0 AND id<:id ORDER BY id DESC LIMIT 1") suspend fun prevInCat(cat: Long, id: Long): Long?
    @Query("SELECT id FROM channels WHERE categoryId=:cat AND hidden=0 ORDER BY id LIMIT 1") suspend fun firstInCat(cat: Long): Long?
    @Query("SELECT id FROM channels WHERE categoryId=:cat AND hidden=0 ORDER BY id DESC LIMIT 1") suspend fun lastInCat(cat: Long): Long?

    @Query("SELECT * FROM channels WHERE categoryId IN (:cats) AND hidden=0 ORDER BY sortIdx LIMIT :n OFFSET :off")
    suspend fun epgPage(cats: List<Long>, n: Int, off: Int): List<ChannelEntity>
    @Query("SELECT * FROM channels WHERE categoryId=:cat AND hidden=0 ORDER BY CASE WHEN number>0 THEN number ELSE 100000 END, sortIdx")
    fun epgByCategory(cat: Long): PagingSource<Int, ChannelEntity>

    @Query("UPDATE channels SET hidden=:h WHERE key=:key") suspend fun setHidden(key: String, h: Boolean)
    @Query("UPDATE channels SET locked=:l WHERE key=:key") suspend fun setLocked(key: String, l: Boolean)
    @Query("UPDATE channels SET customName=:n WHERE key=:key") suspend fun setCustomName(key: String, n: String)
    @Query("UPDATE channels SET number=:n WHERE key=:key") suspend fun setNumber(key: String, n: Int)
    @Query("UPDATE channels SET epgId=:epg WHERE playlistId=:pid AND (epgId='' OR epgId IS NULL) AND cleanName=:clean")
    suspend fun setEpgByName(pid: Long, clean: String, epg: String)
    @Query("SELECT DISTINCT epgId FROM channels WHERE epgId!=''") suspend fun epgIds(): List<String>
    @Query("SELECT id, cleanName, epgId FROM channels WHERE playlistId=:pid") suspend fun nameIndex(pid: Long): List<ChannelNameRow>
    @Query("UPDATE channels SET epgId=:epg WHERE id=:id") suspend fun setEpg(id: Long, epg: String)
    @Query("SELECT COUNT(*) FROM channels") fun count(): Flow<Int>
    @Query("SELECT COUNT(*) FROM channels WHERE playlistId=:pid") suspend fun countFor(pid: Long): Int

    @Query("UPDATE channels SET hidden=1 WHERE key IN (SELECT key FROM item_prefs WHERE hidden=1) AND playlistId=:pid") suspend fun applyHidden(pid: Long)
    @Query("UPDATE channels SET locked=1 WHERE key IN (SELECT key FROM item_prefs WHERE locked=1) AND playlistId=:pid") suspend fun applyLocked(pid: Long)
    @Query("UPDATE channels SET customName=(SELECT customName FROM item_prefs WHERE item_prefs.key=channels.key) WHERE playlistId=:pid AND key IN (SELECT key FROM item_prefs WHERE customName!='')") suspend fun applyNames(pid: Long)
    @Query("UPDATE channels SET number=(SELECT number FROM item_prefs WHERE item_prefs.key=channels.key) WHERE playlistId=:pid AND key IN (SELECT key FROM item_prefs WHERE number>0)") suspend fun applyNumbers(pid: Long)
}

data class ChannelNameRow(val id: Long, val cleanName: String, val epgId: String)

@Dao
interface VodDao {
    @Insert suspend fun insertAll(l: List<VodEntity>)
    @Query("DELETE FROM vods WHERE playlistId=:pid") suspend fun deleteFor(pid: Long)
    @Query("SELECT COUNT(*) FROM vods WHERE playlistId=:pid") suspend fun countFor(pid: Long): Int
    @Query("SELECT * FROM vods WHERE id=:id") suspend fun get(id: Long): VodEntity?
    @Query("SELECT * FROM vods WHERE key=:key LIMIT 1") suspend fun getByKey(key: String): VodEntity?
    @Query("SELECT * FROM vods WHERE categoryId=:cat AND hidden=0 ORDER BY sortIdx") fun byCategory(cat: Long): PagingSource<Int, VodEntity>
    @Query("SELECT * FROM vods WHERE categoryId=:cat AND hidden=0 ORDER BY sortIdx LIMIT :n") fun row(cat: Long, n: Int): Flow<List<VodEntity>>
    @Query("SELECT v.* FROM vods v JOIN categories c ON c.id=v.categoryId WHERE v.hidden=0 AND c.hidden=0 ORDER BY v.addedAt DESC, v.id DESC LIMIT :n") fun latest(n: Int): Flow<List<VodEntity>>
    @Query("SELECT v.* FROM vods v JOIN categories c ON c.id=v.categoryId WHERE v.hidden=0 AND c.hidden=0 AND v.year>0 ORDER BY v.year DESC, v.addedAt DESC, v.id DESC LIMIT :n") fun releases(n: Int): Flow<List<VodEntity>>
    @Query("""SELECT v.* FROM vods v JOIN categories c ON c.id=v.categoryId WHERE v.hidden=0 AND c.hidden=0
        AND (:genre='' OR v.genre LIKE '%'||:genre||'%') AND (:minRating<=0 OR v.rating>=:minRating) AND (:year<=0 OR v.year=:year)
        ORDER BY CASE :sort WHEN 'year' THEN v.year WHEN 'rating' THEN v.rating ELSE v.addedAt END DESC, v.id DESC""")
    fun filtered(genre: String, minRating: Double, year: Int, sort: String): PagingSource<Int, VodEntity>
    @Query("SELECT v.* FROM vods v WHERE v.hidden=0 AND v.key IN (SELECT itemKey FROM favorites WHERE profileId=:pid AND kind='MOVIE') ORDER BY v.name") fun favorites(pid: Long): Flow<List<VodEntity>>
    @Query("""SELECT v.* FROM vods v JOIN progress p ON p.itemKey=v.key AND p.kind='MOVIE'
        WHERE p.profileId=:pid AND p.watched=0 AND p.positionMs>0 ORDER BY p.updatedAt DESC LIMIT :n""") fun continueWatching(pid: Long, n: Int): Flow<List<VodEntity>>
    @Query("SELECT v.* FROM vods v JOIN vods_fts f ON v.id=f.rowid WHERE vods_fts MATCH :q AND v.hidden=0 LIMIT :n") suspend fun search(q: String, n: Int): List<VodEntity>
    @Query("SELECT * FROM vods WHERE hidden=0 AND genre!='' AND id!=:id AND genre LIKE '%'||:genre||'%' ORDER BY rating DESC LIMIT :n") suspend fun similar(id: Long, genre: String, n: Int): List<VodEntity>
    @Query("SELECT * FROM vods WHERE hidden=0 AND (poster!='') ORDER BY rating DESC, addedAt DESC LIMIT :n") fun featured(n: Int): Flow<List<VodEntity>>
    @Query("SELECT DISTINCT year FROM vods WHERE year>0 ORDER BY year DESC") fun years(): Flow<List<Int>>
    @Query("UPDATE vods SET plot=:plot, backdrop=:backdrop, poster=CASE WHEN :poster!='' THEN :poster ELSE poster END, rating=:rating, genre=:genre, `cast`=:cast, trailer=:trailer, runtime=:runtime, tmdbId=:tmdbId, year=CASE WHEN year=0 THEN :year ELSE year END, enriched=1 WHERE id=:id")
    suspend fun enrich(id: Long, plot: String, backdrop: String, poster: String, rating: Double, genre: String, cast: String, trailer: String, runtime: Int, tmdbId: Int, year: Int)
    @Query("UPDATE vods SET enriched=1 WHERE id=:id") suspend fun markEnriched(id: Long)
    @Query("UPDATE vods SET hidden=1 WHERE key IN (SELECT key FROM item_prefs WHERE hidden=1) AND playlistId=:pid") suspend fun applyHidden(pid: Long)
}

@Dao
interface SeriesDao {
    @Insert suspend fun insertAll(l: List<SeriesEntity>): List<Long>
    @Insert suspend fun insertEpisodes(l: List<EpisodeEntity>)
    @Query("DELETE FROM series WHERE playlistId=:pid") suspend fun deleteFor(pid: Long)
    @Query("SELECT COUNT(*) FROM series WHERE playlistId=:pid") suspend fun countFor(pid: Long): Int
    @Query("DELETE FROM episodes WHERE seriesId NOT IN (SELECT id FROM series)") suspend fun deleteOrphanEpisodes()
    @Query("DELETE FROM episodes WHERE seriesId=:sid") suspend fun deleteEpisodes(sid: Long)
    @Query("SELECT * FROM series WHERE id=:id") suspend fun get(id: Long): SeriesEntity?
    @Query("SELECT * FROM series WHERE key=:key LIMIT 1") suspend fun getByKey(key: String): SeriesEntity?
    @Query("SELECT * FROM series WHERE categoryId=:cat AND hidden=0 ORDER BY sortIdx") fun byCategory(cat: Long): PagingSource<Int, SeriesEntity>
    @Query("SELECT * FROM series WHERE categoryId=:cat AND hidden=0 ORDER BY sortIdx LIMIT :n") fun row(cat: Long, n: Int): Flow<List<SeriesEntity>>
    @Query("SELECT s.* FROM series s JOIN categories c ON c.id=s.categoryId WHERE s.hidden=0 AND c.hidden=0 ORDER BY s.addedAt DESC, s.id DESC LIMIT :n") fun latest(n: Int): Flow<List<SeriesEntity>>
    @Query("SELECT s.* FROM series s JOIN categories c ON c.id=s.categoryId WHERE s.hidden=0 AND c.hidden=0 AND s.year>0 ORDER BY s.year DESC, s.addedAt DESC, s.id DESC LIMIT :n") fun releases(n: Int): Flow<List<SeriesEntity>>
    @Query("""SELECT s.* FROM series s JOIN categories c ON c.id=s.categoryId WHERE s.hidden=0 AND c.hidden=0
        AND (:genre='' OR s.genre LIKE '%'||:genre||'%') AND (:minRating<=0 OR s.rating>=:minRating) AND (:year<=0 OR s.year=:year)
        ORDER BY CASE :sort WHEN 'year' THEN s.year WHEN 'rating' THEN s.rating ELSE s.addedAt END DESC, s.id DESC""")
    fun filtered(genre: String, minRating: Double, year: Int, sort: String): PagingSource<Int, SeriesEntity>
    @Query("SELECT s.* FROM series s WHERE s.hidden=0 AND s.key IN (SELECT itemKey FROM favorites WHERE profileId=:pid AND kind='SERIES') ORDER BY s.name") fun favorites(pid: Long): Flow<List<SeriesEntity>>
    @Query("SELECT s.* FROM series s JOIN series_fts f ON s.id=f.rowid WHERE series_fts MATCH :q AND s.hidden=0 LIMIT :n") suspend fun search(q: String, n: Int): List<SeriesEntity>
    @Query("SELECT * FROM series WHERE hidden=0 AND genre!='' AND id!=:id AND genre LIKE '%'||:genre||'%' ORDER BY rating DESC LIMIT :n") suspend fun similar(id: Long, genre: String, n: Int): List<SeriesEntity>
    @Query("SELECT * FROM series WHERE hidden=0 AND poster!='' ORDER BY rating DESC, addedAt DESC LIMIT :n") fun featured(n: Int): Flow<List<SeriesEntity>>
    @Query("SELECT * FROM episodes WHERE seriesId=:sid ORDER BY season, episode") fun episodes(sid: Long): Flow<List<EpisodeEntity>>
    @Query("SELECT * FROM episodes WHERE seriesId=:sid ORDER BY season, episode") suspend fun episodesList(sid: Long): List<EpisodeEntity>
    @Query("SELECT * FROM episodes WHERE id=:id") suspend fun episode(id: Long): EpisodeEntity?
    @Query("SELECT * FROM episodes WHERE key=:key LIMIT 1") suspend fun episodeByKey(key: String): EpisodeEntity?
    @Query("""SELECT s.* FROM series s JOIN progress p ON p.parentKey=s.key AND p.kind='SERIES'
        WHERE p.profileId=:pid GROUP BY s.id ORDER BY MAX(p.updatedAt) DESC LIMIT :n""") fun continueWatching(pid: Long, n: Int): Flow<List<SeriesEntity>>
    @Query("UPDATE series SET episodesLoaded=1 WHERE id=:id") suspend fun markLoaded(id: Long)
    @Query("UPDATE series SET plot=:plot, backdrop=:backdrop, poster=CASE WHEN :poster!='' THEN :poster ELSE poster END, rating=:rating, genre=:genre, `cast`=:cast, trailer=:trailer, tmdbId=:tmdbId, year=CASE WHEN year=0 THEN :year ELSE year END, enriched=1 WHERE id=:id")
    suspend fun enrich(id: Long, plot: String, backdrop: String, poster: String, rating: Double, genre: String, cast: String, trailer: String, tmdbId: Int, year: Int)
    @Query("UPDATE series SET enriched=1 WHERE id=:id") suspend fun markEnriched(id: Long)
    @Query("UPDATE series SET hidden=1 WHERE key IN (SELECT key FROM item_prefs WHERE hidden=1) AND playlistId=:pid") suspend fun applyHidden(pid: Long)
}

@Dao
interface EpgDao {
    @Insert suspend fun insertAll(l: List<EpgEntity>)
    @Query("DELETE FROM epg WHERE end<:before") suspend fun purge(before: Long)
    @Query("DELETE FROM epg") suspend fun clear()
    @Query("SELECT * FROM epg WHERE epgId=:id AND end>:from AND start<:to ORDER BY start") suspend fun range(id: String, from: Long, to: Long): List<EpgEntity>
    @Query("SELECT * FROM epg WHERE epgId IN (:ids) AND end>:from AND start<:to ORDER BY epgId, start") suspend fun rangeFor(ids: List<String>, from: Long, to: Long): List<EpgEntity>
    @Query("SELECT * FROM epg WHERE epgId=:id AND start<=:now AND end>:now LIMIT 1") suspend fun nowFor(id: String, now: Long): EpgEntity?
    @Query("SELECT * FROM epg WHERE epgId=:id AND start>=:now ORDER BY start LIMIT 1") suspend fun nextFor(id: String, now: Long): EpgEntity?
    @Query("SELECT * FROM epg WHERE epgId IN (:ids) AND start<=:now AND end>:now") suspend fun nowForIds(ids: List<String>, now: Long): List<EpgEntity>
    @Query("SELECT * FROM epg WHERE title LIKE '%'||:q||'%' AND end>:now ORDER BY start LIMIT :n") suspend fun search(q: String, now: Long, n: Int): List<EpgEntity>
    @Query("SELECT COUNT(*) FROM epg") suspend fun count(): Int
}

@Dao
interface UserDao {
    @Query("SELECT * FROM profiles ORDER BY id") fun profiles(): Flow<List<ProfileEntity>>
    @Query("SELECT * FROM profiles ORDER BY id") suspend fun profilesList(): List<ProfileEntity>
    @Query("SELECT * FROM profiles WHERE id=:id") suspend fun profile(id: Long): ProfileEntity?
    @Insert suspend fun insertProfile(p: ProfileEntity): Long
    @Update suspend fun updateProfile(p: ProfileEntity)
    @Query("DELETE FROM profiles WHERE id=:id") suspend fun deleteProfile(id: Long)

    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun addFavorite(f: FavoriteEntity)
    @Query("DELETE FROM favorites WHERE profileId=:pid AND kind=:kind AND itemKey=:key") suspend fun removeFavorite(pid: Long, kind: Kind, key: String)
    @Query("SELECT itemKey FROM favorites WHERE profileId=:pid AND kind=:kind") fun favoriteKeys(pid: Long, kind: Kind): Flow<List<String>>
    @Query("SELECT * FROM favorites WHERE profileId=:pid") suspend fun favoritesOf(pid: Long): List<FavoriteEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun saveProgress(p: ProgressEntity)
    @Query("SELECT * FROM progress WHERE profileId=:pid AND itemKey=:key") suspend fun progress(pid: Long, key: String): ProgressEntity?
    @Query("SELECT * FROM progress WHERE profileId=:pid AND parentKey=:parent") fun progressOfParent(pid: Long, parent: String): Flow<List<ProgressEntity>>
    @Query("SELECT * FROM progress WHERE profileId=:pid AND kind='MOVIE'") fun movieProgress(pid: Long): Flow<List<ProgressEntity>>
    @Query("SELECT * FROM progress WHERE profileId=:pid") suspend fun progressOf(pid: Long): List<ProgressEntity>
    @Query("DELETE FROM progress WHERE profileId=:pid AND itemKey=:key") suspend fun clearProgress(pid: Long, key: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun savePref(p: ItemPrefEntity)
    @Query("SELECT * FROM item_prefs WHERE key=:key") suspend fun pref(key: String): ItemPrefEntity?
    @Query("SELECT * FROM item_prefs") suspend fun prefs(): List<ItemPrefEntity>

    @Query("SELECT * FROM custom_groups WHERE profileId=:pid ORDER BY name") fun groups(pid: Long): Flow<List<CustomGroupEntity>>
    @Query("SELECT * FROM custom_groups") suspend fun allGroups(): List<CustomGroupEntity>
    @Insert suspend fun insertGroup(g: CustomGroupEntity): Long
    @Query("DELETE FROM custom_groups WHERE id=:id") suspend fun deleteGroup(id: Long)
    @Query("DELETE FROM custom_group_items WHERE groupId=:id") suspend fun clearGroup(id: Long)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun addToGroup(i: CustomGroupItemEntity)
    @Query("DELETE FROM custom_group_items WHERE groupId=:gid AND channelKey=:key") suspend fun removeFromGroup(gid: Long, key: String)
    @Query("SELECT * FROM custom_group_items") suspend fun allGroupItems(): List<CustomGroupItemEntity>
    @Query("SELECT groupId FROM custom_group_items WHERE channelKey=:key") suspend fun groupsOf(key: String): List<Long>

    @Insert suspend fun addReminder(r: ReminderEntity): Long
    @Query("SELECT * FROM reminders WHERE startMs>:now ORDER BY startMs") fun reminders(now: Long): Flow<List<ReminderEntity>>
    @Query("SELECT * FROM reminders WHERE startMs>:now ORDER BY startMs") suspend fun remindersList(now: Long): List<ReminderEntity>
    @Query("DELETE FROM reminders WHERE id=:id") suspend fun deleteReminder(id: Long)
    @Query("SELECT * FROM reminders WHERE id=:id") suspend fun reminder(id: Long): ReminderEntity?

    @Insert suspend fun addRecording(r: RecordingEntity): Long
    @Update suspend fun updateRecording(r: RecordingEntity)
    @Query("SELECT * FROM recordings ORDER BY startMs DESC") fun recordings(): Flow<List<RecordingEntity>>
    @Query("SELECT * FROM recordings WHERE id=:id") suspend fun recording(id: Long): RecordingEntity?
    @Query("SELECT * FROM recordings WHERE status='SCHEDULED' AND endMs>:now") suspend fun scheduledRecordings(now: Long): List<RecordingEntity>
    @Query("DELETE FROM recordings WHERE id=:id") suspend fun deleteRecording(id: Long)
}
