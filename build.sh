#!/bin/bash
# Needs: aapt apksigner zipalign dalvik-exchange libandroid-23-java android-framework-res (apt). Set KS and KP to your signing key and its password file.
set -e; cd "$(dirname "$0")"; rm -rf out; mkdir -p out/gen out/cls
RES=/usr/share/android-framework-res/framework-res.apk; JAR=/usr/lib/android-sdk/platforms/android-23/android.jar
aapt package -f -m -J out/gen -M AndroidManifest.xml -S res -I $RES
javac -nowarn -source 8 -target 8 -bootclasspath $JAR -d out/cls $(find src out/gen -name '*.java')
dalvik-exchange --dex --min-sdk-version=24 --output=out/classes.dex out/cls
aapt package -f -M AndroidManifest.xml -S res -I $RES -F out/u.apk
(cd out && aapt add u.apk classes.dex >/dev/null)
zipalign -f 4 out/u.apk out/a.apk
apksigner sign --ks "$KS" --ks-pass file:"$KP" --min-sdk-version 24 --v1-signing-enabled false --out Echoes.apk out/a.apk
apksigner verify --min-sdk-version 24 --print-certs Echoes.apk | head -2
