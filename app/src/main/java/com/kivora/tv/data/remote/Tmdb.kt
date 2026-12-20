package com.kivora.tv.data.remote

import com.kivora.tv.BuildConfig
import kotlinx.serialization.json.*
import okhttp3.Request
import java.net.URLEncoder
import java.util.Locale

data class TmdbInfo(
    val tmdbId: Int, val plot: String, val backdrop: String, val poster: String, val rating: Double,
    val genres: String, val cast: String, val trailerKey: String, val runtime: Int, val year: Int,
)

/** Minimal TMDB v3 client used to enrich posters, synopsis, cast and trailers. */
object Tmdb {
    private const val BASE = "https://api.themoviedb.org/3"
    const val IMG = "https://image.tmdb.org/t/p/"
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val lang get() = if (Locale.getDefault().language == "fr") "fr-FR" else "en-US"
    /** Credentials: the user's own key (Settings) wins; builds made locally may also embed one. A v3 key is 32 hex chars, a read token starts with "eyJ". */
    private val userKey get() = com.kivora.tv.ServiceLocator.prefs.tmdbKey.value.trim()
    private val token get() = userKey.takeIf { it.startsWith("eyJ") } ?: BuildConfig.TMDB_TOKEN
    private val apiKey get() = userKey.takeIf { it.isNotEmpty() && !it.startsWith("eyJ") } ?: BuildConfig.TMDB_API_KEY
    val enabled get() = apiKey.isNotBlank() || token.isNotBlank()

    private fun call(path: String, params: String): JsonObject? {
        val sep = if (path.contains('?')) "&" else "?"
        val key = if (token.isBlank()) "&api_key=$apiKey" else ""
        val rb = Request.Builder().url("$BASE$path$sep$params$key").header("Accept", "application/json")
        if (token.isNotBlank()) rb.header("Authorization", "Bearer $token")
        return try {
            Http.client.newCall(rb.build()).execute().use { r ->
                if (!r.isSuccessful) null else json.parseToJsonElement(r.body!!.string()).jsonObject
            }
        } catch (_: Exception) { null }
    }

    fun lookup(isSeries: Boolean, title: String, year: Int): TmdbInfo? {
        if (!enabled || title.isBlank()) return null
        val type = if (isSeries) "tv" else "movie"
        val q = URLEncoder.encode(title, "UTF-8")
        val yp = if (year > 0) (if (isSeries) "&first_air_date_year=$year" else "&year=$year") else ""
        var res = call("/search/$type", "query=$q&language=$lang&include_adult=false$yp")?.get("results") as? JsonArray
        if (res.isNullOrEmpty() && year > 0) res = call("/search/$type", "query=$q&language=$lang&include_adult=false")?.get("results") as? JsonArray
        val id = (res?.firstOrNull() as? JsonObject)?.int("id") ?: return null
        return details(isSeries, id)
    }

    fun details(isSeries: Boolean, id: Int): TmdbInfo? {
        val type = if (isSeries) "tv" else "movie"
        val o = call("/$type/$id", "language=$lang&append_to_response=credits,videos&include_video_language=en,fr,null") ?: return null
        val genres = (o["genres"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonObject)?.str("name") }.joinToString(", ")
        val cast = (o.obj("credits")?.get("cast") as? JsonArray).orEmpty().take(8).mapNotNull { (it as? JsonObject)?.str("name") }.joinToString(", ")
        val trailer = (o.obj("videos")?.get("results") as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
            .firstOrNull { it.str("site") == "YouTube" && it.str("type") == "Trailer" }?.str("key") ?: ""
        val date = o.str(if (isSeries) "first_air_date" else "release_date")
        val back = o.str("backdrop_path"); val poster = o.str("poster_path")
        return TmdbInfo(
            tmdbId = id, plot = o.str("overview"),
            backdrop = if (back.isNotEmpty()) "${IMG}w1280$back" else "",
            poster = if (poster.isNotEmpty()) "${IMG}w500$poster" else "",
            rating = o.dbl("vote_average"), genres = genres, cast = cast, trailerKey = trailer,
            runtime = if (isSeries) ((o["episode_run_time"] as? JsonArray)?.firstOrNull()?.jsonPrimitive?.intOrNull ?: 0) else o.int("runtime"),
            year = date.take(4).toIntOrNull() ?: 0,
        )
    }
}
