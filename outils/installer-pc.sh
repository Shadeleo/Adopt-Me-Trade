#!/bin/bash
# Pose l'application complète (Java compris) dans le dossier personnel et son raccourci sur le Bureau.
# À lancer après « gradlew :desktop:installDist :desktop:test ». pet.bd et les images restent sur ce PC.
set -e
cd "$(dirname "$0")/.."
APP="$HOME/ValuesAdoptMe"; JBR="${JAVA_HOME:?}"
mkdir -p "$APP/donnees" "$APP/app"
[ -x "$APP/java/bin/javaw.exe" ] || cp -r "$JBR" "$APP/java"
cp desktop/build/install/desktop/lib/*.jar "$APP/app/"
cp pet.bd "$APP/"; cp -r images-pets "$APP/"
cp desktop/build/icone.ico "$APP/values.ico"
for f in mes-pets.json mes-values.json images-vues.bin dernier-excel.xlsx; do
  if [ -f "$LOCALAPPDATA/ValuesAdoptMe/$f" ]; then cp -n "$LOCALAPPDATA/ValuesAdoptMe/$f" "$APP/donnees/" || true; fi
done
powershell.exe -NoProfile -Command '
$app = Join-Path $env:USERPROFILE "ValuesAdoptMe"
$l = (New-Object -ComObject WScript.Shell).CreateShortcut((Join-Path ([Environment]::GetFolderPath("Desktop")) "Values Adopt Me.lnk"))
$l.TargetPath = "$app\java\bin\javaw.exe"
$l.Arguments = "--enable-preview --enable-native-access=ALL-UNNAMED -Xmx500m -XX:+UseG1GC -XX:InitiatingHeapOccupancyPercent=85 -XX:G1HeapRegionSize=32m -Djournal=1 -cp app\* fr.shadeleo.petvalues.desktop.MainKt"
$l.WorkingDirectory = $app; $l.IconLocation = "$app\values.ico"; $l.Description = "Values Adopt Me"
$l.Save()'
du -sm "$APP"; ls "$APP" "$APP/donnees"
