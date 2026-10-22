package io.github.matchaparfait.classcue.android

import java.io.ByteArrayInputStream
import org.junit.Assert.*
import org.junit.Test

class BoundedMediaStreamTest {
    @Test fun rangeStartIsAppliedExactlyOnceByWebView() {
        val stream = BoundedMediaStream(ByteArrayInputStream(ByteArray(200) { it.toByte() }), 132)
        assertEquals(132, stream.available())
        assertEquals(100L, stream.skip(100))
        assertEquals(32, stream.available())
        assertArrayEquals(ByteArray(32) { (it + 100).toByte() }, stream.readBytes())
        assertEquals(-1, stream.read())
    }
    @Test fun fullReadAndEmptyRead() {
        val stream = BoundedMediaStream(ByteArrayInputStream("abc".toByteArray()), 3)
        assertEquals(0, stream.read(ByteArray(0), 0, 0))
        assertEquals("abc", String(stream.readBytes()))
    }
    @Test fun skipIsClampedAndCannotGoBackwards() {
        val stream = BoundedMediaStream(ByteArrayInputStream(ByteArray(100)), 20)
        assertEquals(0L, stream.skip(-5))
        assertEquals(20L, stream.skip(200))
        assertEquals(-1, stream.read())
    }
    @Test fun underlyingStreamClosedOnce() {
        var count = 0
        val input = object : ByteArrayInputStream(ByteArray(1)) { override fun close() { count++ } }
        BoundedMediaStream(input, 1).close()
        assertEquals(1, count)
    }
}
