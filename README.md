# DeckLite

DeckLite is an open Android front end for running Windows games on ARM64 Android handhelds
and phones. It is built for 4 GB–6 GB budget devices, not flagships.

**Status: v1.0.2 development build.** The app installs a Debian 12 guest, the Wine stack,
a Wine prefix with DXVK, and the Windows Steam client. It shows Steam on a virtual X screen, so
you can sign in with Steam's own QR code, and it lists the games Steam has installed. It has a
boot screen, a logo and a three-tab console UI.

**Nothing in this project has been run on a phone yet.** It builds, 132 unit tests pass, and the
pinned Debian layer is unpacked by a test (3262 files, 505 symlinks, 2 hard links). PRoot, Box64,
Wine, Xvfb and Steam are unverified on real hardware. Treat this as a development build.

## What this build does

- Boots with a logo and a real start-up check: device profile, Linux runtime, Wine stack.
- Reads real device data: API level, kernel, ABIs, CPU, RAM, storage, GPU family, Vulkan level,
  battery temperature.
- Generates a launch configuration for Box64 (or FEX when it is verified), Wine, DXVK and the
  Vulkan driver choice. It only emits environment variables from `EnvVarDictionary`.
- Downloads the pinned Debian root filesystem and installs it in a staging directory with a
  SHA-256 check, then starts PRoot as a managed child process.
- Downloads the pinned Wine stack (Box64, x86_64 libraries, Wine 12.0-rc2, DXVK), verifies
  every file and unpacks `.deb`, `.tar.gz` and `.tar.xz`.
- Creates the Wine prefix with `wineboot` and copies the matching DXVK DLLs into `system32`
  and `syswow64`.
- Installs Steam with Valve's NSIS silent switch and starts it with the documented
  software-CEF flags.
- Runs a virtual 1280×720 X screen (Xvfb) inside the guest and shows it in the app. Taps become
  X pointer clicks; the keyboard box becomes `xdotool type`. This is how QR sign-in works.
- Reads `loginusers.vdf` and `appmanifest_*.acf` to show the signed-in account and the installed
  Steam games, and starts a game with `steam -applaunch <appid>`.

The first setup downloads about 1.4 GB: 28 MB root filesystem, 137 MB Wine stack, about 300 MB
of installed Steam plus the Debian display packages.

## What this build does not do

- **Turnip and the Vulkan driver are not installed.** The guest has no Vulkan device, so DXVK
  cannot create one and 3D games do not render. Steam's CEF window is software-rendered and
  works for sign-in and the library.
- The virtual screen is a setup and sign-in view, not a game stream. There is no GPU, audio,
  gamepad or overlay.
- Phases 5 and 6 of the roadmap (quick access menu, performance HUD, virtual controller,
  gyroscope, controller forwarding, thermal governor, benchmark) do not exist.
- The game library is read from Steam's files; there is no separate Room database or manual
  `.exe` launcher yet.
- Steam has no versioned installer. Its URL is pinned, its bytes are not; see
  [docs/steam.md](docs/steam.md).

## Fixes in v1.0.2

| Problem | Fix |
| --- | --- |
| Runtime install failed at `usr/bin/perl5.36.0 -> usr/bin/perl` | Android forbids hard links for apps (SELinux `neverallow`). The unpacker now stores a hard-linked entry as a second copy. A test unpacks the real layer. |
| `apt`/`dpkg` would fail on any guest hard link | PRoot now runs with `--link2symlink` by default. |
| The error text was cut off in Diagnostics | The full log is shown and a **Copy error** button copies it. |

## Fixes in v1.0.0

| Problem | Fix |
| --- | --- |
| Every download failed with `Permission denied (missing INTERNET permission?)` | The manifest now declares `INTERNET` (and `ACCESS_NETWORK_STATE`). |
| A failed download left the runtime as `broken` forever | `RuntimeManager` re-reads the real install state after a failure instead of storing the exception as a broken install. |
| The Wine stack never installed DXVK (`v2.7.1` did not match `2.7.1`) | `dxvkIdForTag` accepts the upstream `v` prefix; a test covers it. |
| PRoot could not find `libtalloc.so` / `libandroid-shmem.so` | The PRoot environment now sets `LD_LIBRARY_PATH` to the app's native library directory. |
| No app icon, no launch screen | Adaptive icon, vector logo, window background and Android 12 splash screen. |

## Steam and QR sign-in

1. Install the Linux runtime and the Wine stack once (one button on the Home tab).
2. Setup also installs the display packages, creates the prefix, copies DXVK and installs Steam.
3. Open the Steam tab and press **Start Steam**. Steam's sign-in window appears in the app.
4. Tap the QR symbol in the Steam window, then scan it with the **Steam Mobile App**.

Steam shows the QR on the device that is being signed in, so the scanner must be a second
device; the Steam app cannot scan its own screen. With one phone, use the keyboard box: tap the
username field, send the name, tap the password field, send the password, and approve the Steam
Guard prompt.

Detailed commands, packages and failure modes: [docs/steam.md](docs/steam.md).

## Modules

```
app/                  Compose console: boot screen, home, Steam, diagnostics; view model
core/config/          Pure Kotlin: models, classifier, env dictionary, generator, JSON
core/hardware/        Android probe, /proc parsers, GPU detection, normaliser, profiler
core/runtime/         Assets, download, tar/ar extraction, install, PRoot, prefix, display, Steam
```

`core/config` has no Android dependency. `core/hardware` keeps Android calls inside
`AndroidHardwareProbe`. `core/runtime` keeps archive, download, install, prefix, display and
Steam logic free of Android types; `RuntimeManager` is the only class that touches a `Context`.

## PRoot binaries

Android 10+ refuses to execute files from the app data directory, so PRoot is packaged as
`jniLibs` with `useLegacyPackaging = true`. The binaries are not stored in git:

```bash
bash tools/fetch-runtime.sh
```

The script downloads three pinned Termux debs, verifies their SHA-256, extracts `proot` and
`loader`, renames them to `libproot.so` and `libproot_loader.so`, and rewrites the
`libtalloc.so.2` entry in `DT_NEEDED`. Pinned versions: PRoot 5.1.107.105, libtalloc 2.5.0,
libandroid-shmem 0.7. The root filesystem is the arm64 layer of `debian:bookworm-slim`, pinned
by digest (28.1 MB compressed, about 103 MB installed).

## Build

```bash
export ANDROID_HOME="$HOME/Android/Sdk"
export JAVA_HOME=/path/to/jdk-17

bash tools/fetch-runtime.sh
gradle :core:config:test :core:hardware:testDebugUnitTest :core:runtime:testDebugUnitTest
gradle :app:assembleDebug
```

The debug APK is written to `app/build/outputs/apk/debug/app-debug.apk` (about 24 MB).
A release build needs a signing configuration that is not part of the repository.

GitHub Actions fetches PRoot, runs all unit tests and builds the debug APK on every push.

## Device support rules

| Rule | Reason |
| --- | --- |
| ARM64 only | Box64 translates x86_64 to ARM64 |
| Vulkan 1.1 or newer | DXVK 1.10.3 needs Vulkan 1.1 |
| 3.5 GB usable RAM minimum | Wine plus DXVK needs memory; below that the class is MINIMAL |
| 5 GB usable RAM for BALANCED | 4 GB phones report about 3.6–3.9 GB usable |

DXVK selection: Vulkan 1.3 and newer selects DXVK 2.7.1; Vulkan 1.1 and 1.2 select DXVK
1.10.3. Adreno devices are planned to use Turnip; until the ICD is installed, the Android
vendor driver stays active. Mali, Xclipse, PowerVR and unknown GPUs use the vendor driver.

See [docs/detection-limits.md](docs/detection-limits.md) and
[docs/environment-variables.md](docs/environment-variables.md).

## Known limitations

- No device run. PRoot on Android 10+ with a non-rooted app is the main open risk; the first
  real checks are "Test PRoot" and "Test Wine" in Diagnostics.
- No Vulkan driver in the guest, so no 3D rendering, no DXVK device and no playable games.
- The virtual screen is CPU-rendered and refreshes about once a second.
- The display packages need network access once and about 100 MB in the guest.
- Box64 wraps the host glibc; the x86_64 libs bundle has no `ld-linux-x86-64.so.2`. This is the
  same arrangement Winlator uses, but it is unproven here.
- FEX is only selected when a runtime check reports an installed FEX binary.

## License

MIT. See [LICENSE](LICENSE). Box64, FEX-Emu, Wine, DXVK, Mesa, Steam and the Linux root
filesystem are separate programs with their own licenses; they are not part of this repository.
Steam is a product of Valve Corporation. DeckLite is not affiliated with Valve.

## Roadmap

1. Architecture, hardware detection and configuration generation (done)
2. Linux runtime, rootfs bootstrapper, resumable verified downloads, PRoot lifecycle (done)
3. Wine stack, Box64, DXVK, prefix and DLL deployment (done, unverified); Turnip (not done)
4. Console UI, Steam install, virtual screen, QR sign-in, library list (done, unverified);
   Room database and manual `.exe` launcher (not done)
5. Quick access menu, performance HUD, virtual controller, gyroscope mapping (not done)
6. Controller forwarding, thermal handling, benchmarking (not done)
