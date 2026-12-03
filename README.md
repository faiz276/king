# KING Live 👑

Fan-made **interactive live wallpapers** for Android, built for the KING fan club.
Created by **[@Earnocintara](https://x.com/Earnocintara)**. Unofficial, non-commercial fan project.

<p align="center">
  <a href="https://github.com/faiz276/king/raw/main/download/KING-Live.apk"><img alt="Download APK" src="https://img.shields.io/badge/DOWNLOAD-APK%20v1.0.0-E8B84A?style=for-the-badge&logo=android&logoColor=black&labelColor=0B0B0F" height="56"></a>
  &nbsp;
  <a href="https://x.com/Earnocintara"><img alt="Follow on X" src="https://img.shields.io/badge/Follow-@Earnocintara-000000?style=for-the-badge&logo=x&logoColor=white" height="56"></a>
</p>

<p align="center"><sub>Android 8.0+ · new wallpapers arrive inside the app, no update needed</sub></p>

## Preview

<p align="center">
  <img src="docs/preview/mountain.gif" width="180" alt="Mountain">
  <img src="docs/preview/card.gif" width="180" alt="Card">
  <img src="docs/preview/neon.gif" width="180" alt="Neon">
  <img src="docs/preview/jail.gif" width="180" alt="Jail">
</p>
<p align="center">
  <img src="docs/preview/bloodcrown.jpg" width="140" alt="Blood Crown">
  <img src="docs/preview/redcine.jpg" width="140" alt="Red Cinema">
  <img src="docs/preview/gunwalk.jpg" width="140" alt="Gun Walk">
  <img src="docs/preview/kingchair.jpg" width="140" alt="KING Chair">
  <img src="docs/preview/redjacket.jpg" width="140" alt="Red Jacket">
</p>
<p align="center"><sub>Blood Crown · Red Cinema · Gun Walk · KING Chair · Red Jacket: blood drips, flickering city lights, gun rack + shells on unlock, neon lights that switch on one by one</sub></p>

## Features
- Real live wallpapers (OpenGL ES 2), not videos: parallax that follows how you tilt the phone, effects that react to touch, battery and time of day.
- Unlock moments: titles slam in, guns rack, shells drop… every time you unlock.
- **New wallpapers without updating the app.** The app checks for new packs every time you open it.
  Wallpapers you already have are never removed.
- Preview before you set it, with a sound on/off switch.
- Request a wallpaper: send a still picture you'd like to see animated.

## Install
1. Tap **Download APK** above.
2. Open the file and allow "install unknown apps" for your browser or file manager when asked.
3. Open KING Live, pick a wallpaper, tap **Set as wallpaper**.

Requires Android 8.0+.

## How new wallpapers stay safe
The source is public, so nothing in the app is secret. Safety comes from signatures instead:
- The wallpaper catalog is signed (ECDSA P-256) with a private key that never leaves the publisher.
  The app only trusts a catalog whose signature matches the public key built into `PackManager.kt`.
- Each pack's SHA-256 and size are inside the signed catalog; anything else is rejected.
- A pack is only data (images, sounds, one JSON config). Only whitelisted file names are extracted,
  with size limits; nothing in a pack can run code.
- The catalog sequence number can never go backwards, so old catalogs can't be replayed.

## Build
```
./gradlew assembleDebug        # or: gradle assembleDebug
```
JDK 17, Android SDK 36. Unit tests: `gradle testDebugUnitTest`.

## Project layout
| Path | What |
|---|---|
| `app/src/main/java/.../WallRenderer.kt` | the GL renderer and all effects |
| `app/src/main/java/.../Shaders.kt` | GLSL shaders |
| `app/src/main/java/.../KingWallpaperService.kt` | the live wallpaper service (sensors, unlock, battery) |
| `app/src/main/java/.../PackManager.kt` | signed pack download and install |
| `app/src/main/assets/scenes/<id>/` | built-in wallpapers: `scene.json` + layers |

## License
Code: **KING Live Source License** — free to use and modify, but the in-app credit to
[@Earnocintara](https://x.com/Earnocintara) and the link to this repository must stay visible. See [LICENSE](LICENSE) and [NOTICE](NOTICE).
Artwork and wallpaper packs: all rights reserved.
