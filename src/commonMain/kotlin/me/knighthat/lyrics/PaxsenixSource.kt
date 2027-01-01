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
import io.ktor.client.request.get
import io.ktor.client.request.parameter
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpStatusCode
import io.ktor.http.isSuccess
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import me.knighthat.kreate.common.LyricsProvider
import okio.IOException
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

/**
 * [Lyrically API](https://lyrics.paxsenix.org) by Paxsenix: Apple Music's lyrics as TTML, mostly
 * timed per word. It looks songs up by their Apple Music id, which is searched for first in the
 * [iTunes Search API](https://performance-partners.apple.com/search-api) of the US store.
 *
 * Only its Apple Music endpoint is open to every client, the others aren't used. It is often busy
 * and answers `503`, which is a failure: asking again later may find the lyrics. Apple limits how
 * often its search may be asked, to about 20 times a minute.
 */
class PaxsenixSource(private val client: HttpClient, private val json: Json) : LyricsSource {

    override val provider: LyricsProvider = LyricsProvider.PAXSENIX

    override suspend fun find(query: LyricsQuery): FoundLyrics? = withContext(Dispatchers.Default) {
        val id = appleMusicId(query) ?: return@withContext null

        val response = client.get("$BASE_URL/apple-music/lyrics") {
            parameter("id", id)
            parameter("v", 2)
        }
        if (response.status == HttpStatusCode.NotFound) return@withContext null
        if (!response.status.isSuccess())
            throw IOException("Paxsenix answered ${response.status}")

        val ttml = json.parseToJsonElement(response.bodyAsText()).jsonObject
            .string("ttmlContent")?.trim()
            ?: return@withContext null
        FoundLyrics(ttml, ttmlSync(ttml), provider)
    }

    /**
     * The id of the song at Apple Music: of the results with its title, artist and length, the one
     * titled exactly like it, then the one on its album, then the closest in length.
     *
     * @return `null` when no result is the song, or the query names no artist to tell it by
     */
    private suspend fun appleMusicId(query: LyricsQuery): Long? {
        val artist = query.artists.firstOrNull()?.simplified() ?: return null

        val response = client.get(SEARCH_URL) {
            parameter("term", "${query.artists.first()} ${query.title}")
            parameter("entity", "song")
            parameter("limit", SEARCH_LIMIT)
        }
        if (!response.status.isSuccess())
            throw IOException("iTunes Search answered ${response.status}")

        val results = json.parseToJsonElement(response.bodyAsText()).jsonObject["results"] as? JsonArray
        val title = query.title.simplified()

        return results.orEmpty()
            .map { it.jsonObject }
            .filter {
                it.string("trackName")?.simplified() == title &&
                        it.string("artistName")?.simplified()?.contains(artist) == true &&
                        it.offBy(query.duration) <= DURATION_TOLERANCE
            }
            .minWithOrNull(
                compareBy<JsonObject> { !it.string("trackName").equals(query.title, ignoreCase = true) }
                    .thenBy { !it.string("collectionName").equals(query.album, ignoreCase = true) }
                    .thenBy { it.offBy(query.duration) }
            )
            ?.get("trackId")?.jsonPrimitive?.longOrNull
    }

    /** How far the length of the result is from [duration], zero when that is unknown. */
    private fun JsonObject.offBy(duration: Duration?): Duration {
        if (duration == null) return Duration.ZERO
        val length = this["trackTimeMillis"]?.jsonPrimitive?.longOrNull ?: return Duration.INFINITE
        return (length.milliseconds - duration).absoluteValue
    }

    private fun JsonObject.string(key: String): String? =
        this[key]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }

    companion object {
        private const val BASE_URL = "https://lyrics.paxsenix.org"
        private const val SEARCH_URL = "https://itunes.apple.com/search"
        private const val SEARCH_LIMIT = 10

        private val DURATION_TOLERANCE = 3.seconds
    }
}
