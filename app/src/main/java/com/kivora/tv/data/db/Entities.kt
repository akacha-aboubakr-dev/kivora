package com.kivora.tv.data.db

import androidx.room.Entity
import androidx.room.Fts4
import androidx.room.Index
import androidx.room.PrimaryKey

enum class SourceType { M3U, XTREAM }
enum class Kind { LIVE, MOVIE, SERIES }

@Entity(tableName = "playlists")
data class PlaylistEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val type: SourceType,
    val url: String,
    val username: String = "",
    val password: String = "",
    val epgUrl: String = "",
    val userAgent: String = "",
    val enabled: Boolean = true,
    val lastUpdated: Long = 0,
    val expiry: Long = 0,
    val maxConnections: Int = 0,
    val status: String = "",
)

@Entity(tableName = "categories", indices = [Index("playlistId", "kind")])
data class CategoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val playlistId: Long,
    val kind: Kind,
    val name: String,
    val remoteId: String = "",
    val country: String = "",
    val sortIdx: Int = 0,
    val hidden: Boolean = false,
    val locked: Boolean = false,
    val count: Int = 0,
)

@Entity(
    tableName = "channels",
    indices = [Index("playlistId"), Index("categoryId", "sortIdx"), Index("key"), Index("epgId"), Index("baseName")]
)
data class ChannelEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val playlistId: Long,
    val categoryId: Long,
    val key: String,
    val name: String,
    val cleanName: String,
    val baseName: String,
    val logo: String = "",
    val url: String,
    val remoteId: String = "",
    val epgId: String = "",
    val number: Int = 0,
    val quality: Int = 0, // 0 SD, 1 HD, 2 FHD, 3 4K
    val country: String = "",
    val lang: String = "",
    val catchupDays: Int = 0,
    val catchupSource: String = "",
    val sortIdx: Int = 0,
    val hidden: Boolean = false,
    val locked: Boolean = false,
    val customName: String = "",
) {
    val displayName get() = customName.ifBlank { name }
}

@Fts4(contentEntity = ChannelEntity::class)
@Entity(tableName = "channels_fts")
data class ChannelFts(val cleanName: String)

@Entity(tableName = "vods", indices = [Index("playlistId"), Index("categoryId", "sortIdx"), Index("key"), Index("addedAt")])
data class VodEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val playlistId: Long,
    val categoryId: Long,
    val key: String,
    val name: String,
    val cleanName: String,
    val year: Int = 0,
    val poster: String = "",
    val backdrop: String = "",
    val url: String,
    val remoteId: String = "",
    val ext: String = "",
    val rating: Double = 0.0,
    val plot: String = "",
    val genre: String = "",
    val cast: String = "",
    val trailer: String = "",
    val runtime: Int = 0,
    val tmdbId: Int = 0,
    val enriched: Boolean = false,
    val addedAt: Long = 0,
    val sortIdx: Int = 0,
    val hidden: Boolean = false,
    val locked: Boolean = false,
)

@Fts4(contentEntity = VodEntity::class)
@Entity(tableName = "vods_fts")
data class VodFts(val cleanName: String)

@Entity(tableName = "series", indices = [Index("playlistId"), Index("categoryId", "sortIdx"), Index("key"), Index("addedAt")])
data class SeriesEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val playlistId: Long,
    val categoryId: Long,
    val key: String,
    val name: String,
    val cleanName: String,
    val year: Int = 0,
    val poster: String = "",
    val backdrop: String = "",
    val remoteId: String = "",
    val rating: Double = 0.0,
    val plot: String = "",
    val genre: String = "",
    val cast: String = "",
    val trailer: String = "",
    val tmdbId: Int = 0,
    val enriched: Boolean = false,
    val episodesLoaded: Boolean = false,
    val addedAt: Long = 0,
    val sortIdx: Int = 0,
    val hidden: Boolean = false,
    val locked: Boolean = false,
)

@Fts4(contentEntity = SeriesEntity::class)
@Entity(tableName = "series_fts")
data class SeriesFts(val cleanName: String)

@Entity(tableName = "episodes", indices = [Index("seriesId", "season", "episode")])
data class EpisodeEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val seriesId: Long,
    val season: Int,
    val episode: Int,
    val title: String,
    val url: String,
    val remoteId: String = "",
    val ext: String = "",
    val plot: String = "",
    val image: String = "",
    val durationSec: Int = 0,
    val key: String,
)

@Entity(tableName = "epg", indices = [Index("epgId", "start"), Index("end")])
data class EpgEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val epgId: String,
    val start: Long,
    val end: Long,
    val title: String,
    val description: String = "",
    val category: String = "",
    val icon: String = "",
)

@Entity(tableName = "profiles")
data class ProfileEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val color: Long = 0xFFF43F5E,
    val pin: String = "",
    val kids: Boolean = false,
)

@Entity(tableName = "favorites", primaryKeys = ["profileId", "kind", "itemKey"])
data class FavoriteEntity(val profileId: Long, val kind: Kind, val itemKey: String, val addedAt: Long = System.currentTimeMillis())

@Entity(tableName = "progress", primaryKeys = ["profileId", "itemKey"], indices = [Index("profileId", "updatedAt")])
data class ProgressEntity(
    val profileId: Long,
    val itemKey: String,
    val kind: Kind,
    val parentKey: String = "",
    val positionMs: Long = 0,
    val durationMs: Long = 0,
    val watched: Boolean = false,
    val updatedAt: Long = System.currentTimeMillis(),
)

@Entity(tableName = "item_prefs")
data class ItemPrefEntity(
    @PrimaryKey val key: String,
    val hidden: Boolean = false,
    val locked: Boolean = false,
    val customName: String = "",
    val number: Int = 0,
)

@Entity(tableName = "custom_groups")
data class CustomGroupEntity(@PrimaryKey(autoGenerate = true) val id: Long = 0, val profileId: Long, val name: String)

@Entity(tableName = "custom_group_items", primaryKeys = ["groupId", "channelKey"])
data class CustomGroupItemEntity(val groupId: Long, val channelKey: String)

@Entity(tableName = "reminders")
data class ReminderEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val channelKey: String,
    val channelName: String,
    val title: String,
    val startMs: Long,
)

@Entity(tableName = "recordings")
data class RecordingEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val channelName: String,
    val url: String,
    val startMs: Long,
    val endMs: Long,
    val status: String = "SCHEDULED", // SCHEDULED, RECORDING, DONE, FAILED
    val filePath: String = "",
    val bytes: Long = 0,
)
