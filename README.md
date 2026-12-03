# KING Live 👑

Fan-made **interactive live wallpapers** for Android, built for the KING fan club.
Created by **[@Earnocintara](https://x.com/Earnocintara)**. Unofficial, non-commercial fan project.

<p>Follow on X for every new wallpaper drop → <a href="https://x.com/Earnocintara">x.com/Earnocintara</a></p>

## Features
- Real live wallpapers (OpenGL ES 2), not videos: parallax that follows how you tilt the phone, effects that react to touch, battery and time of day.
- Unlock moments: titles slam in, guns rack, shells drop… every time you unlock.
- **New wallpapers without updating the app.** The app checks for new packs every time you open it.
  Wallpapers you already have are never removed.
- Preview before you set it, with a sound on/off switch.
- Request a wallpaper: send a still picture you'd like to see animated.

## Install
Download the latest APK from **Releases** and install it (allow "install unknown apps" for your browser or file manager).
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
