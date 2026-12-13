package dev.decklite.core.runtime.steam

import java.io.File

data class SteamAccount(
    val steamId: String,
    val accountName: String?,
    val personaName: String?,
    val mostRecent: Boolean,
) {
    val displayName: String get() = personaName ?: accountName ?: "Steam account"
}

data class SteamGame(
    val appId: Long,
    val name: String,
    val installed: Boolean,
    val sizeBytes: Long,
) {
    val sizeMb: Long get() = sizeBytes / (1024 * 1024)
}

/**
 * Reads `config/loginusers.vdf`, which Steam writes on a successful sign-in.
 * The file also powers "remember me", so a non-empty list means the client is logged in.
 */
object SteamAccounts {

    fun read(file: File): List<SteamAccount> {
        if (!file.isFile) return emptyList()
        val root = runCatching { Vdf.parse(file.readText()) }.getOrNull() ?: return emptyList()
        val users = Vdf.map(root["users"])
        return users.mapNotNull { (id, value) ->
            val entry = Vdf.map(value)
            if (id.isBlank()) return@mapNotNull null
            SteamAccount(
                steamId = id,
                accountName = Vdf.string(entry, "AccountName"),
                personaName = Vdf.string(entry, "PersonaName"),
                mostRecent = Vdf.string(entry, "MostRecent") == "1",
            )
        }.sortedByDescending { it.mostRecent }
    }
}

/**
 * Reads the installed games from `steamapps/appmanifest_<appid>.acf`.
 * `StateFlags` 4 means fully installed; other values are downloads or updates.
 */
object SteamLibrary {

    fun scan(steamAppsDir: File): List<SteamGame> {
        val files = steamAppsDir.listFiles { file ->
            file.isFile && file.name.startsWith("appmanifest_") && file.name.endsWith(".acf")
        } ?: return emptyList()
        return files.mapNotNull { file -> readManifest(file) }
            .filter { it.installed }
            .sortedBy { it.name.lowercase() }
    }

    fun readManifest(file: File): SteamGame? {
        val root = runCatching { Vdf.parse(file.readText()) }.getOrNull() ?: return null
        val appState = Vdf.map(root["AppState"])
        val appId = Vdf.long(appState, "appid") ?: return null
        val name = Vdf.string(appState, "name") ?: return null
        val stateFlags = Vdf.long(appState, "StateFlags") ?: 0
        val size = Vdf.long(appState, "SizeOnDisk") ?: 0
        return SteamGame(
            appId = appId,
            name = name,
            installed = stateFlags == 4L,
            sizeBytes = size,
        )
    }
}
