package dev.decklite.core.hardware

import dev.decklite.core.hardware.parse.CpuInfoParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CpuInfoParserTest {

    private val qualcommSample = """
        processor	: 0
        BogoMIPS	: 38.40
        Features	: fp asimd evtstrm aes pmull sha1 sha2 crc32
        CPU implementer	: 0x41
        CPU architecture: 8
        CPU variant	: 0x0
        CPU part	: 0xd03
        CPU revision	: 4

        processor	: 1
        BogoMIPS	: 38.40
        Features	: fp asimd evtstrm aes pmull sha1 sha2 crc32
        CPU implementer	: 0x41
        CPU architecture: 8
        CPU variant	: 0x0
        CPU part	: 0xd03
        CPU revision	: 4

        Hardware	: Qualcomm Technologies, Inc SM6375
    """.trimIndent()

    @Test
    fun `parses qualcomm arm64 cpuinfo`() {
        val info = CpuInfoParser.parse(qualcommSample)
        assertEquals("Qualcomm Technologies, Inc SM6375", info.hardware)
        assertEquals("0x41", info.implementer)
        assertEquals("8", info.architectureLine)
        assertEquals(2, info.reportedProcessorEntries)
        assertEquals("Qualcomm Technologies, Inc SM6375", info.bestModel)
    }

    @Test
    fun `parses armv7 style processor line`() {
        val text = """
            Processor	: ARMv7 Processor rev 4 (v7l)
            processor	: 0
            processor	: 1

            Hardware	: MT6765
        """.trimIndent()
        val info = CpuInfoParser.parse(text)
        assertEquals("ARMv7 Processor rev 4 (v7l)", info.processor)
        assertEquals(2, info.reportedProcessorEntries)
        assertEquals("MT6765", info.bestModel)
    }

    @Test
    fun `hidden hardware line gives null model`() {
        val text = """
            processor	: 0
            CPU implementer	: 0x41
            CPU architecture: 8
        """.trimIndent()
        val info = CpuInfoParser.parse(text)
        assertNull(info.hardware)
        assertNull(info.bestModel)
        assertEquals(1, info.reportedProcessorEntries)
    }

    @Test
    fun `empty or null input is safe`() {
        assertNull(CpuInfoParser.parse(null).bestModel)
        assertNull(CpuInfoParser.parse("").bestModel)
        assertNull(CpuInfoParser.parse("garbage without separator").bestModel)
    }
}
