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

import me.knighthat.kreate.common.LyricsSync
import kotlin.time.Duration

private const val TTM = "http://www.w3.org/ns/ttml#metadata"
private const val ITUNES = "http://music.apple.com/lyric-ttml-internal"

private val SPACES = Regex("""\s+""")
private val TIMING = Regex("""itunes:timing="(\w+)"""")

/** From the `itunes:timing` of the TTML, timed per line when it doesn't say. */
internal fun ttmlSync(ttml: String): LyricsSync =
    when (TIMING.find(ttml)?.groupValues?.get(1)?.lowercase()) {
        "word" -> LyricsSync.WORD
        "none" -> LyricsSync.NONE
        else -> LyricsSync.LINE
    }

/**
 * Reads TTML like Apple Music's: a `<p begin end>` per line, a `<span begin end>` per word or
 * syllable, with the spaces between words as text between the spans, and backing vocals in a
 * `<span ttm:role="x-bg">` of the line. `itunes:timing` on `<tt>` says how it is timed: `Word`,
 * `Line` (the lines hold their text) or `None`.
 *
 * Backing vocals become lines of their own, placed by the time they start like the others.
 *
 * @return `null` when it has no line
 */
internal fun parseTtml(text: String): LyricsContent? {
    val handler = TtmlHandler()
    readXml(text, handler)
    if (handler.lines.isEmpty()) return null

    return if (handler.timing.equals("none", ignoreCase = true))
        PlainLyrics(handler.lines.filterNot { it.background }.joinToString("\n") { it.text })
    else
        SyncedLyrics(handler.lines.withEnds())
}

private class TtmlHandler : XmlHandler {

    /** What a `<span>` is: a timed word, a group of backing vocals or neither. */
    private class Span(val timed: Boolean, val background: Boolean)

    /** Words of a line or of its backing vocals, and the text it has besides them. */
    private class Part {
        val words = mutableListOf<MutableWord>()
        val text = StringBuilder()
    }

    private class MutableWord(val start: Duration, val end: Duration?) {
        val text = StringBuilder()
    }

    val lines = mutableListOf<LyricsLine>()
    var timing: String? = null

    private var lineStart: Duration? = null
    private var lineEnd: Duration? = null
    private var main: Part? = null
    private var background: Part? = null
    private val spans = ArrayDeque<Span>()
    private var word: MutableWord? = null

    override fun start(name: String, attributes: XmlAttributes) {
        when (name) {
            "tt" -> timing = attributes.value(ITUNES, "timing")
            "p" -> {
                lineStart = attributes.value("begin")?.let(::parseClock)
                lineEnd = attributes.value("end")?.let(::parseClock)
                main = Part()
                background = null
            }

            "span" -> {
                if (main == null) return
                val inBackground = spans.lastOrNull()?.background == true ||
                        attributes.value(TTM, "role") == "x-bg"
                val start = attributes.value("begin")?.let(::parseClock)
                spans.addLast(Span(start != null, inBackground))
                if (start != null) {
                    val part =
                        if (inBackground) background ?: Part().also { background = it } else main!!
                    word = MutableWord(start, attributes.value("end")?.let(::parseClock))
                        .also { part.words += it }
                }
            }
        }
    }

    override fun text(text: String) {
        val line = main ?: return
        word?.let {
            it.text.append(text)
            return
        }

        val part = if (spans.lastOrNull()?.background == true) background ?: line else line
        // The space between two words belongs to the first, text outside words is a line's own
        if (text.isBlank() && part.words.isNotEmpty())
            part.words.last().text.append(' ')
        else
            part.text.append(text)
    }

    override fun end(name: String) {
        when (name) {
            "span" -> if (main != null && spans.removeLastOrNull()?.timed == true) word = null
            "p" -> {
                main?.toLine(lineStart, lineEnd, background = false)?.let { lines += it }
                background?.toLine(null, null, background = true)?.let { lines += it }
                main = null
                background = null
                spans.clear()
                word = null
            }
        }
    }

    private fun Part.toLine(start: Duration?, end: Duration?, background: Boolean): LyricsLine? {
        val timed = words.mapIndexedNotNull { i, word ->
            var spoken = word.text.toString().replace(SPACES, " ")
            if (i == 0) spoken = spoken.trimStart()
            spoken.takeIf { it.isNotEmpty() }?.let { LyricsWord(word.start, word.end, it) }
        }
        val lineText = if (timed.isEmpty())
            text.toString().replace(SPACES, " ").trim()
        else
            timed.joinToString("") { it.text }.trim()
        val lineStart = start ?: timed.firstOrNull()?.start ?: return null
        val lineEnd = end ?: timed.lastOrNull()?.end
        if (lineText.isEmpty() && background) return null
        return LyricsLine(lineStart, lineEnd, lineText, timed, background)
    }
}
