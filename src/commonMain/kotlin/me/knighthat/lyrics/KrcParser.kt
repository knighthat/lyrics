/*
 * Copyright (C) 2026 KnightHat
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package me.knighthat.lyrics

import kotlin.io.encoding.Base64
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds

/** A line's start and duration in milliseconds, `[12000,3500]`, followed by its words. */
private val LINE = Regex("""^\[(\d{1,9}),(\d{1,9})\](.*)$""")

/** A word's start, counted from its line's, and duration, `<400,350,0>`. */
private val WORD_TIME = Regex("""<(\d{1,9}),(\d{1,9}),-?\d+>""")

/** Tells KRC from LRC, whose times are written with a colon. */
private val KRC_LINE = Regex("""(^|\n)\[\d+,\d+\]""")

/** The tags naming the song and its artists, `[ti:…]` and `[ar:…]`. */
private val NAME_TAG = Regex("""^\[(ti|ar):(.*)\]$""")

/** A line naming who made the song, like `Lyrics by：…` or `作词：…`. */
private val CREDIT = Regex(
    """^(?:(?:lyrics|lyricist|composed|composer|produced|producer|arranged|arranger|written|""" +
            """mixed|mastered|recorded)(?: by)?|""" +
            """(?:作?[词詞]|作?曲|[编編]曲|制作人?|製作人?|[监監]制|混音|母[带帶]|[录錄]音|和[声聲]|合[声聲]|""" +
            """吉他|[贝貝]斯|鼓|弦[乐樂]|[统統]筹|企划|出品人?|[发發]行|OP|SP)(?:\s*[/、&]\s*[^：:/、&]{1,6})*)""" +
            """\s*[：:]""",
    RegexOption.IGNORE_CASE,
)

private val BRACKETED = Regex("""\([^)]*\)|（[^）]*）""")

/** KuGou writes some characters as HTML entities, `&amp;` last so it isn't read twice. */
private val ENTITIES = listOf(
    "&apos;" to "'", "&#39;" to "'", "&quot;" to "\"", "&lt;" to "<", "&gt;" to ">", "&amp;" to "&",
)

/** The key KuGou scrambles its KRC files with, repeated over the whole file. */
private val KEY = intArrayOf(64, 71, 97, 119, 94, 50, 116, 71, 81, 54, 49, 45, 206, 210, 110, 105)

private const val MAGIC = "krc1"

internal fun isKrc(text: String): Boolean = KRC_LINE.containsMatchIn(text)

/**
 * The text of a KRC file as KuGou sends it: Base64 of `krc1` and then the zlib compressed text,
 * XORed with a fixed key.
 *
 * @throws IllegalArgumentException when it isn't a KRC file or is damaged
 */
internal fun decodeKrc(content: String): String {
    val file = Base64.decode(content)
    require(file.size > MAGIC.length && file.decodeToString(0, MAGIC.length) == MAGIC) {
        "Not a KRC file"
    }
    val compressed = ByteArray(file.size - MAGIC.length) { i ->
        (file[i + MAGIC.length].toInt() xor KEY[i % KEY.size]).toByte()
    }
    return inflateZlib(compressed).decodeToString().removePrefix("\uFEFF")
}

/**
 * Reads the text of a KRC file, timed per word:
 *
 * ```
 * [12000,2600]<0,400,0>Is <400,400,0>this <800,1800,0>real?
 * ```
 *
 * Tags like `[ar:…]` are skipped, and so are the translations in `[language:…]`. The lines KuGou
 * starts with, naming the song and who made it, are left out.
 *
 * @return `null` when no line is timed
 */
internal fun parseKrc(text: String): SyncedLyrics? {
    var offset = Duration.ZERO
    val lines = mutableListOf<LyricsLine>()
    val names = mutableMapOf<String, String>()

    for (raw in text.lineSequence()) {
        OFFSET.find(raw)?.let {
            offset = it.groupValues[1].toInt().milliseconds
            continue
        }

        NAME_TAG.find(raw.trim())?.let {
            val (tag, value) = it.destructured
            names[tag] = value.replace(BRACKETED, "").decoded().trim()
        }

        val match = LINE.find(raw.trim()) ?: continue
        val (startMillis, durationMillis, rest) = match.destructured
        val start = startMillis.toInt().milliseconds
        val words = words(rest, start)
        lines += LyricsLine(
            start = start,
            end = start + durationMillis.toInt().milliseconds,
            text = if (words.isEmpty()) rest.decoded().trim() else words.joinToString("") { it.text },
            words = words,
        )
    }
    if (lines.isEmpty()) return null

    val sung = lines.withoutCredits(names["ti"], names["ar"])
    val shifted = if (offset == Duration.ZERO) sung else sung.map { it.shiftedBy(-offset) }
    return SyncedLyrics(shifted.withEnds())
}

/**
 * Without the lines before the singing that name the song and who made it. Only those at the
 * start are looked at, and a song with nothing else keeps them.
 */
private fun List<LyricsLine>.withoutCredits(title: String?, artist: String?): List<LyricsLine> {
    fun String.has(name: String?) = !name.isNullOrBlank() && contains(name, ignoreCase = true)

    var credits = 0
    // "Title - Artist" has the title, and the artist or a credit after it, unlike a sung line with a
    // dash. KuGou may write the artist differently there than in the tag
    firstOrNull()?.text?.let {
        val credited = getOrNull(1)?.let { next -> CREDIT.containsMatchIn(next.text) } == true
        if (" - " in it && it.has(title) && (credited || it.has(artist?.substringBefore('、'))))
            credits = 1
    }
    while (credits < size && CREDIT.containsMatchIn(this[credits].text)) credits++

    return if (credits == size) this else drop(credits)
}

private fun String.decoded(): String =
    if ('&' !in this) this
    else ENTITIES.fold(this) { text, (entity, character) -> text.replace(entity, character) }

/** @return empty when the line has no word times */
private fun words(rest: String, lineStart: Duration): List<LyricsWord> {
    val tags = WORD_TIME.findAll(rest).toList()
    val words = mutableListOf<LyricsWord>()

    tags.forEachIndexed { i, tag ->
        val text = rest
            .substring(tag.range.last + 1, tags.getOrNull(i + 1)?.range?.first ?: rest.length)
            .decoded()
        if (text.isBlank()) {
            // A space timed on its own stays with the word before it
            words.lastOrNull()?.let { words[words.lastIndex] = it.copy(text = it.text + text) }
            return@forEachIndexed
        }
        val start = lineStart + tag.groupValues[1].toInt().milliseconds
        words += LyricsWord(start, start + tag.groupValues[2].toInt().milliseconds, text)
    }

    // So the words join back into the line's text
    if (words.isNotEmpty()) {
        words[0] = words[0].copy(text = words[0].text.trimStart())
        words[words.lastIndex] = words.last().copy(text = words.last().text.trimEnd())
    }
    return words
}
