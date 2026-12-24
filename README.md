# Adopt Me Trade

Affiche la value de chaque pet et de chaque objet directement sur ton sac et tes trades dans **Adopt Me** (Roblox), pour ne plus te faire arnaquer.

![Sac avec les values posées sur chaque pet](docs/images/sac.png)

*Les values visibles sur ces images sont inventées.*

## Ce que ça fait

- La value se pose toute seule sur chaque case, sans clic ni recherche.
- Pendant un trade : ton total, celui de l'autre, et ce que tu gagnes ou perds.
- Une roue qui tourne : l'objet est vu, mais pas encore reconnu. Une croix : il est reconnu, mais n'a pas de value.
- Couleurs : rouge à vert de 0 à 5, violet dès 5, jaune dès 10.
- Affichage en Shark ou en Frost.
- Le même design et les mêmes boutons sur PC et sur mobile.

![Trade avec les values](docs/images/trade.png)

## Installer

Les fichiers sont dans les [Releases](../../releases).

**PC (Windows)**

1. Ouvre `Installer-Values-Adopt-Me.exe`.
2. Pour relancer l'app plus tard, double-clique sur l'icône « Values Adopt Me » du Bureau. L'installateur ne sert qu'une fois.

Le fichier n'a pas encore de signature officielle. Si le **Contrôle intelligent des applications** est activé sur ton PC, Windows bloque l'installation. Ne désactive pas cette protection : attends une version signée.

**Android (téléphone et tablette)**

1. Ouvre `Values-Adopt-Me.apk` et accepte l'installation depuis ton navigateur si Android le demande.
2. Ouvre l'app, appuie sur « Activer », choisis Values Adopt Me et active l'option. Une seule fois suffit.
3. Ouvre Roblox et accepte le partage d'écran : c'est le mode fluide, les values suivent ton sac quand il défile.

Tu fais un live ? Dans l'app, appuie sur « Passer en mode live » : aucun partage d'écran, mais les values se cachent pendant que le sac défile.

Android affiche « Paramètre restreint » ? C'est sa protection pour les apps installées hors du Play Store. L'app t'explique comment l'autoriser pour elle seule. Il faut Android 11 ou plus.

**iPhone et iPad** : impossible. iOS ne laisse pas une app dessiner par-dessus un jeu.

## Les values

Les values et les images viennent d'[Elvebredd](https://elvebredd.com), avec son accord. Elles sont déjà dans les deux apps. Pour avoir les dernières, clique sur le bouton de mise à jour du pop-up : l'app les télécharge depuis ce GitHub, sans rien réinstaller. Tes propres changements sont gardés.

Tu peux changer une value avec le crayon, ou toute la base dans Excel avec le bouton de téléchargement.

## Vie privée

L'app ne regarde que la fenêtre de Roblox, et seulement quand le jeu est devant : jeu fermé ou caché, elle ne voit rien. L'image est lue sur ton appareil, jamais enregistrée ni envoyée. Sur Android, elle utilise le service d'accessibilité et, en mode fluide, le partage d'écran : Android ne lui envoie plus aucune image dès que tu quittes le jeu. L'app ne va sur internet que si tu cliques sur le bouton de mise à jour, pour télécharger les values depuis GitHub. Elle ne clique jamais dans le jeu et ne le modifie pas. Ces values sont signées : l'app refuse tout fichier qui ne vient pas de nous, même si ce GitHub était piraté.

## Construire

Il faut un JDK 21 (celui d'Android Studio convient) et le SDK Android.

```
./gradlew :core:test :desktop:test
./gradlew :desktop:installDist && bash outils/construire-exe.sh
bash outils/construire-apk.sh
```

Police : [Source Sans Pro](https://github.com/adobe-fonts/source-sans), © Adobe, sous licence [SIL OFL 1.1](core/src/main/resources/police/OFL.txt).

Projet de fan, sans lien avec Roblox, Adopt Me ni Elvebredd.
