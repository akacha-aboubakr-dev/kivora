package com.kivora.tv.data.parse

import android.util.Xml
import org.xmlpull.v1.XmlPullParser
import java.io.InputStream
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

data class XmltvChannel(val id: String, val names: List<String>)
data class XmltvProgram(val channel: String, val start: Long, val end: Long, val title: String, val desc: String, val category: String, val icon: String)

/** Streaming XMLTV parser (single pass, constant memory). */
object XmltvParser {
    sealed interface Item
    data class Ch(val channel: XmltvChannel) : Item
    data class Pr(val program: XmltvProgram) : Item

    fun items(input: InputStream): Sequence<Item> = sequence {
        val p = Xml.newPullParser()
        p.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
        p.setInput(input, null)
        var ev = p.eventType
        while (ev != XmlPullParser.END_DOCUMENT) {
            if (ev == XmlPullParser.START_TAG) {
                when (p.name) {
                    "channel" -> readChannel(p)?.let { yield(Ch(it)) }
                    "programme" -> readProgram(p)?.let { yield(Pr(it)) }
                }
            }
            ev = p.next()
        }
    }

    private fun readChannel(p: XmlPullParser): XmltvChannel? {
        val id = p.getAttributeValue(null, "id") ?: return null
        val names = ArrayList<String>(2)
        while (true) {
            val ev = p.next()
            if (ev == XmlPullParser.END_TAG && p.name == "channel") break
            if (ev == XmlPullParser.END_DOCUMENT) break
            if (ev == XmlPullParser.START_TAG && p.name == "display-name") names += safeText(p)
        }
        return XmltvChannel(id, names)
    }

    private fun readProgram(p: XmlPullParser): XmltvProgram? {
        val ch = p.getAttributeValue(null, "channel") ?: return null
        val s = parseTime(p.getAttributeValue(null, "start") ?: return null)
        val e = parseTime(p.getAttributeValue(null, "stop") ?: "") .let { if (it == 0L) s + 30 * 60_000 else it }
        var title = ""; var desc = ""; var cat = ""; var icon = ""
        while (true) {
            val ev = p.next()
            if (ev == XmlPullParser.END_TAG && p.name == "programme") break
            if (ev == XmlPullParser.END_DOCUMENT) break
            if (ev == XmlPullParser.START_TAG) when (p.name) {
                "title" -> if (title.isEmpty()) title = safeText(p) else safeText(p)
                "desc" -> if (desc.isEmpty()) desc = safeText(p) else safeText(p)
                "category" -> if (cat.isEmpty()) cat = safeText(p) else safeText(p)
                "icon" -> icon = p.getAttributeValue(null, "src") ?: ""
            }
        }
        if (s == 0L) return null
        return XmltvProgram(ch, s, e, title, desc, cat, icon)
    }

    private fun safeText(p: XmlPullParser): String = try { p.nextText().trim() } catch (_: Exception) { "" }

    /** Parses "20240131203000 +0100" (offset optional → UTC). */
    fun parseTime(raw: String): Long {
        val s = raw.trim()
        if (s.length < 12) return 0
        return try {
            val base = s.substring(0, minOf(14, s.length)).padEnd(14, '0')
            val tz = s.substring(minOf(14, s.length)).trim()
            val fmt = SimpleDateFormat("yyyyMMddHHmmss", Locale.US)
            fmt.timeZone = TimeZone.getTimeZone(if (tz.isEmpty()) "UTC" else "GMT" + tz.let { if (it.length == 5) it.substring(0, 3) + ":" + it.substring(3) else it })
            fmt.parse(base)?.time ?: 0
        } catch (_: Exception) { 0 }
    }
}
