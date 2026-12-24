#!/bin/bash
# Fabrique build/apk/Values-Adopt-Me.apk, avec les values et les images de Values-Adopt-Me-donnees.zip.
set -e
cd "$(dirname "$0")/.."
mkdir -p build/apk
./gradlew :android:assembleRelease --console=plain -q
cp android/build/outputs/apk/release/android-release.apk build/apk/Values-Adopt-Me.apk; ls -la build/apk
