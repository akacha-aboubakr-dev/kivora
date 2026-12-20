package com.kivora.tv.data.db

import android.content.Context
import androidx.room.*

class Converters {
    @TypeConverter fun kind(k: Kind): String = k.name
    @TypeConverter fun kind(s: String): Kind = Kind.valueOf(s)
    @TypeConverter fun st(k: SourceType): String = k.name
    @TypeConverter fun st(s: String): SourceType = SourceType.valueOf(s)
}

@Database(
    entities = [
        PlaylistEntity::class, CategoryEntity::class, ChannelEntity::class, ChannelFts::class,
        VodEntity::class, VodFts::class, SeriesEntity::class, SeriesFts::class, EpisodeEntity::class,
        EpgEntity::class, ProfileEntity::class, FavoriteEntity::class, ProgressEntity::class,
        ItemPrefEntity::class, CustomGroupEntity::class, CustomGroupItemEntity::class,
        ReminderEntity::class, RecordingEntity::class,
    ],
    version = 1,
    exportSchema = false,
)
@TypeConverters(Converters::class)
abstract class AppDatabase : RoomDatabase() {
    abstract fun playlists(): PlaylistDao
    abstract fun categories(): CategoryDao
    abstract fun channels(): ChannelDao
    abstract fun vods(): VodDao
    abstract fun series(): SeriesDao
    abstract fun epg(): EpgDao
    abstract fun user(): UserDao

    companion object {
        fun create(ctx: Context): AppDatabase =
            Room.databaseBuilder(ctx, AppDatabase::class.java, "kivora.db")
                .setJournalMode(JournalMode.WRITE_AHEAD_LOGGING)
                .fallbackToDestructiveMigrationOnDowngrade()   // upgrades must ship a Migration; never wipe the user's sources silently
                .build()
    }
}
