#!/bin/bash
# Refait Values-Adopt-Me-donnees.zip depuis la base de ce PC : pet.bd, images-pets et les pets déjà reconnus.
set -e
cd "$(dirname "$0")/.."
python - "$HOME/ValuesAdoptMe/donnees/mes-pets.json" <<'P'
import os, sys, zipfile
with zipfile.ZipFile("Values-Adopt-Me-donnees.zip", "w", zipfile.ZIP_DEFLATED) as z:
    z.write("pet.bd"); z.write(sys.argv[1], "mes-pets.json")
    for f in sorted(os.listdir("images-pets")): z.write("images-pets/" + f)
P
ls -la Values-Adopt-Me-donnees.zip
