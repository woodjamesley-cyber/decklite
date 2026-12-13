# Wine stack (Phase 3A)

DeckLite runs x86_64 Windows programs on an ARM64 device with three layers:

```
Windows game (.exe, x86_64)          PE, loaded by Wine
        │
Wine 12.0-rc2 amd64                  x86_64 Linux ELF, loaded by Box64
        │
Box64 0.4.3 arm64                    native aarch64 ELF, run by PRoot in the guest
        │
Debian 12 arm64 root filesystem      glibc, /bin/sh, the dynamic loader
        │
PRoot                                ptrace-based, no root, packaged in the APK
```

The guest keeps an **arm64 system base** and an **x86_64 Wine layer**, which is the layout
used by Winlator and other Box64 front ends. Box64 wraps the host libc, so Wine does not need
an x86_64 glibc in the guest; the bundled x86_64 libraries cover the other shared objects
Wine and games load.

## Pinned components

| Component | Version | Source | SHA-256 |
| --- | --- | --- | --- |
| Box64 | 0.4.3-3 arm64 `.deb` | Debian snapshot, 2026-12-13 | `136cf47a…e1bdbf` |
| Box64 x86_64 libraries | 0.4.4 | `ptitSeb/box64` release bundle | `1d4a8787…2fcff0` |
| Wine | 12.0-rc2 amd64 WoW64 | `Kron4ek/Wine-Builds` | `f4b0b25f…233421` |
| DXVK | 2.7.1 | `doitsujin/dxvk` | `d85ce7c7…3d513ce87` |
| DXVK | 1.10.3 | `doitsujin/dxvk` | `8d1a3c91…6fd53c6` |

Box64 is not part of the upstream release bundle: `ptitSeb/box64` publishes x86 libraries and
RPM bundles, not an aarch64 glibc executable. The Debian package is used instead, taken from
the snapshot service so the exact bytes stay addressable after the archive moves on.

## Layout on the device

```
files/stack/box64/usr/bin/box64                         28 MB, aarch64, glibc
files/stack/box64/usr/lib/binfmt.d/box64.conf
files/stack/box64-x86-libs/usr/lib/box64-x86_64-linux-gnu/   235 x86_64 libraries
files/stack/wine/bin/wine                               x86_64 WoW64
files/stack/wine/lib/wine/                              Wine modules and PE DLLs
files/stack/dxvk-2.7.1/x32, x64/                        DXVK DLLs
```

The host `stack/` directory is bound into the guest as `/opt/decklite` with PRoot `-b`, so
the guest paths are stable:

| Guest path | Meaning |
| --- | --- |
| `/opt/decklite/box64/usr/bin/box64` | translator |
| `/opt/decklite/box64-x86-libs/usr/lib/box64-x86_64-linux-gnu` | `BOX64_LD_LIBRARY_PATH` |
| `/opt/decklite/wine/bin/wine` | Wine launcher |
| `/opt/decklite/dxvk-<version>` | DXVK release for this Vulkan level |

## Install flow

1. The view model asks the generator which DXVK release matches the device Vulkan level.
2. `StackInstaller` downloads each missing component to `files/downloads/`, resuming with a
   `Range` request and retrying transient failures.
3. The finished file must match the pinned SHA-256, otherwise it is deleted and the install
   fails without touching the installed copy.
4. The archive is unpacked into `stack/<id>.staging`. `.deb` is read as `ar` and its
   `data.tar.xz` is extracted; tarballs go straight through the reader, which detects gzip and
   xz from the first bytes.
5. A marker with the manifest version and the hash is written, then the directory is renamed
   to `stack/<id>`. A component with a matching marker is not downloaded again.

All parts total about 147 MB compressed and about 950 MB installed, so free space is checked
before the first byte is downloaded: three times the archive size plus 256 MB.

## Prefix and DXVK (Phase 3B)

`WinePrefixLayout` describes the prefix at `files/stack/prefix/wine`
(`/opt/decklite/prefix/wine` in the guest). `wineboot -u` creates it. `DxvkDeployment` copies
the five DXVK DLLs of the matching release into `drive_c/windows/system32` (x86_64) and, when
Wine created `syswow64`, the 32-bit set there. A marker `.decklite-dxvk` records the version,
so a second run skips the copy. Wine loads those DLLs because the launch environment sets
`WINEDLLOVERRIDES=d3d8,d3d9,d3d10core,d3d11,dxgi=n,b`.

DXVK still needs a Vulkan driver. The guest has none yet (Turnip is not installed), so DXVK
cannot create a device and 3D games do not render. Steam's software CEF window is unaffected.

## What is not verified

- Wine has never run on a phone. The probe (`box64 wine --version`) needs a device.
- The x86_64 library bundle has no x86_64 `libc.so.6` or `ld-linux-x86-64.so.2`; Box64 is
  expected to wrap the host libc, as it does in Winlator. This is unproven on this stack.
- Prefix creation, `wineboot` and the DXVK copy are implemented and unit tested, but Wine has
  never started on a device.
- Turnip and the Vulkan driver are still missing, so DXVK cannot create a device yet.
- The display layer is Xvfb with software rendering; see [steam.md](steam.md).
