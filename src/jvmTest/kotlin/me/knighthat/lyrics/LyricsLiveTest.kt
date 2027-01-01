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

import io.ktor.client.HttpClient
import io.ktor.client.engine.ProxyBuilder
import io.ktor.client.engine.cio.CIO
import io.ktor.http.Url
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import me.knighthat.kreate.common.LyricsProvider
import me.knighthat.kreate.common.LyricsSync
import me.knighthat.kreate.common.Origin
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds

/**
 * Asks the real services, to notice when one changes its answers or goes away. They need the
 * network and are not run by `jvmTest`; run them with `./gradlew liveTests`.
 *
 * A song only one service knows, or a service that is down, fails a test. That is the point, but
 * it also means a failure is not always the library's fault: look at the message first.
 */
class LyricsLiveTest {

    private val json = Json { ignoreUnknownKeys = true }
    // CIO ignores the system proxy; behind one, HTTPS_PROXY says where to go
    private val client = HttpClient(CIO) {
        val proxy = System.getenv("HTTPS_PROXY") ?: System.getenv("https_proxy")
        if (!proxy.isNullOrBlank()) engine { this.proxy = ProxyBuilder.http(Url(proxy)) }
    }

    /** A song every service is likely to have, so an empty answer is news. */
    private val query = LyricsQuery(
        songId = "dQw4w9WgXcQ",
        origin = Origin.YOUTUBE,
        title = "Never Gonna Give You Up",
        artists = listOf("Rick Astley"),
        album = "Whenever You Need Somebody",
        duration = 213.seconds,
    )

    private val lrcLib = LrcLibSource(client, json, "lyrics-live-tests/1.0 (https://github.com/knighthat/lyrics)")
    private val betterLyrics = BetterLyricsSource(client, json)
    private val lyricsPlus = LyricsPlusSource(client, json)
    private val kuGou = KuGouSource(client, json)
    private val youTube = YouTubeSource(client, json)
    private val paxsenix = PaxsenixSource(client, json)

    @AfterTest
    fun close() = client.close()

    /** What the source found must be readable, whatever its format. */
    private suspend fun assertReadable(found: FoundLyrics) {
        assertTrue(found.text.isNotBlank(), "${found.source} gave blank lyrics")
        val parsed = parseLyrics(found.text)
        if (found.sync != LyricsSync.NONE)
            assertTrue(parsed is SyncedLyrics, "${found.source} says ${found.sync} but it parsed as $parsed")
    }

    @Test
    fun lrcLibHasTheSong() = runBlocking {
        val found = assertNotNull(lrcLib.find(query), "LRCLIB has no lyrics for ${query.title}")

        assertEquals(LyricsProvider.LRCLIB, found.source)
        assertReadable(found)
    }

    @Test
    fun betterLyricsAnswersAndWhatItGivesIsReadable() = runBlocking {
        // Null is allowed: songs that need a key are answered with nothing. A throw is not
        betterLyrics.find(query)?.let {
            assertEquals(LyricsProvider.BETTER_LYRICS, it.source)
            assertReadable(it)
        }
        Unit
    }

    @Test
    fun lyricsPlusAnswersAndWhatItGivesIsReadable() = runBlocking {
        val found = assertNotNull(lyricsPlus.find(query), "No LyricsPlus mirror has ${query.title}")

        assertEquals(LyricsProvider.LYRICS_PLUS, found.source)
        assertReadable(found)
    }

    @Test
    fun kuGouHasTheSong() = runBlocking {
        val found = assertNotNull(kuGou.find(query), "KuGou has no lyrics for ${query.title}")

        assertEquals(LyricsProvider.KUGOU, found.source)
        assertEquals(LyricsSync.WORD, found.sync)
        assertReadable(found)
    }

    /** Often busy: a `503` here is the service's, try again later. */
    @Test
    fun paxsenixHasTheSong() = runBlocking {
        val found = assertNotNull(paxsenix.find(query), "Paxsenix has no lyrics for ${query.title}")

        assertEquals(LyricsProvider.PAXSENIX, found.source)
        assertReadable(found)
    }

    @Test
    fun youTubeHasTheSong() = runBlocking {
        val found = assertNotNull(youTube.find(query), "YouTube Music has no lyrics for ${query.title}")

        assertEquals(LyricsProvider.YOUTUBE, found.source)
        assertEquals(LyricsSync.NONE, found.sync)
        assertReadable(found)
    }

    @Test
    fun finderFindsTheSongAcrossRealSources() = runBlocking {
        val finder = LyricsFinder(listOf(lrcLib, betterLyrics, lyricsPlus))

        val found = assertNotNull(finder.find(query, wanted = LyricsSync.LINE))

        assertTrue(found.sync >= LyricsSync.LINE, "Wanted at least line timing, got ${found.sync}")
        assertReadable(found)
    }
}
