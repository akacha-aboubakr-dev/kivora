package com.kivora.tv.player

import com.kivora.tv.data.remote.Http
import java.io.File
import java.io.OutputStream
import java.net.URI

/** Records a live stream (direct TS/HTTP or HLS) into a single file until [shouldStop] returns true. */
class StreamRecorder(private val url: String, private val ua: String = "") {
    @Volatile var bytes = 0L; private set

    fun record(dest: File, shouldStop: () -> Boolean) {
        dest.parentFile?.mkdirs()
        dest.outputStream().buffered(256 * 1024).use { out ->
            if (url.substringBefore('?').endsWith(".m3u8", true)) recordHls(out, shouldStop) else recordDirect(out, shouldStop)
        }
    }

    private fun recordDirect(out: OutputStream, shouldStop: () -> Boolean) {
        Http.client.newCall(Http.request(url, ua)).execute().use { r ->
            val body = r.body ?: return
            val src = body.byteStream(); val buf = ByteArray(64 * 1024)
            while (!shouldStop()) {
                val n = src.read(buf); if (n < 0) break
                out.write(buf, 0, n); bytes += n
            }
        }
    }

    private fun recordHls(out: OutputStream, shouldStop: () -> Boolean) {
        var mediaUrl = url
        val first = text(url)
        if (first.contains("#EXT-X-STREAM-INF")) {
            val lines = first.lines()
            var best = 0L; var bestUrl = ""
            lines.forEachIndexed { i, l ->
                if (l.startsWith("#EXT-X-STREAM-INF")) {
                    val bw = Regex("BANDWIDTH=(\\d+)").find(l)?.groupValues?.get(1)?.toLong() ?: 0
                    val u = lines.drop(i + 1).firstOrNull { it.isNotBlank() && !it.startsWith("#") }
                    if (u != null && bw >= best) { best = bw; bestUrl = resolve(url, u) }
                }
            }
            if (bestUrl.isNotEmpty()) mediaUrl = bestUrl
        }
        val seen = HashSet<String>()
        while (!shouldStop()) {
            val pl = text(mediaUrl)
            var target = 4
            Regex("#EXT-X-TARGETDURATION:(\\d+)").find(pl)?.let { target = it.groupValues[1].toInt() }
            for (l in pl.lines()) {
                if (shouldStop()) break
                if (l.isBlank() || l.startsWith("#")) continue
                val seg = resolve(mediaUrl, l.trim())
                if (!seen.add(seg)) continue
                Http.client.newCall(Http.request(seg, ua)).execute().use { r ->
                    r.body?.byteStream()?.let { s -> val buf = ByteArray(64 * 1024); while (true) { val n = s.read(buf); if (n < 0) break; out.write(buf, 0, n); bytes += n } }
                }
            }
            if (pl.contains("#EXT-X-ENDLIST")) break
            Thread.sleep((target * 500L).coerceIn(1000, 5000))
        }
    }

    private fun text(u: String) = Http.get(u, ua).use { it.body!!.string() }
    private fun resolve(base: String, rel: String) = if (rel.startsWith("http")) rel else URI(base).resolve(rel).toString()
}
