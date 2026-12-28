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

import me.knighthat.kreate.common.LyricsProvider
import me.knighthat.kreate.common.LyricsSync

/**
 * Somewhere lyrics can be found, like a lyrics service or the song's own origin. Ask them all
 * through [LyricsFinder].
 *
 * Like providers, [find] is main-safe: it reads and parses the answer off the caller's thread.
 */
interface LyricsSource {

    /** Which provider this source fetches from, each has at most one source. */
    val provider: LyricsProvider

    /**
     * @return `null` when the source has no lyrics for the song, or can't look up songs like it
     * @throws Exception when the source can't be reached or its answer can't be read
     */
    suspend fun find(query: LyricsQuery): FoundLyrics?
}

/**
 * Lyrics a [LyricsSource] found.
 *
 * @property text the lyrics as the source gave them: plain text, LRC, KRC, TTML or the source's JSON
 * @property sync how finely [text] is timed
 * @property source the provider of the source that found them
 * @property credit who the source names as the provider of the lyrics, as it words it, like
 * "Source: Musixmatch"; show it with the lyrics. `null` when it names no one
 */
data class FoundLyrics(
    val text: String,
    val sync: LyricsSync,
    val source: LyricsProvider,
    val credit: String? = null,
)
