#!/bin/bash
# Fabrique build/msix/Values-Adopt-Me.msix pour le Microsoft Store, qui le signe lui-même.
# À lancer après « gradlew :desktop:installDist », avec JAVA_HOME (jpackage) et JAVA_REDUIT (Java préparé par jlink).
# Le nom et l'éditeur sont ceux donnés par le Microsoft Store pour cette app. Ils sont publics.
# Le Store refuse une version qui commence par 0 : 0.4.2 devient 1.4.2.
set -e
cd "$(dirname "$0")/.."
OUT=build/msix; rm -rf "$OUT"; mkdir -p "$OUT/entree"
VERSION=$(sed -n 's/.*versionName = "\(.*\)".*/\1/p' android/build.gradle.kts); [ -n "$VERSION" ]
cp desktop/build/install/desktop/lib/*.jar "$OUT/entree/"
powershell.exe -NoProfile -Command "Add-Type -A System.IO.Compression.FileSystem; [IO.Compression.ZipFile]::ExtractToDirectory('$(cygpath -w "$PWD/Values-Adopt-Me-donnees.zip")','$(cygpath -w "$PWD/$OUT/entree")')"
[ -f "$OUT/entree/pet.bd" ] # les values doivent être là
"$JAVA_HOME/bin/jpackage" --type app-image --name ValuesAdoptMe --app-version "$VERSION" --icon outils/values.ico \
  --input "$OUT/entree" --main-jar desktop.jar --main-class fr.shadeleo.petvalues.desktop.MainKt --runtime-image "$JAVA_REDUIT" --dest "$OUT" \
  --java-options --enable-preview --java-options --enable-native-access=ALL-UNNAMED --java-options -Xmx500m --java-options -XX:+UseG1GC \
  --java-options -XX:InitiatingHeapOccupancyPercent=85 --java-options -XX:G1HeapRegionSize=32m --java-options -Djournal=1 --java-options '-Dpaquet=$APPDIR'
A="$OUT/ValuesAdoptMe"; mkdir "$A/Assets"; cp outils/store/*.png "$A/Assets/"
sed -e "s|@NOM@|${STORE_NOM:-Shade0412.PetTradeValues}|" -e "s|@EDITEUR@|${STORE_EDITEUR:-CN=D5090438-1E1A-43D3-979A-23414D57E726}|" -e "s|@AUTEUR@|${STORE_AUTEUR:-Shade0412}|" \
  -e "s|@TITRE@|${STORE_TITRE:-Pet Trade Values}|" -e "s|@VERSION@|$((${VERSION%%.*} + 1)).${VERSION#*.}.0|" outils/store/AppxManifest.xml > "$A/AppxManifest.xml"
KIT=$(ls -d "/c/Program Files (x86)/Windows Kits/10/bin/"10.*/x64/makeappx.exe | sort -V | tail -1)
MSYS2_ARG_CONV_EXCL='*' "$KIT" pack /o /d "$(cygpath -w "$PWD/$A")" /p "$(cygpath -w "$PWD/$OUT/Values-Adopt-Me.msix")" | tail -2
ls -la "$OUT"/*.msix
