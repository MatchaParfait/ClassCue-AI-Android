package io.github.matchaparfait.classcue.android

import java.io.InputStream

/** WebView seeks the stream; enforce the requested end without pre-skipping its start. */
class BoundedMediaStream(private val input: InputStream, endExclusive: Long) : InputStream() {
    private var remaining = endExclusive
    override fun read(): Int {
        if (remaining <= 0) return -1
        val value = input.read()
        if (value >= 0) remaining--
        return value
    }
    override fun read(buffer: ByteArray, offset: Int, count: Int): Int {
        if (count == 0) return 0
        if (remaining <= 0) return -1
        val n = input.read(buffer, offset, minOf(count.toLong(), remaining).toInt())
        if (n > 0) remaining -= n
        return n
    }
    override fun available() = minOf(remaining, Int.MAX_VALUE.toLong()).toInt()
    override fun skip(count: Long): Long {
        val skipped = input.skip(count.coerceIn(0, remaining))
        remaining -= skipped
        return skipped
    }
    override fun close() { input.close() }
}
