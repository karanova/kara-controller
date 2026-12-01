#!/usr/bin/env bash
# Builds KaraController.apk without Gradle: aapt2 → javac → d8 → zipalign → apksigner.
#
# Needs: JDK 17 and the Android SDK packages "build-tools;34.0.0" and "platforms;android-23".
#   ANDROID_SDK   SDK folder (default: $ANDROID_HOME, then the usual per-OS location)
#   JAVA_HOME     JDK folder (default: whatever `javac` is on PATH)
#   KEYSTORE      keystore used to sign (default: debug.keystore, created on first build)
#   KS_PASS       keystore + key password (default: android)   KS_ALIAS  key alias (default: kara)
#
# Keep using the same keystore for every build you install, or Android will refuse the update.
set -euo pipefail
cd "$(dirname "$0")"

case "$(uname -s)" in
  MINGW*|MSYS*|CYGWIN*) EXE=.exe; BAT=.bat; DEF_SDK="${LOCALAPPDATA:-}/Android/Sdk" ;;
  Darwin*)              EXE=;     BAT=;     DEF_SDK="$HOME/Library/Android/sdk" ;;
  *)                    EXE=;     BAT=;     DEF_SDK="$HOME/Android/Sdk" ;;
esac
SDK="${ANDROID_SDK:-${ANDROID_HOME:-$DEF_SDK}}"
BT="$SDK/build-tools/34.0.0"
JAR="$SDK/platforms/android-23/android.jar"
[ -n "${JAVA_HOME:-}" ] && export PATH="$JAVA_HOME/bin:$PATH"

for f in "$BT/aapt2$EXE" "$JAR"; do
  [ -e "$f" ] || { echo "Not found: $f  (install build-tools;34.0.0 and platforms;android-23, or set ANDROID_SDK)"; exit 1; }
done
command -v javac >/dev/null || { echo "javac not found (install JDK 17 or set JAVA_HOME)"; exit 1; }

rm -rf build && mkdir -p build/gen build/classes build/dex

"$BT/aapt2$EXE" compile --dir res -o build/res.zip
"$BT/aapt2$EXE" link -I "$JAR" --manifest AndroidManifest.xml \
  --min-sdk-version 21 --target-sdk-version 23 \
  --java build/gen -o build/unsigned.apk build/res.zip

javac -source 8 -target 8 -nowarn -Xlint:-options -encoding UTF-8 \
  -classpath "$JAR" -d build/classes \
  $(find src build/gen -name '*.java')

jar cf build/classes.jar -C build/classes .
"$BT/d8$BAT" --release --min-api 21 --lib "$JAR" --output build/dex build/classes.jar

( cd build && cp dex/classes.dex . && "$BT/aapt$EXE" add unsigned.apk classes.dex >/dev/null )

"$BT/zipalign$EXE" -f 4 build/unsigned.apk build/aligned.apk

KS="${KEYSTORE:-debug.keystore}"
PASS="${KS_PASS:-android}"
ALIAS="${KS_ALIAS:-kara}"
if [ ! -f "$KS" ]; then
  echo "Creating signing key $KS (keep it: updates must be signed with the same key)"
  keytool -genkeypair -keystore "$KS" -storepass "$PASS" -keypass "$PASS" \
    -alias "$ALIAS" -keyalg RSA -keysize 2048 -validity 10000 \
    -dname "CN=Kara Controller" >/dev/null 2>&1
fi
"$BT/apksigner$BAT" sign --ks "$KS" --ks-key-alias "$ALIAS" \
  --ks-pass "pass:$PASS" --key-pass "pass:$PASS" \
  --out KaraController.apk build/aligned.apk

echo "Built: $(pwd)/KaraController.apk"
