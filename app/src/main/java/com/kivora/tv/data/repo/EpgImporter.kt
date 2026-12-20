package com.kivora.tv.data.repo

import android.content.Context
import com.kivora.tv.data.db.*
import com.kivora.tv.data.parse.XmltvParser
import com.kivora.tv.data.remote.Http
import com.kivora.tv.domain.Classifier
import com.kivora.tv.util.Prefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withContext
import java.io.File

/** Imports XMLTV guides, keeping only programmes of channels we actually have and only a few days. */
class EpgImporter(private val ctx: Context, private val db: AppDatabase, private val prefs: Prefs) {
    val busy = MutableStateFlow(false)

    suspend fun refresh(urls: List<String>, ua: String = "") = withContext(Dispatchers.IO) {
        if (urls.isEmpty()) return@withContext
        busy.value = true
        try {
            val now = System.currentTimeMillis()
            val from = now - 24 * 3_600_000L
            val to = now + prefs.epgDays.value * 24 * 3_600_000L
            val shift = prefs.epgOffsetMin.value * 60_000L
            val known = db.channels().epgIds().map { it.lowercase() }.toHashSet()
            val nameMap = HashMap<String, MutableList<Long>>()
            if (prefs.epgAutoMatch.value) {
                for (pl in db.playlists().enabled()) for (r in db.channels().nameIndex(pl.id)) if (r.epgId.isBlank()) nameMap.getOrPut(r.cleanName) { ArrayList(1) }.add(r.id)
            }
            var cleared = false
            for (url in urls) {
                val f = File(ctx.cacheDir, "epg_${url.hashCode()}.xml")
                try {
                    Http.download(url, f, ua.ifBlank { prefs.userAgent.value })
                    if (!cleared) { db.epg().clear(); cleared = true }
                    val wanted = HashSet<String>()
                    val buffer = ArrayList<EpgEntity>(3000)
                    f.inputStream().buffered(128 * 1024).use { input ->
                        for (item in XmltvParser.items(input)) {
                            when (item) {
                                is XmltvParser.Ch -> {
                                    val id = item.channel.id.lowercase()
                                    if (id in known) wanted += id
                                    else for (n in item.channel.names) {
                                        val ids = nameMap[Classifier.normalize(n)] ?: continue
                                        ids.forEach { db.channels().setEpg(it, id) }
                                        known += id; wanted += id; break
                                    }
                                }
                                is XmltvParser.Pr -> {
                                    val pr = item.program
                                    val id = pr.channel.lowercase()
                                    if (id !in wanted) continue
                                    val s = pr.start + shift; val e = pr.end + shift
                                    if (e < from || s > to) continue
                                    buffer += EpgEntity(epgId = id, start = s, end = e, title = pr.title, description = pr.desc, category = pr.category, icon = pr.icon)
                                    if (buffer.size >= 3000) { db.epg().insertAll(ArrayList(buffer)); buffer.clear() }
                                }
                            }
                        }
                    }
                    if (buffer.isNotEmpty()) db.epg().insertAll(buffer)
                } catch (_: Exception) {
                    // A bad guide must never break channel browsing.
                } finally { f.delete() }
            }
            db.epg().purge(from)
        } finally { busy.value = false }
    }
}
