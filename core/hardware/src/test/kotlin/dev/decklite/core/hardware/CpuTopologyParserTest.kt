package dev.decklite.core.hardware

import dev.decklite.core.hardware.parse.CpuTopologyParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CpuTopologyParserTest {

    @Test
    fun `parses contiguous range`() {
        assertEquals(8, CpuTopologyParser.parsePossibleCpus("0-7\n"))
    }

    @Test
    fun `parses split ranges`() {
        assertEquals(8, CpuTopologyParser.parsePossibleCpus("0-3,4-7"))
    }

    @Test
    fun `parses single cpu`() {
        assertEquals(1, CpuTopologyParser.parsePossibleCpus("0"))
    }

    @Test
    fun `rejects malformed input`() {
        assertNull(CpuTopologyParser.parsePossibleCpus(null))
        assertNull(CpuTopologyParser.parsePossibleCpus(""))
        assertNull(CpuTopologyParser.parsePossibleCpus("a-b"))
        assertNull(CpuTopologyParser.parsePossibleCpus("7-3"))
        assertNull(CpuTopologyParser.parsePossibleCpus("0-3,4-seven"))
    }
}
