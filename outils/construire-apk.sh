#!/bin/bash
# Fabrique build/apk/Values-Adopt-Me.apk (public, sans values), ou avec « perso » une version pour ses propres appareils.
set -e
cd "$(dirname "$0")/.."
NAME=Values-Adopt-Me; ARGS=(); mkdir -p build/apk
if [ "$1" = perso ]; then
  NAME=$NAME-perso; ARGS=(-Pperso=oui); rm -rf build/perso; mkdir -p build/perso/base
  cp pet.bd build/perso/base/; cp -r images-pets build/perso/base/
fi
./gradlew :android:assembleRelease "${ARGS[@]}" --console=plain -q
cp android/build/outputs/apk/release/android-release.apk "build/apk/$NAME.apk"; ls -la build/apk
