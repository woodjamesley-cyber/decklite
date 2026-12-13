package dev.decklite.core.runtime.asset

/**
 * Anonymous pull credentials for a container registry.
 *
 * The blob endpoint of a registry answers 401 without a bearer token even for public images,
 * so the downloader asks [tokenUrl] first. The scope is the repository the token is valid for,
 * for example `library/debian`.
 */
data class RegistryCredentials(
    val tokenUrl: String,
    val scope: String,
) {
    init {
        require(tokenUrl.startsWith("https://") || tokenUrl.startsWith("http://")) {
            "tokenUrl must be absolute, got '$tokenUrl'"
        }
        require(scope.isNotBlank()) { "scope must not be blank" }
    }
}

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
    val credentials: RegistryCredentials? = null,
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
 * The root filesystem is the arm64 layer of the official `debian:bookworm-slim` image. The
 * image is pinned by digest, so the same layer bytes are served forever even when the tag
 * moves to a newer build:
 *
 *  - image: `library/debian`, tag `bookworm-slim`, arm64 manifest
 *    `sha256:2c7d65beae867ab7d97e2dac88cd42dc17224fe1bc8e763c350bc2ce34962a1f`
 *  - single layer, `sha256:7f1aa0b5…c02f8e`, 28 144 305 bytes, gzip tar of 100 270 080 bytes
 *
 * The layer digest is both the blob path in the registry and the SHA-256 of the bytes, so the
 * download is verified by the same value that identifies it.
 */
object AssetManifest {

    /** Bump when the asset list or the install layout changes. Stored in the install marker. */
    const val VERSION = "phase2-2"

    const val ROOTFS_ASSET_ID = "debian-bookworm-slim-arm64"

    /** Pinned image reference, kept for documentation and diagnostics. */
    const val ROOTFS_IMAGE =
        "library/debian@sha256:2c7d65beae867ab7d97e2dac88cd42dc17224fe1bc8e763c350bc2ce34962a1f"

    const val ROOTFS_LAYER_DIGEST =
        "7f1aa0b5c351d0542b2066749ed47608e5873bcdd1fd14f4df6f0a05cac02f8e"

    val ROOTFS = AssetSpec(
        id = ROOTFS_ASSET_ID,
        url = "https://registry-1.docker.io/v2/library/debian/blobs/sha256:$ROOTFS_LAYER_DIGEST",
        sha256 = ROOTFS_LAYER_DIGEST,
        sizeBytes = 28_144_305,
        fileName = "debian-bookworm-slim-arm64.tar.gz",
        kind = AssetKind.ROOTFS_TAR_GZ,
        credentials = RegistryCredentials(
            tokenUrl = "https://auth.docker.io/token?service=registry.docker.io" +
                "&scope=repository:library/debian:pull",
            scope = "library/debian",
        ),
    )

    val ALL: List<AssetSpec> = listOf(ROOTFS)

    /** PRoot version packaged in the APK by `tools/fetch-runtime.sh`. Shown in diagnostics. */
    const val PROOT_VERSION = "5.1.107.105"

    fun byId(id: String): AssetSpec =
        ALL.firstOrNull { it.id == id } ?: throw IllegalArgumentException("Unknown asset id '$id'")
}
