package com.kivora.tv

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.kivora.tv.data.db.*
import com.kivora.tv.data.repo.EpgImporter
import com.kivora.tv.data.repo.Importer
import com.kivora.tv.domain.Classifier
import com.kivora.tv.util.Prefs
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class ImporterTest {
    private lateinit var ctx: Context
    private lateinit var db: AppDatabase
    private lateinit var prefs: Prefs

    @Before fun setUp() {
        ctx = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(ctx, AppDatabase::class.java).allowMainThreadQueries().build()
        prefs = Prefs(ctx)
    }
    @After fun tearDown() { db.close() }

    private val m3u = buildString {
        appendLine("#EXTM3U")
        appendLine("""#EXTINF:-1 tvg-id="TF1.fr" tvg-logo="http://l/1.png" group-title="FR | TNT",FR| TF1 HD""")
        appendLine("http://s/live/u/p/1.m3u8")
        appendLine("""#EXTINF:-1 tvg-id="TF1.fr" group-title="FR | TNT",FR| TF1 FHD""")
        appendLine("http://s/live/u/p/2.m3u8")
        appendLine("""#EXTINF:-1 tvg-id="" group-title="FR | TNT",FR| M6""")
        appendLine("http://s/live/u/p/3.m3u8")
        appendLine("""#EXTINF:-1 group-title="Films",Inception (2010)""")
        appendLine("http://s/movie/u/p/10.mkv")
        appendLine("""#EXTINF:-1 group-title="Séries",Dark S01E01""")
        appendLine("http://s/series/u/p/20.mp4")
        appendLine("""#EXTINF:-1 group-title="Séries",Dark S01E02""")
        appendLine("http://s/series/u/p/21.mp4")
        appendLine("""#EXTINF:-1 group-title="XXX Adult",Naughty""")
        appendLine("http://s/live/u/p/30.m3u8")
    }

    private fun runImport(): Long = runBlocking {
        val f = File(ctx.cacheDir, "t.m3u").apply { writeText(m3u) }
        val id = db.playlists().insert(PlaylistEntity(name = "t", type = SourceType.M3U, url = f.absolutePath))
        Importer(ctx, db, prefs).import(db.playlists().get(id)!!)
        id
    }

    @Test fun importsAndClassifiesM3u() = runBlocking {
        val id = runImport()
        assertEquals(4, db.channels().countFor(id))
        val vod = db.vods().search("incep*", 10); assertEquals(1, vod.size); assertEquals(2010, vod[0].year); assertEquals("Inception", vod[0].name)
        val shows = db.series().search("dark*", 10); assertEquals(1, shows.size)
        val eps = db.series().episodesList(shows[0].id); assertEquals(listOf(1 to 1, 1 to 2), eps.map { it.season to it.episode })
        val ch = db.channels().search("tf1*", 10); assertEquals(2, ch.size)
        assertEquals("tf1.fr", ch[0].epgId)
        // quality + dedupe query keeps only the FHD variant
        val cat = db.categories().observeAll(Kind.LIVE).first().first { it.name.contains("TNT") }
        assertEquals(3, db.channels().page(cat.id, 20, 0).size)
        // adult category is hidden by default
        val adult = db.categories().observeAll(Kind.LIVE).first().first { it.name.contains("Adult", true) }
        assertTrue(adult.hidden); assertTrue(adult.locked)
        assertEquals(1, db.categories().observeAll(Kind.MOVIE).first().size)
    }

    @Test fun reimportKeepsFavoritesByKey() = runBlocking {
        val id = runImport()
        val ch = db.channels().search("m6*", 5).single()
        db.user().addFavorite(FavoriteEntity(1, Kind.LIVE, ch.key))
        db.user().savePref(ItemPrefEntity(ch.key, hidden = true))
        Importer(ctx, db, prefs).import(db.playlists().get(id)!!)
        assertTrue("hidden channels are not searchable", db.channels().search("m6*", 5).isEmpty())
        val again = db.channels().getByKey(ch.key)!!
        assertEquals(ch.key, again.key); assertNotEquals(ch.id, again.id)
        assertTrue("hidden pref reapplied", again.hidden)
        assertEquals(1, db.user().favoritesOf(1).size)
    }

    @Test fun xmltvParserStreams() {
        val xml = """<tv><channel id="a"><display-name>A</display-name><display-name>Aa</display-name></channel>
            <programme start="20240101120000 +0000" stop="20240101130000 +0000" channel="a"><title lang="fr">T</title><category>News</category><desc>D</desc></programme></tv>"""
        val items = com.kivora.tv.data.parse.XmltvParser.items(xml.byteInputStream()).toList()
        assertEquals(2, items.size)
        val c = (items[0] as com.kivora.tv.data.parse.XmltvParser.Ch).channel; assertEquals(listOf("A", "Aa"), c.names)
        val p = (items[1] as com.kivora.tv.data.parse.XmltvParser.Pr).program; assertEquals("T", p.title); assertEquals(3_600_000L, p.end - p.start); assertEquals("News", p.category)
    }

    @Test fun emptyServerAnswerNeverWipesTheLibrary() = runBlocking {
        val good = File(ctx.cacheDir, "good.m3u").apply { writeText(m3u) }
        val empty = File(ctx.cacheDir, "empty.m3u").apply { writeText("#EXTM3U\n") }
        val id = db.playlists().insert(PlaylistEntity(name = "t", type = SourceType.M3U, url = good.absolutePath))
        val imp = Importer(ctx, db, prefs)
        imp.import(db.playlists().get(id)!!)
        val before = db.channels().countFor(id)
        assertTrue(before > 0)
        db.playlists().update(db.playlists().get(id)!!.copy(url = empty.absolutePath))
        val failed = runCatching { imp.import(db.playlists().get(id)!!) }.isFailure
        assertTrue("empty answer must be rejected", failed)
        assertEquals("previous library kept", before, db.channels().countFor(id))
        assertNotNull(imp.state.value?.error)
    }
}
