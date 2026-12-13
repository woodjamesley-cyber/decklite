# DeckLite

DeckLite is an open Android front end for running Windows games on ARM64 Android handhelds
and phones. It is built for 4 GB–6 GB budget devices, not flagships.

**Status: Phase 2 only.** This repository contains the architecture, the hardware profiler,
the low-spec configuration generator, and the Linux runtime bootstrapper (rootfs download,
verified extraction, PRoot lifecycle). The Wine layer, the graphics pipeline, the game library
and the overlay do not exist yet and are not claimed to work.

The runtime has never been started on a phone. It builds, its tests pass, and the PRoot
binaries are packaged into the APK, but no device run has been done.

## What Phase 1 does

- Reads real device data: Android API level, kernel version, ABIs, CPU model and core count,
  page size, RAM, free storage, GPU vendor (with a confidence level), Vulkan hardware version
  and level, battery temperature.
- Keeps detection separate from configuration generation.
- Produces a deterministic launch configuration for Box64 or FEX-Emu, Wine, DXVK and the
  Vulkan driver selection.
- Refuses to emit an environment variable that is not in `EnvVarDictionary`, and refuses
  values outside the upstream documented range.
- Shows the result in a small landscape Compose screen.

## What Phase 2 does

- Downloads the pinned Debian 12 (bookworm-slim) arm64 root filesystem from the Docker
  registry: an anonymous pull token first, then the image layer blob, with `Range` resume,
  retry and a SHA-256 check. The image is pinned by digest, so the bytes cannot change. An
  interrupted download continues where it stopped.
- Extracts the tarball with a streaming ustar/pax reader. Absolute paths, `..` escapes and
  writes through symlinks are rejected; device nodes are skipped and counted.
- Installs into `rootfs/guest.staging` first, writes `.decklite-install.json`, and only then
  renames the directory to `rootfs/guest`. A killed install never leaves a half rootfs that
  looks ready; the next attempt discards the staging directory.
- Checks free space before it starts and reports `NotInstalled`, `Ready` or `Broken` from the
  marker, including the manifest version.
- Builds the documented PRoot command line
  (`--kill-on-exit -r ROOTFS -w /root -0 -b /dev -b /proc -b /sys`) with a clean environment.
- Runs it as a managed child process with a log file, a live output flow and a stop call.
- Shows a Runtime section in the UI: install or reinstall, progress, PRoot probe output
  (`cat /etc/os-release; uname -m`), stop.

## Modules

```
app/                  Compose diagnostics UI, view model, manifest
core/config/           Pure Kotlin: models, classifier, env dictionary, generator, JSON
core/hardware/         Android probe, /proc parsers, GPU detection, normaliser, profiler
core/runtime/          Assets, resumable download, tar extraction, install, PRoot, processes
```

`core/config` has no Android dependency, so its tests run on a plain JVM.
`core/hardware` keeps Android calls inside `AndroidHardwareProbe`; all parsing and
normalisation is pure Kotlin and unit tested. `core/runtime` keeps the archive, download,
install and argument-building logic free of Android types so it is unit tested on a JVM;
`RuntimeManager` is the only class that touches a `Context`.

## PRoot binaries

PRoot is a separate program, and Android 10+ refuses to execute files from the app data
directory. The binaries are therefore packaged as `jniLibs` with `useLegacyPackaging = true`,
which puts them in the app's native library directory, an execute-allowed location.

They are not stored in this repository. Fetch and patch them before a build:

```bash
bash tools/fetch-runtime.sh
```

The script downloads three pinned Termux debs, verifies their SHA-256 values, extracts
`proot` and `loader`, renames them to `libproot.so` and `libproot_loader.so`, and rewrites the
`libtalloc.so.2` entry in `DT_NEEDED` to the packaged `libtalloc.so`. It writes four files into
`app/src/main/jniLibs/arm64-v8a/`, all ignored by git. Without them the APK still builds, and
`RuntimeManager` reports `Broken` with the missing file names.

Pinned versions: PRoot 5.1.107.105, libtalloc 2.5.0, libandroid-shmem 0.7. The root filesystem
is the arm64 layer of `debian:bookworm-slim`, pinned by image digest; its SHA-256 is in
`AssetManifest`. The layer is 28.1 MB compressed and about 103 MB installed.

The packaged ELF files have 16 KB `PT_LOAD` alignment, so they also load on Android 15
devices with 16 KB pages. This was checked with `readelf`, not on such a device.

## Requirements

- JDK 17
- Gradle 8.9
- Android SDK platform 34 and build-tools 34.0.0
- An `ANDROID_HOME` environment variable, or `sdk.dir` in `local.properties`
- Device: Android 10 (API 29) or newer, ARM64

## Build

```bash
export ANDROID_HOME="$HOME/Android/Sdk"
export JAVA_HOME=/path/to/jdk-17

bash tools/fetch-runtime.sh
gradle :core:config:test :core:hardware:testDebugUnitTest :core:runtime:testDebugUnitTest
gradle :app:assembleDebug
```

The Gradle wrapper scripts are generated on demand, because the wrapper jar is a binary
artifact that is not stored in this repository:

```bash
gradle wrapper --gradle-version 8.9
./gradlew :app:assembleDebug
```

The APK is written to `app/build/outputs/apk/debug/app-debug.apk`:

```bash
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

A release build needs a signing configuration that is not part of this repository:

```bash
gradle :app:assembleRelease
```

GitHub Actions fetches PRoot, runs all unit tests, builds the debug APK and uploads it on
every push to `main`.

## Device support rules

| Rule | Reason |
| --- | --- |
| ARM64 only | Box64 and FEX translate x86_64 to ARM64 |
| Vulkan 1.1 or newer | DXVK 1.10.3, the oldest supported release, needs Vulkan 1.1 |
| 3.5 GB usable RAM minimum | Wine plus DXVK needs memory; below that the class is MINIMAL |
| 5 GB usable RAM for BALANCED | 4 GB phones report about 3.6–3.9 GB usable |

DXVK selection: Vulkan 1.3 and newer selects DXVK 2.7.1. Vulkan 1.1 and 1.2 select
DXVK 1.10.3, the last release that runs on Vulkan 1.1.

Graphics driver selection:

- Adreno: Turnip is planned. The isolated ICD is installed in Phase 3. Until then the Android
  vendor Vulkan driver stays active. Nothing is replaced.
- Mali, Xclipse, PowerVR, unknown: the Android vendor Vulkan driver is used as is. Turnip
  does not support these GPUs.

See [docs/detection-limits.md](docs/detection-limits.md) for what Android does not report, and
[docs/environment-variables.md](docs/environment-variables.md) for the environment variable
sources.

## Known limitations

- The runtime has never been installed or started on a phone. PRoot on Android 10+ with a
  non-rooted app is the main open risk; the first real check is the "Test PRoot" button.
- The guest is Debian 12 arm64 with glibc. Wine will run as x86_64 under Box64, so Phase 3
  adds the x86_64 Wine files to the same guest.
- No Wine, Box64, FEX or Turnip binary is downloaded yet.
- FEX is only selected when a runtime check reports an installed FEX binary. Otherwise the
  generator falls back to Box64 and says so.
- `BOX64_LD_LIBRARY_PATH` and other rootfs path variables are not generated yet.
- The app has no game library, no launcher and no overlay yet.

## License

MIT. See [LICENSE](LICENSE). Box64, FEX-Emu, Wine, DXVK, Mesa and the Linux root filesystem
are separate programs with their own licenses; they are not part of this repository.

## Roadmap

1. Architecture, hardware detection and configuration generation (done)
2. Linux runtime, rootfs bootstrapper, resumable verified downloads, PRoot lifecycle (done)
3. Native graphics and display pipeline, Turnip integration, DXVK setup
4. Compose console interface, library scanner, Room database, direct launching
5. Quick access menu, performance HUD, virtual controller, gyroscope mapping
6. Controller forwarding, thermal handling, benchmarking, stability
