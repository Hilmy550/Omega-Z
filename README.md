# Omega Z

Run **Arch Linux ARM (`aarch64`)** and **Hyprland Desktop** inside unrooted Android PRoot with **Material You** dynamic theme synchronization and hardware GPU acceleration.

## Features
- **Arch Linux ARM PRoot Engine**: Automated `aarch64` bootstrap, regional mirror fallback, `DisableSandbox` `pacman.conf` patching, SVE-masked `/proc/cpuinfo` (`FakeProc`), and dynamic Android DNS sync (`HostDns`).
- **Hyprland Desktop Mode**: Runs headless `Hyprland` (`AQ_BACKEND=headless`, `LIBSEAT_BACKEND=noop`) paired with `wayvnc` over Unix socket and integrated **AVNC** viewer (`waybar`, `wofi`, `kitty`, `mako`, `swaybg`).
- **GPU Acceleration**:
  - **VirGL (`libvirgl-server.so` + `virglrenderer`)** over Unix `vtest` socket for MediaTek Mali, Exynos Xclipse, and universal OpenGL ES devices (`Termux:X11` & `virgl-run`).
  - **Turnip + Zink** option for Snapdragon Adreno (`/dev/kgsl-3d0`).
- **Material You Sync**: Mirrors Android Dynamic Color wallpaper tokens (`primary`, `secondary`, `surface`, dark/light) straight into `hyprland`, `waybar`, `kitty`, `wofi`, `mako`, `gtk-3.0`, and `gtk-4.0`.
- **Audio & Storage**: 48 kHz stereo PCM audio streaming (`AudioPipe` + PipeWire/PulseAudio pipe sink) and optional `/mnt/sdcard` mount.

## Build (CI / Linux)
```bash
ABIS=arm64-v8a scripts/proot/build.sh
ABIS=arm64-v8a scripts/gpu/build-virgl.sh
scripts/x11/build-xkb.sh
./gradlew assembleRelease testDebugUnitTest
```
