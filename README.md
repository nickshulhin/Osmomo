# Osmomo

Osmomo is a modern, lightweight Android camera app for DJI Osmo cameras, built in Kotlin and Jetpack Compose.

It combines direct live preview and camera/gimbal control with camera media management (browse, preview, download and delete).

## Screenshots

<table>
  <tr>
    <td align="center"><img src="docs/screenshots/live-control.jpg" width="280" alt="Live camera control and preview"><br><sub>Live preview, gimbal and capture controls</sub></td>
    <td align="center"><img src="docs/screenshots/media-library.jpg" width="280" alt="Camera media library"><br><sub>Camera media library</sub></td>
  </tr>
  <tr>
    <td align="center"><img src="docs/screenshots/photo-preview.jpg" width="280" alt="Photo preview"><br><sub>Photo preview</sub></td>
    <td align="center"><img src="docs/screenshots/video-preview.jpg" width="280" alt="Video preview and playback"><br><sub>Video preview with playback controls</sub></td>
  </tr>
</table>

## Features

- BLE discovery/pairing and automatic camera Wi-Fi connection
- Direct H.264 live preview over the camera's local DUML/Wi-Fi datalink
- Video / Photo mode switch, capture/record, camera flip, zoom slider and video quality selector
- Gimbal joystick control
- Battery percentage and remaining storage readout
- Camera media library with thumbnails, image/video preview, download to gallery, and deletion
- Video preview playback controls (play/pause, seek bar, elapsed/total time)
- YouTube-style black and red interface with Picture-in-Picture support

## Hardware support

Physically tested with the **DJI Osmo Pocket 3**. Compatibility with other DJI cameras or devices is **not guaranteed**.

If a VPN is active, exclude Osmomo from the VPN or disable the VPN while connecting to the camera's local Wi-Fi access point.

## Build

Requires Android SDK 34+ and JDK 11+ (JDK 21 works).

```sh
export ANDROID_HOME="$HOME/Android/Sdk"
./gradlew assembleDebug
```

Debug APK: `app/build/outputs/apk/debug/app-debug.apk`

Release APK (unsigned): `app/build/outputs/apk/release/app-release-unsigned.apk`

## Releases

Every push to `master` builds an unsigned release APK and publishes it as a GitHub release. If the current version has already been released, the workflow bumps the patch version automatically.

Download the latest APK from the [Releases page](https://github.com/nickshulhin/Osmomo/releases/latest).

## Projects used and references

- [Kaze for DJI](https://github.com/brianmerchant/Kaze-for-DJI) — live preview, Pocket 3 DUML camera/gimbal control, telemetry and settings protocol implementation.
- [Osmosis](https://github.com/KonradIT/Osmosis) — BLE/Wi-Fi connection flow and camera media management (media sessions, downloads, HTTP API).
- [dji-remote](https://github.com/dimadesu/dji-remote) — vendored DUML frame/CRC/payload codec code (MIT).
- [OpenPocketCine protocol notes](https://openpocketcine.app/docs/protocol/commands) — zoom command reference (`0x02/0xB8`, `cam_lens_state` readback).

Third-party licenses are retained in `LICENSE_OSMOSIS.txt` and `LICENSE_DJI_REMOTE.txt`.

## Copyright

Copyright (c) 2026 Nick Shulhin

Released under the MIT License (see `LICENSE`).
