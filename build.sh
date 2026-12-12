#!/bin/bash
# Veto 2.0 manual build (no Gradle): aapt2 -> kotlinc -> d8 -> zipalign -> apksigner.
# Signs with the ORIGINAL debug keystore so 2.0 update-installs over v1
# (same cert, same package). Never generate a new keystore here.
set -euo pipefail
TOOLS=/home/hatch/workspace/tools/android
export JAVA_HOME=$TOOLS/jdk17
export PATH=$JAVA_HOME/bin:$PATH
SDK=$TOOLS/sdk
BT=$SDK/build-tools/35.0.0
AJAR=$SDK/platforms/android-35/android.jar
KEYSTORE=/home/hatch/workspace/reel-blocker-step1/debug.keystore
cd "$(dirname "$0")"
OUT=app/build/manual
rm -rf "$OUT"; mkdir -p "$OUT/compiled" "$OUT/classes" "$OUT/dex"

# 1. Compile + link resources, generate R.java
$BT/aapt2 compile --dir app/src/main/res -o "$OUT/compiled/res.zip"
$BT/aapt2 link -o "$OUT/unsigned.apk" -I "$AJAR" \
  --manifest app/src/main/AndroidManifest.xml \
  --java "$OUT/compiled" --min-sdk-version 26 --target-sdk-version 35 \
  "$OUT/compiled/res.zip"

# 2. Compile Kotlin sources (+ generated R)
find app/src/main/java "$OUT/compiled" -name '*.kt' -o -name '*.java' > "$OUT/sources.txt"
$TOOLS/kotlinc/bin/kotlinc @"$OUT/sources.txt" -classpath "$AJAR" -d "$OUT/classes"

# 3. Dex (include kotlin-stdlib)
$BT/d8 --min-api 26 --lib "$AJAR" --output "$OUT/dex" \
  $(find "$OUT/classes" -name '*.class') $TOOLS/kotlinc/lib/kotlin-stdlib.jar

# 4. Add dex, align, sign with the original key
cp "$OUT/unsigned.apk" "$OUT/withdex.apk"
(cd "$OUT/dex" && zip -q "$OLDPWD/$OUT/withdex.apk" classes.dex)
$BT/zipalign -f 4 "$OUT/withdex.apk" "$OUT/aligned.apk"
$BT/apksigner sign --ks "$KEYSTORE" --ks-pass pass:android --key-pass pass:android \
  --out Veto-2.0.apk "$OUT/aligned.apk"
echo "Built: Veto-2.0.apk"
