#!/usr/bin/env bash
# Open a visible emulator and rebuild + reinstall the app every time a source file is saved.
#   scripts/android-live.sh            # AVD qala-test-b on port 5560
#   AVD=qala-37 scripts/android-live.sh
# Ctrl-C stops the watcher; the emulator stays open.
set -euo pipefail
cd "$(dirname "$0")/.."
source scripts/android-env.sh

AVD="${AVD:-qala-test-b}"
PORT="${PORT:-5560}"
SERIAL="emulator-$PORT"
export ANDROID_SERIAL="$SERIAL"

if ! adb devices | grep -q "^$SERIAL"; then
  echo "starting $AVD on $SERIAL"
  nohup emulator -avd "$AVD" -port "$PORT" -no-audio -no-boot-anim -gpu host \
    >/tmp/qala-emulator.log 2>&1 &
  adb wait-for-device
  until [ "$(adb shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = 1 ]; do sleep 2; done
fi

# Relaunch the app after every install, since `adb install -r` kills it.
INIT="$(mktemp --suffix=.gradle)"
cat >"$INIT" <<'EOF'
allprojects {
  tasks.matching { it.name == "installDebug" }.configureEach {
    doLast {
      new ProcessBuilder("adb", "shell", "am", "start", "-n", "com.qala.app/.MainActivity")
        .inheritIO().start().waitFor()
    }
  }
}
EOF

# --continuous re-runs installDebug whenever a watched source file changes. x86_64 because the
# emulator cannot load the arm64-only APK.
exec apps/android/gradlew -p apps/android -I "$INIT" --continuous installDebug -Pqala.abi=x86_64
