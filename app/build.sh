#!/bin/bash
# Builds PatroverSoundboard.apk with plain Android SDK tools (no Gradle).
set -euo pipefail
cd "$(dirname "$0")"
SDK=${SDK:-${ANDROID_HOME:-$ANDROID_SDK_ROOT}}
BT=$(ls -d "$SDK"/build-tools/* | sort -V | tail -1)
if [ -f "$SDK/platforms/android-34/android.jar" ]; then JAR=$SDK/platforms/android-34/android.jar
else JAR=$(ls -d "$SDK"/platforms/android-* | sort -V | tail -1)/android.jar; fi
echo "build-tools: $BT"; echo "platform: $JAR"
rm -rf out && mkdir -p out/classes out/dex
"$BT/aapt2" compile --dir res -o out/res.zip
"$BT/aapt2" link -I "$JAR" --manifest AndroidManifest.xml -o out/base.apk out/res.zip \
  --min-sdk-version 24 --target-sdk-version 34 --version-code 1 --version-name 1.0
javac -nowarn -Xlint:-options -encoding UTF-8 -source 8 -target 8 -bootclasspath "$JAR" -classpath "$JAR" \
  -d out/classes $(find src -name '*.java')
"$BT/d8" --release --min-api 24 --lib "$JAR" --output out/dex $(find out/classes -name '*.class')
cp out/base.apk out/unsigned.apk
(cd out/dex && zip -q ../unsigned.apk classes.dex)
"$BT/zipalign" -f -p 4 out/unsigned.apk out/aligned.apk
"$BT/apksigner" sign --ks release.jks --ks-pass pass:patrover --key-pass pass:patrover \
  --out PatroverSoundboard.apk out/aligned.apk
"$BT/apksigner" verify PatroverSoundboard.apk
echo "BUILD OK"
