#!/bin/bash
# Met en ligne pet.bd et images-pets : le bouton de mise à jour des apps les prend sur la branche « donnees ».
# Tout est signé avec une clé gardée hors du projet : sans elle, même un GitHub piraté ne peut pas donner de fausses values.
# Les images d'abord dans le même envoi, donc une app ne voit jamais des values sans leurs images.
set -e
cd "$(dirname "$0")/.."
R=build/donnees/enligne; U=$(git remote get-url origin)
CLE="$(cygpath -m "$HOME/.values-adopt-me/values-cle.pem")"
[ -f "$CLE" ] || { echo "Clé de signature absente : $CLE"; exit 1; }
if [ ! -d "$R/.git" ]; then
  mkdir -p "$R"; git -C "$R" init -q -b donnees; git -C "$R" remote add origin "$U"
  git -C "$R" config user.name "$(git config user.name)"; git -C "$R" config user.email "$(git config user.email)"
  git -C "$R" config core.autocrlf false; git -C "$R" config core.longpaths true
fi
if git -C "$R" fetch -q --depth 1 origin donnees 2>/dev/null; then git -C "$R" reset -q --hard FETCH_HEAD; fi
# Seuls les fichiers de ce PC sont signés : un fichier glissé sur GitHub par quelqu'un d'autre est effacé, jamais signé.
rm -rf "$R/images-pets"; cp pet.bd "$R/"; mkdir -p "$R/images-pets"; cp images-pets/* "$R/images-pets/"
printf '%s\n' '# Values en ligne' '' "Les dernières values et images d'[Elvebredd](https://elvebredd.com), avec son accord. Les apps les téléchargent quand on clique sur leur bouton de mise à jour." > "$R/README.md"
git -C "$R" add -A
if git -C "$R" diff --cached --quiet && [ -s "$R/empreintes.sig" ]; then echo "Rien de nouveau"; exit; fi
# Une ligne par fichier : son empreinte, une espace, son nom. Puis la signature de cette liste.
({ echo pet.bd; find images-pets -type f | LC_ALL=C sort; } | tr '\n' '\0' | xargs -0 sha256sum | sed -E 's/^([0-9a-f]{64}) [ *]/\1 /') > "$R/empreintes.txt"
openssl dgst -sha256 -sign "$CLE" -out "$R/empreintes.sig" "$R/empreintes.txt"
openssl dgst -sha256 -prverify "$CLE" -signature "$R/empreintes.sig" "$R/empreintes.txt" > /dev/null || { echo "Signature ratée"; exit 1; }
git -C "$R" add -A
git -C "$R" commit -q -m "Values du $(date +%d/%m/%Y)"
git -C "$R" push -q origin donnees
git -C "$R" log --format='%h %ae %s' -1
