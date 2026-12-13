package dev.decklite.core.runtime

import dev.decklite.core.runtime.steam.SteamAccounts
import dev.decklite.core.runtime.steam.SteamLibrary
import dev.decklite.core.runtime.steam.SteamManifest
import dev.decklite.core.runtime.steam.Vdf
import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SteamFilesTest {

    private fun tempDir(): File = Files.createTempDirectory("decklite-steam").toFile()

    private val loginUsers = """
        "users"
        {
            "76561198000000001"
            {
                "AccountName"     "decklite"
                "PersonaName"     "DeckLite Tester"
                "RememberPassword" "1"
                "Timestamp"       "1700000000"
                "MostRecent"      "1"
            }
            "76561198000000002"
            {
                "AccountName"     "other"
                "PersonaName"     "Other User"
                "MostRecent"      "0"
            }
        }
    """.trimIndent()

    @Test
    fun `vdf reads nested blocks and escapes`() {
        val tree = Vdf.parse(
            """
            // comment
            "root"
            {
                "plain" "value"
                "quote" "a \"quoted\" word"
                "nested" { "one" "1" }
            }
            """.trimIndent(),
        )
        val root = Vdf.map(tree["root"])
        assertEquals("value", Vdf.string(root, "plain"))
        assertEquals("a \"quoted\" word", Vdf.string(root, "quote"))
        assertEquals("1", Vdf.string(Vdf.map(root["nested"]), "one"))
    }

    @Test
    fun `accounts are sorted with the most recent first`() {
        val file = File(tempDir(), "loginusers.vdf")
        file.writeText(loginUsers)

        val accounts = SteamAccounts.read(file)

        assertEquals(2, accounts.size)
        assertEquals("76561198000000001", accounts[0].steamId)
        assertEquals("DeckLite Tester", accounts[0].displayName)
        assertTrue(accounts[0].mostRecent)
        assertFalse(accounts[1].mostRecent)
    }

    @Test
    fun `missing login file means signed out`() {
        assertTrue(SteamAccounts.read(File(tempDir(), "none.vdf")).isEmpty())
    }

    @Test
    fun `library lists installed app manifests only`() {
        val apps = File(tempDir(), "steamapps")
        apps.mkdirs()
        File(apps, "appmanifest_570.acf").writeText(
            """
            "AppState"
            {
                "appid"     "570"
                "name"      "Dota 2"
                "StateFlags" "4"
                "SizeOnDisk" "32212254720"
            }
            """.trimIndent(),
        )
        File(apps, "appmanifest_400.acf").writeText(
            """
            "AppState"
            {
                "appid"     "400"
                "name"      "Portal"
                "StateFlags" "1026"
                "SizeOnDisk" "0"
            }
            """.trimIndent(),
        )
        File(apps, "libraryfolders.vdf").writeText("\"libraryfolders\" { }")

        val games = SteamLibrary.scan(apps)

        assertEquals(1, games.size)
        assertEquals(570L, games[0].appId)
        assertEquals("Dota 2", games[0].name)
        assertEquals(30_720L, games[0].sizeMb)
    }

    @Test
    fun `steam installer must be a pe file of a sane size`() {
        assertTrue(SteamManifest.headerLooksValid(byteArrayOf('M'.code.toByte(), 'Z'.code.toByte()), 2_380_800))
        assertFalse(SteamManifest.headerLooksValid(byteArrayOf('M'.code.toByte(), 'Z'.code.toByte()), 10))
        assertFalse(SteamManifest.headerLooksValid(byteArrayOf(0, 0), 2_380_800))
        assertEquals(3, SteamManifest.LAUNCH_FLAGS.size)
        assertFalse(SteamManifest.LAUNCH_FLAGS.contains("-noreactlogin"))
    }
}
