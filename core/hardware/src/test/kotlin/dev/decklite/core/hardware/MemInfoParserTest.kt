package dev.decklite.core.hardware

import dev.decklite.core.hardware.parse.MemInfoParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MemInfoParserTest {

    private val sample = """
        MemTotal:        3821360 kB
        MemFree:          128460 kB
        MemAvailable:    1122344 kB
        Buffers:           28104 kB
        Cached:           918220 kB
        SwapTotal:       2097148 kB
        SwapFree:        1048576 kB
    """.trimIndent()

    @Test
    fun `parses memtotal and memavailable`() {
        val info = MemInfoParser.parse(sample)
        assertEquals(3_821_360L, info.totalKb)
        assertEquals(1_122_344L, info.availableKb)
        assertEquals(128_460L, info.memFreeKb)
    }

    @Test
    fun `derives available ram when memavailable is missing`() {
        val old = """
            MemTotal:        3821360 kB
            MemFree:          128460 kB
            Buffers:           28000 kB
            Cached:           900000 kB
        """.trimIndent()
        val info = MemInfoParser.parse(old)
        assertEquals(1_056_460L, info.availableKb)
    }

    @Test
    fun `missing values stay null`() {
        val info = MemInfoParser.parse("MemTotal: 1000 kB")
        assertEquals(1000L, info.totalKb)
        assertNull(info.availableKb)
        assertNull(info.memFreeKb)
    }

    @Test
    fun `empty input is safe`() {
        assertNull(MemInfoParser.parse(null).totalKb)
        assertNull(MemInfoParser.parse("").totalKb)
    }
}
