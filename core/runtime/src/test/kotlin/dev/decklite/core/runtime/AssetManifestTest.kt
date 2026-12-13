package dev.decklite.core.runtime

import dev.decklite.core.runtime.asset.AssetManifest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AssetManifestTest {

    @Test
    fun `every asset is https and pinned`() {
        AssetManifest.ALL.forEach { asset ->
            assertTrue(asset.url.startsWith("https://"))
            assertEquals(64, asset.sha256.length)
            assertTrue(asset.sha256.all { it in "0123456789abcdef" })
            assertTrue(asset.sizeBytes > 0)
            assertTrue(asset.fileName.isNotBlank())
        }
    }

    @Test
    fun `asset ids are unique`() {
        val ids = AssetManifest.ALL.map { it.id }
        assertEquals(ids.size, ids.toSet().size)
    }

    @Test
    fun `rootfs entry is the pinned debian layer`() {
        val rootfs = AssetManifest.ROOTFS
        assertEquals(AssetManifest.ROOTFS_ASSET_ID, rootfs.id)
        assertTrue(rootfs.url.startsWith("https://registry-1.docker.io/"))
        assertTrue(rootfs.url.endsWith(AssetManifest.ROOTFS_LAYER_DIGEST))
        assertEquals(AssetManifest.ROOTFS_LAYER_DIGEST, rootfs.sha256)
        assertTrue(rootfs.fileName.endsWith(".tar.gz"))
        assertEquals(rootfs, AssetManifest.byId(AssetManifest.ROOTFS_ASSET_ID))
    }

    @Test
    fun `rootfs uses https registry credentials for the debian repository`() {
        val credentials = AssetManifest.ROOTFS.credentials
        assertTrue(credentials != null)
        assertTrue(credentials!!.tokenUrl.startsWith("https://auth.docker.io/"))
        assertEquals("library/debian", credentials.scope)
        assertTrue(AssetManifest.ROOTFS_IMAGE.startsWith("library/debian@sha256:"))
    }

    @Test
    fun `unknown id is rejected`() {
        val error = runCatching { AssetManifest.byId("debian-rootfs") }.exceptionOrNull()
        assertTrue(error is IllegalArgumentException)
    }

    @Test
    fun `asset spec rejects relative urls and bad hashes`() {
        val relative = runCatching {
            dev.decklite.core.runtime.asset.AssetSpec(
                id = "test",
                url = "file.tar.gz",
                sha256 = "0".repeat(64),
                sizeBytes = 10,
                fileName = "file.tar.gz",
                kind = dev.decklite.core.runtime.asset.AssetKind.ROOTFS_TAR_GZ,
            )
        }.exceptionOrNull()
        assertTrue(relative is IllegalArgumentException)

        val shortHash = runCatching {
            dev.decklite.core.runtime.asset.AssetSpec(
                id = "test",
                url = "https://example.com/file.tar.gz",
                sha256 = "abc",
                sizeBytes = 10,
                fileName = "file.tar.gz",
                kind = dev.decklite.core.runtime.asset.AssetKind.ROOTFS_TAR_GZ,
            )
        }.exceptionOrNull()
        assertTrue(shortHash is IllegalArgumentException)
    }
}
