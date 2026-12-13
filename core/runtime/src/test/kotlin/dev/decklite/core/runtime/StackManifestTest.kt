package dev.decklite.core.runtime

import dev.decklite.core.runtime.stack.StackManifest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StackManifestTest {

    @Test
    fun `ids are unique and the required set is part of the manifest`() {
        val ids = StackManifest.ALL.map { it.id }
        assertEquals(ids.size, ids.distinct().size)
        assertTrue(ids.containsAll(StackManifest.REQUIRED_IDS))
    }

    @Test
    fun `every production asset is https with a pinned size and hash`() {
        StackManifest.ALL.forEach { asset ->
            assertTrue("${asset.id} must use https", asset.url.startsWith("https://"))
            assertTrue("${asset.id} must have a size", asset.sizeBytes > 0)
            assertEquals("${asset.id} hash length", 64, asset.sha256.length)
            assertEquals(asset.sha256.lowercase(), asset.sha256)
        }
    }

    @Test
    fun `dxvk tags map to the pinned releases`() {
        assertEquals(StackManifest.DXVK_27, StackManifest.dxvkIdForTag("2.7.1"))
        assertEquals(StackManifest.DXVK_110, StackManifest.dxvkIdForTag("1.10.3"))
        assertNull(StackManifest.dxvkIdForTag("3.2.1"))
        assertNull(StackManifest.dxvkIdForTag(null))
    }

    @Test
    fun `box64 comes from Debian and not from the x86 library bundles`() {
        assertEquals(StackManifest.BOX64_BINARY, StackManifest.byId(StackManifest.BOX64))
        assertTrue(StackManifest.BOX64_BINARY.url.contains("snapshot.debian.org"))
        assertTrue(StackManifest.BOX64_BINARY.fileName.endsWith("arm64.deb"))
        assertEquals(StackManifest.BOX64_BINARY.kind, dev.decklite.core.runtime.stack.StackAsset.Kind.DEB)
    }

    @Test
    fun `lookup of an unknown component fails`() {
        val error = runCatching { StackManifest.byId("nope") }.exceptionOrNull()
        assertTrue(error is IllegalArgumentException)
    }

    @Test
    fun `release tarballs that wrap everything in one directory ask to strip it`() {
        assertTrue(StackManifest.WINE_BUILD.stripSingleRoot)
        assertTrue(StackManifest.DXVK_2_7_1.stripSingleRoot)
        assertNotEquals(StackManifest.DXVK_27, StackManifest.DXVK_110)
    }
}
