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

import io.ktor.util.logging.KtorSimpleLogger
import kotlinx.coroutines.CancellationException
import me.knighthat.kreate.common.LyricsProvider
import me.knighthat.kreate.common.LyricsSync

private val logger = KtorSimpleLogger("me.knighthat.lyrics.LyricsFinder")

/**
 * No source had lyrics for the song, and at least one couldn't be reached, so asking again later
 * may find them.
 *
 * @param cause what the first failing source threw, the others are suppressed in it
 */
class LyricsException(cause: Throwable) : Exception("Couldn't reach every lyrics source", cause)

/**
 * Finds lyrics by asking [sources] one after another, in the order given. They are never asked at
 * the same time, some services limit how often a client may ask.
 */
class LyricsFinder(val sources: List<LyricsSource>) {

    /** @return the source of [provider], `null` when there is none */
    fun source(provider: LyricsProvider): LyricsSource? =
        sources.firstOrNull { it.provider == provider }

    /**
     * Stops at the first lyrics timed at least as finely as [wanted]. When no source has those, it
     * gives the most finely timed lyrics found, from the earliest source among equals. A source
     * that fails is skipped.
     *
     * @param exclude providers whose sources aren't asked, like one already asked
     * @return `null` when no source has lyrics for the song
     * @throws LyricsException when nothing was found and a source failed
     */
    suspend fun find(
        query: LyricsQuery,
        wanted: LyricsSync = LyricsSync.WORD,
        exclude: Set<LyricsProvider> = emptySet(),
    ): FoundLyrics? {
        var best: FoundLyrics? = null
        var failure: Throwable? = null

        for (source in sources) {
            if (source.provider in exclude) continue

            val found = try {
                source.find(query)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logger.warn("${source.provider} couldn't look up ${query.songId}", e)
                failure?.addSuppressed(e) ?: run { failure = e }
                null
            } ?: continue

            if (found.sync >= wanted) return found
            if (best == null || found.sync > best.sync) best = found
        }

        return best ?: failure?.let { throw LyricsException(it) }
    }
}
