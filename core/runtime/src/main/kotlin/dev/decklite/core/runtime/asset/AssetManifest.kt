package dev.decklite.core.runtime.asset

/**
 * A downloadable runtime file. Every entry carries the SHA-256 published for that exact
 * file, so a download can never be installed without an integrity check.
 *
 * Plain HTTP is only accepted by [dev.decklite.core.runtime.net.ResumableDownloader] when it
 * is explicitly enabled, which the manifest test and the network tests rely on.
 */
data class AssetSpec(
    val id: String,
    val url: String,
    val sha256: String,
    val sizeBytes: Long,
    val fileName: String,
    val kind: AssetKind,
) {
    init {
        require(id.isNotBlank()) { "id must not be blank" }
        require(url.startsWith("https://") || url.startsWith("http://")) {
            "URL must be absolute, got '$url'"
        }
        require(SHA256_HEX.matches(sha256)) { "sha256 must be 64 lowercase hex characters" }
        require(sizeBytes > 0) { "sizeBytes must be positive" }
        require(fileName.matches(FILE_NAME)) { "fileName must be a plain file name, got '$fileName'" }
    }

    val sha256Prefix: String get() = sha256.take(12)

    companion object {
        private val SHA256_HEX = Regex("[0-9a-f]{64}")
        private val FILE_NAME = Regex("[A-Za-z0-9._+-]{1,128}")
    }
}

enum class AssetKind {
    ROOTFS_TAR_GZ,
}

/**
 * Pinned runtime assets.
 *
 * The Alpine minirootfs is published by the Alpine Linux project on its CDN. The SHA-256
 * below is the digest of the exact file this version was tested with; a newer Alpine point
 * release is a new entry, not a silent replacement.
 */
object AssetManifest {

    /** Bump when the asset list or the install layout changes. Stored in the install marker. */
    const val VERSION = "phase2-1"

    const val ROOTFS_ASSET_ID = "alpine-minirootfs-3.25.0-aarch64"

    val ROOTFS = AssetSpec(
        id = ROOTFS_ASSET_ID,
        url = "https://dl-cdn.alpinelinux.org/alpine/v3.25/releases/aarch64/" +
            "alpine-minirootfs-3.25.0-aarch64.tar.gz",
        sha256 = "d5b86450b26f7c28fd3a9384615e5b7054d1fb16addcabd8444478598dfb7672",
        sizeBytes = 4_043_683,
        fileName = "alpine-minirootfs-3.25.0-aarch64.tar.gz",
        kind = AssetKind.ROOTFS_TAR_GZ,
    )

    val ALL: List<AssetSpec> = listOf(ROOTFS)

    /** PRoot version packaged in the APK by `tools/fetch-runtime.sh`. Shown in diagnostics. */
    const val PROOT_VERSION = "5.1.107.105"

    fun byId(id: String): AssetSpec =
        ALL.firstOrNull { it.id == id } ?: throw IllegalArgumentException("Unknown asset id '$id'")
}
