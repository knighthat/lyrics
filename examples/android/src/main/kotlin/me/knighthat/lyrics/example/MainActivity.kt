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

import android.app.Activity
import android.os.Bundle
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import io.ktor.client.HttpClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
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

/** Asks for a title and an artist, and shows the lyrics found. */
class MainActivity : Activity() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    // One client for the whole app, it keeps its connections open
    private val client = HttpClient()
    private val finder by lazy {
        val json = Json { ignoreUnknownKeys = true }
        LyricsFinder(
            listOf(
                LrcLibSource(client, json, "LyricsExample/1.0 (https://example.com)"),
                BetterLyricsSource(client, json),
                LyricsPlusSource(client, json),
            )
        )
    }

    private lateinit var result: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val title = EditText(this).apply { setText("Never Gonna Give You Up") }
        val artist = EditText(this).apply { setText("Rick Astley") }
        result = TextView(this)

        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 96, 48, 48)
            addView(title)
            addView(artist)
            addView(Button(this@MainActivity).apply {
                text = "Find lyrics"
                setOnClickListener { find(title.text.toString(), artist.text.toString()) }
            })
            addView(ScrollView(this@MainActivity).apply { addView(result) })
        })
    }

    override fun onDestroy() {
        scope.cancel()
        client.close()
        super.onDestroy()
    }

    private fun find(title: String, artist: String) {
        show("Looking...")
        scope.launch {
            val query = LyricsQuery(
                songId = "$artist - $title",
                origin = Origin.LOCAL,
                title = title,
                artists = listOf(artist),
                duration = 213.seconds,
            )
            val text = try {
                finder.find(query, wanted = LyricsSync.WORD)
                    ?.let { "${it.source}, timed by ${it.sync}\n\n${parseLyrics(it.text).text}" }
                    ?: "No source has lyrics for $title"
            } catch (e: LyricsException) {
                "Couldn't reach every source: ${e.cause}"
            }
            show(text)
        }
    }

    private fun show(text: String) = runOnUiThread { result.text = text }
}
