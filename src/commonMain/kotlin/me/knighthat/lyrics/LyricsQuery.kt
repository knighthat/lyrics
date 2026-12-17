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

import me.knighthat.kreate.common.Origin
import kotlin.time.Duration

/**
 * The song to find lyrics for. A source of the song's [origin] can look it up by [songId]; the
 * others search by its title, artists, album and duration.
 *
 * @property songId id of the song at its [origin]
 * @property artists names of the artists, the main one first
 * @property album name of the album, `null` when it has none or it isn't known
 * @property duration length of the song, `null` when unknown; searches use it to tell versions
 * of a song apart
 */
data class LyricsQuery(
    val songId: String,
    val origin: Origin,
    val title: String,
    val artists: List<String> = emptyList(),
    val album: String? = null,
    val duration: Duration? = null,
)
