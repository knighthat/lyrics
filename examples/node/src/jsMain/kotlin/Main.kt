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
import kotlin.time.Duration.Companion.seconds

/** Node.js: `../gradlew :node:jsNodeProductionRun`. Finds the lyrics of a made up query and prints them. */
fun main() {
    val client = HttpClient()
    val json = Json { ignoreUnknownKeys = true }
    val finder = LyricsFinder(
        listOf(
            LrcLibSource(client, json, "LyricsExample/1.0 (https://example.com)"),
            BetterLyricsSource(client, json),
            LyricsPlusSource(client, json),
        )
    )
    val query = LyricsQuery(
        songId = "Rick Astley - Never Gonna Give You Up",
        origin = Origin.LOCAL,
        title = "Never Gonna Give You Up",
        artists = listOf("Rick Astley"),
        duration = 213.seconds,
    )

    MainScope().launch {
        try {
            val found = finder.find(query, wanted = LyricsSync.WORD)
            if (found == null) println("No source has lyrics for ${query.title}")
            else println("${found.source}, timed by ${found.sync}\n\n${parseLyrics(found.text).text}")
        } catch (e: LyricsException) {
            println("Couldn't reach every source: ${e.cause}")
        } finally {
            client.close()
        }
    }
}
