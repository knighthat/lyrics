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

import kotlinx.coroutines.test.runTest
import me.knighthat.kreate.common.LyricsSync
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.Test
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

class LyricsParserTest {

    private suspend fun parse(text: String) = parseLyrics(text)

    private suspend fun synced(text: String) = parse(text) as SyncedLyrics

    // <editor-fold desc="LRC">
    @Test
    fun lrcLinesEndWhereTheNextStarts() = runTest {
        val lyrics = synced(
            """
            [ar:Someone]
            [00:01.00]First line
            [00:03.5]Second line
            [00:05.250]
            """.trimIndent()
        )

        assertEquals(LyricsSync.LINE, lyrics.sync)
        assertEquals(listOf("First line", "Second line", ""), lyrics.lines.map { it.text })
        assertEquals(listOf(1.seconds, 3.5.seconds, 5.25.seconds), lyrics.lines.map { it.start })
        assertEquals(listOf(3.5.seconds, 5.25.seconds, null), lyrics.lines.map { it.end })
    }

    @Test
    fun lrcLineWithSeveralTimesIsSungAtEach() = runTest {
        val lyrics = synced("[00:10.00]Verse\n[00:05.00][00:20.00]Chorus")

        assertEquals(listOf("Chorus", "Verse", "Chorus"), lyrics.lines.map { it.text })
        assertEquals(listOf(5.seconds, 10.seconds, 20.seconds), lyrics.lines.map { it.start })
    }

    @Test
    fun enhancedLrcHasItsWords() = runTest {
        val lyrics = synced("[00:12.00]<00:12.00>Is <00:12.40>this <00:12.80>real?<00:13.50>")
        val line = lyrics.lines.single()

        assertEquals(LyricsSync.WORD, lyrics.sync)
        assertEquals("Is this real?", line.text)
        assertEquals(listOf("Is ", "this ", "real?"), line.words.map { it.text })
        assertEquals(listOf(12.seconds, 12.4.seconds, 12.8.seconds), line.words.map { it.start })
        assertEquals(listOf(12.4.seconds, 12.8.seconds, 13.5.seconds), line.words.map { it.end })
        // The last word's end is the line's
        assertEquals(13.5.seconds, line.end)
    }

    @Test
    fun enhancedLrcWithoutTheFirstWordTimeStartsItWithTheLine() = runTest {
        val line = synced("[00:01.00]Is <00:01.50>this").lines.single()

        assertEquals(listOf("Is ", "this"), line.words.map { it.text })
        assertEquals(listOf(1.seconds, 1.5.seconds), line.words.map { it.start })
    }

    @Test
    fun enhancedLrcWithBracketedWordTimesHasItsWords() = runTest {
        val lyrics = synced("[00:12.00][00:12.00]Is [00:12.40]this [00:12.80]real?[00:13.50]")
        val line = lyrics.lines.single()

        assertEquals(LyricsSync.WORD, lyrics.sync)
        assertEquals("Is this real?", line.text)
        assertEquals(listOf("Is ", "this ", "real?"), line.words.map { it.text })
        assertEquals(listOf(12.seconds, 12.4.seconds, 12.8.seconds), line.words.map { it.start })
        assertEquals(13.5.seconds, line.end)
    }

    @Test
    fun plainTextWithBracketedSectionNamesStaysPlain() = runTest {
        val lyrics = parse("[Verse 1]\nFirst line\n[Chorus]\nSecond line")

        assertEquals(LyricsSync.NONE, lyrics.sync)
        assertEquals("[Verse 1]\nFirst line\n[Chorus]\nSecond line", lyrics.text)
    }

    @Test
    fun lrcOffsetShowsTheLyricsEarlier() = runTest {
        val lyrics = synced("[offset:+500]\n[00:02.00]<00:02.00>la <00:03.00>la")

        assertEquals(1.5.seconds, lyrics.lines.single().start)
        assertEquals(listOf(1.5.seconds, 2.5.seconds), lyrics.lines.single().words.map { it.start })
    }

    @Test
    fun textWithoutTimesIsPlain() = runTest {
        val text = "[Verse 1]\nSome words\nMore words"

        assertEquals(PlainLyrics(text), parse(text))
    }
    // </editor-fold>

    // <editor-fold desc="TTML">
    private val ttml = """
        <tt xmlns="http://www.w3.org/ns/ttml" xmlns:itunes="http://music.apple.com/lyric-ttml-internal"
            xmlns:ttm="http://www.w3.org/ns/ttml#metadata" itunes:timing="Word">
          <head><metadata><ttm:agent type="person" xml:id="v1"><ttm:name type="full">Vocal 1</ttm:name></ttm:agent></metadata></head>
          <body dur="1:00.000">
            <div begin="1.000" end="9.000">
              <p begin="1.000" end="3.000" ttm:agent="v1"><span begin="1.000" end="1.400">Beau</span><span begin="1.400" end="2.000">tiful</span> <span begin="2.000" end="3.000">day</span><span ttm:role="x-bg"><span begin="2.500" end="2.800">(oh</span> <span begin="2.800" end="3.200">yeah)</span></span></p>
              <p begin="1:04.000" end="1:05.500"><span begin="1:04.000" end="1:05.500">Again</span></p>
            </div>
          </body>
        </tt>
    """.trimIndent()

    @Test
    fun ttmlLinesHaveTheirSyllables() = runTest {
        val lyrics = synced(ttml)
        val first = lyrics.lines.first()

        assertEquals(LyricsSync.WORD, lyrics.sync)
        assertEquals("Beautiful day", first.text)
        // Syllables of a word have no space between them
        assertEquals(listOf("Beau", "tiful ", "day"), first.words.map { it.text })
        assertEquals(listOf(1.seconds, 1.4.seconds, 2.seconds), first.words.map { it.start })
        assertEquals(3.seconds, first.end)
        assertEquals(64.seconds, lyrics.lines.last().start)
        assertEquals("Beautiful day\nAgain", lyrics.text)
    }

    @Test
    fun ttmlBackingVocalsAreALineOfTheirOwn() = runTest {
        val backing = synced(ttml).lines.single { it.background }

        assertEquals("(oh yeah)", backing.text)
        assertEquals(listOf("(oh ", "yeah)"), backing.words.map { it.text })
        assertEquals(2.5.seconds, backing.start)
        assertEquals(3.2.seconds, backing.end)
    }

    @Test
    fun ttmlTimedPerLineHasNoWords() = runTest {
        val lyrics = synced(
            """<tt xmlns="http://www.w3.org/ns/ttml" xmlns:itunes="http://music.apple.com/lyric-ttml-internal" itunes:timing="Line"><body><div>""" +
                    """<p begin="00:00:01.000" end="00:00:02.000">One  line</p><p begin="2s" end="3000ms">Two</p></div></body></tt>"""
        )

        assertEquals(LyricsSync.LINE, lyrics.sync)
        assertEquals(listOf("One line", "Two"), lyrics.lines.map { it.text })
        assertEquals(listOf(1.seconds, 2.seconds), lyrics.lines.map { it.start })
        assertEquals(3.seconds, lyrics.lines.last().end)
    }

    @Test
    fun ttmlNotTimedIsPlain() = runTest {
        val lyrics = parse(
            """<tt xmlns="http://www.w3.org/ns/ttml" xmlns:itunes="http://music.apple.com/lyric-ttml-internal" itunes:timing="None"><body><div>""" +
                    """<p begin="0" end="1">One</p><p begin="0" end="1">Two</p></div></body></tt>"""
        )

        assertEquals(PlainLyrics("One\nTwo"), lyrics)
    }

    @Test
    fun brokenTtmlIsShownAsItIs() = runTest {
        val text = "<tt><body><p begin=\"1\">unclosed"

        assertEquals(PlainLyrics(text), parse(text))
    }
    // </editor-fold>

    // <editor-fold desc="LyricsPlus">
    @Test
    fun lyricsPlusLinesHaveTheirSyllablesAndBackingVocals() = runTest {
        val lyrics = synced(
            """{"type":"Word","metadata":{"source":"Apple"},"lyrics":[
              {"time":1000,"duration":2000,"text":"Is this","syllabus":[
                {"time":1000,"duration":500,"text":"Is "},
                {"time":1500,"duration":1500,"text":"this"},
                {"time":2000,"duration":800,"text":"(real)","isBackground":true}]},
              {"time":4000,"duration":1000,"text":"End","syllabus":[{"time":4000,"duration":1000,"text":"End"}]}]}"""
        )

        assertEquals(LyricsSync.WORD, lyrics.sync)
        assertEquals(listOf("Is this", "(real)", "End"), lyrics.lines.map { it.text })
        assertEquals(listOf(false, true, false), lyrics.lines.map { it.background })
        assertEquals(listOf(1.seconds, 1.5.seconds), lyrics.lines.first().words.map { it.start })
        assertEquals(3.seconds, lyrics.lines.first().end)
        assertEquals(2800.milliseconds, lyrics.lines[1].end)
    }

    @Test
    fun lyricsPlusTimedPerLineHasNoWords() = runTest {
        val lyrics = synced(
            """{"type":"Line","lyrics":[{"time":0,"duration":1000,"text":"One"},{"time":1000,"duration":1000,"text":"Two"}]}"""
        )

        assertEquals(LyricsSync.LINE, lyrics.sync)
        assertEquals(listOf("One", "Two"), lyrics.lines.map { it.text })
    }
    // </editor-fold>

    @Test
    fun clockTimesAreRead() = runTest {
        assertEquals(27395.milliseconds, parseClock("27.395"))
        assertEquals(62345.milliseconds, parseClock("1:02.345"))
        assertEquals(3723456.milliseconds, parseClock("01:02:03.456"))
        assertEquals(1.5.seconds, parseClock("1.5s"))
        assertEquals(250.milliseconds, parseClock("250ms"))
        assertNull(parseClock("soon"))
    }

    @Test
    fun lyricsAreCoarsenedToTheTimingWanted() = runTest {
        val words = synced("[00:01.00]<00:01.00>la <00:01.50>la")

        val lines = words.coarsenedTo(LyricsSync.LINE) as SyncedLyrics
        assertTrue(lines.lines.single().words.isEmpty())
        assertEquals("la la", lines.lines.single().text)
        assertEquals(PlainLyrics("la la"), words.coarsenedTo(LyricsSync.NONE))
        assertEquals(words, words.coarsenedTo(LyricsSync.WORD))
        assertEquals(lines, lines.coarsenedTo(LyricsSync.WORD))
    }

    // <editor-fold desc="KRC">
    @Test
    fun krcHasItsWordsCountedFromTheLine() = runTest {
        val lyrics = synced(
            "[ar:Someone]\r\n[12000,2600]<0,400,0>Is <400,400,0>this<800,100,0> <900,1700,0>real?"
        )
        val line = lyrics.lines.single()

        assertEquals(LyricsSync.WORD, lyrics.sync)
        assertEquals("Is this real?", line.text)
        assertEquals(listOf("Is ", "this ", "real?"), line.words.map { it.text })
        assertEquals(listOf(12.seconds, 12.4.seconds, 12.9.seconds), line.words.map { it.start })
        assertEquals(listOf(12.4.seconds, 12.8.seconds, 14.6.seconds), line.words.map { it.end })
        assertEquals(12.seconds, line.start)
        assertEquals(14.6.seconds, line.end)
    }

    @Test
    fun krcOffsetShowsTheLyricsEarlier() = runTest {
        val line = synced("[offset:500]\n[2000,1000]<0,1000,0>la").lines.single()

        assertEquals(1.5.seconds, line.start)
        assertEquals(1.5.seconds, line.words.single().start)
    }
    // </editor-fold>

    // <editor-fold desc="KRC credits">
    private fun krc(vararg lines: String) =
        lines.mapIndexed { i, line -> "[${i * 1000},900]<0,900,0>$line" }.joinToString("\n")

    @Test
    fun krcLeavesOutTheTitleAndTheCredits() = runTest {
        val lyrics = synced(
            "[ti:Song (Mixed)]\n[ar:Artist、Other]\n" + krc(
                "Song (Mixed) - Artist", "Lyrics by：A", "Composed by: B", "作词：C", "词：D",
                "编曲/制作人：E", "first", "second",
            )
        )

        assertEquals(listOf("first", "second"), lyrics.lines.map { it.text })
        assertEquals(6.seconds, lyrics.lines.first().start)
    }

    @Test
    fun krcLeavesOutATitleThatWritesTheArtistDifferently() = runTest {
        val lyrics = synced("[ti:Song]\n[ar:G. Artist]\n" + krc("Artist - Song", "作词：A", "first"))

        assertEquals(listOf("first"), lyrics.lines.map { it.text })
    }

    @Test
    fun krcKeepsSungLinesThatLookLikeCredits() = runTest {
        // Who sings in a duet, a dash, and a credit after the singing started
        val lines = arrayOf("男：first", "Song - and dance", "曲：last")

        assertEquals(lines.toList(), synced("[ti:Song]\n[ar:Artist]\n" + krc(*lines)).lines.map { it.text })
    }

    @Test
    fun krcOfOnlyCreditsKeepsThem() = runTest {
        assertEquals(listOf("作曲：A"), synced(krc("作曲：A")).lines.map { it.text })
    }

    @Test
    fun krcReadsHtmlEntities() = runTest {
        val line = synced(krc("I&apos;m &amp;apos;")).lines.single()

        assertEquals("I'm &apos;", line.text)
        assertEquals("I'm &apos;", line.words.single().text)
    }
    // </editor-fold>
}
