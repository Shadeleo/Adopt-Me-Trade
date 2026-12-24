#!/bin/bash
# Met en ligne pet.bd et images-pets : le bouton de mise à jour des apps les prend sur la branche « donnees ».
# Les images d'abord dans le même envoi, donc une app ne voit jamais des values sans leurs images.
set -e
cd "$(dirname "$0")/.."
R=build/donnees/enligne; U=$(git remote get-url origin)
if [ ! -d "$R/.git" ]; then
  mkdir -p "$R"; git -C "$R" init -q -b donnees; git -C "$R" remote add origin "$U"
  git -C "$R" config user.name "$(git config user.name)"; git -C "$R" config user.email "$(git config user.email)"
  git -C "$R" config core.autocrlf false; git -C "$R" config core.longpaths true
fi
if git -C "$R" fetch -q --depth 1 origin donnees 2>/dev/null; then git -C "$R" reset -q --hard FETCH_HEAD; fi
cp pet.bd "$R/"; mkdir -p "$R/images-pets"; cp images-pets/* "$R/images-pets/"
printf '%s\n' '# Values en ligne' '' "Les dernières values et images d'[Elvebredd](https://elvebredd.com), avec son accord. Les apps les téléchargent quand on clique sur leur bouton de mise à jour." > "$R/README.md"
git -C "$R" add -A
if git -C "$R" diff --cached --quiet; then echo "Rien de nouveau"; exit; fi
git -C "$R" commit -q -m "Values du $(date +%d/%m/%Y)"
git -C "$R" push -q origin donnees
git -C "$R" log --format='%h %ae %s' -1
