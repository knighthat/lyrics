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
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.get
import io.ktor.client.request.parameter
import io.ktor.client.statement.bodyAsText
import io.ktor.http.isSuccess
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import me.knighthat.kreate.common.LyricsProvider
import me.knighthat.kreate.common.LyricsSync
import okio.IOException
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

/**
 * KuGou, a Chinese music service with lyrics timed per word, as KRC. Strong on Chinese and other
 * Asian songs. It gives the text of the KRC file, already decrypted.
 *
 * Its lyrics endpoints are not documented, so they may stop working without notice. The text often
 * starts with timed lines naming the song and who made it, [parseLyrics] leaves them out.
 */
class KuGouSource(
    private val client: HttpClient,
    private val json: Json,
) : LyricsSource {

    override val provider: LyricsProvider = LyricsProvider.KUGOU

    override suspend fun find(query: LyricsQuery): FoundLyrics? = withContext(Dispatchers.Default) {
        val search = ask("search") {
            parameter("man", "yes")
            parameter(
                "keyword",
                listOfNotNull(query.artists.firstOrNull(), query.title).joinToString(" - "),
            )
            query.duration?.let { parameter("duration", it.inWholeMilliseconds) }
        }
        // KuGou ranks them, and answers with songs that only resemble the one asked for
        val match = (search["candidates"] as? JsonArray)
            ?.map { it.jsonObject }
            ?.firstOrNull { it.isOf(query) }
            ?: return@withContext null

        val download = ask("download") {
            parameter("id", match.string("id"))
            parameter("accesskey", match.string("accesskey"))
            parameter("fmt", "krc")
            parameter("charset", "utf8")
        }
        val content = download.string("content") ?: return@withContext null
        val text = decodeKrc(content)
        val lyrics = parseKrc(text) ?: return@withContext null
        FoundLyrics(text, lyrics.sync, provider)
    }

    /** Both endpoints answer 200 to a refused request, and say so in `status`. */
    private suspend fun ask(path: String, request: HttpRequestBuilder.() -> Unit): JsonObject {
        val response = client.get("$BASE_URL/$path") {
            parameter("ver", 1)
            parameter("client", "pc")
            request()
        }
        if (!response.status.isSuccess())
            throw IOException("KuGou answered ${response.status}")

        val answer = json.parseToJsonElement(response.bodyAsText()).jsonObject
        val status = answer["status"]?.jsonPrimitive?.intOrNull
        if (status != 200)
            throw IOException("KuGou answered with status $status")
        return answer
    }

    /**
     * Whether the candidate has the title of the song and its length. When the length of the song
     * is unknown, its artist must match instead.
     */
    private fun JsonObject.isOf(query: LyricsQuery): Boolean {
        if (string("song")?.simplified() != query.title.simplified()) return false

        val duration = query.duration
        if (duration != null) {
            val entry = this["duration"]?.jsonPrimitive?.longOrNull ?: return false
            return (entry.milliseconds - duration).absoluteValue <= DURATION_TOLERANCE
        }
        val artist = query.artists.firstOrNull()?.simplified() ?: return true
        return string("singer")?.simplified()?.contains(artist) == true
    }

    /** Without what's in brackets, like "(Remastered)", punctuation, spaces and case. */
    private fun String.simplified(): String =
        replace(BRACKETS, "").ifBlank { this }.lowercase().filter { it.isLetterOrDigit() }

    private fun JsonObject.string(key: String): String? =
        this[key]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }

    companion object {
        private const val BASE_URL = "https://lyrics.kugou.com"

        private val DURATION_TOLERANCE = 3.seconds

        /** Also the full-width ones of Chinese and Japanese titles. */
        private val BRACKETS = Regex("""\([^)]*\)|\[[^\]]*\]|（[^）]*）|【[^】]*】""")
    }
}
