#!/usr/bin/env bash
# One-command build: sync source -> sandbox kingwall, build debug APK + unit tests there, copy APK back.
set -euo pipefail
HERE="$(cd "$(dirname "$0")/.." && pwd)"
OUT=/root/wallpaper-refs/build
SBX=kingwall
sx() { docker exec kitty-agent sbx --cloud exec "$SBX" -- bash -lc "$1"; }
docker exec kitty-agent sbx --cloud ttl +1h "$SBX" >/dev/null || true
echo "== sync"
sx "mkdir -p ~/app && rm -rf ~/app/app/src ~/app/tools"
tar -C "$HERE" --exclude=./build --exclude=./app/build --exclude=./.gradle -cf - . \
  | docker exec -i kitty-agent sh -c "sbx --cloud exec -i $SBX -- bash -lc 'mkdir -p ~/app && cd ~/app && tar -xf -'"
echo "== toolchain"
sx "bash ~/app/tools/setup_toolchain.sh | tail -1"
echo "== GLSL compile check"
sx "command -v glslangValidator >/dev/null || (sudo -n apt-get update -qq && sudo -n apt-get install -y -qq glslang-tools >/dev/null); python3 ~/app/tools/check_shaders.py ~/app/app/src/main/java/com/fanclub/kinglive/Shaders.kt"
echo "== placeholders + build"
sx "source ~/toolchain/env.sh && cd ~/app && ~/toolchain/venv/bin/python tools/gen_placeholders.py app/src/main/assets/scenes \
  && echo sdk.dir=\$ANDROID_HOME > local.properties \
  && gradle --no-daemon -q assembleDebug testDebugUnitTest 2>&1 | grep -v '^w:' | tail -40 \
  && test -f app/build/outputs/apk/debug/app-debug.apk \
  && aapt dump badging app/build/outputs/apk/debug/app-debug.apk | grep -E '^package|launchable' \
  && aapt dump xmltree app/build/outputs/apk/debug/app-debug.apk AndroidManifest.xml | grep -E 'BIND_WALLPAPER|WallpaperService|KingWallpaperService' \
  && grep -ho 'tests=\"[0-9]*\" skipped=\"[0-9]*\" failures=\"[0-9]*\" errors=\"[0-9]*\"' app/build/test-results/testDebugUnitTest/*.xml"
echo "== copy back"
mkdir -p "$OUT"
docker exec kitty-agent sh -c 'rm -rf /tmp/kw_xfer && mkdir -p /tmp/kw_xfer'
docker exec kitty-agent sbx --cloud cp "$SBX:/home/agent/app/app/build/outputs/apk/debug/app-debug.apk" /tmp/kw_xfer/
docker cp kitty-agent:/tmp/kw_xfer/app-debug.apk "$OUT/KingLive-debug.apk"
docker exec kitty-agent rm -rf /tmp/kw_xfer
ls -l "$OUT/KingLive-debug.apk"
