package dev.decklite.core.runtime

import dev.decklite.core.runtime.stack.StackManifest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DxvkTagTest {

    @Test
    fun `the device release tag selects its stack build`() {
        // DxvkRelease.tag keeps the upstream "v" prefix; the stack id does not.
        assertEquals(StackManifest.DXVK_27, StackManifest.dxvkIdForTag("v2.7.1"))
        assertEquals(StackManifest.DXVK_110, StackManifest.dxvkIdForTag("v1.10.3"))
        assertEquals(StackManifest.DXVK_27, StackManifest.dxvkIdForTag("2.7.1"))
    }

    @Test
    fun `unknown and missing tags select nothing`() {
        assertNull(StackManifest.dxvkIdForTag(null))
        assertNull(StackManifest.dxvkIdForTag("v9.9.9"))
    }
}
