# Mesures de l’analyse hors ligne · 3.0.0-dev.3

Consulter le [comparatif 00.4](ANALYZER_ACCURACY.md) pour les nouveaux contrôles de rappel, les clients compilés, les mesures par format et les limites observées. Les résultats ci-dessous restent la référence historique.

Mesures locales du 26 décembre 2026 sur Windows 10 x64, Ryzen 5 3600, 16 Gio de RAM, JDK Temurin 21.0.13.1+2. Le JAR de la distribution a pour empreinte `320ded0ba964523956d80920a060138154fbd48e1456eab62921ca33b9bec3fc`. Les données sont générées et temporaires. Aucun client réel. Les durées sont des observations de passages individuels, avec d’autres tâches locales possibles, dont la création du paquet. Ne pas les utiliser comme engagement de débit.

## Même archive de référence avant et après

Le [rapport d’audit](AUDIT_00_3.md) décrit le scanner précédent. Les deux appels à `Workbench.analyze` utilisent le même générateur et un tas plafonné à 96 Mio. Le texte autonome est traité avant le chronométrage du conteneur. Le SHA-256 est identique sur les deux archives, 4 entrées et 10 519 035 octets développés. Les deux mesures excluent JavaFX et SQLite. La nouvelle lecture effectue davantage de travail. Cette hausse est un coût observé à surveiller.

| Contrôle | dev.2 | dev.3 |
| --- | --- | --- |
| Texte autonome | Refus ZIP | Lu |
| Temps du conteneur | 57 ms | 117 ms |
| Origines dans le résumé interne | 6 | 10 |
| Port du domaine isolé | Perdu | Conservé |
| IPv4, IPv6, localhost et .museum | Manqués | Présents |
| Fichier texte nommé .swf | Faux indice Flash | Aucun indice Flash |
| Fichier nommé ABC.app dans le texte | Faux domaine | Faux domaine de rôle inconnu, confiance faible |
| Adresse WebSocket tardive | Présente | Présente avec position dans les preuves détaillées |

## Charge avec stockage

[AnalysisBench.java](../scripts/AnalysisBench.java) exécute `Research.analyze` avec un projet neuf, empreinte du fichier, lecture si nécessaire et transaction SQLite. Les archives portent une extension .bin et contiennent deux APK synthétiques regroupables, des chaînes, du XML, du JSON et une bibliothèque ELF. La charge en volume est principalement une suite de zéros compressibles. Le pic du tas est échantillonné toutes les 5 ms sur le processus de test, y compris les générateurs. Il ne couvre ni la mémoire native de SQLite ni l’ensemble du poste.

| Entrée | Taille sur disque | Octets développés | Temps total | Lecture initiale seule |
| --- | ---: | ---: | ---: | ---: |
| Étiquettes, premier appel | 159 | 159 | 387,11 ms | 74 ms |
| A, 12 Mio de remplissage | 13 655 | 12 585 141 | 425,06 ms | 355 ms |
| B, 320 Mio de remplissage | 327 565 | 335 546 549 | 1 211,11 ms | 1 141 ms |
| B, réutilisation | 327 565 | 335 546 549 déjà inventoriés | 58,04 ms | Aucune nouvelle décompression |
| A, paramètres modifiés | 13 655 | 12 585 141 | 225,10 ms | 56 ms |

- **PASS** pour l’égalité de toutes les preuves au retour du cache. Un changement de paramètres impose une nouvelle lecture. Empreinte de B `3fc72d3c7be28198b273918a2742a86fec8ce8ce9e0ee4c4b43fe6205aab9a41`.
- **PASS** pour les 8 formats étiquetés sur 14 éléments, avec les deux APK, XAPK, XML, SO, les deux JSON et le faux SWF reconnu comme texte. Les autres éléments ne font pas partie de cette mesure. L’indice Android natif attendu est présent, Flash est absent. Les autres moteurs sont couverts par des tests structurels synthétiques, sans estimation générale d’exactitude.
- **PASS** pour les 3 chaînes UTF-8, UTF-16LE et UTF-16BE, le texte non latin et le caractère supplémentaire. L’URL WSS commence à l’octet 10 518 519, neuf octets avant une frontière de 32 Kio. Les deux occurrences d’un même domaine restent liées à un rôle unique.
- **PASS** sur les six adresses attendues. Un faux positif `ABC.app` parmi les six contre-exemples. Aucun faux négatif dans ce petit jeu. La précision observée sur ces douze cas ne permet aucune extrapolation.
- **PASS** pour 61 lignes comparées en 45,12 ms. Les quatre états de fichiers, la configuration et les adresses modifiées sont contrôlés. Le comparateur lit les résultats depuis SQLite.
- **PASS** pour l’interruption pendant la décompression de B, 0,442 ms entre le signal donné dans le rappel de progression et le retour, sans exécution ajoutée. Ce délai ne mesure pas un clic ni la latence de l’interface.
- Tas maximal observé de 98 801 816 octets, soit 94,2 Mio sur 192 Mio autorisés.

## Test de bruit

[AnalysisNoise.java](../scripts/AnalysisNoise.java) génère 32 Mio avec `java.util.Random`, graine 311, huit zéros puis une URL connue. Lecture directe du moteur sans SQLite ni JavaFX. Le relevé du tas se fait aux rappels de lecture. Ce protocole est distinct de la mesure précédente.

L’analyse a traité 33 554 477 octets en 1 325,84 ms. Le maximum relevé pendant les lectures est de 152 384 288 octets, soit 145,3 Mio. Le plafond de 10 000 chaînes a laissé le résultat explicitement partiel. L’URL finale et son offset ont été retrouvés. SHA-256 `010ddda30ea89f0226fb6d9a94dc43231e62cc43f1ab4e6b824854c2e8770275`.

L’extraction brute a aussi trouvé 139 fragments accidentels. Deux avaient initialement été classés locaux avec confiance élevée. Après correction les 139 restent accessibles en confiance faible sous le motif `SHORT_LITERAL`. La synthèse initiale n’en montre aucun et propose leur nombre et une case pour les réafficher. Le test JavaFX confirme l’action de cette case sur un petit échantillon séparé. **PASS** pour la séparation et la conservation des observations. La détection exhaustive sans faux positifs demeure hors de portée. Les fragments courts légitimes dans des binaires opaques peuvent eux aussi être relégués.

## Reproduire après création du paquet

Depuis la racine, dans PowerShell avec JAVA_HOME pointant vers le JDK 21, utiliser les commandes suivantes. Le premier programme utilise un JAR dont le manifeste contient son numéro de version. Les deux autres acceptent le même chemin de classes. La compilation préalable du test de charge évite d’inclure le compilateur de sources dans sa mesure du tas.

```powershell
$bin = Join-Path $env:JAVA_HOME bin
$cp = 'target/windows-release/OpenTheDoor.jar;target/windows-release/lib/*'
& "$bin/java.exe" -Xmx96m -cp $cp scripts/AnalyzerReference.java
[void][IO.Directory]::CreateDirectory('out/dev3bench')
& "$bin/javac.exe" -encoding UTF-8 -cp $cp -d out/dev3bench scripts/AnalysisBench.java
& "$bin/java.exe" -Xmx192m -cp "out/dev3bench;$cp" AnalysisBench
& "$bin/java.exe" -Xmx192m -cp $cp scripts/AnalysisNoise.java
```

Les mesures réseau indépendantes figurent dans le [rapport de livraison](DELIVERY_00_3.md) et les [lignes du banc de capture](CAPTURE_RESULTS_00_3.csv).
