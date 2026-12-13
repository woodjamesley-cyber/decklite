# What Android does not expose

The profiler only reports values it can read. Nothing is estimated without saying so, and a
missing value stays `null` instead of becoming a plausible-looking default.

| Metric | Limitation | Phase 1 behaviour |
| --- | --- | --- |
| GPU vendor and renderer | No public API. `GL_RENDERER` needs an EGL context | Vendor is inferred from `ro.hardware.egl` and SoC properties, with a `ValueSource` |
| Vulkan extensions | Needs the Vulkan loader through JNI | Reported as `null`, never faked |
| Actual GPU utilisation | Not exposed per process | Not reported at all |
| Global ZRAM and swap | Root only | Not touched; no claim is made |
| Other processes' rendering settings | Not permitted | Not implemented |

GPU vendor detection is a heuristic on most devices. The UI shows whether the value was
detected or inferred, and Turnip is never activated without a successful Vulkan device
enumeration.
