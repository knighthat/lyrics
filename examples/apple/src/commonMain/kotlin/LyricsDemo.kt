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

/**
 * What Swift sees of the library. `suspend` functions are awkward from Swift, so this turns them
 * into callbacks. It is shared by iOS, macOS, tvOS and watchOS apps.
 */
class LyricsDemo {

    private val scope = MainScope()
    private val client = HttpClient()
    private val finder = Json { ignoreUnknownKeys = true }.let { json ->
        LyricsFinder(
            listOf(
                LrcLibSource(client, json, "LyricsExample/1.0 (https://example.com)"),
                BetterLyricsSource(client, json),
                LyricsPlusSource(client, json),
            )
        )
    }

    fun find(title: String, artist: String, onResult: (String) -> Unit) {
        scope.launch {
            val query = LyricsQuery(
                songId = "$artist - $title",
                origin = Origin.LOCAL,
                title = title,
                artists = listOf(artist),
                duration = 213.seconds,
            )
            onResult(
                try {
                    finder.find(query, wanted = LyricsSync.WORD)
                        ?.let { "${it.source}, timed by ${it.sync}\n\n${parseLyrics(it.text).text}" }
                        ?: "No source has lyrics for $title"
                } catch (e: LyricsException) {
                    "Couldn't reach every source: ${e.cause}"
                }
            )
        }
    }
}
