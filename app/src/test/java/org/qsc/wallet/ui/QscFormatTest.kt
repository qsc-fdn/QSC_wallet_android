package org.qsc.wallet.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class QscFormatTest {

    @Test
    fun formatsShorAsQsc() {
        assertEquals("0", formatQsc(0))
        assertEquals("1", formatQsc(1_000_000_000))
        assertEquals("0.000000001", formatQsc(1))
        assertEquals("12.5", formatQsc(12_500_000_000))
    }

    @Test
    fun groupsWholePart() {
        assertEquals("1,234.5", formatQscGrouped(1_234_500_000_000))
        assertEquals("0.5", formatQscGrouped(500_000_000))
    }

    @Test
    fun parsesExactAmounts() {
        assertEquals(0L, parseQsc("0"))
        assertEquals(1_000_000_000L, parseQsc("1"))
        assertEquals(1_500_000_000L, parseQsc("1.5"))
        assertEquals(1_000_000_000_000L, parseQsc("1,000"))
        assertEquals(1L, parseQsc("0.000000001"))
    }

    @Test
    fun rejectsInvalidAmounts() {
        assertNull(parseQsc(""))
        assertNull(parseQsc("abc"))
        assertNull(parseQsc("-1"))
        assertNull(parseQsc("1.0000000001"))
        assertNull(parseQsc("1.2.3"))
    }
}
