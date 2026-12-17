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
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import me.knighthat.kreate.common.LyricsProvider
import me.knighthat.kreate.common.LyricsSync
import me.knighthat.kreate.common.Origin
import okio.IOException

/**
 * The lyrics YouTube Music shows for a song, which it takes from a licensed provider, like
 * Musixmatch, and which are plain. Only songs of [Origin.YOUTUBE] can be asked for, by their
 * [LyricsQuery.songId], the id of the video.
 *
 * It asks the same two questions the website does: the song's page names the lyrics page, and the
 * lyrics page has the text. Both are YouTube's own, undocumented API, so their answer may change
 * without notice; what can't be found in the answer is a song without lyrics.
 */
class YouTubeSource(private val client: HttpClient, private val json: Json) : LyricsSource {

    override val provider: LyricsProvider = LyricsProvider.YOUTUBE

    /** @return `null` for a song of another origin, and for one YouTube Music has no lyrics for */
    override suspend fun find(query: LyricsQuery): FoundLyrics? = withContext(Dispatchers.Default) {
        if (query.origin != Origin.YOUTUBE) return@withContext null

        val page = lyricsBrowseId(query.songId) ?: return@withContext null
        val shelf = ask("browse", buildJsonObject { put("browseId", page) })
            .at("contents", "sectionListRenderer", "contents", 0, "musicDescriptionShelfRenderer")

        val text = shelf.at("description", "runs").texts().trim().takeIf { it.isNotEmpty() }
            ?: return@withContext null
        // "Source: Musixmatch"
        val credit = shelf.at("footer", "runs").texts().trim().takeIf { it.isNotEmpty() }
        FoundLyrics(text, LyricsSync.NONE, provider, credit)
    }

    /** The id of the page with the lyrics of the video, `null` when the song has none. */
    private suspend fun lyricsBrowseId(videoId: String): String? {
        val tabs = ask("next", buildJsonObject { put("videoId", videoId) })
            .at("contents", "singleColumnMusicWatchNextResultsRenderer", "tabbedRenderer",
                "watchNextTabbedResultsRenderer", "tabs")
        return (tabs as? JsonArray)
            ?.mapNotNull { it.at("tabRenderer") }
            // A song without lyrics still has the tab, but it can't be opened
            ?.firstOrNull { tab ->
                tab.at("unselectable")?.jsonPrimitive?.booleanOrNull != true &&
                        tab.at("endpoint", "browseEndpoint", "browseEndpointContextSupportedConfigs",
                            "browseEndpointContextMusicConfig", "pageType")
                            ?.jsonPrimitive?.contentOrNull == LYRICS_PAGE
            }
            ?.at("endpoint", "browseEndpoint", "browseId")?.jsonPrimitive?.contentOrNull
    }

    /** @return YouTube's answer to [question] at [endpoint] */
    private suspend fun ask(endpoint: String, question: JsonObject): JsonElement {
        val body = buildJsonObject {
            put("context", buildJsonObject {
                put("client", buildJsonObject {
                    put("clientName", CLIENT_NAME)
                    put("clientVersion", CLIENT_VERSION)
                    put("hl", "en")
                })
            })
            question.forEach { (key, value) -> put(key, value) }
        }
        val response: HttpResponse = client.post("$BASE_URL/$endpoint?prettyPrint=false") {
            header(HttpHeaders.Origin, ORIGIN)
            header(HttpHeaders.Referrer, "$ORIGIN/")
            header(HttpHeaders.UserAgent, USER_AGENT)
            contentType(ContentType.Application.Json)
            setBody(body.toString())
        }
        if (!response.status.isSuccess())
            throw IOException("YouTube Music answered ${response.status}")

        return json.parseToJsonElement(response.bodyAsText())
    }

    /** What is at [path] in the JSON: names to go into objects, numbers to go into arrays. */
    private fun JsonElement?.at(vararg path: Any): JsonElement? =
        path.fold(this) { element, step ->
            when (step) {
                is String -> (element as? JsonObject)?.get(step)
                is Int -> (element as? JsonArray)?.getOrNull(step)
                else -> null
            }
        }

    /** The text of the runs of a description, joined; they are lines of the text, not words. */
    private fun JsonElement?.texts(): String =
        (this as? JsonArray)?.joinToString("") {
            it.at("text")?.jsonPrimitive?.contentOrNull.orEmpty()
        }.orEmpty()

    companion object {
        private const val ORIGIN = "https://music.youtube.com"
        private const val BASE_URL = "$ORIGIN/youtubei/v1"
        private const val LYRICS_PAGE = "MUSIC_PAGE_TYPE_TRACK_LYRICS"

        // What the website says it is. YouTube accepts a version for a long time after a newer one
        private const val CLIENT_NAME = "WEB_REMIX"
        private const val CLIENT_VERSION = "1.20251215.03.00"
        private const val USER_AGENT =
            "Mozilla/5.0 (X11; Linux x86_64; rv:140.0) Gecko/20100101 Firefox/140.0"
    }
}
