package io.github.proify.lyricon.xposed.systemui.lyric.media

import io.github.proify.lyricon.lyric.model.LyricWord
import io.github.proify.lyricon.lyric.model.RichLyricLine
import io.github.proify.lyricon.lyric.model.Song
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/** Stateless adapter for one MediaMetadata snapshot. TTML and event-driven rows are not timelines here. */
internal object BridgeLyricParser {
    private const val MAX_PAYLOAD_CHARS = 256 * 1024
    private const val MAX_LINES_PER_LANE = 2_048
    private const val MAX_LINE_CHARS = 4_096
    private const val MAX_TAGS = 16_384
    private const val UNKNOWN_TAIL_MS = 4_000L
    private val translationKeys = listOf(
        "translationLyric", "translatedLyric", "translateLyric", "transLyric",
        "lyricTranslation", "translationLrc", "transLrc", "translation",
    )
    private val tagPrefix = Regex("""[\[<][+-]?[0-9]+:""")
    private val timestamp = Regex("""[\[<]([0-9]{1,3}):([0-5][0-9])(?:[.:]([0-9]{1,3}))?[\]>]""")

    fun parse(raw: String, mediaId: String?, title: String?, artist: String?, duration: Long): Song? {
        if (raw.length !in 2..MAX_PAYLOAD_CHARS || !boundedJson(raw)) return null
        return try {
            val json = Json.parseToJsonElement(raw) as? JsonObject ?: return null
            if (json.string("displayMode") == "sentence-window-v1") return null
            if ("noLyric" in json) {
                val flag = (json["noLyric"] as? JsonPrimitive)?.content
                if (flag != "0" && !flag.equals("false", ignoreCase = true)) return null
            }
            val song = identify(json, mediaId, title, artist, duration) ?: return null
            val budget = Budget()
            val display = readLane(json.string("lyric"), song.duration, budget)
            val rawRows = readLane(json.string("rawLyric"), song.duration, budget)
            val primary = combineLanes(song, display, rawRows)
            if (primary.isEmpty()) return null
            val translations = translationKeys.asSequence().mapNotNull { json.string(it) }
                .map { readLane(it, song.duration, budget) }.firstOrNull { it.isNotEmpty() }

            val starts = primary.keys.sorted()
            song.lyrics = starts.mapIndexed { index, start ->
                val row = primary.getValue(start)
                val end = starts.getOrNull(index + 1) ?: song.duration.takeIf { it > start }
                    ?: row.tail ?: ((row.parts.lastOrNull()?.begin ?: start) + UNKNOWN_TAIL_MS)
                RichLyricLine(
                    begin = start, end = end, text = row.text, words = row.wordsEndingBy(end),
                    translation = translations?.get(start)?.text,
                )
            }
            song
        } catch (_: IllegalArgumentException) {
            // Invalid JSON or exhausted work budget; never log metadata/lyric text from SystemUI.
            null
        }
    }

    private fun JsonObject.string(key: String): String? =
        (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content

    private fun String?.identity(): String? = this?.trim()?.takeIf { it.isNotEmpty() }

    private fun conflicts(a: String?, b: String?): Boolean = a != null && b != null && !a.equals(b, ignoreCase = true)

    private fun conflictingIds(a: String?, b: String?, namesMatch: Boolean): Boolean {
        if (a == null || b == null || a == b) return false
        if (a.removePrefix("spotify:track:") == b.removePrefix("spotify:track:")) return false
        // Players may use a URI in the session and an unrelated catalog key in lyricInfo.
        // Corroborate with BOTH title and artist; never ignore a conflict in the same namespace.
        return !namesMatch || a.substringBefore(':', "") == b.substringBefore(':', "")
    }

    private fun identify(json: JsonObject, mediaId: String?, title: String?, artist: String?, duration: Long): Song? {
        val id = mediaId.identity()
        val name = title.identity()
        val singer = artist.identity()
        val payloadId = (json["songId"] as? JsonPrimitive)?.contentOrNull.identity()
        val payloadName = json.string("songName").identity()
        val payloadArtist = json.string("artist").identity()
        if (conflicts(name, payloadName) || conflicts(singer, payloadArtist)) return null

        // Only the documented id|title|artist|durationSeconds shape is comparable. An opaque
        // provider key is not a MediaSession ID; generation is meaningful only across snapshots.
        val key = json.string("trackKey")?.split('|', limit = 5)?.takeIf {
            it.size == 4 && (it[3].toLongOrNull() ?: -1L) >= 0
        }
        val keyId = key?.get(0).identity()?.takeUnless { it == "noid" }
        val keyName = key?.get(1).identity()?.takeUnless { it == "notitle" }
        val keyArtist = key?.get(2).identity()?.takeUnless { it == "noartist" }
        val seconds = key?.get(3)?.toLong() ?: 0
        if (conflicts(name ?: payloadName, keyName) || conflicts(singer ?: payloadArtist, keyArtist) ||
            (duration > 0 && seconds > 0 && kotlin.math.abs(seconds - duration / 1_000) > 1)
        ) return null
        val namesMatch = name != null && singer != null && name.equals(payloadName ?: keyName, true) &&
            singer.equals(payloadArtist ?: keyArtist, true)
        // Universal writes a per-generation marker, not the host's media ID. It is neither a
        // conflict nor proof of identity: bind this shape only to corroborated metadata.
        val generationMarker = json.string("provider") == "io.github.andrealtb.coloroslyrics.provider.universal" &&
            payloadId?.startsWith("universal-") == true && payloadId.substringAfter('-').toLongOrNull() != null
        if (generationMarker && !namesMatch) return null
        val stableId = payloadId.takeUnless { generationMarker }
        if (conflictingIds(id, stableId, namesMatch) || conflictingIds(id ?: stableId, keyId, namesMatch)) return null
        return Song(
            id = id ?: stableId ?: keyId, name = name ?: payloadName ?: keyName,
            artist = singer ?: payloadArtist ?: keyArtist, duration = duration.coerceAtLeast(0),
        )
    }

    // Bound tree allocation (including unknown fields) before giving the input to the JSON parser.
    // Structural characters inside escaped lyric/TTML strings do not count.
    private fun boundedJson(raw: String): Boolean {
        var depth = 0
        var separators = 0
        var quoted = false
        var escaped = false
        for (c in raw) {
            if (quoted) {
                if (escaped) escaped = false else when (c) {
                    '\\' -> escaped = true
                    '"' -> quoted = false
                }
            } else when (c) {
                '"' -> quoted = true
                '[', '{' -> if (++depth > 16) return false
                ']', '}' -> if (--depth < 0) return false
                ',' -> if (++separators > 256) return false
            }
        }
        return depth == 0 && !quoted
    }

    private class Budget(var tagsLeft: Int = MAX_TAGS, var expandedCharsLeft: Int = MAX_PAYLOAD_CHARS)
    private data class Tag(val from: Int, val after: Int, val ms: Long)
    private data class Part(val begin: Long, val text: String)
    private data class Row(val text: String, val parts: List<Part> = emptyList(), val tail: Long? = null) {
        fun wordsEndingBy(end: Long): List<LyricWord>? {
            if (parts.isEmpty() || parts.last().begin >= end || (tail != null && tail > end)) return null
            return parts.mapIndexed { index, part ->
                LyricWord(begin = part.begin, end = parts.getOrNull(index + 1)?.begin ?: tail ?: end, text = part.text)
            }
        }
    }

    private fun Song.isOpeningBanner(text: String): Boolean {
        val title = name ?: return false
        if (text.equals(title, true)) return true
        val performer = artist ?: return false
        val pair = text.split(" - ", " – ", " — ", limit = 2)
        return pair.size == 2 && ((pair[0].equals(title, true) && pair[1].equals(performer, true)) ||
            (pair[1].equals(title, true) && pair[0].equals(performer, true)))
    }

    private fun combineLanes(song: Song, display: Map<Long, Row>, raw: Map<Long, Row>): Map<Long, Row> {
        if (raw.isEmpty()) return display
        if (display.isEmpty()) return raw
        val merged = raw.toMutableMap()
        val first = raw.keys.min()
        // Official LRC can move just the opening row to zero for pre-roll. Use the actual
        // onset from raw, not a second copy of the same line or a word stretched back to zero.
        val preRoll = first > 0 && first !in display && display[0L]?.text?.trim() == raw.getValue(first).text.trim() &&
            display.keys.none { it > 0 && it < first }
        for ((time, plain) in display) {
            if (time == 0L && preRoll) continue
            val timed = raw[time]
            if (time <= first && song.isOpeningBanner(plain.text) && timed?.text != plain.text) continue
            // A timestamp alone cannot authorize sweeping different text at the same position.
            if (timed == null || (timed.parts.isEmpty() && timed.tail == null) || timed.text.trim() != plain.text.trim()) {
                merged[time] = plain
            }
        }
        require(merged.size <= MAX_LINES_PER_LANE)
        return merged
    }

    private fun readLane(value: String?, duration: Long, budget: Budget): Map<Long, Row> {
        if (value.isNullOrEmpty()) return emptyMap()
        val rows = mutableMapOf<Long, Row>()
        for ((n, source) in value.lineSequence().withIndex()) {
            require(n < MAX_LINES_PER_LANE && source.length <= MAX_LINE_CHARS)
            val line = source.trimStart { it.isWhitespace() || it.code == 0xFEFF }
            if (!line.startsWith('[') && !line.startsWith('<')) continue
            val tags = tags(line, budget) ?: continue
            var headers = 1
            while (headers < tags.size && line[tags[headers].from] == '[' &&
                line.substring(tags[headers - 1].after, tags[headers].from).isBlank()) headers++
            val row = decodeRow(line, tags, headers) ?: continue
            budget.expandedCharsLeft -= row.text.length * headers
            require(budget.expandedCharsLeft >= 0)
            for (i in 0 until headers) {
                val start = tags[i].ms
                if (duration > 0 && start >= duration) continue
                // Repeated leading [time] tags reuse the text, never the first rendition's absolute words.
                val candidate = if (i == 0) row else Row(row.text)
                val old = rows[start]
                if (old == null || (old.parts.isEmpty() && candidate.parts.isNotEmpty() && old.text == candidate.text)) {
                    rows[start] = candidate
                    require(rows.size <= MAX_LINES_PER_LANE)
                }
            }
        }
        return rows
    }

    private fun tags(line: String, budget: Budget): List<Tag>? {
        val tags = ArrayList<Tag>()
        for (prefix in tagPrefix.findAll(line)) {
            val from = prefix.range.first
            if (tags.isEmpty() && from != 0) return null
            require(--budget.tagsLeft >= 0)
            val match = timestamp.matchAt(line, from) ?: return null
            if ((line[from] == '[') != (line[match.range.last] == ']')) return null
            val (minutes, seconds, fraction) = match.destructured
            val ms = minutes.toLong() * 60_000 + seconds.toLong() * 1_000 + fraction.padEnd(3, '0').toLong()
            tags.add(Tag(from, match.range.last + 1, ms))
        }
        return tags.takeIf { it.isNotEmpty() }
    }

    private fun decodeRow(line: String, tags: List<Tag>, headers: Int): Row? {
        val prefix = line.substring(tags[headers - 1].after, tags.getOrNull(headers)?.from ?: line.length)
        if (headers == tags.size) return Row(prefix.trim()).takeIf { prefix.hasVisibleText() }
        val parts = ArrayList<Part>()
        val start = tags.first().ms
        if (prefix.isNotBlank()) parts.add(Part(start, prefix))
        var tail: Long? = null
        for (i in headers until tags.size) {
            val tag = tags[i]
            if (line[tag.from] != '<' || tag.ms < start || (parts.isNotEmpty() && tag.ms <= parts.last().begin)) return null
            val text = line.substring(tag.after, tags.getOrNull(i + 1)?.from ?: line.length)
            if (i == tags.lastIndex && text.isBlank()) tail = tag.ms
            else if (text.isEmpty()) return null
            else parts.add(Part(tag.ms, text))
        }
        val text = parts.joinToString("") { it.text }
        if (!text.hasVisibleText()) return null
        // A trailing marker or a redundant copy of the line start does not itself imply karaoke.
        val hasWordStart = parts.size > 1 || (prefix.isBlank() && (tail != null || parts[0].begin > start))
        return Row(text, if (hasWordStart) parts else emptyList(), tail)
    }

    // Some native display lanes insert a zero-width spacer as the last row.
    private fun String.hasVisibleText(): Boolean = any { !it.isWhitespace() && it.code != 0x200B && it.code != 0xFEFF }
}
