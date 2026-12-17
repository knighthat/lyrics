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

package me.knighthat.lyrics.example

import io.ktor.client.HttpClient
import kotlinx.browser.document
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import me.knighthat.kreate.common.LyricsSync
import me.knighthat.kreate.common.Origin
import me.knighthat.lyrics.BetterLyricsSource
import me.knighthat.lyrics.LrcLibSource
import me.knighthat.lyrics.LyricsException
import me.knighthat.lyrics.LyricsFinder
import me.knighthat.lyrics.LyricsPlusSource
import me.knighthat.lyrics.LyricsQuery
import me.knighthat.lyrics.parseLyrics
import org.w3c.dom.HTMLInputElement
import kotlin.time.Duration.Companion.seconds

/**
 * Runs in a browser, as JavaScript and as Wasm. A browser sends no `User-Agent` header of the app's
 * choosing, and each service has to allow requests from the page's origin (CORS), which hasn't been tried.
 */
fun main() {
    val scope = MainScope()
    val client = HttpClient()
    val json = Json { ignoreUnknownKeys = true }
    val finder = LyricsFinder(
        listOf(
            LrcLibSource(client, json, "LyricsExample/1.0 (https://example.com)"),
            BetterLyricsSource(client, json),
            LyricsPlusSource(client, json),
        )
    )
    val result = document.getElementById("result")!!

    document.getElementById("find")!!.addEventListener("click", {
        val title = (document.getElementById("title") as HTMLInputElement).value
        val artist = (document.getElementById("artist") as HTMLInputElement).value
        result.textContent = "Looking..."

        scope.launch {
            val query = LyricsQuery(
                songId = "$artist - $title",
                origin = Origin.LOCAL,
                title = title,
                artists = listOf(artist),
                duration = 213.seconds,
            )
            result.textContent = try {
                finder.find(query, wanted = LyricsSync.WORD)
                    ?.let { "${it.source}, timed by ${it.sync}\n\n${parseLyrics(it.text).text}" }
                    ?: "No source has lyrics for $title"
            } catch (e: LyricsException) {
                "Couldn't reach every source: ${e.cause}"
            }
        }
    })
}
