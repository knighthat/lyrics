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
import me.knighthat.kreate.common.LyricsProvider
import me.knighthat.kreate.common.LyricsProvider.BETTER_LYRICS
import me.knighthat.kreate.common.LyricsProvider.LRCLIB
import me.knighthat.kreate.common.LyricsProvider.LYRICS_PLUS
import me.knighthat.kreate.common.LyricsProvider.YOUTUBE
import me.knighthat.kreate.common.LyricsSync
import me.knighthat.kreate.common.Origin
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlin.test.fail
import kotlin.test.Test
import okio.IOException

class LyricsFinderTest {

    private val query = LyricsQuery("song", Origin.YOUTUBE, "Title", listOf("Artist"))

    /** Answers lyrics timed by [sync], or throws [error]; counts how often it was asked. */
    private class FakeSource(
        override val provider: LyricsProvider,
        private val sync: LyricsSync? = null,
        private val error: Exception? = null,
    ) : LyricsSource {

        var asked = 0

        override suspend fun find(query: LyricsQuery): FoundLyrics? {
            asked++
            error?.let { throw it }
            return sync?.let { FoundLyrics("la la", it, provider) }
        }
    }

    @Test
    fun stopsAtTheFirstWordSyncedLyrics() = runTest {
        val later = FakeSource(LYRICS_PLUS, LyricsSync.WORD)
        val finder = LyricsFinder(
            listOf(
                FakeSource(YOUTUBE, LyricsSync.NONE),
                FakeSource(BETTER_LYRICS, LyricsSync.WORD),
                later,
            )
        )

        val found = finder.find(query)

        assertEquals(BETTER_LYRICS, found?.source)
        assertEquals(0, later.asked)
    }

    @Test
    fun givesTheMostFinelyTimedWhenNoneHasWords() = runTest {
        val finder = LyricsFinder(
            listOf(
                FakeSource(YOUTUBE, LyricsSync.NONE),
                FakeSource(LRCLIB, LyricsSync.LINE),
                FakeSource(LYRICS_PLUS, LyricsSync.LINE),
            )
        )

        assertEquals(LRCLIB, finder.find(query)?.source)
    }

    @Test
    fun stopsAtWhatIsWanted() = runTest {
        val later = FakeSource(BETTER_LYRICS, LyricsSync.WORD)
        val finder = LyricsFinder(listOf(FakeSource(YOUTUBE, LyricsSync.NONE), later))

        assertEquals(YOUTUBE, finder.find(query, LyricsSync.NONE)?.source)
        assertEquals(0, later.asked)
    }

    @Test
    fun excludedSourcesAreNotAsked() = runTest {
        val excluded = FakeSource(BETTER_LYRICS, LyricsSync.WORD)
        val finder = LyricsFinder(listOf(excluded, FakeSource(LRCLIB, LyricsSync.LINE)))

        assertEquals(LRCLIB, finder.find(query, exclude = setOf(BETTER_LYRICS))?.source)
        assertEquals(0, excluded.asked)
    }

    @Test
    fun skipsASourceThatFails() = runTest {
        val finder = LyricsFinder(
            listOf(
                FakeSource(BETTER_LYRICS, error = IOException()),
                FakeSource(LRCLIB, LyricsSync.LINE),
            )
        )

        assertEquals(LRCLIB, finder.find(query)?.source)
    }

    @Test
    fun nothingFoundIsNull() = runTest {
        assertNull(LyricsFinder(listOf(FakeSource(LRCLIB), FakeSource(YOUTUBE))).find(query))
        assertNull(LyricsFinder(emptyList()).find(query))
    }

    @Test
    fun nothingFoundWithAFailureThrows() = runTest {
        val first = IOException("first")
        val second = IOException("second")
        val finder = LyricsFinder(
            listOf(
                FakeSource(BETTER_LYRICS, error = first),
                FakeSource(LYRICS_PLUS),
                FakeSource(LRCLIB, error = second),
            )
        )

        try {
            finder.find(query)
            fail("Expected a LyricsException")
        } catch (e: LyricsException) {
            assertSame(first, e.cause)
            assertTrue(second in first.suppressedExceptions)
        }
    }

    @Test
    fun findsASourceByItsProvider() {
        val source = FakeSource(LRCLIB)
        val finder = LyricsFinder(listOf(source))

        assertSame(source, finder.source(LRCLIB))
        assertNull(finder.source(YOUTUBE))
    }
}
