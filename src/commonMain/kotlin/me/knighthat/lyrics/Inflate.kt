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

/*
 * Just enough of zlib (RFC 1950) and DEFLATE (RFC 1951) to read KRC lyrics: what Kotlin has for
 * it doesn't reach every target of the library, JavaScript and Wasm have none.
 */

/** Far more than any lyrics, so a broken or hostile answer can't fill the memory. */
private const val MAX_SIZE = 4 * 1024 * 1024

/** The longest code of DEFLATE, in bits. */
private const val MAX_BITS = 15

private val LENGTH_BASE = intArrayOf(
    3, 4, 5, 6, 7, 8, 9, 10, 11, 13, 15, 17, 19, 23, 27, 31,
    35, 43, 51, 59, 67, 83, 99, 115, 131, 163, 195, 227, 258,
)
private val LENGTH_EXTRA = intArrayOf(
    0, 0, 0, 0, 0, 0, 0, 0, 1, 1, 1, 1, 2, 2, 2, 2, 3, 3, 3, 3, 4, 4, 4, 4, 5, 5, 5, 5, 0,
)
private val DISTANCE_BASE = intArrayOf(
    1, 2, 3, 4, 5, 7, 9, 13, 17, 25, 33, 49, 65, 97, 129, 193, 257, 385, 513, 769,
    1025, 1537, 2049, 3073, 4097, 6145, 8193, 12289, 16385, 24577,
)
private val DISTANCE_EXTRA = intArrayOf(
    0, 0, 0, 0, 1, 1, 2, 2, 3, 3, 4, 4, 5, 5, 6, 6, 7, 7, 8, 8, 9, 9, 10, 10, 11, 11, 12, 12, 13, 13,
)

/** The order the lengths of the code length code are written in. */
private val CODE_LENGTH_ORDER =
    intArrayOf(16, 17, 18, 0, 8, 7, 9, 6, 10, 5, 11, 4, 12, 3, 13, 2, 14, 1, 15)

/**
 * Decompresses zlib data.
 *
 * @throws IllegalArgumentException when it isn't zlib data, is cut off or damaged
 */
internal fun inflateZlib(data: ByteArray): ByteArray {
    require(data.size > 6) { "Not zlib data" }
    val method = data[0].toInt() and 0xFF
    val flags = data[1].toInt() and 0xFF
    // DEFLATE, a header that checks out, and no preset dictionary
    require(method and 0x0F == 8 && (method * 256 + flags) % 31 == 0 && flags and 0x20 == 0) {
        "Not zlib data"
    }

    val input = BitReader(data, 2)
    val output = Output()
    do {
        val last = input.bits(1) == 1
        when (input.bits(2)) {
            0 -> stored(input, output)
            1 -> compressed(input, output, FIXED_LITERALS, FIXED_DISTANCES)
            2 -> {
                val (literals, distances) = dynamicCodes(input)
                compressed(input, output, literals, distances)
            }
            else -> throw IllegalArgumentException("Unknown kind of DEFLATE block")
        }
    } while (!last)

    val result = output.toByteArray()
    input.align()
    var checksum = 0
    repeat(4) { checksum = (checksum shl 8) or input.bits(8) }
    require(checksum == adler32(result)) { "Damaged zlib data" }
    return result
}

/** Reads bits, the least significant of each byte first. */
private class BitReader(private val data: ByteArray, private var position: Int) {

    private var buffer = 0
    private var buffered = 0

    fun bits(count: Int): Int {
        while (buffered < count) {
            require(position < data.size) { "Cut off zlib data" }
            buffer = buffer or ((data[position++].toInt() and 0xFF) shl buffered)
            buffered += 8
        }
        val value = buffer and ((1 shl count) - 1)
        buffer = buffer ushr count
        buffered -= count
        return value
    }

    /** Skips to the next whole byte. */
    fun align() {
        buffer = 0
        buffered = 0
    }
}

private class Output {

    private var bytes = ByteArray(8 * 1024)
    var size = 0
        private set

    fun add(byte: Byte) {
        require(size < MAX_SIZE) { "Too much zlib data" }
        if (size == bytes.size) bytes = bytes.copyOf(size * 2)
        bytes[size++] = byte
    }

    /** Repeats [length] bytes starting [distance] back, which may overlap what it adds. */
    fun repeatBack(distance: Int, length: Int) {
        require(distance <= size) { "Damaged zlib data" }
        repeat(length) { add(bytes[size - distance]) }
    }

    fun toByteArray(): ByteArray = bytes.copyOf(size)
}

/**
 * A canonical Huffman code, known by the length of each symbol's code, 0 for symbols without one.
 */
private class Huffman(lengths: IntArray) {

    private val counts = IntArray(MAX_BITS + 1)
    private val symbols = IntArray(lengths.size)

    init {
        lengths.forEach { counts[it]++ }
        counts[0] = 0
        val offsets = IntArray(MAX_BITS + 1)
        for (length in 1 until MAX_BITS) offsets[length + 1] = offsets[length] + counts[length]
        lengths.forEachIndexed { symbol, length ->
            if (length != 0) symbols[offsets[length]++] = symbol
        }
    }

    fun read(input: BitReader): Int {
        var code = 0
        var first = 0
        var index = 0
        for (length in 1..MAX_BITS) {
            code = code or input.bits(1)
            val count = counts[length]
            if (code - first < count) return symbols[index + code - first]
            index += count
            first = (first + count) shl 1
            code = code shl 1
        }
        throw IllegalArgumentException("Damaged zlib data")
    }
}

private val FIXED_LITERALS = Huffman(
    IntArray(288) {
        when {
            it < 144 -> 8
            it < 256 -> 9
            it < 280 -> 7
            else -> 8
        }
    }
)
private val FIXED_DISTANCES = Huffman(IntArray(30) { 5 })

private fun stored(input: BitReader, output: Output) {
    input.align()
    val length = input.bits(16)
    require(input.bits(16) == length xor 0xFFFF) { "Damaged zlib data" }
    repeat(length) { output.add(input.bits(8).toByte()) }
}

/** The codes a block brings with it, for literals and lengths, and for distances. */
private fun dynamicCodes(input: BitReader): Pair<Huffman, Huffman> {
    val literals = input.bits(5) + 257
    val distances = input.bits(5) + 1
    val codes = input.bits(4) + 4

    val codeLengths = IntArray(CODE_LENGTH_ORDER.size)
    repeat(codes) { codeLengths[CODE_LENGTH_ORDER[it]] = input.bits(3) }
    val lengthCode = Huffman(codeLengths)

    // Both codes are written as one run of lengths
    val lengths = IntArray(literals + distances)
    var i = 0
    while (i < lengths.size) {
        val symbol = lengthCode.read(input)
        if (symbol < 16) {
            lengths[i++] = symbol
            continue
        }
        var value = 0
        val times = when (symbol) {
            16 -> {
                require(i > 0) { "Damaged zlib data" }
                value = lengths[i - 1]
                3 + input.bits(2)
            }
            17 -> 3 + input.bits(3)
            else -> 11 + input.bits(7)
        }
        require(i + times <= lengths.size) { "Damaged zlib data" }
        repeat(times) { lengths[i++] = value }
    }
    return Huffman(lengths.copyOfRange(0, literals)) to
            Huffman(lengths.copyOfRange(literals, lengths.size))
}

private fun compressed(input: BitReader, output: Output, literals: Huffman, distances: Huffman) {
    while (true) {
        val symbol = literals.read(input)
        if (symbol == 256) return
        if (symbol < 256) {
            output.add(symbol.toByte())
            continue
        }

        val i = symbol - 257
        require(i < LENGTH_BASE.size) { "Damaged zlib data" }
        val length = LENGTH_BASE[i] + input.bits(LENGTH_EXTRA[i])
        val d = distances.read(input)
        require(d < DISTANCE_BASE.size) { "Damaged zlib data" }
        output.repeatBack(DISTANCE_BASE[d] + input.bits(DISTANCE_EXTRA[d]), length)
    }
}

private fun adler32(data: ByteArray): Int {
    var a = 1
    var b = 0
    for (byte in data) {
        a = (a + (byte.toInt() and 0xFF)) % 65521
        b = (b + a) % 65521
    }
    return (b shl 16) or a
}
