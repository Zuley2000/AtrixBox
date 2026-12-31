#!/usr/bin/env bash
set -e

DIR="$(cd "$(dirname "$0")" && pwd)"
cd "$DIR"

ANDROID_JAR="$DIR/libs/android.jar"
BUILD_DIR="$DIR/build"
CLASSES_DIR="$BUILD_DIR/classes"
GEN_DIR="$BUILD_DIR/gen"
KEYSTORE="$DIR/debug.keystore"

echo "=== Limpiando compilación anterior ==="
rm -rf "$BUILD_DIR"
mkdir -p "$CLASSES_DIR" "$GEN_DIR"

echo "=== Generando R.java con aapt ==="
aapt package -f -m \
  -J "$GEN_DIR" \
  -M "$DIR/AndroidManifest.xml" \
  -S "$DIR/res" \
  -I "$ANDROID_JAR"

echo "=== Compilando Java ==="
javac -source 1.8 -target 1.8 -cp "$ANDROID_JAR" -d "$CLASSES_DIR" \
  $(find "$DIR/src" "$GEN_DIR" -name "*.java")

echo "=== Convirtiendo a classes.dex con dx ==="
/usr/lib/android-sdk/build-tools/debian/dx --dex --output="$BUILD_DIR/classes.dex" "$CLASSES_DIR"

echo "=== Empaquetando APK ==="
aapt package -f \
  -M "$DIR/AndroidManifest.xml" \
  -S "$DIR/res" \
  -I "$ANDROID_JAR" \
  -F "$BUILD_DIR/AtrixBox-unsigned.apk"

cd "$BUILD_DIR"
aapt add AtrixBox-unsigned.apk classes.dex
cd "$DIR"

echo "=== Firmando APK ==="
if [ ! -f "$KEYSTORE" ]; then
  keytool -genkey -v -keystore "$KEYSTORE" \
    -storepass android -alias androiddebugkey -keypass android \
    -keyalg RSA -keysize 2048 -validity 10000 \
    -dname "CN=AtrixBox,O=Local,C=MX"
fi

apksigner sign \
  --ks "$KEYSTORE" \
  --ks-pass pass:android \
  --key-pass pass:android \
  --out "$BUILD_DIR/AtrixBox.apk" \
  "$BUILD_DIR/AtrixBox-unsigned.apk"

echo "=== ¡Listo! Nuevo APK generado en: $BUILD_DIR/AtrixBox.apk ==="