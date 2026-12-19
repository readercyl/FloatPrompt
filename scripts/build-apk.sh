#!/bin/bash
# 构建 APK：aapt2 编译资源 → javac → d8 → zipalign → apksigner，不依赖 Gradle/Xcode。
# 依赖：JDK 17（JAVA_HOME 或 ~/Library/Android/jdk/*/Contents/Home）、
#       Android SDK（ANDROID_SDK_ROOT 或 ~/Library/Android/sdk，含 build-tools;34.0.0 与 platforms;android-34）。
set -euo pipefail

VERSION_NAME="${VERSION_NAME:-0.2.0}"
VERSION_CODE="${VERSION_CODE:-2}"

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
SDK="${ANDROID_SDK_ROOT:-$HOME/Library/Android/sdk}"
BT="$SDK/build-tools/34.0.0"
JAR="$SDK/platforms/android-34/android.jar"

if [ -z "${JAVA_HOME:-}" ]; then
  for d in "$HOME/Library/Android/jdk"/*/Contents/Home; do
    if [ -x "$d/bin/javac" ]; then export JAVA_HOME="$d"; break; fi
  done
fi
if [ -z "${JAVA_HOME:-}" ] || [ ! -x "$JAVA_HOME/bin/javac" ]; then
  echo "找不到 JDK 17：请设置 JAVA_HOME，或把 JDK 放到 ~/Library/Android/jdk/<版本>/Contents/Home" >&2
  exit 1
fi
if [ ! -x "$BT/aapt2" ] || [ ! -f "$JAR" ]; then
  echo "找不到 Android SDK 组件：需要 ${BT} 与 ${JAR}（可用 sdkmanager 安装 build-tools;34.0.0 与 platforms;android-34）" >&2
  exit 1
fi
export PATH="$JAVA_HOME/bin:$BT:$PATH"

SRC="$ROOT/app/src/main"
INT="$ROOT/build/intermediate"
GEN="$ROOT/build/gen"
CLASSES="$ROOT/build/classes"
DEX="$ROOT/build/dex"
rm -rf "$GEN" "$CLASSES" "$DEX" "$INT"
mkdir -p "$GEN" "$CLASSES" "$DEX" "$INT"

echo "==> 编译资源"
aapt2 compile --dir "$SRC/res" -o "$INT/res.zip"

echo "==> 链接资源与清单"
aapt2 link -o "$INT/base.apk" \
  -I "$JAR" \
  --manifest "$SRC/AndroidManifest.xml" \
  --java "$GEN" \
  --min-sdk-version 26 \
  --target-sdk-version 34 \
  --version-code "$VERSION_CODE" \
  --version-name "$VERSION_NAME" \
  --auto-add-overlay \
  "$INT/res.zip"

echo "==> 编译 Java"
find "$SRC/java" "$GEN" -name '*.java' > "$INT/sources.txt"
javac -encoding UTF-8 -source 8 -target 8 -bootclasspath "$JAR:$BT/core-lambda-stubs.jar" -Xlint:-options \
  -d "$CLASSES" @"$INT/sources.txt"

echo "==> 转换 dex"
jar cf "$INT/classes.jar" -C "$CLASSES" .
d8 --release --lib "$JAR" --min-api 26 --output "$DEX" "$INT/classes.jar"

echo "==> 打包与签名"
cp "$INT/base.apk" "$INT/unsigned.apk"
zip -q -j "$INT/unsigned.apk" "$DEX/classes.dex"
zipalign -f -p 4 "$INT/unsigned.apk" "$INT/aligned.apk"

KEYSTORE="${FLOATPROMPT_KEYSTORE:-$HOME/.android/floatprompt.keystore}"
if [ ! -f "$KEYSTORE" ]; then
  mkdir -p "$(dirname "$KEYSTORE")"
  keytool -genkeypair -keystore "$KEYSTORE" -alias floatprompt \
    -keyalg RSA -keysize 2048 -validity 10000 \
    -storepass android -keypass android \
    -dname "CN=FloatPrompt, O=Qingcheng, C=CN" >/dev/null 2>&1
  echo "已生成本机签名密钥：${KEYSTORE}（请保留，后续升级需同一密钥）"
fi

OUT="$ROOT/build/FloatPrompt-${VERSION_NAME}.apk"
apksigner sign --ks "$KEYSTORE" --ks-key-alias floatprompt \
  --ks-pass pass:android --key-pass pass:android \
  --out "$OUT" "$INT/aligned.apk"
apksigner verify --print-certs "$OUT" | head -3
echo "APK: $OUT"
ls -lh "$OUT"
