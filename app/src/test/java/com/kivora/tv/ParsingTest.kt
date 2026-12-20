package com.kivora.tv

import com.kivora.tv.data.db.Kind
import com.kivora.tv.data.parse.M3uParser
import com.kivora.tv.data.parse.XmltvParser
import com.kivora.tv.domain.CatchupUrl
import com.kivora.tv.domain.Classifier
import org.junit.Assert.*
import org.junit.Test
import java.io.StringReader

class ParsingTest {
    private val sample = """
        #EXTM3U url-tvg="http://epg.example/guide.xml.gz"
        #EXTINF:-1 tvg-id="TF1.fr" tvg-name="FR| TF1 FHD" tvg-logo="http://l/tf1.png" tvg-chno="1" group-title="FRANCE | TNT" catchup-days="3",FR| TF1 FHD
        http://srv:80/live/u/p/101.m3u8
        #EXTINF:-1 tvg-id="" group-title="Films VOD",Inception (2010)
        http://srv:80/movie/u/p/555.mkv
        #EXTINF:-1 group-title="Séries",Breaking Bad S02E05
        http://srv:80/series/u/p/777.mp4
        #EXTINF:-1 group-title="Sport, Live",Canal+ Sport HD, extra
        http://srv/stream.ts
    """.trimIndent()

    @Test fun m3uParsesAttributesAndCommasInGroups() {
        val out = M3uParser.entries(sample.reader().buffered()).toList()
        assertEquals(4, out.size)
        assertEquals("FRANCE | TNT", out[0].group); assertEquals("TF1.fr", out[0].tvgId); assertEquals(1, out[0].number); assertEquals(3, out[0].catchupDays)
        assertEquals("Sport, Live", out[3].group)
        assertEquals("Canal+ Sport HD, extra", out[3].name)
    }

    @Test fun m3uHeaderEpg() {
        var hdr: List<String> = emptyList()
        M3uParser.entries(sample.reader().buffered(), onHeader = { hdr = it.epgUrls }).toList()
        assertEquals(listOf("http://epg.example/guide.xml.gz"), hdr)
    }

    @Test fun classifiesKinds() {
        assertEquals(Kind.LIVE, Classifier.kindOf("http://s/live/u/p/1.m3u8", "FR", "TF1"))
        assertEquals(Kind.MOVIE, Classifier.kindOf("http://s/movie/u/p/1.mkv", "x", "Inception"))
        assertEquals(Kind.SERIES, Classifier.kindOf("http://s/a/b.mp4", "Séries", "Lost S01E02"))
        assertEquals(Kind.MOVIE, Classifier.kindOf("http://s/a/b.mp4", "Misc", "Heat (1995)"))
        assertEquals(Kind.LIVE, Classifier.kindOf("http://s/a/b.ts", "News", "BFM"))
    }

    @Test fun cleansChannelNames() {
        assertEquals("TF1", Classifier.cleanTitle("FR| TF1 FHD"))
        assertEquals("Canal+ Sport", Classifier.cleanTitle("FR: Canal+ Sport [HEVC] 4K"))
        assertEquals(Classifier.baseName("FR| TF1 HD"), Classifier.baseName("FR| TF1 FHD"))
        assertEquals("FR", Classifier.country("FR| TF1", ""))
        assertEquals(2, Classifier.quality("TF1 FHD"))
        assertEquals(3, Classifier.quality("Movies 4K"))
        assertEquals(0, Classifier.quality("TF1"))
    }

    @Test fun episodesAndYears() {
        val e = Classifier.episodeInfo("Breaking Bad S02E05")!!
        assertEquals(Triple("Breaking Bad", 2, 5), Triple(e.series, e.season, e.episode))
        assertEquals(1, Classifier.episodeInfo("Dark 1x03")!!.season)
        assertEquals(2010, Classifier.year("Inception (2010)"))
        assertEquals("Inception", Classifier.titleWithoutYear("Inception (2010)"))
        assertNull(Classifier.episodeInfo("Heat (1995)"))
    }

    @Test fun searchQuery() {
        assertEquals("amelie* poulain*", Classifier.ftsQuery("Amélie Poulain"))
        assertNull(Classifier.ftsQuery("  "))
    }

    @Test fun xmltvTime() {
        val a = XmltvParser.parseTime("20240131203000 +0100"); val b = XmltvParser.parseTime("20240131193000 +0000")
        assertEquals(a, b); assertTrue(a > 0)
    }

    @Test fun catchupTemplates() {
        val u = CatchupUrl.build("http://s/timeshift/u/p/{duration}/{Y}-{m}-{d}:{H}-{M}/9.ts", "x", 1706732400000L, 1706736000000L, 0)
        assertTrue(u.startsWith("http://s/timeshift/u/p/60/2024-01-31:"))
    }
}
