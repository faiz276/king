#!/usr/bin/env bash
# Idempotent toolchain setup INSIDE the kingwall sandbox. Installs to ~/toolchain.
set -euo pipefail
TC=$HOME/toolchain; mkdir -p "$TC"; cd "$TC"
if [ ! -x "$TC/jdk17/bin/java" ]; then
  curl -fsSL -o jdk.tgz "https://api.adoptium.net/v3/binary/latest/17/ga/linux/x64/jdk/hotspot/normal/eclipse"
  mkdir -p jdk17 && tar -xzf jdk.tgz -C jdk17 --strip-components=1 && rm jdk.tgz
fi
export JAVA_HOME=$TC/jdk17 ANDROID_HOME=$TC/android-sdk
export PATH=$JAVA_HOME/bin:$PATH
if [ ! -x "$ANDROID_HOME/cmdline-tools/latest/bin/sdkmanager" ]; then
  curl -fsSL -o clt.zip "https://dl.google.com/android/repository/commandlinetools-linux-11076708_latest.zip"
  mkdir -p "$ANDROID_HOME/cmdline-tools" && rm -rf "$ANDROID_HOME/cmdline-tools/latest" "$ANDROID_HOME/cmdline-tools/cmdline-tools"
  python3 -c "import zipfile;zipfile.ZipFile('clt.zip').extractall('$ANDROID_HOME/cmdline-tools')"
  mv "$ANDROID_HOME/cmdline-tools/cmdline-tools" "$ANDROID_HOME/cmdline-tools/latest"
  chmod +x "$ANDROID_HOME"/cmdline-tools/latest/bin/*; rm clt.zip
fi
if [ ! -d "$ANDROID_HOME/platforms/android-36" ] || [ ! -d "$ANDROID_HOME/build-tools/36.1.0" ]; then
  yes | "$ANDROID_HOME/cmdline-tools/latest/bin/sdkmanager" --sdk_root="$ANDROID_HOME" --licenses >/dev/null || true
  "$ANDROID_HOME/cmdline-tools/latest/bin/sdkmanager" --sdk_root="$ANDROID_HOME" "platform-tools" "platforms;android-36" "build-tools;36.1.0"
fi
cat > "$TC/env.sh" <<EOT
export JAVA_HOME=$TC/jdk17
export ANDROID_HOME=$TC/android-sdk
export ANDROID_SDK_ROOT=$TC/android-sdk
export PATH=$TC/jdk17/bin:$TC/android-sdk/build-tools/36.1.0:\$PATH
EOT

# Gradle distribution (used directly instead of a committed wrapper jar)
GV=8.14.3
if [ ! -x "$TC/gradle-$GV/bin/gradle" ]; then
  curl -fsSL -o "$TC/gradle.zip" "https://services.gradle.org/distributions/gradle-$GV-bin.zip"
  python3 -c "import zipfile;zipfile.ZipFile('$TC/gradle.zip').extractall('$TC')"; rm "$TC/gradle.zip"
  chmod +x "$TC/gradle-$GV/bin/gradle"
fi
grep -q gradle-$GV "$TC/env.sh" || echo "export PATH=$TC/gradle-$GV/bin:\$PATH" >> "$TC/env.sh"
# Python venv with Pillow for placeholder art
if ! "$TC/venv/bin/python" -c "import PIL" 2>/dev/null; then rm -rf "$TC/venv"; python3 -m venv --without-pip "$TC/venv" && curl -fsSL https://bootstrap.pypa.io/get-pip.py | "$TC/venv/bin/python" - -q && "$TC/venv/bin/python" -m pip -q install pillow; fi
echo "toolchain ok (gradle+venv)"
