package io.github.matchaparfait.classcue.android

import org.junit.Assert.*
import org.junit.Test

class ByteRangeTest {
    @Test fun full() { assertEquals(ByteRange(0, 99), ByteRange.parse(null, 100)) }
    @Test fun beginning() { assertEquals(ByteRange(0, 9), ByteRange.parse("bytes=0-9", 100)) }
    @Test fun openEnd() { assertEquals(ByteRange(90, 99), ByteRange.parse("bytes=90-", 100)) }
    @Test fun suffix() { assertEquals(ByteRange(90, 99), ByteRange.parse("bytes=-10", 100)) }
    @Test fun clamp() { assertEquals(ByteRange(90, 99), ByteRange.parse("bytes=90-1000", 100)) }
    @Test fun longValues() { assertEquals(3000000000, ByteRange.parse("bytes=0-", 3000000000).length) }
    @Test fun invalid() {
        for (range in listOf("bytes=100-", "bytes=10-9", "bytes=-", "bytes=0-1,5-6", "bytes=-0", "invalid")) {
            assertThrows(Exception::class.java) { ByteRange.parse(range, 100) }
        }
    }
}
