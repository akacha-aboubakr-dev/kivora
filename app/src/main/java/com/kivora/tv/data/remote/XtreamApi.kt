package com.kivora.tv.data.remote

import com.kivora.tv.data.db.PlaylistEntity
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.json.*
import java.io.File
import java.io.InputStream

fun JsonObject.str(k: String): String = (this[k] as? JsonPrimitive)?.contentOrNull?.takeIf { it != "null" } ?: ""
fun JsonObject.int(k: String): Int = (this[k] as? JsonPrimitive)?.let { it.intOrNull ?: it.doubleOrNull?.toInt() ?: it.contentOrNull?.toDoubleOrNull()?.toInt() } ?: 0
fun JsonObject.long(k: String): Long = (this[k] as? JsonPrimitive)?.let { it.longOrNull ?: it.contentOrNull?.toDoubleOrNull()?.toLong() } ?: 0L
fun JsonObject.dbl(k: String): Double = (this[k] as? JsonPrimitive)?.let { it.doubleOrNull ?: it.contentOrNull?.toDoubleOrNull() } ?: 0.0
fun JsonObject.obj(k: String): JsonObject? = this[k] as? JsonObject

data class XtreamAccount(val status: String, val expiry: Long, val maxConnections: Int, val activeConnections: Int, val message: String)

/** Xtream Codes player_api client. */
class XtreamApi(private val p: PlaylistEntity) {
    val base: String = p.url.trim().trimEnd('/')
        .removeSuffix("/player_api.php").removeSuffix("/get.php").removeSuffix("/xmltv.php").trimEnd('/')
    private val u = java.net.URLEncoder.encode(p.username, "UTF-8")
    private val pw = java.net.URLEncoder.encode(p.password, "UTF-8")
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    fun api(action: String = "", extra: String = ""): String =
        "$base/player_api.php?username=$u&password=$pw" + (if (action.isNotEmpty()) "&action=$action" else "") + extra

    fun xmltvUrl() = "$base/xmltv.php?username=$u&password=$pw"
    fun m3uUrl() = "$base/get.php?username=$u&password=$pw&type=m3u_plus&output=ts"

    fun liveUrl(id: String, fmt: String) = "$base/live/${p.username}/${p.password}/$id.$fmt"
    fun movieUrl(id: String, ext: String) = "$base/movie/${p.username}/${p.password}/$id.${ext.ifBlank { "mp4" }}"
    fun episodeUrl(id: String, ext: String) = "$base/series/${p.username}/${p.password}/$id.${ext.ifBlank { "mp4" }}"
    fun catchupTemplate(id: String) = "$base/timeshift/${p.username}/${p.password}/{duration}/{Y}-{m}-{d}:{H}-{M}/$id.ts"

    fun account(): XtreamAccount {
        val o = Http.get(api(), p.userAgent).use { r ->
            json.parseToJsonElement(r.body!!.string()).jsonObject
        }
        val info = o.obj("user_info") ?: throw java.io.IOException("Invalid Xtream response")
        if (info.int("auth") == 0) throw java.io.IOException("Authentication failed")
        return XtreamAccount(
            status = info.str("status"), expiry = info.long("exp_date") * 1000,
            maxConnections = info.int("max_connections"), activeConnections = info.int("active_cons"),
            message = info.str("message"),
        )
    }

    /** Downloads a JSON list endpoint straight to disk (keeps the DB lock free during network IO). */
    fun fetchTo(action: String, dest: File, onBytes: (Long) -> Unit = {}) = Http.download(api(action), dest, p.userAgent, onBytes)

    @OptIn(ExperimentalSerializationApi::class)
    fun readArray(file: File): Sequence<JsonObject> = sequence {
        file.inputStream().buffered(64 * 1024).use { input ->
            try {
                for (e in json.decodeToSequence<JsonElement>(input)) (e as? JsonObject)?.let { yield(it) }
            } catch (_: kotlinx.serialization.SerializationException) {
                // Some panels answer with an object or error payload for empty sections.
            }
        }
    }

    data class Episode(val id: String, val season: Int, val num: Int, val title: String, val ext: String, val plot: String, val image: String, val durationSec: Int)
    data class SeriesInfo(val plot: String, val cast: String, val genre: String, val rating: Double, val backdrop: String, val cover: String, val episodes: List<Episode>)

    fun seriesInfo(seriesId: String): SeriesInfo {
        val root = Http.get(api("get_series_info", "&series_id=$seriesId"), p.userAgent).use {
            json.parseToJsonElement(it.body!!.string()).jsonObject
        }
        val info = root.obj("info")
        val eps = ArrayList<Episode>()
        fun addEp(o: JsonObject, defSeason: Int) {
            val inf = o.obj("info")
            eps += Episode(
                id = o.str("id"), season = o.int("season").takeIf { it > 0 } ?: defSeason,
                num = o.int("episode_num"), title = o.str("title").ifBlank { "Episode ${o.int("episode_num")}" },
                ext = o.str("container_extension"), plot = inf?.str("plot") ?: "",
                image = inf?.str("movie_image") ?: "", durationSec = inf?.int("duration_secs") ?: 0,
            )
        }
        when (val e = root["episodes"]) {
            is JsonObject -> e.forEach { (k, v) -> (v as? JsonArray)?.forEach { (it as? JsonObject)?.let { o -> addEp(o, k.toIntOrNull() ?: 1) } } }
            is JsonArray -> e.forEachIndexed { i, v -> (v as? JsonArray)?.forEach { (it as? JsonObject)?.let { o -> addEp(o, i + 1) } } }
            else -> {}
        }
        return SeriesInfo(
            plot = info?.str("plot") ?: "", cast = info?.str("cast") ?: "", genre = info?.str("genre") ?: "",
            rating = info?.dbl("rating") ?: 0.0,
            backdrop = (info?.get("backdrop_path") as? JsonArray)?.firstOrNull()?.jsonPrimitive?.contentOrNull ?: "",
            cover = info?.str("cover") ?: "", episodes = eps,
        )
    }

    data class VodInfo(val plot: String, val cast: String, val genre: String, val rating: Double, val backdrop: String, val trailer: String, val runtime: Int)

    fun vodInfo(vodId: String): VodInfo? = try {
        val root = Http.get(api("get_vod_info", "&vod_id=$vodId"), p.userAgent).use { json.parseToJsonElement(it.body!!.string()).jsonObject }
        val i = root.obj("info")
        if (i == null) null else VodInfo(
            plot = i.str("plot").ifBlank { i.str("description") }, cast = i.str("cast").ifBlank { i.str("actors") },
            genre = i.str("genre"), rating = i.dbl("rating"),
            backdrop = (i["backdrop_path"] as? JsonArray)?.firstOrNull()?.jsonPrimitive?.contentOrNull ?: "",
            trailer = i.str("youtube_trailer"), runtime = i.int("duration_secs") / 60,
        )
    } catch (_: Exception) { null }

    data class ShortEpg(val title: String, val desc: String, val start: Long, val end: Long)

    fun shortEpg(streamId: String): List<ShortEpg> = try {
        val root = Http.get(api("get_short_epg", "&stream_id=$streamId&limit=8"), p.userAgent).use { json.parseToJsonElement(it.body!!.string()).jsonObject }
        (root["epg_listings"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }.map {
            ShortEpg(decodeB64(it.str("title")), decodeB64(it.str("description")), it.long("start_timestamp") * 1000, it.long("stop_timestamp") * 1000)
        }
    } catch (_: Exception) { emptyList() }

    private fun decodeB64(s: String): String = try { String(android.util.Base64.decode(s, android.util.Base64.DEFAULT)) } catch (_: Exception) { s }
}
