#!/usr/bin/env bash
# build.sh <res dir> <versionCode> <versionName> <out.apk>
set -euo pipefail; cd "$(dirname "$0")"
BT=~/Android/Sdk/build-tools/35.0.0; JAR=~/Android/Sdk/platforms/android-34/android.jar
export JAVA_HOME=$(ls -d ~/.local/share/mise/installs/java/temurin-21* | head -1); export PATH="$JAVA_HOME/bin:$PATH"
rm -rf b && mkdir -p b/c
sed -e "s/VCODE/$2/" -e "s/VNAME/$3/" AndroidManifest.xml > b/AndroidManifest.xml
$BT/aapt2 compile --dir $1 -o b/res.zip
$BT/aapt2 link -I $JAR --manifest b/AndroidManifest.xml -o b/u.apk b/res.zip
javac -Xlint:-options -source 8 -target 8 -cp $JAR -d b/c src/com/snapchat/android/Main.java
$BT/d8 --lib $JAR --min-api 29 --output b $(find b/c -name '*.class')
python3 -I -c "import zipfile,sys; z=zipfile.ZipFile(sys.argv[1],'a'); z.write(sys.argv[2],'classes.dex'); z.close()" b/u.apk b/classes.dex
$BT/zipalign -f -p 4 b/u.apk b/a.apk
[ -f t.ks ] || keytool -genkeypair -keystore t.ks -alias t -keyalg RSA -keysize 2048 -validity 1000 -storepass testtest -keypass testtest -dname CN=t >/dev/null 2>&1
$BT/apksigner sign --ks t.ks --ks-pass pass:testtest --out $4 b/a.apk && echo "built $4"
