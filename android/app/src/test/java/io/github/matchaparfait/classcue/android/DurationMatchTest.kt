package io.github.matchaparfait.classcue.android

import org.junit.Assert.*
import org.junit.Test

class DurationMatchTest {
    @Test fun exactMatch() { assertEquals(0L, DurationMatch.difference(1000, 1000)); assertNull(DurationMatch.warning(0)) }
    @Test fun actualDeviceNineMillisecondDifference() {
        val delta = DurationMatch.difference(3070850, 3070859)
        assertEquals(-9L, delta)
        assertNotNull(DurationMatch.warning(delta))
    }
    @Test fun oneMillisecondNeedsNoWarning() { assertNull(DurationMatch.warning(DurationMatch.difference(1001, 1000))) }
    @Test fun bothToleranceBoundariesAccepted() {
        assertEquals(100L, DurationMatch.difference(1100, 1000))
        assertEquals(-100L, DurationMatch.difference(900, 1000))
    }
    @Test fun outsideToleranceRejected() {
        assertThrows(IllegalArgumentException::class.java) { DurationMatch.difference(1101, 1000) }
        assertThrows(IllegalArgumentException::class.java) { DurationMatch.difference(899, 1000) }
    }
    @Test fun invalidDurationsRejected() {
        assertThrows(IllegalArgumentException::class.java) { DurationMatch.difference(0, 1) }
        assertThrows(IllegalArgumentException::class.java) { DurationMatch.difference(3600001, 3600000) }
    }
}
