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

import java.io.ByteArrayOutputStream
import java.util.zip.Deflater
import java.util.zip.DeflaterOutputStream
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertFailsWith

/** Checks [inflateZlib] against what Java's zlib compresses. */
class InflateTest {

    private fun deflate(data: ByteArray, level: Int, strategy: Int): ByteArray {
        val deflater = Deflater(level).apply { setStrategy(strategy) }
        val out = ByteArrayOutputStream()
        DeflaterOutputStream(out, deflater).use { it.write(data) }
        deflater.end()
        return out.toByteArray()
    }

    @Test
    fun readsEveryKindOfBlock() {
        val random = Random(1)
        val inputs = listOf(
            ByteArray(0),
            "a".encodeToByteArray(),
            "la la la ".repeat(20_000).encodeToByteArray(),
            random.nextBytes(200_000),
            ByteArray(300_000) { (random.nextInt(12) * random.nextInt(12)).toByte() },
        )
        // Stored blocks at level 0, fixed codes and dynamic ones
        for (input in inputs)
            for (level in listOf(0, 1, 6, 9))
                for (strategy in listOf(Deflater.DEFAULT_STRATEGY, Deflater.HUFFMAN_ONLY))
                    assertContentEquals(input, inflateZlib(deflate(input, level, strategy)))
    }

    @Test
    fun refusesDamagedData() {
        val data = deflate("la la la".encodeToByteArray(), 6, Deflater.DEFAULT_STRATEGY)

        assertFailsWith<IllegalArgumentException> { inflateZlib(data.copyOf(data.size - 3)) }
        assertFailsWith<IllegalArgumentException> {
            inflateZlib(data.copyOf().also { it[it.lastIndex]++ })
        }
        assertFailsWith<IllegalArgumentException> { inflateZlib(ByteArray(20)) }
    }
}
