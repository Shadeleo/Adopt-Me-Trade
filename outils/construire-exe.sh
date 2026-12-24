#!/bin/bash
# Fabrique build/exe/Installer-Values-Adopt-Me.exe, avec les values et les images de Values-Adopt-Me-donnees.zip.
# À lancer après « gradlew :desktop:installDist » ; l'icône vient de desktop/build/icone.ico.
set -e
cd "$(dirname "$0")/.."
CSC="/c/Windows/Microsoft.NET/Framework64/v4.0.30319/csc.exe"
OUT=build/exe; NAME=Installer-Values-Adopt-Me
T="$OUT/t"; rm -rf "$T"; mkdir -p "$T/app"
cp -r "${JAVA_HOME:?}" "$T/java"; cp desktop/build/install/desktop/lib/*.jar "$T/app/"
cp outils/values.ico "$T/values.ico"
powershell.exe -NoProfile -Command "Add-Type -A System.IO.Compression.FileSystem; [IO.Compression.ZipFile]::ExtractToDirectory('$(cygpath -w "$PWD/Values-Adopt-Me-donnees.zip")','$(cygpath -w "$PWD/$T")')"
[ -f "$T/pet.bd" ] # les values doivent être là
R="-r:System.IO.Compression.dll -r:System.IO.Compression.FileSystem.dll -r:System.Windows.Forms.dll -r:System.Drawing.dll -r:Microsoft.CSharp.dll"
"$CSC" -nologo -codepage:65001 -target:winexe -win32icon:'outils\values.ico' $R -out:"$(cygpath -w "$T/Desinstaller.exe")" 'outils\Installateur.cs'
rm -f "$OUT/$NAME.zip"
powershell.exe -NoProfile -Command "Add-Type -A System.IO.Compression.FileSystem; [IO.Compression.ZipFile]::CreateFromDirectory('$(cygpath -w "$PWD/$T")','$(cygpath -w "$PWD/$OUT/$NAME.zip")','Optimal',\$false)"
"$CSC" -nologo -codepage:65001 -target:winexe -win32icon:'outils\values.ico' $R -resource:"$(cygpath -w "$OUT/$NAME.zip")",app.zip -out:"$(cygpath -w "$OUT/$NAME.exe")" 'outils\Installateur.cs'
ls "$T"; ls "$T/images-pets" | wc -l
rm -rf "$T" "$OUT/$NAME.zip"; ls -la "$OUT"
