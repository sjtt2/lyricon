package io.github.proify.lyricon.xposed.systemui.lyric.media

import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BridgeLyricParserTest {
    private fun payload(vararg fields: Pair<String, String>) = buildJsonObject {
        fields.forEach { (key, value) -> put(key, value) }
    }.toString()

    private fun parse(raw: String, duration: Long = 20_000) =
        BridgeLyricParser.parse(raw, null, null, null, duration)

    @Test fun preservesAbsoluteStartsGapsVisualEndAndTranslation() {
        val raw = payload(
            "songId" to "id7", "songName" to "示例", "artist" to "A", "trackKey" to "id7|示例|a|20",
            "lyric" to "[00:10.000]Hello 世界\n[00:15]晚安",
            "rawLyric" to "[00:10.000]<00:10.250>Hello <00:11>世<00:11.450>界<00:12>",
            "translationLyric" to "[00:15]Good night\n[00:10]你好，世界",
        )
        val song = BridgeLyricParser.parse(raw, "id7", "示例", "A", 20_000)!!
        assertEquals("id7", song.id)
        assertEquals("示例", song.name)
        assertEquals("A", song.artist)
        val (first, second) = song.lyrics!!
        assertEquals(10_000L, first.begin)
        assertEquals(15_000L, first.end)
        assertEquals("Hello 世界", first.text)
        assertEquals("你好，世界", first.translation)
        val words = first.words!!
        assertEquals(listOf("Hello ", "世", "界"), words.map { it.text })
        assertEquals(listOf(10_250L, 11_000L, 11_450L), words.map { it.begin })
        assertEquals(listOf(11_000L, 11_450L, 12_000L), words.map { it.end })
        assertEquals(listOf(750L, 450L, 550L), words.map { it.duration })
        assertNull(second.words)
        assertEquals("Good night", second.translation)
        assertEquals(20_000L, second.end)
    }

    @Test fun rawOnlyWithoutEndUsesNextRowThenDurationOrShortUnknownTail() {
        val raw = payload("rawLyric" to "[00:01]<00:01>一<00:02>二\n<0:03.5><0:03.5>三<0:09:25>四")
        val known = parse(raw)!!.lyrics!!
        assertEquals(3_500L, known.first().words!!.last().end)
        assertEquals(9_250L, known.last().words!!.last().begin)
        assertEquals(20_000L, known.last().words!!.last().end)
        val unknown = parse(raw, -1)!!.lyrics!!.last()
        assertTrue(unknown.end in 9_251L..14_250L)
        assertEquals(unknown.end, unknown.words!!.last().end)
    }

    @Test fun expandsRepeatedRowsInOrderButNeverCopiesAbsoluteWordTimesToReprise() {
        val raw = payload(
            "rawLyric" to "[00:08]bridge\r\n[00:02][00:12]<00:02>你<00:03>好<00:04>\n[00:02]duplicate",
            "transLrc" to "[00:02][00:12]hello\n[00:02]not another line\n[00:07.990]not a match",
        )
        val lines = parse(raw)!!.lyrics!!
        assertEquals(listOf(2_000L, 8_000L, 12_000L), lines.map { it.begin })
        assertEquals(listOf("你好", "bridge", "你好"), lines.map { it.text })
        assertEquals(listOf("hello", null, "hello"), lines.map { it.translation })
        assertEquals(4_000L, lines.first().words!!.last().end)
        assertNull(lines.last().words)
    }

    @Test fun preRollAliasDoesNotLoseTheRealOpeningOrDuplicateAPartialLane() {
        val lines = parse(payload(
            "lyric" to "[00:00]开场\n[00:08]逐行",
            "rawLyric" to "[00:02]<00:02.2>开<00:03>场<00:04>\n[00:06]补充",
            "translationLyric" to "[00:02]intro",
        ))!!.lyrics!!
        assertEquals(listOf(2_000L, 6_000L, 8_000L), lines.map { it.begin })
        assertEquals(listOf("开场", "补充", "逐行"), lines.map { it.text })
        assertEquals(2_200L, lines.first().words!!.first().begin)
        assertEquals("intro", lines.first().translation)
    }

    @Test fun lineTimingAndRedundantMarkersDoNotBecomeKaraoke() {
        val raw = payload("rawLyric" to "[0:00]plain\n[0:01]<0:01>still plain\n[0:02]末句<0:04>")
        val lines = parse(raw, 0)!!.lyrics!!
        assertEquals(listOf("plain", "still plain", "末句"), lines.map { it.text })
        assertTrue(lines.all { it.words == null })
        assertEquals(4_000L, lines.last().end)
    }

    @Test fun canonicalTranslationWinsButInvalidCanonicalCanFallBackToAnyContractAlias() {
        val fields = arrayOf("lyric" to "[0:01]song")
        for (alias in listOf("translatedLyric", "translateLyric", "transLyric", "lyricTranslation", "translationLrc", "transLrc", "translation")) {
            fun translation(canonical: String) = parse(payload(*fields, "translationLyric" to canonical, alias to "[0:01]old"))!!
                .lyrics!!.single().translation
            assertEquals("old", translation("not timed"))
            assertEquals("new", translation("[0:01]new"))
        }
    }

    @Test fun staleIdTitleArtistOrStructuredTrackKeyIsRejected() {
        fun read(vararg hints: Pair<String, String>) = BridgeLyricParser.parse(
            payload("lyric" to "[0:01]text", *hints), "42", "Song", "Artist", 20_500,
        )
        assertNull(read("songId" to "41", "songName" to "Song"))
        assertNull(read("songName" to "Other", "artist" to "Artist"))
        assertNull(read("artist" to "Cover artist"))
        for (key in listOf("41|song|artist|20", "42|other|artist|20", "42|song|other|20", "42|song|artist|140")) {
            assertNull(key, read("trackKey" to key))
        }
        assertEquals("Song", read("songId" to "42", "trackKey" to "42|song|artist|20")!!.name)
        assertEquals("42", read("trackKey" to "opaque-provider-key")!!.id)
        val fromPayload = parse(payload("songId" to "7", "songName" to "A", "artist" to "B", "lyric" to "[0:00]text"))!!
        assertEquals(listOf("7", "A", "B"), listOf(fromPayload.id, fromPayload.name, fromPayload.artist))
    }

    @Test fun universalGenerationMarkerIsNotAHostIdAndAnOfficialBannerIsNotASungRow() {
        val raw = buildJsonObject {
            put("songId", "universal-37"); put("sessionGeneration", 37)
            put("provider", "io.github.andrealtb.coloroslyrics.provider.universal"); put("source", "universal/qq")
            put("songName", "Home"); put("artist", "Singer"); put("noLyric", false)
            put("lyric", "[0:00]Home - Singer"); put("rawLyric", "[0:00]<0:00>going <0:01>home<0:02>\n[0:03]again")
        }.toString()
        val song = BridgeLyricParser.parse(raw, "8127", "Home", "Singer", 20_000)!!
        assertEquals("8127", song.id)
        assertEquals(listOf("going home", "again"), song.lyrics!!.map { it.text })
        assertEquals(2, song.lyrics!!.first().words!!.size)
        assertNull(BridgeLyricParser.parse(raw, "8128", "Away", "Singer", 20_000))
        assertNull(BridgeLyricParser.parse(raw, "8128", "Home", "Cover", 20_000))
    }

    @Test fun providerCoreMissingKeyComponentsDoNotVetoLateHostMetadata() {
        val raw = payload("trackKey" to "noid|notitle|noartist|0", "lyric" to "[0:01]text")
        val song = BridgeLyricParser.parse(raw, "42", "Title", "Artist", 20_000)!!
        assertEquals(listOf("42", "Title", "Artist"), listOf(song.id, song.name, song.artist))
        assertNull(parse(raw)!!.id)
    }

    @Test fun mediaUriAndCatalogIdsMayUseDifferentNamespaces() {
        fun read(id: String, artist: String?) = BridgeLyricParser.parse(
            payload("songId" to id, "songName" to "Song", "artist" to "Artist", "lyric" to "[0:01]text"),
            "spotify:track:AbC", "Song", artist, 20_000,
        )
        assertNotNull(read("AbC", null)) // Same case-sensitive Spotify ID, no artist needed.
        assertNotNull(read("catalog:817", "artist")) // Independent matching title and artist.
        assertNull(read("catalog:817", null))
        assertNull(read("spotify:track:other", "Artist"))
        assertNull(read("AbC", "Other artist"))
    }

    @Test fun malformedOrOutOfTrackTimestampsDoNotEnterTheModel() {
        for (bad in listOf("[00:60]", "[-1:01]", "[00:00.1234]", "[0000:01]", "[00:01>", "<00:01]", "[00:20]")) {
            assertNull(bad, parse(payload("lyric" to "${bad}text")))
        }
        val lanes = payload(
            "lyric" to "[00:01]ab\n[00:03]cd\n[00:05]ef\n[00:07]gh",
            "rawLyric" to "[00:01]<00:02>a<00:01>b\n[00:03]<00:03>c<00:78>d\n" +
                "[00:05]<00:05>e<00:08>f\n[00:07]<00:07>x<00:08>y",
        )
        val lines = parse(lanes)!!.lyrics!!
        assertEquals(listOf("ab", "cd", "ef", "gh"), lines.map { it.text })
        assertTrue(lines.all { it.words == null })
    }

    @Test fun eventSlotsNoLyricAndNonTimelinesAreRejected() {
        val slots = "[00:00.000]previous\n[00:01.000]current\n[00:02.000]next"
        assertNull(parse(payload("lyric" to slots, "displayMode" to "sentence-window-v1", "currentLine" to "1")))
        // No package or slot-spacing heuristic: a song really can have lyrics one second apart.
        assertEquals(3, parse(payload("lyric" to slots))!!.lyrics!!.size)
        for (raw in listOf("", "{bad}", "[]", "null", "{}", """{"lyric":"[00:01]x","noLyric":true}""",
            payload("lyric" to "untimed"), payload("lyric" to "[00:01]   "), payload("lyric" to "[00:01]" + 0x200B.toChar()),
            payload("translationLyric" to "[00:01]only translation"), payload("ttml" to "<tt><p>TTML only</p></tt>"))) {
            assertNull(raw, parse(raw))
        }
    }

    @Test fun workLimitsRejectOversizedTreesLinesAndTimestampExpansion() {
        assertNull(parse(payload("lyric" to "[0:00]ok", "unknown" to "x".repeat(300_000))))
        assertNull(parse("""{"lyric":"[0:00]ok","x":${"[".repeat(200)}0${"]".repeat(200)}}"""))
        assertNull(parse(payload("lyric" to "[0:00]" + "x".repeat(5_000))))
        assertNull(parse(payload("lyric" to "[0:00]small\n".repeat(2_500))))
        assertNull(parse(payload("lyric" to "[0:00]".repeat(200) + "x".repeat(2_000))))
        // Quoted punctuation is content, not tree depth or element count.
        val text = "\"\\[,".repeat(300)
        assertNotNull(parse(payload("lyric" to "[00:00]$text")))
    }
}
