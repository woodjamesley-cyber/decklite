package dev.decklite.core.config

import dev.decklite.core.config.env.EnvVarDictionary
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EnvVarDictionaryTest {

    @Test
    fun `every entry has a documentation link`() {
        EnvVarDictionary.all().forEach { spec ->
            assertTrue(spec.documentation.startsWith("https://"))
            assertTrue(spec.name.isNotBlank())
            assertTrue(spec.component.isNotBlank())
        }
    }

    @Test
    fun `names are unique`() {
        val names = EnvVarDictionary.all().map { it.name }
        assertEquals(names.size, names.toSet().size)
    }

    @Test
    fun `unknown variable is rejected`() {
        assertFalse(EnvVarDictionary.isSupported("BOX64_MAGIC"))
        assertNotNull(runCatching { EnvVarDictionary.requireSpec("BOX64_MAGIC") }.exceptionOrNull())
    }

    @Test
    fun `out of range value is rejected`() {
        assertNotNull(runCatching { EnvVarDictionary.validate("BOX64_DYNAREC_BIGBLOCK", "9") }.exceptionOrNull())
        assertNotNull(runCatching { EnvVarDictionary.validate("WINEARCH", "win16") }.exceptionOrNull())
        EnvVarDictionary.validate("BOX64_DYNAREC_BIGBLOCK", "3")
    }

    @Test
    fun `blank value is rejected`() {
        assertNotNull(runCatching { EnvVarDictionary.validate("WINEPREFIX", " ") }.exceptionOrNull())
    }

    @Test
    fun `documented ranges match upstream`() {
        assertTrue(EnvVarDictionary.requireSpec("BOX64_LOG").allowedValues!!.containsAll(listOf("0", "1", "2", "3")))
        assertTrue(EnvVarDictionary.requireSpec("BOX64_DYNAREC_STRONGMEM").allowedValues!!.contains("4"))
        assertTrue(EnvVarDictionary.requireSpec("BOX64_DYNAREC_SAFEFLAGS").allowedValues!!.containsAll(listOf("0", "1", "2")))
    }
}
