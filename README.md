<p align="center">
  <img src="docs/icon.png" width="112" alt="Osmomo app icon">
</p>

<h1 align="center">Osmomo</h1>

<p align="center">
  <a href="https://github.com/nickshulhin/Osmomo/actions/workflows/release.yml"><img src="https://github.com/nickshulhin/Osmomo/actions/workflows/release.yml/badge.svg?branch=master" alt="Release APK"></a>
  <a href="https://github.com/nickshulhin/Osmomo/releases/latest"><img src="https://img.shields.io/github/v/release/nickshulhin/Osmomo?sort=semver" alt="Latest release"></a>
  <a href="LICENSE"><img src="https://img.shields.io/github/license/nickshulhin/Osmomo" alt="License: MIT"></a>
  <a href="#download"><img src="https://img.shields.io/badge/Android-10%2B-3DDC84?logo=android&logoColor=white" alt="Android 10+"></a>
</p>

<p align="center">
  <strong>A lightweight, open-source Android camera companion for DJI Osmo Pocket 3</strong><br>
  Direct live preview, gimbal control, and camera media management.
</p>

<p align="center">
  <a href="https://github.com/nickshulhin/Osmomo/releases/latest">Download latest APK</a> · <a href="#screenshots">Screenshots</a> · <a href="#features">Features</a> · <a href="#build-from-source">Build from source</a>
</p>

## Why Osmomo?

The official **DJI Mimo app is very bloated**. For many Osmo Pocket 3 owners, it is a heavy install with a large feature set and overhead that aren't needed for everyday shooting.

Osmomo takes the opposite approach: a small, focused Kotlin and Jetpack Compose app that connects to the camera over BLE and local Wi-Fi, shows a direct H.264 live preview, provides the camera and gimbal controls you actually use, and lets you browse, preview, download, and delete media from the camera.

Unlike DJI Mimo, Osmomo has **no reliance on third-party services or Google Play services**, so it works on de-Googled Android devices and phones without Google.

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

### Connection & live preview

- BLE discovery/pairing and automatic camera Wi-Fi connection
- Direct H.264 live preview over the camera's local DUML/Wi-Fi datalink
- Picture-in-Picture support

### Camera & gimbal control

- Video / Photo mode switch and capture/record
- Gimbal joystick control
- Camera flip, zoom slider, and video quality selector
- Battery percentage and remaining storage readout

### Camera media

- Media library with thumbnails
- Photo and video preview
- Video playback controls (play/pause, seek bar, elapsed/total time)
- Download to gallery and delete from camera

### Interface

- YouTube-style black and red interface built with Jetpack Compose

## Hardware support

Physically tested with the **DJI Osmo Pocket 3**. Compatibility with other DJI cameras or devices is **not guaranteed**.

> **VPN note:** If a VPN is active, exclude Osmomo from the VPN or disable the VPN while connecting to the camera's local Wi-Fi access point.

## Download

Requirements:

- Android 10 (API 29) or newer
- DJI Osmo Pocket 3 (tested)

Download the latest signed release APK from the [Releases page](https://github.com/nickshulhin/Osmomo/releases/latest) and install it with `adb install <apk-file>` or your preferred sideloading method.

## Build from source

### Requirements

- Android SDK 34+
- JDK 11+ (JDK 21 works)
- `ANDROID_HOME` pointing to your Android SDK

### Build

```sh
export ANDROID_HOME="$HOME/Android/Sdk"
./gradlew assembleDebug
```

Debug APK: `app/build/outputs/apk/debug/app-debug.apk`

Release APK (signed when the `RELEASE_KEYSTORE_PATH`, `RELEASE_KEYSTORE_PASSWORD`, `RELEASE_KEY_ALIAS`, and `RELEASE_KEY_PASSWORD` environment variables are set; otherwise unsigned):

```sh
./gradlew assembleRelease
```

Signed output: `app/build/outputs/apk/release/app-release.apk`

Unsigned output: `app/build/outputs/apk/release/app-release-unsigned.apk`

## Releases & CI

The [Release APK workflow](.github/workflows/release.yml) builds and publishes a signed release APK on pushes to `master` that change app code or build configuration (`app/**`, Gradle build files, Gradle wrapper, and `gradle.properties`). Documentation, screenshot, workflow, and repository-metadata changes do not trigger an APK build or release.

If the current version tag already exists, the workflow bumps `versionCode` and the patch `versionName` automatically via [`scripts/bump-version.sh`](scripts/bump-version.sh) before building.

## Credits & references

- [Kaze for DJI](https://github.com/brianmerchant/Kaze-for-DJI) — live preview, Pocket 3 DUML camera/gimbal control, telemetry and settings protocol implementation.
- [Osmosis](https://github.com/KonradIT/Osmosis) — BLE/Wi-Fi connection flow and camera media management (media sessions, downloads, HTTP API).
- [dji-remote](https://github.com/dimadesu/dji-remote) — vendored DUML frame/CRC/payload codec code (MIT).
- [OpenPocketCine protocol notes](https://openpocketcine.app/docs/protocol/commands) — zoom command reference (`0x02/0xB8`, `cam_lens_state` readback).

## License

Released under the [MIT License](LICENSE).

Third-party licenses are retained in [`LICENSE_OSMOSIS.txt`](LICENSE_OSMOSIS.txt) and [`LICENSE_DJI_REMOTE.txt`](LICENSE_DJI_REMOTE.txt).

## Copyright

Copyright (c) 2026 Nick Shulhin
