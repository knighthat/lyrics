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
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import me.knighthat.kreate.common.LyricsSync
import me.knighthat.kreate.common.Origin
import me.knighthat.lyrics.BetterLyricsSource
import me.knighthat.lyrics.LrcLibSource
import me.knighthat.lyrics.LyricsException
import me.knighthat.lyrics.LyricsFinder
import me.knighthat.lyrics.LyricsPlusSource
import me.knighthat.lyrics.LyricsQuery
import me.knighthat.lyrics.PlainLyrics
import me.knighthat.lyrics.SyncedLyrics
import me.knighthat.lyrics.parseLyrics
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/**
 * A desktop or server app. Finds the lyrics of a song and prints them:
 *
 *     ../gradlew :jvm:run --args="'Never Gonna Give You Up' 'Rick Astley' 213"
 *
 * The title, the main artist and the length in seconds are all optional. The length helps tell
 * versions of a song apart.
 */
fun main(args: Array<String>) {
    val title = args.getOrElse(0) { "Never Gonna Give You Up" }
    val artist = args.getOrElse(1) { "Rick Astley" }
    val duration = args.getOrNull(2)?.toIntOrNull()?.seconds ?: 213.seconds

    // The library takes the app's client, so the app decides the engine, timeouts and proxy
    HttpClient().use { client ->
        val json = Json { ignoreUnknownKeys = true }

        // They are asked in this order, the first with the timing wanted wins
        val finder = LyricsFinder(
            listOf(
                LrcLibSource(client, json, "LyricsExample/1.0 (https://example.com)"),
                BetterLyricsSource(client, json),
                LyricsPlusSource(client, json),
            )
        )
        val query = LyricsQuery(
            songId = "$artist - $title",
            origin = Origin.LOCAL,
            title = title,
            artists = listOf(artist),
            duration = duration,
        )

        runBlocking {
            val found = try {
                finder.find(query, wanted = LyricsSync.WORD)
            } catch (e: LyricsException) {
                // Nothing was found and a source couldn't be reached, so asking later may help
                println("Couldn't reach every source: ${e.cause}")
                return@runBlocking
            }
            if (found == null) {
                println("No source has lyrics for $title")
                return@runBlocking
            }

            println("From ${found.source}, timed by ${found.sync}${found.credit?.let { ", $it" } ?: ""}\n")
            when (val lyrics = parseLyrics(found.text)) {
                is PlainLyrics -> println(lyrics.text)
                is SyncedLyrics -> lyrics.lines.forEach { line ->
                    val text = if (line.background) "(${line.text})" else line.text
                    println("[${line.start.clock()}] $text")
                    // Word timing, when the source has it
                    if (line.words.isNotEmpty())
                        println("           " + line.words.joinToString("") { "${it.text.trim()}@${it.start.clock()} " })
                }
            }
        }
    }
}

/** `mm:ss.cc`, as in LRC. */
private fun Duration.clock(): String {
    val centis = inWholeMilliseconds / 10
    fun Long.pad() = toString().padStart(2, '0')
    return "${(centis / 6000).pad()}:${(centis / 100 % 60).pad()}.${(centis % 100).pad()}"
}
