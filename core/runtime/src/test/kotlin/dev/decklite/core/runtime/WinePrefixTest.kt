package dev.decklite.core.runtime

import dev.decklite.core.runtime.prefix.DxvkDeployment
import dev.decklite.core.runtime.prefix.WinePrefixLayout
import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WinePrefixTest {

    private fun tempDir(): File = Files.createTempDirectory("decklite-prefix").toFile()

    private fun makePrefix(root: File): File {
        val prefix = File(root, "prefix/wine")
        File(prefix, "drive_c/windows/system32").mkdirs()
        File(prefix, "drive_c/windows/syswow64").mkdirs()
        File(prefix, "system.reg").writeText("WINE REGISTRY Version 2\n")
        return prefix
    }

    @Test
    fun `layout points into the stack directory`() {
        val root = tempDir()
        val layout = WinePrefixLayout(root)
        assertEquals(File(root, "prefix/wine"), layout.dir)
        assertEquals(File(root, "prefix/wine/drive_c/Program Files (x86)/Steam/steam.exe"), layout.steamExe)
        assertFalse(layout.isCreated())
    }

    @Test
    fun `created only when system reg and system32 exist`() {
        val root = tempDir()
        val layout = WinePrefixLayout(root)
        layout.dir.mkdirs()
        File(layout.dir, "system.reg").writeText("x")
        assertFalse("system32 is still missing", layout.isCreated())
        layout.system32.mkdirs()
        assertTrue(layout.isCreated())
    }

    @Test
    fun `deploy copies both architectures and writes the marker`() {
        val root = tempDir()
        val prefix = makePrefix(root)
        val dxvk = File(root, "dxvk-2.7.1")
        File(dxvk, "x64").mkdirs()
        File(dxvk, "x32").mkdirs()
        DxvkDeployment.DLL_NAMES.forEach { name ->
            File(dxvk, "x64/$name").writeText("64 $name")
            File(dxvk, "x32/$name").writeText("32 $name")
        }

        val result = DxvkDeployment.deploy(prefix, dxvk, "2.7.1")

        assertEquals(5, result.x64)
        assertEquals(5, result.x32)
        assertEquals(10, result.copied)
        assertEquals("64 d3d11.dll", File(prefix, "drive_c/windows/system32/d3d11.dll").readText())
        assertEquals("32 dxgi.dll", File(prefix, "drive_c/windows/syswow64/dxgi.dll").readText())
        assertEquals("2.7.1", DxvkDeployment.installedVersion(prefix))
    }

    @Test
    fun `deploy without a 32-bit directory still copies the 64-bit set`() {
        val root = tempDir()
        val prefix = makePrefix(root)
        File(prefix, "drive_c/windows/syswow64").deleteRecursively()
        val dxvk = File(root, "dxvk")
        File(dxvk, "x64").mkdirs()
        DxvkDeployment.DLL_NAMES.forEach { File(dxvk, "x64/$it").writeText("dll") }

        val result = DxvkDeployment.deploy(prefix, dxvk, "1.10.3")

        assertEquals(5, result.x64)
        assertEquals(0, result.x32)
        assertNull(DxvkDeployment.installedVersion(File(root, "other")))
    }

    @Test(expected = java.io.IOException::class)
    fun `deploy fails without a prefix`() {
        val root = tempDir()
        val dxvk = File(root, "dxvk")
        File(dxvk, "x64").mkdirs()
        DxvkDeployment.deploy(File(root, "missing"), dxvk, "2.7.1")
    }
}
