package com.kivora.tv.data.parse

import java.io.BufferedReader

data class M3uEntry(
    val name: String,
    val url: String,
    val group: String,
    val logo: String,
    val tvgId: String,
    val tvgName: String,
    val number: Int,
    val catchupDays: Int,
    val catchupSource: String,
    val duration: Int,
    val userAgent: String,
)

data class M3uHeader(val epgUrls: List<String>)

/** Streaming M3U/M3U8 parser: never holds the whole playlist in memory. */
object M3uParser {
    private val attrRe = Regex("""([A-Za-z0-9_\-]+)="([^"]*)"""")

    fun parse(reader: BufferedReader, onHeader: (M3uHeader) -> Unit = {}, onEntry: (M3uEntry) -> Unit) =
        entries(reader, onHeader).forEach(onEntry)

    fun entries(reader: BufferedReader, onHeader: (M3uHeader) -> Unit = {}): Sequence<M3uEntry> = sequence {
        var pending: Map<String, String>? = null
        var pendingName = ""
        var pendingDuration = -1
        var group = ""
        var ua = ""
        var first = true
        while (true) {
            val raw = reader.readLine() ?: break
            val line = raw.trim().removePrefix("\uFEFF")
            if (line.isEmpty()) continue
            if (line.startsWith("#EXTM3U")) {
                if (first) {
                    val a = attrs(line)
                    val urls = (a["url-tvg"] ?: a["x-tvg-url"] ?: a["tvg-url"] ?: "").split(',').map { it.trim() }.filter { it.isNotEmpty() }
                    onHeader(M3uHeader(urls))
                }
                first = false
                continue
            }
            first = false
            when {
                line.startsWith("#EXTINF") -> {
                    val comma = findInfoComma(line)
                    val head = if (comma >= 0) line.substring(0, comma) else line
                    pendingName = if (comma >= 0) line.substring(comma + 1).trim() else ""
                    pending = attrs(head)
                    pendingDuration = head.substringAfter(':').takeWhile { it == '-' || it.isDigit() }.toIntOrNull() ?: -1
                }
                line.startsWith("#EXTGRP:") -> group = line.substringAfter(':').trim()
                line.startsWith("#EXTVLCOPT:http-user-agent=") -> ua = line.substringAfter('=').trim()
                line.startsWith("#") -> {}
                else -> {
                    val a = pending
                    if (a != null || line.contains("://")) {
                        val attrs = a ?: emptyMap()
                        val name = pendingName.ifBlank { attrs["tvg-name"] ?: line.substringAfterLast('/').substringBefore('?') }
                        val g = (attrs["group-title"] ?: "").ifBlank { group }
                        yield(
                            M3uEntry(
                                name = name,
                                url = line.substringBefore('|'),
                                group = g.trim(),
                                logo = attrs["tvg-logo"] ?: attrs["logo"] ?: "",
                                tvgId = (attrs["tvg-id"] ?: "").trim(),
                                tvgName = attrs["tvg-name"] ?: "",
                                number = (attrs["tvg-chno"] ?: attrs["channel-number"] ?: "").toIntOrNull() ?: 0,
                                catchupDays = (attrs["catchup-days"] ?: attrs["tvg-rec"] ?: "").toIntOrNull() ?: 0,
                                catchupSource = attrs["catchup-source"] ?: "",
                                duration = pendingDuration,
                                userAgent = ua,
                            )
                        )
                    }
                    pending = null; pendingName = ""; group = ""; ua = ""
                }
            }
        }
    }

    /** The title comma is the first one outside of quotes. */
    private fun findInfoComma(line: String): Int {
        var inQ = false
        for (i in line.indices) {
            val c = line[i]
            if (c == '"') inQ = !inQ else if (c == ',' && !inQ) return i
        }
        return -1
    }

    private fun attrs(s: String): Map<String, String> {
        val m = HashMap<String, String>(8)
        for (r in attrRe.findAll(s)) m[r.groupValues[1].lowercase()] = r.groupValues[2]
        return m
    }
}
