# Steam, the virtual screen and QR sign-in

This page describes the path from a fresh install to a signed-in Steam client. It is part of
the v1.0.0 development build and has **not been run on a phone yet**. The code, the download
URLs and the file formats are real; the device behaviour is unverified.

## Why a virtual screen

Wine needs an X server. Android has no X server, and a non-rooted app cannot create a GPU
display for another process. DeckLite therefore runs **Xvfb**, a real X server from Debian that
draws into memory, inside the PRoot guest:

```
Steam (x86_64 PE)  ──Wine──▶  winex11.drv  ──X11 protocol──▶  Xvfb :1 (arm64, Debian)
                                                                    │
                                                     xwd + xwdtopnm  │  frame.ppm
                                                                    ▼
                                                      app reads the PPM and shows a bitmap
```

Input goes the other way: a tap on the picture becomes `xdotool mousemove … click 1`, and the
keyboard box becomes `xdotool type`.

This is a **setup and sign-in screen**, not a game renderer. It has no GPU, no audio, and it
refreshes about once per second. The guest has no Vulkan driver, so 3D games cannot render yet;
Turnip and the GPU pipeline are still missing. Steam's own window is Chromium-based and is
forced to software rendering, which is why it can draw here at all.

## Packages

The first display setup runs these commands inside the guest:

```sh
mkdir -p /tmp/.X11-unix && chmod 1777 /tmp
printf 'nameserver 1.1.1.1\nnameserver 8.8.8.8\n' > /etc/resolv.conf   # only if missing
apt-get update -o APT::Sandbox::User=root
apt-get install -y --no-install-recommends \
    -o APT::Sandbox::User=root xvfb x11-apps netpbm xdotool
```

`APT::Sandbox::User=root` is needed because PRoot fakes root and apt's `_apt` user cannot write
its sandbox directory. The screen is 1280×720×24, `-nolisten tcp -ac`.

`Xvfb` is started as a managed child of one PRoot process, so it lives while the Steam session
lives and stops with it.

## Steam install

| Step | Command (inside the guest) |
| --- | --- |
| prefix | `box64 /opt/decklite/wine/bin/wineboot -u` |
| DXVK | copy `stack/dxvk-<ver>/x64/*.dll` to `system32`, `x32` to `syswow64` |
| download | host side: `https://cdn.akamai.steamstatic.com/client/installer/SteamSetup.exe` |
| install | `box64 /opt/decklite/wine/bin/wine /opt/decklite/steam/SteamSetup.exe /S` |
| launch | `box64 …/wine "C:\Program Files (x86)\Steam\steam.exe" <flags>` |

`SteamSetup.exe` is an NSIS installer (the PE manifest says `Nullsoft Install System v3.0`), so
`/S` installs it silently. It is a **moving target**: Valve rebuilds it, so unlike the Wine
stack it cannot be pinned by SHA-256. DeckLite pins the URL, requires a PE file between 1.5 MB
and 32 MB, and writes the SHA-256 it received to `stack/steam/SteamSetup.exe.sha256`.

The prefix lives at `stack/prefix/wine`, which is `/opt/decklite/prefix/wine` in the guest and
is preserved when the app updates.

### Launch flags

```
-cef-disable-gpu  -cef-disable-gpu-compositing  -no-cef-sandbox
```

All three are documented Steam command line options. The first two force software rendering in
CEF (Box64 cannot give Chromium a GPU path), the third stops the CEF sandbox from failing under
Wine. `-noreactlogin` is deliberately **not** used: Valve documents that it disables QR code
sign-in.

## QR sign-in

The current Windows Steam client shows "Sign in with QR" on its sign-in panel. The flow is:

1. Start Steam from the Steam tab.
2. Tap the QR symbol in the Steam window on the virtual screen. DeckLite sends the tap to X.
3. Scan the code with the **Steam Mobile App** and approve.

**The scanning phone must be a second device.** Steam shows the code on the machine that is
being signed in, and the Steam app cannot scan its own screen. With one phone only, use the
keyboard box: tap the username field, send the name, tap the password field, send the password,
then approve the Steam Guard prompt in the Steam app.

After a successful sign-in Steam writes `config/loginusers.vdf` inside the prefix. DeckLite
reads it and shows the account name and the installed games from
`steamapps/appmanifest_*.acf` (only `StateFlags 4`, fully installed).

## Failure modes

| Symptom | Cause |
| --- | --- |
| `apt-get` exits non-zero | no DNS in the guest, or no network; check the Wi-Fi connection |
| Xvfb starts but the frame stays black | Steam has not drawn yet; wait and press Refresh |
| Steam exits at once | CEF crash; check the `steam` log in `files/logs/steam.log` |
| Setup window instead of a silent install | NSIS ignored `/S`; the window is visible in the frame, install it by tapping |
| `steam.exe was missing` | setup failed; the message carries the last log lines |

## Security

- The screen is reachable only through the app's PRoot process; Xvfb listens on a Unix socket
  inside the guest, not on the network.
- `xdotool type` receives the text as one argument, never as part of a shell command.
- The Steam password is typed into the Steam window. DeckLite does not store it and does not
  log the keyboard box.
- The app has no analytics and no background service.

## Sources

- Steam command line options: <https://developer.valvesoftware.com/wiki/Command_line_options_(Steam)>
- Valve on QR sign-in: <https://help.steampowered.com/en/faqs/view/7EFD-3CAE-64D3-1C31>
- Valve client update that enabled QR sign-in: <https://store.steampowered.com/news/144301>
- `-noreactlogin` deprecation: <https://steamcommunity.com/groups/SteamClientBeta/discussions/3/3710433479207750727>
- Box64 Steam notes: <https://github.com/ptitSeb/box64/blob/main/docs/STEAM.md>
- Winlator releases with Steam fixes: <https://github.com/brunodev85/winlator/releases>
