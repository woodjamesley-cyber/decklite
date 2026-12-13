# DeckLite

DeckLite is an open Android front end for running Windows games on ARM64 Android handhelds
and phones. It is built for 4 GB–6 GB budget devices, not flagships.

**Status: Phase 1 only.** This repository currently contains the architecture, the hardware
profiler, the low-spec configuration generator and their unit tests. The Linux runtime, the
Wine layer, the graphics pipeline, the game library and the overlay do not exist yet and are
not claimed to work.

## What Phase 1 does

- Reads real device data: Android API level, kernel version, ABIs, CPU model and core count,
  page size, RAM, free storage, GPU vendor (with a confidence level), Vulkan hardware version
  and level, battery temperature.
- Keeps detection separate from configuration generation.
- Produces a deterministic launch configuration for Box64 or FEX-Emu, Wine, DXVK and the
  Vulkan driver selection.
- Refuses to emit an environment variable that is not in
  `EnvVarDictionary`, and refuses values outside the upstream documented range.
- Shows the result in a small landscape Compose screen.

## Modules

```
app/                  Compose diagnostics UI, view model, manifest
core/config/           Pure Kotlin: models, classifier, env dictionary, generator, JSON
core/hardware/         Android probe, /proc parsers, GPU detection, normaliser, profiler
```

`core/config` has no Android dependency, so its tests run on a plain JVM.
`core/hardware` keeps Android calls inside `AndroidHardwareProbe`; all parsing and
normalisation is pure Kotlin and unit tested.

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

gradle :core:config:test :core:hardware:testDebugUnitTest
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

GitHub Actions builds and uploads the debug APK on every push to `main`. The APK can be
downloaded from the workflow run page.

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

- Adreno: Turnip is planned. The isolated ICD is installed in Phase 3. Until then, and in
  every Phase 1 build, the Android vendor Vulkan driver stays active. Nothing is replaced.
- Mali, Xclipse, PowerVR, unknown: the Android vendor Vulkan driver is used as is. Turnip
  does not support these GPUs.

## What Android does not expose

| Metric | Limitation | Phase 1 behaviour |
| --- | --- | --- |
| GPU vendor and renderer | No public API. `GL_RENDERER` needs an EGL context | Vendor is inferred from `ro.hardware.egl` and SoC properties, with a `ValueSource` |
| Vulkan extensions | Needs the Vulkan loader through JNI | Reported as `null`, never faked |
| Actual GPU utilisation | Not exposed per process | Not reported at all |
| Global ZRAM and swap | Root only | Not touched; no claim is made |
| Other processes' rendering settings | Not permitted | Not implemented |

## Verified environment variables

Every variable the generator can emit is registered in
`core/config/src/main/kotlin/dev/decklite/core/config/env/EnvVarDictionary.kt` with a link to
the upstream document and, where the tool defines one, the allowed value range:

- Box64: `docs/USAGE.md` and `docs/gen/usage.json` in `ptitSeb/box64`
- FEX-Emu: `FEXCore/Source/Interface/Config/Config.json.in` and the FEX wiki
- Wine: Wine environment variable wiki
- DXVK: `doitsujin/dxvk` README
- Mesa: `docs.mesa3d.org/envvars.html`, Turnip `TU_DEBUG` flags, Zink documentation
- Vulkan loader: `VK_DRIVER_FILES` (the loader documents `VK_ICD_FILENAMES` as deprecated)

`BOX64_PROFILE`, `GALLIUM_DRIVER`, `ZINK_DESCRIPTORS` and `MESA_GL_VERSION_OVERRIDE` are
registered but not emitted by the generator. Zink and VirGL are experimental and are not
wired in Phase 1.

## Known limitations

- No rootfs, Wine, Box64, FEX or Turnip binary is downloaded yet. The configuration describes
  the layout that Phase 2 will create.
- FEX is only selected when a runtime check reports an installed FEX binary. Otherwise the
  generator falls back to Box64 and says so.
- Turnip is never activated without a successful Vulkan device enumeration.
- GPU vendor detection is a heuristic on most devices. The UI shows whether the value is
  detected or inferred.
- `BOX64_LD_LIBRARY_PATH` and other rootfs path variables are not generated until Phase 2
  fixes the root filesystem layout.
- The app has no game library, no launcher and no overlay yet.

## License

MIT. See [LICENSE](LICENSE). Box64, FEX-Emu, Wine, DXVK, Mesa and the Linux root filesystem
are separate programs with their own licenses; they are not part of this repository.

## Roadmap

1. Architecture, hardware detection and configuration generation (this phase)
2. Linux runtime, rootfs bootstrapper, resumable verified downloads, PRoot lifecycle
3. Native graphics and display pipeline, Turnip integration, DXVK setup
4. Compose console interface, library scanner, Room database, direct launching
5. Quick access menu, performance HUD, virtual controller, gyroscope mapping
6. Controller forwarding, thermal handling, benchmarking, stability
