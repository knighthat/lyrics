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
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.TextContent
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import me.knighthat.kreate.common.LyricsProvider
import me.knighthat.kreate.common.LyricsSync
import me.knighthat.kreate.common.Origin
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.assertFailsWith
import kotlin.test.Test
import okio.IOException
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

class LyricsSourcesTest {

    private val json = Json { ignoreUnknownKeys = true }
    private val query = LyricsQuery(
        songId = "s1",
        origin = Origin.LOCAL,
        title = "Song",
        artists = listOf("Artist"),
        duration = 200.seconds,
    )

    /** Every request is answered by [answer], and kept in [requests]. */
    private val requests = mutableListOf<HttpRequestData>()

    private fun client(answer: (HttpRequestData) -> Pair<HttpStatusCode, String>) =
        HttpClient(MockEngine { request ->
            requests += request
            val [status, body] = answer(request)
            respond(body, status)
        })

    private fun lrcLibEntry(
        duration: Double,
        plain: String? = null,
        synced: String? = null,
        instrumental: Boolean = false,
    ) = """{"duration":$duration,"instrumental":$instrumental,""" +
            """"plainLyrics":${JsonPrimitive(plain)},"syncedLyrics":${JsonPrimitive(synced)}}"""

    @Test
    fun lrcLibGivesTheMostFinelyTimedEntryOfTheSameLength() = runTest {
        val body = listOf(
            lrcLibEntry(200.0, plain = "plain"),
            lrcLibEntry(260.0, synced = "[00:01.00]<00:01.00>other <00:01.50>version"),
            lrcLibEntry(201.0, plain = "plain", synced = "[00:01.00]line"),
        ).joinToString(",", "[", "]")
        val source = LrcLibSource(client { HttpStatusCode.OK to body }, json, "Test/1.0", "test-app-id")

        val found = source.find(query)!!

        assertEquals("[00:01.00]line", found.text)
        assertEquals(LyricsSync.LINE, found.sync)
        assertEquals(LyricsProvider.LRCLIB, found.source)
        assertEquals("Song", requests.single().url.parameters["track_name"])
        assertEquals("Artist", requests.single().url.parameters["artist_name"])
    }

    @Test
    fun lrcLibSeesWordTiming() = runTest {
        val body = "[${lrcLibEntry(200.0, synced = "[00:01.00]<00:01.00>la <00:01.50>la")}]"

        val found =
            LrcLibSource(client { HttpStatusCode.OK to body }, json, "Test/1.0", "test-app-id").find(query)!!

        assertEquals(LyricsSync.WORD, found.sync)
    }

    @Test
    fun lrcLibReadsWordTimingFromTheLyricsfile() = runTest {
        val yaml = """
            version: '1.0'
            lines:
            - text: I'm gone
              start_ms: 1000
              end_ms: 3000
              words:
              - text: 'I''m '
                start_ms: 1000
              - text: gone
                start_ms: 2000
            plain: |-
              I'm gone
        """.trimIndent()
        val body = "[${
            lrcLibEntry(200.0, synced = "[00:01.00]I'm gone")
                .dropLast(1)
        },\"lyricsfile\":${JsonPrimitive(yaml)}}]"

        val found =
            LrcLibSource(client { HttpStatusCode.OK to body }, json, "Test/1.0", "test-app-id").find(query)!!

        assertEquals(LyricsSync.WORD, found.sync)
        assertEquals("[00:01.000]<00:01.000>I'm <00:02.000>gone<00:03.000>", found.text)
    }

    @Test
    fun lrcLibHasNothingForAnInstrumentalOrNoEntry() = runTest {
        val instrumental = "[${lrcLibEntry(200.0, instrumental = true)}]"

        assertNull(
            LrcLibSource(
                client { HttpStatusCode.OK to instrumental },
                json,
                "1.0"
            ).find(query)
        )
        assertNull(
            LrcLibSource(client { HttpStatusCode.OK to "[]" }, json, "Test/1.0", "test-app-id").find(
                query
            )
        )
    }

    @Test
    fun lrcLibNamesTheAppAndItsVersion() = runTest {
        LrcLibSource(client { HttpStatusCode.OK to "[]" }, json, "Test/3.1 ( https://example.com )", "test-app-id").find(query)

        val headers = requests.single().headers
        assertEquals("test-app-id", headers["Lrclib-App-Id"])
        assertEquals(
            "Test/3.1 ( https://example.com )",
            headers[HttpHeaders.UserAgent]
        )
    }

    @Test
    fun lrcLibAsksWithoutTheAppIdOnceItIsRefused() = runTest {
        val source = LrcLibSource(client { request ->
            if ("Lrclib-App-Id" in request.headers) HttpStatusCode.Unauthorized to ""
            else HttpStatusCode.OK to "[]"
        }, json, "Test/1.0", "test-app-id")

        assertNull(source.find(query))
        assertNull(source.find(query))

        // With the ID and without it, then the next search goes without it right away
        assertEquals(listOf(true, false, false), requests.map { "Lrclib-App-Id" in it.headers })
    }

    @Test
    fun lrcLibWaitsForRetryAfterAndAsksAgain() = runTest {
        val body = "[${lrcLibEntry(200.0, synced = "[00:01.00]line")}]"
        val source = LrcLibSource(client {
            if (requests.size == 1) HttpStatusCode.TooManyRequests to "" else HttpStatusCode.OK to body
        }, json, "Test/1.0", "test-app-id")

        // Retry-After isn't set by the mock, so the wait is the default of a second
        val found = source.find(query)!!

        assertEquals("[00:01.00]line", found.text)
        assertEquals(2, requests.size)
    }

    @Test
    fun lrcLibFailsWhenAskedToWaitTooLong() = runTest {
        val engine = MockEngine {
            respond(
                "",
                HttpStatusCode.TooManyRequests,
                headersOf(HttpHeaders.RetryAfter, "60")
            )
        }
        val source = LrcLibSource(HttpClient(engine), json, "Test/1.0", "test-app-id")

        assertFailsWith<IOException> { source.find(query) }
        assertEquals(1, engine.requestHistory.size)
    }

    /** Answers [answers] in order, repeating the last; [requests] sees every call. */
    private fun sequence(vararg answers: Pair<HttpStatusCode, Map<String, String>>): HttpClient {
        var next = 0
        return HttpClient(MockEngine { request ->
            requests += request
            val (status, headers) = answers[minOf(next++, answers.lastIndex)]
            respond(
                "[]",
                status,
                headersOf(*headers.map { (k, v) -> k to listOf(v) }.toTypedArray())
            )
        })
    }

    private val limited = HttpStatusCode.TooManyRequests to emptyMap<String, String>()
    private val ok = HttpStatusCode.OK to emptyMap<String, String>()

    @Test
    fun lrcLibUsesRetryAfterInsteadOfTheDefaultWait() = runTest {
        val source = LrcLibSource(
            sequence(HttpStatusCode.TooManyRequests to mapOf(HttpHeaders.RetryAfter to "0"), ok),
            json, "Test/1.0", "test-app-id"
        )

        // The default wait is a second, so a quicker retry means the header was read
        val start = TimeSource.Monotonic.markNow()
        assertNull(source.find(query))

        assertEquals(2, requests.size)
        assertTrue(start.elapsedNow() < 1.seconds)
    }

    @Test
    fun lrcLibWaitsAtLeastTheDefaultWhenRetryAfterIsNotSeconds() = runTest {
        val date = "Wed, 21 Oct 2026 07:28:00 GMT"
        val source = LrcLibSource(
            sequence(HttpStatusCode.TooManyRequests to mapOf(HttpHeaders.RetryAfter to date), ok),
            json, "Test/1.0", "test-app-id"
        )

        val start = TimeSource.Monotonic.markNow()
        assertNull(source.find(query))

        assertEquals(2, requests.size)
        assertTrue(start.elapsedNow() >= 1.seconds)
    }

    @Test
    fun lrcLibAsksOnlyOnceMoreWhenStillLimited() = runTest {
        val source = LrcLibSource(
            sequence(HttpStatusCode.TooManyRequests to mapOf(HttpHeaders.RetryAfter to "0")),
            json, "Test/1.0", "test-app-id"
        )

        assertFailsWith<IOException> { source.find(query) }
        assertEquals(2, requests.size)
    }

    @Test
    fun lrcLibStillRetriesAfterTheAppIdIsRefusedAndTheServerLimits() = runTest {
        val source = LrcLibSource(
            sequence(
                HttpStatusCode.Unauthorized to emptyMap(),
                HttpStatusCode.TooManyRequests to mapOf(HttpHeaders.RetryAfter to "0"),
                ok
            ),
            json, "Test/1.0", "test-app-id"
        )

        assertNull(source.find(query))

        assertEquals(listOf(true, false, false), requests.map { "Lrclib-App-Id" in it.headers })
    }

    @Test
    fun lrcLibIsNotLimitedForeverByOneLimitedSearch() = runTest {
        val source = LrcLibSource(
            sequence(HttpStatusCode.TooManyRequests to mapOf(HttpHeaders.RetryAfter to "0"), ok, ok),
            json, "Test/1.0", "test-app-id"
        )

        assertNull(source.find(query))
        assertNull(source.find(query))

        // 429 + retry, then the next search goes straight through
        assertEquals(3, requests.size)
    }

    @Test
    fun betterLyricsAndLyricsPlusFailWhenLimited() = runTest {
        assertFailsWith<IOException> {
            BetterLyricsSource(sequence(limited), json).find(query)
        }
        assertFailsWith<IOException> {
            LyricsPlusSource(sequence(limited), json, listOf("https://a.example")).find(query)
        }
    }

    @Test
    fun lrcLibFailsOnAServerError() = runTest {
        val source =
            LrcLibSource(client { HttpStatusCode.InternalServerError to "" }, json, "Test/1.0", "test-app-id")

        assertFailsWith<IOException> { source.find(query) }
    }

    @Test
    fun betterLyricsReadsTheTimingOfTheTtml() = runTest {
        val ttml = """<tt itunes:timing="Word"><body/></tt>"""
        val body = """{"ttml":${JsonPrimitive(ttml)}}"""

        val found = BetterLyricsSource(client { HttpStatusCode.OK to body }, json).find(query)!!

        assertEquals(ttml, found.text)
        assertEquals(LyricsSync.WORD, found.sync)
        assertEquals(LyricsProvider.BETTER_LYRICS, found.source)
        assertEquals("200", requests.single().url.parameters["d"])
    }

    @Test
    fun betterLyricsHasNothingForASongThatNeedsAKey() = runTest {
        val body = """{"error":"API key required"}"""

        assertNull(
            BetterLyricsSource(client { HttpStatusCode.Unauthorized to body }, json).find(
                query
            )
        )
        assertNull(BetterLyricsSource(client { HttpStatusCode.NotFound to "" }, json).find(query))
    }

    @Test
    fun betterLyricsAsksWithoutTheAlbumFirst() = runTest {
        val body = """{"ttml":"<tt/>"}"""
        val source = BetterLyricsSource(client { HttpStatusCode.OK to body }, json)

        source.find(query.copy(album = "Album"))!!

        assertNull(requests.single().url.parameters["al"])
    }

    @Test
    fun betterLyricsAsksWithTheAlbumWhenThereIsNothingWithoutIt() = runTest {
        val body = """{"ttml":"<tt/>"}"""
        val source = BetterLyricsSource(
            client { request ->
                if (request.url.parameters["al"] == null)
                    HttpStatusCode.Unauthorized to ""
                else
                    HttpStatusCode.OK to body
            },
            json,
        )

        val found = source.find(query.copy(album = "Album"))!!

        assertEquals("<tt/>", found.text)
        assertEquals(listOf(null, "Album"), requests.map { it.url.parameters["al"] })
    }

    @Test
    fun betterLyricsFailsOnAServerError() = runTest {
        val source = BetterLyricsSource(client { HttpStatusCode.BadGateway to "" }, json)

        assertFailsWith<IOException> { source.find(query) }
    }

    private val lyricsPlusBody =
        """{"type":"Word","metadata":{"source":"Apple"},"lyrics":[{"time":0,"text":"la"}]}"""

    @Test
    fun lyricsPlusMovesOnToTheNextMirror() = runTest {
        val source = LyricsPlusSource(
            client { request ->
                if (request.url.host == "down.test")
                    HttpStatusCode.BadGateway to ""
                else
                    HttpStatusCode.OK to lyricsPlusBody
            },
            json,
            listOf("https://down.test", "https://up.test"),
        )

        val found = source.find(query)!!

        assertEquals(lyricsPlusBody, found.text)
        assertEquals(LyricsSync.WORD, found.sync)
        assertEquals("Apple", found.credit)
        assertEquals(2, requests.size)
    }

    @Test
    fun lyricsPlusHasNothingWhenAMirrorFoundNothing() = runTest {
        val source = LyricsPlusSource(
            client { request ->
                if (request.url.host == "down.test")
                    HttpStatusCode.BadGateway to ""
                else
                    HttpStatusCode.NotFound to """{"error":{}}"""
            },
            json,
            listOf("https://down.test", "https://empty.test"),
        )

        assertNull(source.find(query))
    }

    @Test
    fun lyricsPlusFailsWhenNoMirrorAnswers() = runTest {
        val source = LyricsPlusSource(
            client { HttpStatusCode.BadGateway to "" },
            json,
            listOf("https://a.test", "https://b.test"),
        )

        assertFailsWith<IOException> { source.find(query) }
    }

    private val youTubeQuery = query.copy(origin = Origin.YOUTUBE, songId = "vid123")

    private fun youTubeTabs(unselectable: Boolean = false) = """
        {"contents":{"singleColumnMusicWatchNextResultsRenderer":{"tabbedRenderer":{
        "watchNextTabbedResultsRenderer":{"tabs":[
        {"tabRenderer":{"title":"Up next"}},
        {"tabRenderer":{"title":"Lyrics","unselectable":$unselectable,"endpoint":{"browseEndpoint":{
        "browseId":"MPLYt_abc","browseEndpointContextSupportedConfigs":{
        "browseEndpointContextMusicConfig":{"pageType":"MUSIC_PAGE_TYPE_TRACK_LYRICS"}}}}}},
        {"tabRenderer":{"title":"Related","endpoint":{"browseEndpoint":{"browseId":"MPTRt_abc",
        "browseEndpointContextSupportedConfigs":{"browseEndpointContextMusicConfig":{
        "pageType":"MUSIC_PAGE_TYPE_TRACK_RELATED"}}}}}}]}}}}}
    """.trimIndent()

    private val youTubeLyrics = """
        {"contents":{"sectionListRenderer":{"contents":[{"musicDescriptionShelfRenderer":{
        "description":{"runs":[{"text":"first line\nsecond line"}]},
        "footer":{"runs":[{"text":"Source: Musixmatch"}]}}}]}}}
    """.trimIndent()

    @Test
    fun youTubeFindsThePlainLyricsOfAVideo() = runTest {
        val source = YouTubeSource(client { request ->
            HttpStatusCode.OK to if (request.url.encodedPath.endsWith("/next")) youTubeTabs() else youTubeLyrics
        }, json)

        val found = source.find(youTubeQuery)!!

        assertEquals("first line\nsecond line", found.text)
        assertEquals(LyricsSync.NONE, found.sync)
        assertEquals(LyricsProvider.YOUTUBE, found.source)
        assertEquals("Source: Musixmatch", found.credit)
    }

    @Test
    fun youTubeAsksForTheVideoThenForTheLyricsPage() = runTest {
        YouTubeSource(client { request ->
            HttpStatusCode.OK to if (request.url.encodedPath.endsWith("/next")) youTubeTabs() else youTubeLyrics
        }, json).find(youTubeQuery)

        assertEquals(listOf("next", "browse"), requests.map { it.url.encodedPath.substringAfterLast('/') })
        assertTrue("\"videoId\":\"vid123\"" in (requests[0].body as TextContent).text)
        assertTrue("\"browseId\":\"MPLYt_abc\"" in (requests[1].body as TextContent).text)
    }

    @Test
    fun youTubeIgnoresSongsOfOtherOrigins() = runTest {
        val source = YouTubeSource(client { HttpStatusCode.OK to youTubeTabs() }, json)

        assertNull(source.find(query.copy(origin = Origin.LOCAL)))
        assertEquals(0, requests.size)
    }

    @Test
    fun youTubeHasNothingForASongWithoutTheLyricsTab() = runTest {
        val source = YouTubeSource(client { HttpStatusCode.OK to youTubeTabs(unselectable = true) }, json)

        assertNull(source.find(youTubeQuery))
        // The lyrics page is never asked for
        assertEquals(1, requests.size)
    }

    @Test
    fun youTubeHasNothingWhenTheLyricsPageHasNoText() = runTest {
        val source = YouTubeSource(client { request ->
            HttpStatusCode.OK to if (request.url.encodedPath.endsWith("/next")) youTubeTabs() else "{}"
        }, json)

        assertNull(source.find(youTubeQuery))
    }

    @Test
    fun youTubeFailsOnAServerError() = runTest {
        val source = YouTubeSource(client { HttpStatusCode.InternalServerError to "" }, json)

        assertFailsWith<IOException> { source.find(youTubeQuery) }
    }

    /** A made up KRC file, "[1000,500]<0,500,0>la" after a byte order mark. */
    private val krc = "a3JjMTjbGsglTcDm0Lewo2dTL8VN37NG7vk9Q1FcISr2"

    private fun kuGouClient(
        song: String = "Song",
        duration: Long = 200_000,
        content: String = krc,
    ) = client { request ->
        HttpStatusCode.OK to if (request.url.encodedPath == "/search")
            """{"status":200,"candidates":[{"id":"1","accesskey":"KEY","song":"$song",""" +
                    """"singer":"Artist","duration":$duration}]}"""
        else
            """{"status":200,"content":"$content"}"""
    }

    @Test
    fun kuGouGivesTheDecryptedKrc() = runTest {
        val found = KuGouSource(kuGouClient(song = "Song (Live)"), json).find(query)!!

        assertEquals("[1000,500]<0,500,0>la", found.text)
        assertEquals(LyricsSync.WORD, found.sync)
        assertEquals(LyricsProvider.KUGOU, found.source)
        assertEquals("Artist - Song", requests[0].url.parameters["keyword"])
        assertEquals("200000", requests[0].url.parameters["duration"])
        assertEquals("1", requests[1].url.parameters["id"])
        assertEquals("KEY", requests[1].url.parameters["accesskey"])
    }

    @Test
    fun kuGouSkipsOtherSongsAndOtherVersions() = runTest {
        assertNull(KuGouSource(kuGouClient(song = "Other song"), json).find(query))
        assertNull(KuGouSource(kuGouClient(duration = 260_000), json).find(query))

        // Nothing is downloaded
        assertEquals(listOf("/search", "/search"), requests.map { it.url.encodedPath })
    }

    @Test
    fun kuGouFailsWhenRefusedOrTheFileIsDamaged() = runTest {
        val refused = client { HttpStatusCode.OK to """{"status":403}""" }

        assertFailsWith<IOException> { KuGouSource(refused, json).find(query) }
        assertFailsWith<IllegalArgumentException> {
            KuGouSource(kuGouClient(content = krc.dropLast(12)), json).find(query)
        }
    }

    private fun appleSong(
        id: Long,
        title: String = "Song",
        millis: Long = 200_000,
        album: String = "Other",
        artist: String = "Artist",
    ) = """{"trackId":$id,"trackName":"$title","artistName":"$artist",""" +
            """"collectionName":"$album","trackTimeMillis":$millis}"""

    private val appleTtml = """<tt itunes:timing="Word"><body/></tt>"""

    private fun paxsenixClient(
        vararg results: String,
        status: HttpStatusCode = HttpStatusCode.OK,
    ) = client { request ->
        if (request.url.host == "itunes.apple.com")
            HttpStatusCode.OK to """{"results":[${results.joinToString(",")}]}"""
        else
            status to """{"ttmlContent":${JsonPrimitive(appleTtml)}}"""
    }

    @Test
    fun paxsenixGivesTheTtmlOfTheSongItSearchedFor() = runTest {
        val found = PaxsenixSource(paxsenixClient(appleSong(7)), json).find(query)!!

        assertEquals(appleTtml, found.text)
        assertEquals(LyricsSync.WORD, found.sync)
        assertEquals(LyricsProvider.PAXSENIX, found.source)
        assertEquals("Artist Song", requests[0].url.parameters["term"])
        assertEquals("7", requests[1].url.parameters["id"])
    }

    @Test
    fun paxsenixPicksTheExactTitleThenTheAlbumThenTheClosestLength() = runTest {
        suspend fun picked(vararg results: String): String? {
            requests.clear()
            PaxsenixSource(paxsenixClient(*results), json).find(query.copy(album = "Album"))
            return requests[1].url.parameters["id"]
        }

        assertEquals("2", picked(appleSong(1, title = "Song (Remix)", album = "Album"), appleSong(2)))
        assertEquals("2", picked(appleSong(1), appleSong(2, album = "Album", millis = 202_000)))
        assertEquals("2", picked(appleSong(1, millis = 202_000), appleSong(2, millis = 201_000)))
    }

    @Test
    fun paxsenixSkipsOtherSongsAndVersions() = runTest {
        val client = paxsenixClient(
            appleSong(1, title = "Other song"),
            appleSong(2, artist = "Someone else"),
            appleSong(3, millis = 260_000),
        )

        assertNull(PaxsenixSource(client, json).find(query))
        assertNull(PaxsenixSource(client, json).find(query.copy(artists = emptyList())))

        // Only the one search, no lyrics are asked for
        assertEquals(1, requests.size)
    }

    @Test
    fun paxsenixHasNothingForAnUnknownTrackAndFailsWhenBusy() = runTest {
        val unknown = paxsenixClient(appleSong(1), status = HttpStatusCode.NotFound)
        val busy = paxsenixClient(appleSong(1), status = HttpStatusCode.ServiceUnavailable)

        assertNull(PaxsenixSource(unknown, json).find(query))
        assertFailsWith<IOException> { PaxsenixSource(busy, json).find(query) }
    }
}
