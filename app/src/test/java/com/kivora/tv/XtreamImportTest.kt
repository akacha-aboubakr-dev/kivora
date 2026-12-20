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
    private val data: Map<String, String> = mapOf(
        "" to """{"user_info":{"auth":1,"status":"Active","exp_date":"1893456000","max_connections":"2","active_cons":"0"},"server_info":{}}""",
        "get_live_categories" to """[{"category_id":"1","category_name":"FR | TNT","parent_id":0},{"category_id":"2","category_name":"Sport","parent_id":0}]""",
        "get_live_streams" to """[{"num":1,"name":"FR| TF1 FHD","stream_type":"live","stream_id":101,"stream_icon":"","epg_channel_id":"TF1.fr","added":"1","category_id":"1","tv_archive":1,"tv_archive_duration":3},
            {"num":2,"name":"FR| M6","stream_type":"live","stream_id":102,"stream_icon":"","epg_channel_id":"","added":"1","category_id":"1","tv_archive":0,"tv_archive_duration":0},
            {"num":3,"name":"beIN Sports 1","stream_type":"live","stream_id":103,"stream_icon":null,"epg_channel_id":null,"added":"1","category_id":2,"tv_archive":0,"tv_archive_duration":0}]""",
        "get_vod_categories" to """[{"category_id":"10","category_name":"Films","parent_id":0}]""",
        "get_vod_streams" to """[{"num":1,"name":"Inception (2010)","stream_type":"movie","stream_id":500,"stream_icon":"http://x/p.jpg","rating":"8.3","rating_5based":4.1,"added":"1700000000","category_id":"10","container_extension":"mkv"}]""",
        "get_series_categories" to """[{"category_id":"20","category_name":"Séries","parent_id":0}]""",
        "get_series" to """[{"num":1,"name":"Dark","series_id":900,"cover":"http://x/c.jpg","plot":"p","cast":"c","genre":"Drama","rating":"8","backdrop_path":["http://x/b.jpg"],"last_modified":"1700000000","category_id":"20"}]""",
    )

    /** Self-contained fake Xtream server on a free port, so the test needs nothing external. */
    private class FakeServer(private val data: Map<String, String>) : java.io.Closeable {
        private val sock = java.net.ServerSocket(0, 50, java.net.InetAddress.getByName("127.0.0.1"))
        val port get() = sock.localPort
        init {
            Thread {
                while (!sock.isClosed) {
                    val c = try { sock.accept() } catch (_: Exception) { break }
                    Thread {
                        c.use {
                            val r = it.getInputStream().bufferedReader()
                            val line = r.readLine() ?: return@use
                            while (true) { val h = r.readLine(); if (h.isNullOrEmpty()) break }
                            val query = line.substringAfter('?', "").substringBefore(' ')
                            val action = query.split("&").map { kv -> kv.split("=", limit = 2) }
                                .firstOrNull { kv -> kv[0] == "action" }?.getOrNull(1) ?: ""
                            val body = (data[action] ?: "[]").toByteArray()
                            val out = it.getOutputStream()
                            out.write("HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: ${body.size}\r\nConnection: close\r\n\r\n".toByteArray())
                            out.write(body); out.flush()
                        }
                    }.start()
                }
            }.apply { isDaemon = true }.start()
        }
        override fun close() { sock.close() }
    }
    private fun startServer() = FakeServer(data)

    @Test fun importsXtreamFromLocalServer() = runBlocking {
        val server = startServer()
        try {
        val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
        val db = Room.inMemoryDatabaseBuilder(ctx, AppDatabase::class.java).allowMainThreadQueries().build()
        val id = db.playlists().insert(PlaylistEntity(name = "x", type = SourceType.XTREAM, url = "http://127.0.0.1:${server.port}", username = "a", password = "b"))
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
        assertEquals(listOf(1, 2), live.map { it.count }.sorted())
        assertEquals(1, db.categories().observeAll(Kind.MOVIE).first().size)
        assertEquals(1, db.vods().search("incep*", 5).size)
        assertEquals(1, db.series().search("dark*", 5).size)
        println("PLAYLIST " + db.playlists().get(id))
        } finally { server.close() }
    }
}
