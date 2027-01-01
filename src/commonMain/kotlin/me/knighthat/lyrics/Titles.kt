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

/** Also the full-width ones of Chinese and Japanese titles. */
private val BRACKETS = Regex("""\([^)]*\)|\[[^\]]*\]|（[^）]*）|【[^】]*】""")

/**
 * A title or a name to compare what a search found with: without what's in brackets, like
 * "(Remastered)", punctuation, spaces and case.
 */
internal fun String.simplified(): String =
    replace(BRACKETS, "").ifBlank { this }.lowercase().filter { it.isLetterOrDigit() }
