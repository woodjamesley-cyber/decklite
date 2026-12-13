package dev.decklite.core.runtime.stack

import dev.decklite.core.runtime.archive.TarExtractor
import dev.decklite.core.runtime.asset.AssetKind
import dev.decklite.core.runtime.asset.AssetSpec
import java.io.File

/**
 * Pinned parts of the Wine stack.
 *
 * Every entry is an upstream file this build was tested with. The hashes were computed from
 * the downloaded bytes and are checked again on the device before anything is installed.
 *
 * Sources:
 *  - box64 0.4.3 arm64: Debian, `deb.debian.org`, taken from the immutable snapshot at
 *    `snapshot.debian.org/archive/debian/20261213T220000Z/pool/main/b/box64/`
 *  - box64 x86_64 libraries: the official `box64-bundle-x86-libs` release of v0.4.4
 *  - Wine 12.0-rc2 amd64 with WoW64: Kron4ek/Wine-Builds
 *  - DXVK 2.7.1 and 1.10.3: doitsujin/dxvk release tarballs
 */
object StackManifest {

    /** Bump when a component is replaced. Stored in each component marker. */
    const val VERSION = "phase3-1"

    const val BOX64 = "box64"
    const val BOX64_LIBS = "box64-x86-libs"
    const val WINE = "wine"
    const val DXVK_27 = "dxvk-2.7.1"
    const val DXVK_110 = "dxvk-1.10.3"

    val BOX64_BINARY: StackAsset = StackAsset(
        id = BOX64,
        displayName = "Box64 0.4.3",
        version = "0.4.3-3",
        url = "https://snapshot.debian.org/archive/debian/20261213T220000Z/" +
            "pool/main/b/box64/box64_0.4.3-3+dfsg-1_arm64.deb",
        sha256 = "136cf47a54345d180cdcdb61ac320717d50047d6c0d13ca5e3f6335cd7e1bdbf",
        sizeBytes = 3_620_708,
        fileName = "box64_0.4.3-3+dfsg-1_arm64.deb",
        kind = StackAsset.Kind.DEB,
    )

    val BOX64_X86_LIBS: StackAsset = StackAsset(
        id = BOX64_LIBS,
        displayName = "Box64 x86_64 libraries",
        version = "0.4.4",
        url = "https://github.com/ptitSeb/box64/releases/download/v0.4.4/" +
            "box64-bundle-x86-libs-v0.4.4.tar.gz",
        sha256 = "1d4a8787a8a92267c1be673ec194c69e3bb33d14c800575d94131084142fcff0",
        sizeBytes = 34_368_070,
        fileName = "box64-bundle-x86-libs-v0.4.4.tar.gz",
        kind = StackAsset.Kind.TAR_GZ,
    )

    val WINE_BUILD: StackAsset = StackAsset(
        id = WINE,
        displayName = "Wine 12.0-rc2 (amd64, WoW64)",
        version = "12.0-rc2",
        url = "https://github.com/Kron4ek/Wine-Builds/releases/download/12.0-rc2/" +
            "wine-12.0-rc2-amd64-wow64.tar.xz",
        sha256 = "f4b0b25f0814bbef17e272bca8bb689629540927802cfaef94675b9395233421",
        sizeBytes = 98_535_308,
        fileName = "wine-12.0-rc2-amd64-wow64.tar.xz",
        kind = StackAsset.Kind.TAR_XZ,
        stripSingleRoot = true,
    )

    val DXVK_2_7_1: StackAsset = StackAsset(
        id = DXVK_27,
        displayName = "DXVK 2.7.1",
        version = "2.7.1",
        url = "https://github.com/doitsujin/dxvk/releases/download/v2.7.1/dxvk-2.7.1.tar.gz",
        sha256 = "d85ce7c79f57ecd765aaa1b9e7007cb875e6fde9f6d331df799bce73d513ce87",
        sizeBytes = 10_310_666,
        fileName = "dxvk-2.7.1.tar.gz",
        kind = StackAsset.Kind.TAR_GZ,
        stripSingleRoot = true,
    )

    val DXVK_1_10_3: StackAsset = StackAsset(
        id = DXVK_110,
        displayName = "DXVK 1.10.3",
        version = "1.10.3",
        url = "https://github.com/doitsujin/dxvk/releases/download/v1.10.3/dxvk-1.10.3.tar.gz",
        sha256 = "8d1a3c912761b450c879f98478ae64f6f6639e40ce6848170a0f6b8596fd53c6",
        sizeBytes = 8_509_003,
        fileName = "dxvk-1.10.3.tar.gz",
        kind = StackAsset.Kind.TAR_GZ,
        stripSingleRoot = true,
    )

    val ALL: List<StackAsset> = listOf(BOX64_BINARY, BOX64_X86_LIBS, WINE_BUILD, DXVK_2_7_1, DXVK_1_10_3)

    /** Components without which Wine cannot start. DXVK is added per device. */
    val REQUIRED_IDS: List<String> = listOf(BOX64, BOX64_LIBS, WINE)

    fun byId(id: String): StackAsset =
        ALL.firstOrNull { it.id == id } ?: throw IllegalArgumentException("Unknown stack component '$id'")

    /**
     * The DXVK id that matches a `DxvkRelease` tag, or null when the tag is not pinned.
     * `DxvkRelease` stores the upstream tag (`v2.7.1`); the stack ids do not carry the `v`.
     */
    fun dxvkIdForTag(tag: String?): String? = when (tag?.removePrefix("v")) {
        "2.7.1" -> DXVK_27
        "1.10.3" -> DXVK_110
        else -> null
    }
}

/** One pinned download and how to unpack it. */
data class StackAsset(
    val id: String,
    val displayName: String,
    val version: String,
    val url: String,
    val sha256: String,
    val sizeBytes: Long,
    val fileName: String,
    val kind: Kind,
    /** Remove a single wrapping directory, as release tarballs usually have one. */
    val stripSingleRoot: Boolean = false,
) {
    enum class Kind { DEB, TAR_GZ, TAR_XZ }

    init {
        require(id.isNotBlank()) { "id must not be blank" }
        require(url.startsWith("https://") || url.startsWith("http://")) {
            "URL must be absolute, got '$url'"
        }
        require(SHA256_HEX.matches(sha256)) { "sha256 must be 64 lowercase hex characters" }
        require(sizeBytes > 0) { "sizeBytes must be positive" }
        require(fileName.matches(FILE_NAME)) { "fileName must be a plain file name" }
    }

    fun toDownloadSpec(): AssetSpec = AssetSpec(
        id = id,
        url = url,
        sha256 = sha256,
        sizeBytes = sizeBytes,
        fileName = fileName,
        kind = AssetKind.ROOTFS_TAR_GZ,
    )

    /** Extracts the archive into [destination], honouring [kind] and [stripSingleRoot]. */
    fun unpack(archive: File, destination: File, extractor: TarExtractor): TarExtractor.Result {
        destination.mkdirs()
        val target = if (stripSingleRoot) File(destination, "unpack") else destination
        target.mkdirs()
        val result = when (kind) {
            Kind.DEB -> extractor.extract(
                dev.decklite.core.runtime.archive.ArArchive.dataTar(archive),
                target,
            )
            else -> extractor.extract(archive, target)
        }
        if (stripSingleRoot) {
            val children = target.listFiles().orEmpty()
            val root = children.singleOrNull()?.takeIf { it.isDirectory }
                ?: throw java.io.IOException("${archive.name} does not have a single root directory")
            root.listFiles().orEmpty().forEach { child ->
                if (!child.renameTo(File(destination, child.name))) {
                    throw java.io.IOException("Cannot move ${child.name} out of ${root.name}")
                }
            }
            target.deleteRecursively()
        }
        return result
    }

    companion object {
        private val SHA256_HEX = Regex("[0-9a-f]{64}")
        private val FILE_NAME = Regex("[A-Za-z0-9._+-]{1,128}")
    }
}
