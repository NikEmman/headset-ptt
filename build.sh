#!/usr/bin/env bash
# Χτίζει το build/headset-ptt.apk. Με --install το εγκαθιστά και στο συνδεδεμένο κινητό.
set -euo pipefail
cd "$(dirname "$0")"
T=$PWD/.tools
export JAVA_HOME=$T/jdk PATH=$T/jdk/bin:$PATH
BT=$(dirname "$(find "$T/bt" -name aapt2 -type f | head -1)")
JAR=$(find "$T/platform" -name android.jar | head -1)
KT=$T/kotlin/kotlinc
rm -rf build && mkdir -p build/dex
"$BT/aapt2" compile --dir res -o build/res.zip
"$BT/aapt2" link -I "$JAR" --manifest AndroidManifest.xml -o build/base.apk build/res.zip
"$KT/bin/kotlinc" src -classpath "$JAR" -jvm-target 1.8 -no-jdk -d build/classes.jar
"$BT/d8" --release --min-api 30 --lib "$JAR" --output build/dex build/classes.jar "$KT/lib/kotlin-stdlib.jar"
(cd build/dex && zip -q ../base.apk classes*.dex)
"$BT/zipalign" -f 4 build/base.apk build/aligned.apk
[ -f debug.keystore ] || keytool -genkeypair -keystore debug.keystore -storepass android -keypass android \
  -alias debug -keyalg RSA -keysize 2048 -validity 10000 -dname CN=HeadsetPTT 2>/dev/null
"$BT/apksigner" sign --ks debug.keystore --ks-pass pass:android --out build/headset-ptt.apk build/aligned.apk
"$BT/apksigner" verify build/headset-ptt.apk
ls -lh build/headset-ptt.apk
if [ "${1:-}" = --install ]; then adb install -r build/headset-ptt.apk; fi
