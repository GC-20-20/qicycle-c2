#!/usr/bin/env bash
# Build C2 Monitor APK. Downloads JDK17 + Android cmdline-tools on first run.
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
cd "$ROOT"
mkdir -p tools sdk out

# --- JDK 17 ---
if [ ! -x tools/jdk17/bin/java ]; then
  echo "== Downloading JDK 17 =="
  if [ ! -s tools/jdk17.zip ]; then
    curl -L --retry 3 -o tools/jdk17.zip \
      "https://api.adoptium.net/v3/binary/latest/17/ga/windows/x64/jdk/hotspot/normal/eclipse"
  fi
  rm -rf tools/jdk17
  unzip -q tools/jdk17.zip -d tools/jdk17tmp
  mv tools/jdk17tmp/jdk-17* tools/jdk17
  rm -rf tools/jdk17tmp
fi
export JAVA_HOME="$ROOT/tools/jdk17"
export PATH="$JAVA_HOME/bin:$PATH"
java -version

# --- Android cmdline-tools ---
if [ ! -x sdk/cmdline-tools/latest/bin/sdkmanager ]; then
  echo "== Downloading Android cmdline-tools =="
  if [ ! -s tools/cmdline-tools.zip ]; then
    curl -L --retry 3 -o tools/cmdline-tools.zip \
      "https://dl.google.com/android/repository/commandlinetools-win-11076708_latest.zip"
  fi
  rm -rf sdk/cmdline-tools
  mkdir -p sdk/cmdline-tools
  unzip -q tools/cmdline-tools.zip -d sdk/cmdline-tools
  mv sdk/cmdline-tools/cmdline-tools sdk/cmdline-tools/latest 2>/dev/null || true
fi
export ANDROID_HOME="$ROOT/sdk"
export ANDROID_SDK_ROOT="$ROOT/sdk"
export PATH="$ANDROID_HOME/cmdline-tools/latest/bin:$PATH"

# --- SDK packages ---
if [ ! -d sdk/platforms/android-34 ]; then
  echo "== Installing Android SDK platform 34 + build-tools =="
  yes | sdkmanager --licenses >/dev/null 2>&1 || true
  sdkmanager "platforms;android-34" "build-tools;34.0.0" "platform-tools"
fi

# --- Gradle wrapper (download once) ---
if [ ! -f gradlew ]; then
  echo "== Fetching Gradle wrapper =="
  curl -L -o tools/gradle.zip "https://services.gradle.org/distributions/gradle-8.9-bin.zip"
  unzip -q tools/gradle.zip -d tools/
  cat > gradlew <<'EOF'
#!/usr/bin/env bash
exec "$(dirname "$0")/tools/gradle-8.9/bin/gradle" "$@"
EOF
  chmod +x gradlew
fi

echo "== Building APK =="
./gradlew assembleDebug --no-daemon
cp app/build/outputs/apk/debug/app-debug.apk out/c2-monitor-debug.apk
ls -lh out/c2-monitor-debug.apk
