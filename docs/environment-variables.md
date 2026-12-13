# Verified environment variables

Every variable the generator can emit is registered in
`core/config/src/main/kotlin/dev/decklite/core/config/env/EnvVarDictionary.kt` with a link to
the upstream document and, where the tool defines one, the allowed value range. An unknown
name or an out-of-range value throws instead of being passed to the guest.

- Box64: `docs/USAGE.md` and `docs/gen/usage.json` in `ptitSeb/box64`
- FEX-Emu: `FEXCore/Source/Interface/Config/Config.json.in` and the FEX wiki
- Wine: Wine environment variable wiki
- DXVK: `doitsujin/dxvk` README
- Mesa: `docs.mesa3d.org/envvars.html`, Turnip `TU_DEBUG` flags, Zink documentation
- Vulkan loader: `VK_DRIVER_FILES` (the loader documents `VK_ICD_FILENAMES` as deprecated)

`BOX64_PROFILE`, `GALLIUM_DRIVER`, `ZINK_DESCRIPTORS` and `MESA_GL_VERSION_OVERRIDE` are
registered but not emitted by the generator. Zink and VirGL are experimental and are not
wired in yet.

The runtime adds only the variables that PRoot itself needs: `PROOT_LOADER` (the loader
shipped in this APK) and `PROOT_TMP_DIR` (inside app storage), plus `HOME`, `PATH`, `TERM`
and `LANG` for the guest shell.
