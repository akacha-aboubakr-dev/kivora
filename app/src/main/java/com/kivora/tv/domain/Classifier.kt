package com.kivora.tv.domain

import com.kivora.tv.data.db.Kind
import java.text.Normalizer

/** Heuristics that turn raw IPTV playlist entries into clean, classified items. */
object Classifier {

    private val accents = Regex("\\p{InCombiningDiacriticalMarks}+")
    private val nonAlnum = Regex("[^a-z0-9 ]+")
    private val spaces = Regex("\\s+")

    fun normalize(s: String): String {
        val d = Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD)
        return spaces.replace(nonAlnum.replace(accents.replace(d, ""), " "), " ").trim()
    }

    private val bracketTags = Regex("[\\[(][^\\])]{0,24}[\\])]")
    private val prefixTag = Regex("^\\s*([A-Za-z]{2,3})\\s*[|:\\-»>]+\\s*")
    private val qualityTokens = Regex(
        "\\b(4k|uhd|2160p?|fhd|fullhd|full hd|1080[pi]?|hd|720p?|sd|576p?|480p?|hevc|h\\.?26[45]|x26[45]|raw|50\\s?fps|60\\s?fps|vip|backup|multi|[+]?\\d+\\s?h)\\b",
        RegexOption.IGNORE_CASE
    )
    private val seasonEp = Regex("(?i)\\bS(\\d{1,2})\\s*[ ._-]?\\s*E(\\d{1,4})\\b")
    private val xEp = Regex("(?i)\\b(\\d{1,2})x(\\d{2,3})\\b")
    private val yearRe = Regex("[(\\[ ]((?:19|20)\\d{2})[)\\] ]?\\s*$")
    private val yearAny = Regex("\\b((?:19|20)\\d{2})\\b")

    fun quality(name: String): Int {
        val n = name.lowercase()
        return when {
            Regex("\\b(4k|uhd|2160)").containsMatchIn(n) -> 3
            Regex("\\b(fhd|fullhd|full hd|1080)").containsMatchIn(n) -> 2
            Regex("\\b(hd|720|hevc)\\b").containsMatchIn(n) -> 1
            else -> 0
        }
    }

    fun qualityLabel(q: Int) = when (q) { 3 -> "4K"; 2 -> "FHD"; 1 -> "HD"; else -> "SD" }

    /** Country code taken from "FR| TF1", "FR: ..." or from the group name. */
    fun country(name: String, group: String): String {
        prefixTag.find(name)?.let { return it.groupValues[1].uppercase() }
        prefixTag.find(group)?.let { return it.groupValues[1].uppercase() }
        val g = normalize(group)
        for ((k, v) in countryWords) if (g.contains(k)) return v
        return ""
    }

    private val countryWords = mapOf(
        "france" to "FR", "french" to "FR", "francais" to "FR", "belgique" to "BE", "belgium" to "BE",
        "suisse" to "CH", "switzerland" to "CH", "canada" to "CA", "usa" to "US", "united states" to "US",
        "uk " to "UK", "united kingdom" to "UK", "spain" to "ES", "espana" to "ES", "italia" to "IT", "italy" to "IT",
        "german" to "DE", "deutsch" to "DE", "portugal" to "PT", "brasil" to "BR", "brazil" to "BR", "arab" to "AR",
        "maroc" to "MA", "algerie" to "DZ", "tunisie" to "TN", "turk" to "TR", "netherlands" to "NL", "poland" to "PL",
    )

    fun lang(country: String): String = when (country) {
        "FR", "BE", "CH", "CA", "MA", "DZ", "TN" -> "fr"
        "US", "UK" -> "en"; "ES" -> "es"; "IT" -> "it"; "DE" -> "de"; "PT", "BR" -> "pt"; "AR" -> "ar"; "TR" -> "tr"; "NL" -> "nl"; "PL" -> "pl"
        else -> ""
    }

    /** Display title without country prefix, tags or quality markers. */
    fun cleanTitle(raw: String): String {
        var s = raw.trim()
        s = prefixTag.replace(s, "")
        s = bracketTags.replace(s, " ")
        s = qualityTokens.replace(s, " ")
        s = s.replace(Regex("[|•·]+"), " ")
        return spaces.replace(s, " ").trim().trim('-', ':', ' ').ifBlank { raw.trim() }
    }

    /** Channel base name used to group SD/HD/FHD/4K variants of the same channel. */
    fun baseName(raw: String): String = normalize(cleanTitle(raw))

    fun year(raw: String): Int {
        yearRe.find(raw)?.let { return it.groupValues[1].toInt() }
        return yearAny.find(raw)?.groupValues?.get(1)?.toIntOrNull() ?: 0
    }

    fun titleWithoutYear(clean: String): String =
        clean.replace(Regex("[(\\[]?\\b(19|20)\\d{2}\\b[)\\]]?\\s*$"), "").trim().ifBlank { clean }

    data class EpisodeInfo(val series: String, val season: Int, val episode: Int)

    fun episodeInfo(name: String): EpisodeInfo? {
        val m = seasonEp.find(name) ?: xEp.find(name) ?: return null
        val season = m.groupValues[1].toInt()
        val ep = m.groupValues[2].toInt()
        val title = cleanTitle(name.substring(0, m.range.first)).trim('-', ' ', '.', '_')
        if (title.isBlank()) return null
        return EpisodeInfo(title, season, ep)
    }

    private val vodWords = listOf("vod", "film", "movie", "cinema", "cine", "pelicula", "filme")
    private val seriesWords = listOf("serie", "series", "show", "saison", "season", "novela", "tv show")
    private val liveVideoExt = setOf("m3u8", "ts", "")
    private val vodExt = setOf("mp4", "mkv", "avi", "mov", "wmv", "flv", "webm", "m4v")

    fun extension(url: String): String {
        val path = url.substringBefore('?').substringBefore('#')
        val last = path.substringAfterLast('/')
        return if (last.contains('.')) last.substringAfterLast('.').lowercase() else ""
    }

    fun kindOf(url: String, group: String, name: String): Kind {
        val u = url.lowercase()
        if ("/series/" in u) return Kind.SERIES
        if ("/movie/" in u) return Kind.MOVIE
        if ("/live/" in u) return Kind.LIVE
        val g = normalize(group)
        val ext = extension(url)
        if (episodeInfo(name) != null && ext !in setOf("m3u8")) return Kind.SERIES
        if (seriesWords.any { g.contains(it) } && ext in vodExt) return Kind.SERIES
        if (ext in vodExt) return Kind.MOVIE
        if (vodWords.any { g.contains(it) } && ext !in setOf("m3u8", "ts")) return Kind.MOVIE
        return Kind.LIVE
    }

    fun seriesKey(playlistId: Long, title: String) = "s|$playlistId|${normalize(title)}"
    fun channelKey(playlistId: Long, epgId: String, clean: String, remote: String) =
        "c|$playlistId|${epgId.ifBlank { normalize(clean) + (if (remote.isNotBlank()) "#$remote" else "") }}"
    fun vodKey(playlistId: Long, clean: String, year: Int, remote: String) =
        "m|$playlistId|${normalize(clean)}|$year|$remote"

    fun ftsQuery(q: String): String? {
        val toks = normalize(q).split(' ').filter { it.isNotBlank() }
        if (toks.isEmpty()) return null
        return toks.joinToString(" ") { "$it*" }
    }
}
