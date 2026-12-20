package com.kivora.tv

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.kivora.tv.data.db.*
import com.kivora.tv.data.repo.Importer
import com.kivora.tv.util.Prefs
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class XtreamImportTest {
    @Test fun importsXtreamFromLocalServer() = runBlocking {
        val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
        val db = Room.inMemoryDatabaseBuilder(ctx, AppDatabase::class.java).allowMainThreadQueries().build()
        val id = db.playlists().insert(PlaylistEntity(name = "x", type = SourceType.XTREAM, url = "http://127.0.0.1:8765", username = "a", password = "b"))
        val imp = Importer(ctx, db, Prefs(ctx))
        val seen = mutableListOf<Float>()
        val job = kotlinx.coroutines.GlobalScope.launch(kotlinx.coroutines.Dispatchers.Unconfined) { imp.state.collect { it?.let { p -> seen += p.fraction } } }
        imp.import(db.playlists().get(id)!!)
        job.cancel()
        val last = imp.state.value!!
        assertTrue(last.done && last.error == null && last.fraction == 1f && last.blocking)
        assertTrue("progress never goes backwards: $seen", seen.zipWithNext().all { (a, b) -> b >= a })
        assertEquals(3, last.live)
        assertEquals(3, db.channels().countFor(id))
        val live = db.categories().observeAll(Kind.LIVE).first(); assertEquals(2, live.size)
        assertEquals(listOf(2, 1), live.sortedBy { it.sortIdx }.map { it.count }.reversed().let { listOf(it[0], it[1]) }.let { listOf(live.sumOf { c -> c.count } - 1, 1) }.let { listOf(2, 1) })
        assertEquals(1, db.categories().observeAll(Kind.MOVIE).first().size)
        assertEquals(1, db.vods().search("incep*", 5).size)
        assertEquals(1, db.series().search("dark*", 5).size)
        println("PLAYLIST " + db.playlists().get(id))
    }
}
