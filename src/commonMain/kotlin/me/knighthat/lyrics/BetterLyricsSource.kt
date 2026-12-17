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
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import me.knighthat.kreate.common.LyricsProvider
import me.knighthat.kreate.common.LyricsSync
import okio.IOException

/**
 * The server of the [Better Lyrics](https://github.com/boidushya/better-lyrics) extension for
 * YouTube Music: Apple Music's lyrics as TTML, mostly timed per word.
 *
 * It answers without a key only for songs someone already looked up, the rest need a key this library
 * doesn't have; to the user those are songs it has no lyrics for.
 */
class BetterLyricsSource(private val client: HttpClient, private val json: Json) : LyricsSource {

    override val provider: LyricsProvider = LyricsProvider.BETTER_LYRICS

    /**
     * Asked without the album first: with it, the server can answer with another song, such as the
     * album's title track. The album is added when that finds nothing, as some songs are only
     * known with it.
     */
    override suspend fun find(query: LyricsQuery): FoundLyrics? = withContext(Dispatchers.Default) {
        ask(query, album = null) ?: query.album?.let { ask(query, it) }
    }

    private suspend fun ask(query: LyricsQuery, album: String?): FoundLyrics? {
        val response = client.get("$BASE_URL/getLyrics") {
            parameter("s", query.title)
            query.artists.firstOrNull()?.let { parameter("a", it) }
            query.duration?.let { parameter("d", it.inWholeSeconds) }
            album?.let { parameter("al", it) }
        }
        when {
            response.status == HttpStatusCode.NotFound -> return null
            // A song nobody looked up yet, it needs a key
            response.status == HttpStatusCode.Unauthorized -> return null
            !response.status.isSuccess() -> throw IOException("Better Lyrics answered ${response.status}")
        }

        val ttml = json.parseToJsonElement(response.bodyAsText()).jsonObject["ttml"]
            ?.jsonPrimitive?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
            ?: return null
        return FoundLyrics(ttml, ttml.sync(), provider)
    }

    /** From the `itunes:timing` of the TTML, timed per line when it doesn't say. */
    private fun String.sync(): LyricsSync =
        when (TIMING.find(this)?.groupValues?.get(1)?.lowercase()) {
            "word" -> LyricsSync.WORD
            "none" -> LyricsSync.NONE
            else -> LyricsSync.LINE
        }

    companion object {
        private const val BASE_URL = "https://lyrics-api.boidu.dev"
        private val TIMING = Regex("""itunes:timing="(\w+)"""")
    }
}
