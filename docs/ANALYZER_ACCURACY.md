# Détection et précision · dev.3 contre dev.4

**Résultat principal.** Les deux lecteurs identifient les onze formats racines. Sur les fichiers compilés dont nous connaissons le contenu, le lecteur retrouve 12 marqueurs réseau sur 16 en dev.3 et 16 sur 16 en dev.4. Les quatre récupérations viennent des deux builds Unity du même projet. Dans un autre essai, le tri des fragments écarte aussi une adresse légitime. Il n’existe pas de score global suffisamment représentatif.

## Définition des contrôles

Une vérité positive est une chaîne attendue dans un fichier et, pour les clients compilés, dans un membre précis de l’archive. Le contrôle indépendant retrouve ses octets dans ce membre et vérifie que l’analyse contient l’observation et un candidat identique. Un double comptage à l’intérieur du même essai n’améliore pas le score. La précision est VP / (VP + FP) et le rappel VP / (VP + FN). La précision suppose que l’ensemble des sorties attendues est connu. Les marqueurs compilés sont une liste positive partielle. Aucune autre adresse découverte dans ces clients n’est automatiquement traitée comme erreur. Un rôle probable est une hypothèse distincte de la présence du texte.

- [Corpus](CLIENT_VALIDATION_CORPUS.md), [relevés dev.3](CLIENT_RESULTS_DEV3.csv), [relevés dev.4](CLIENT_RESULTS_DEV4.csv), [oracle de lecture des octets](../scripts/validation/CheckStudy.py).
- Les applications publiques servent à vérifier l’identité déclarée. Le contrôle Android utilise les originaux examinés via [AAPT2](https://developer.android.com/tools/aapt2). Les chiffres du lecteur intégré ont été obtenus sans son assistance.
- Les exemples synthétiques sont des contrôles de régression connus des développeurs. Ils ne constituent pas une estimation statistique pour d’autres jeux. Les noms de services sont du texte statique. Aucun domaine découvert n’a été interrogé.
- **PASS** signifie que le contrôle a été exécuté avec le résultat attendu. **FAIL** localise une erreur de détection mesurée. **NOT TESTED** indique une vérification qui n’a pas été faite ou une grandeur sans vérité suffisante.

## Lecture structurée et rappel

| Contrôle indépendant | dev.3 | dev.4 |
| --- | ---: | ---: |
| Famille du format racine, un choix par entrée | PASS 11/11 | PASS 11/11 |
| Présence de la variante Unity attendue, Mono puis IL2CPP | FAIL 1/2 | PASS 2/2 |
| Identifiant Android exact | PASS 4/4 | PASS 4/4 |
| Version utilisateur Android exacte | FAIL 3/4 | PASS 4/4 |
| Libellé Android par défaut | FAIL 0/4 | PASS 4/4 |
| Marqueurs réseau contrôlés, VP / FN | FAIL 12 / 4 | PASS 16 / 0 |
| Rappel des marqueurs | 75 % | 100 % |
| Position et longueur exactes parmi les marqueurs retrouvés | PASS 12/12 | PASS 16/16 |
| Encodage compatible parmi les marqueurs retrouvés | PASS 12/12 | PASS 16/16 |

La variante attendue peut coexister avec d’autres technologies. Ce test n’attribue pas un score exclusif de moteur à chaque APK. Il vérifie une seule version d’éditeur, deux modes de compilation. La métadonnée WebGL est un artefact du build. La mesure ne garantit aucune capacité de lecture d’un exécutable WebGL arbitraire.

Exemples en octets, départ à zéro dans le fichier décompressé. Le libellé Android Orchid Sample commence à 91 et occupe 13 octets. La version est à 66 sur 5 octets. Le domaine du XML réseau commence à 66 sur 23 octets. Les littéraux Mono se trouvent à 2 390 sur 60 octets et 2 452 sur 74 octets, en UTF-16LE. Les deux littéraux IL2CPP se trouvent à 88 243 sur 37 octets et 92 696 sur 30 octets, en UTF-8. Les champs ASCII sont compatibles avec UTF-8. Ces contrôles ne permettent pas de distinguer tous les encodages possibles d’une même chaîne ASCII.

## Essais synthétiques distincts

| Jeu étiqueté | dev.3 VP / FP / FN | dev.4 VP / FP / FN | Précision dev.3 → dev.4 | Rappel dev.3 → dev.4 |
| --- | ---: | ---: | ---: | ---: |
| 18 adresses attendues et 11 lignes négatives | 18 / 1 / 0 | 18 / 0 / 0 | 94,74 % → 100 % | 100 % → 100 % |
| 22 cas difficiles, 19 positifs | 19 / 16 / 0 | 18 / 0 / 1 | 54,29 % → 100 % | 100 % → 94,74 % |
| Bruit de 32 Mio avec URL et hôte final | 2 / 139 / 0 | 2 / 2 / 0 | 1,42 % → 50 % | 100 % → 100 % |
| Banc historique de six adresses avec ambiguïté ABC.app | 6 / 1 / 0 | 6 / 1 / 0 | 85,71 % → 85,71 % | 100 % → 100 % |

- **PASS** pour les 18 positifs. Le symbole System.Net n’est plus présenté comme hôte. Sur les 13 rôles à étiquette de référence, 7/13 en dev.3, 13/13 en dev.4. Le jeu exerce Unity, SDK Android, documentation, services système, crash, tiers, local, CDN et contrôles négatifs de suffixe. Certaines catégories n’existaient pas en dev.3. Les 13 exemples ne valident pas toutes les familles. [Détail des étiquettes](../scripts/validation/ValidateClients.java), 516 octets, SHA-256 `a262cc8be3884b5e26423befd14d4f83fec6b8f5a1a08103070c7da7c7a7970d`.
- **FAIL connu** sur le rappel des [cas difficiles](../scripts/validation/SignalCorpus.java). Le cas 16 contient `x.ua` entre des octets malformés sans guillemets, NUL ni nom de champ. Il reste dans FRAGMENT. Les versions avec guillemets, NUL, port ou champ sont retrouvées. La même suite courte peut être fortuite ou légitime. Une promotion automatique réintroduirait du bruit. **FAIL connu** pour `ABC.app`, valeur négative de la fixture historique qui reste syntaxiquement plausible.
- [Bruit](../scripts/AnalysisNoise.java), 33 554 477 octets, graine Java 311, SHA-256 `010ddda30ea89f0226fb6d9a94dc43231e62cc43f1ab4e6b824854c2e8770275`. **PASS** pour la réduction de 98,56 % des FP bruts. **FAIL résiduel** pour les deux fragments `b.sg` et `c::` délimités par NUL. Ces faux positifs apparaissaient auparavant quand de courts segments imprimables ressemblaient à un domaine ou à une IPv6. Le nouveau contrôle examine les frontières binaires, les symboles, la syntaxe et les champs. 397 occurrences de fragments, 118 valeurs distinctes dans la sonde, restent consultables. Le total inclut les occurrences répétées. La vue simple masquait déjà les 139 SHORT_LITERAL et masque toujours les deux restants. Zéro FP visible sur ce banc dans les deux versions. Le suffixe est retrouvé à la position 33 554 440.
- **PASS** pour le ZIP de trois variantes d’encodage, 536 octets, SHA-256 `b370e718f6ea8ccbcaf3bb703c39c32b666879e26ef81bbd99fb2763ded68a3c`. Les trois chaînes suivent café, un idéogramme et un emoji. Les deux versions trouvent les trois positions et longueurs, 15 + 27 en ASCII dans le membre UTF-8, 20 + 54 en UTF-16LE et UTF-16BE. [Générateur](../scripts/validation/ValidateClients.java).
- **NOT TESTED** pour la précision sur l’ensemble des domaines publics, l’utilisation réelle des transports, les décisions de connexion ou la couverture universelle des SDK.

## Durée en millisecondes

Même machine, JDK 21, JVM avec tas initial 64 Mio et plafond 512 Mio, projets isolés. Colonnes rapides sans stockage de chaînes, lecteurs structurels, moteurs ou indices de protocoles. Les octets sont toujours parcourus. Profondeur normale avec les réglages par défaut. Cache réutilisé après une analyse identique dans le même projet. Temps de bout en bout comprenant empreinte, stockage et historique. La relecture du cache conserve ces coûts. Une seule mesure par case dans cette série, effets de chauffe et de charge de fond possibles.

| Échantillon | Rapide 3 / 4 | Approfondie 3 / 4 | Cache 3 / 4 | Approfondie 4 avec AAPT2 |
| --- | ---: | ---: | ---: | ---: |
| Calculator | 1 112 / 1 232 | 1 053 / 1 373 | 322 / 326 | 1 937 |
| 2048 | 790 / 992 | 1 057 / 1 233 | 274 / 257 | 1 675 |
| Puzzles | 979 / 1 024 | 1 236 / 1 422 | 276 / 302 | 1 797 |
| Orchid APK | 168 / 144 | 133 / 116 | 176 / 123 | 317 |
| Orchid XAPK | 121 / 146 | 191 / 128 | 141 / 177 | hors périmètre |
| Mono | 2 981 / 3 088 | 3 627 / 4 397 | 423 / 449 | hors périmètre |
| IL2CPP | 230 / 193 | 290 / 339 | 136 / 185 | hors périmètre |
| JAR | 212 / 131 | 185 / 118 | 114 / 130 | hors périmètre |
| DLL native | 204 / 137 | 139 / 159 | 158 / 157 | hors périmètre |
| DLL .NET | 287 / 159 | 252 / 126 | 172 / 121 | hors périmètre |
| EXE .NET | 324 / 161 | 258 / 129 | 171 / 116 | hors périmètre |

Le Mono complet passe de 47 476 à 53 788 observations. Les deux littéraux ajoutés en fin d’inventaire auraient pu être cachés par le quota de chaînes génériques. Les champs structurés sont désormais prioritaires et les tables répétitives plafonnées séparément. Le compromis coûte environ 770 ms sur cette mesure. Le cache est utile sur les grandes archives. Sur les petits fichiers, les écritures et la variabilité du système peuvent coûter plus cher que la lecture initiale. La colonne AAPT2 concerne des passages distincts avec l’adaptateur, dont le contrôle de l’empreinte et la création du paquet réduit. Les différences de temps ne mesurent pas isolément le coût du processus.

**Banc historique de 320 Mio**, même `-Xmx192m`, 335 546 549 octets décompressés, SHA-256 `3fc72d3c7be28198b273918a2742a86fec8ce8ce9e0ee4c4b43fe6205aab9a41`. PASS. Dev.3 1 177,39 ms sans cache, 55,34 ms avec cache, pic échantillonné du banc 94,2 Mio. Dev.4 953,57 ms, 25,84 ms et 96,5 Mio. Annulation dev.4 en 0,285 ms sans analyse persistée. Ce sont des passages ponctuels sur des données répétitives. Les temps ne préjugent pas de ceux d’un jeu compressé réel.

## Relancer l’étude

1. Préparer les [entrées et compilateurs](CLIENT_VALIDATION_CORPUS.md) et deux builds Java 21 dans des dossiers séparés. Exécuter `scripts/validation/Measure.ps1 -Build target/dev4-baseline -Run dev4-study3` puis `scripts/validation/Measure.ps1 -Build target/rc4 -Run dev4-study4` avec JAVA_HOME réglé sur le JDK. Choisir deux noms de résultats neufs.
2. Exécuter `python scripts/validation/CheckStudy.py out/dev4-study3 out/dev4-study4`. L’oracle lit les résultats SQLite en lecture seule. Les journaux truth.log et noise.log complètent les CSV. Les colonnes versions et engines peuvent agréger plusieurs composants.
3. Compiler séparément SignalCorpus.java et AnalysisBench.java avec le JAR et les bibliothèques de chaque build, puis lancer les deux programmes de banc. Pour le contrôle facultatif, compiler CheckAdapter.java et lui fournir l’empreinte locale du SDK vérifiée, un répertoire neuf et les APK de confiance. Aucun client importé n’est exécuté.
