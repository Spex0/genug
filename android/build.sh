#!/usr/bin/env bash
# Builds Genug.apk without Gradle.
# Needs: Android SDK (platforms;android-34, build-tools;35.0.0) in ~/Android/Sdk and a JDK (mise temurin-21).
set -euo pipefail
cd "$(dirname "$0")"

SDK="${ANDROID_HOME:-$HOME/Android/Sdk}"
BT="$SDK/build-tools/35.0.0"
JAR="$SDK/platforms/android-34/android.jar"
export JAVA_HOME="${JAVA_HOME:-$(ls -d "$HOME"/.local/share/mise/installs/java/temurin-21* | head -1)}"
export PATH="$JAVA_HOME/bin:$PATH"
OUT="../Genug.apk"

for f in "$BT/aapt2" "$BT/d8" "$BT/zipalign" "$BT/apksigner" "$JAR"; do
  [ -e "$f" ] || { echo "Fehlt: $f (Android-SDK installieren, siehe README.md)"; exit 1; }
done

rm -rf build && mkdir -p build/classes

# 1. Resources + manifest
"$BT/aapt2" compile --dir res -o build/res.zip
"$BT/aapt2" link -I "$JAR" --manifest AndroidManifest.xml -A assets -o build/unsigned.apk build/res.zip --java build/gen

# 2. Java -> dex
javac -Xlint:-options -source 8 -target 8 -cp "$JAR" -d build/classes $(find src build/gen -name '*.java')
"$BT/d8" --release --lib "$JAR" --min-api 29 --output build $(find build/classes -name '*.class')
python3 -I -c "import zipfile,sys; z=zipfile.ZipFile(sys.argv[1],'a'); z.write(sys.argv[2],'classes.dex'); z.close()" build/unsigned.apk build/classes.dex

# 3. Align + sign. The release key lives OUTSIDE the repo so it can never be committed.
#    Back it up: without it, updates cannot be installed over the existing app.
"$BT/zipalign" -f -p 4 build/unsigned.apk build/aligned.apk
KEYDIR="${GENUG_KEYDIR:-$HOME/.local/share/genug}"
KS="$KEYDIR/release.keystore"; PASSFILE="$KEYDIR/keystore.pass"
if [ ! -f "$KS" ]; then
  mkdir -p "$KEYDIR" && chmod 700 "$KEYDIR"
  ( umask 077; head -c 32 /dev/urandom | base64 | tr -d '/+=' > "$PASSFILE" )
  keytool -genkeypair -keystore "$KS" -storetype PKCS12 -alias genug -keyalg RSA -keysize 4096 -validity 20000 \
    -storepass:file "$PASSFILE" -keypass:file "$PASSFILE" -dname "CN=Spex0, O=Genug" >/dev/null
  echo "New signing key: $KS (back it up!)"
fi
"$BT/apksigner" sign --ks "$KS" --ks-key-alias genug --ks-pass "file:$PASSFILE" --out "$OUT" build/aligned.apk
"$BT/apksigner" verify "$OUT" && echo "Done: $(realpath "$OUT") ($(du -h "$OUT" | cut -f1))"
