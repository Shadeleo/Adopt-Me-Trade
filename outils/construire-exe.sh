#!/bin/bash
# Fabrique build/exe/Installer-Values-Adopt-Me.exe (public, sans values).
# Avec « perso » : ajoute pet.bd et les images de ce PC. Cette version-là ne doit jamais être partagée.
# À lancer après « gradlew :desktop:installDist » ; l'icône vient de desktop/build/icone.ico.
set -e
cd "$(dirname "$0")/.."
CSC="/c/Windows/Microsoft.NET/Framework64/v4.0.30319/csc.exe"
OUT=build/exe; NAME=Installer-Values-Adopt-Me; [ "$1" = perso ] && NAME=$NAME-perso
T="$OUT/t"; rm -rf "$T"; mkdir -p "$T/app"
cp -r "${JAVA_HOME:?}" "$T/java"; cp desktop/build/install/desktop/lib/*.jar "$T/app/"
cp outils/values.ico "$T/values.ico"
if [ "$1" = perso ]; then cp pet.bd "$T/"; cp -r images-pets "$T/"; fi
R="-r:System.IO.Compression.dll -r:System.IO.Compression.FileSystem.dll -r:System.Windows.Forms.dll -r:System.Drawing.dll -r:Microsoft.CSharp.dll"
"$CSC" -nologo -codepage:65001 -target:winexe -win32icon:'outils\values.ico' $R -out:"$(cygpath -w "$T/Desinstaller.exe")" 'outils\Installateur.cs'
rm -f "$OUT/$NAME.zip"
powershell.exe -NoProfile -Command "Add-Type -A System.IO.Compression.FileSystem; [IO.Compression.ZipFile]::CreateFromDirectory('$(cygpath -w "$PWD/$T")','$(cygpath -w "$PWD/$OUT/$NAME.zip")','Optimal',\$false)"
"$CSC" -nologo -codepage:65001 -target:winexe -win32icon:'outils\values.ico' $R -resource:"$(cygpath -w "$OUT/$NAME.zip")",app.zip -out:"$(cygpath -w "$OUT/$NAME.exe")" 'outils\Installateur.cs'
rm -rf "$T" "$OUT/$NAME.zip"; ls -la "$OUT"
