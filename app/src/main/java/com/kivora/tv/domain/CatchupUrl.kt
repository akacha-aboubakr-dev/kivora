package com.kivora.tv.domain

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/** Builds replay URLs from Xtream templates or M3U `catchup-source` templates. */
object CatchupUrl {
    fun build(template: String, liveUrl: String, startMs: Long, endMs: Long, offsetHours: Int): String {
        val tz = TimeZone.getTimeZone("GMT").apply { rawOffset = offsetHours * 3_600_000 }
        fun f(p: String) = SimpleDateFormat(p, Locale.US).apply { timeZone = tz }.format(Date(startMs))
        val durMin = ((endMs - startMs) / 60_000).coerceAtLeast(1)
        val now = System.currentTimeMillis() / 1000
        val t = template.ifBlank { return "$liveUrl${if ('?' in liveUrl) "&" else "?"}utc=${startMs / 1000}&lutc=$now" }
        return t.replace("\${start}", "${startMs / 1000}").replace("{utc}", "${startMs / 1000}")
            .replace("\${end}", "${endMs / 1000}").replace("{utcend}", "${endMs / 1000}")
            .replace("{lutc}", "$now").replace("{now}", "$now").replace("{timestamp}", "${startMs / 1000}")
            .replace("\${timestamp}", "${startMs / 1000}")
            .replace("{duration}", "$durMin").replace("\${duration}", "${durMin * 60}")
            .replace("{Y}", f("yyyy")).replace("{m}", f("MM")).replace("{d}", f("dd"))
            .replace("{H}", f("HH")).replace("{M}", f("mm")).replace("{S}", f("ss"))
            .replace("\${url}", liveUrl)
    }
}
