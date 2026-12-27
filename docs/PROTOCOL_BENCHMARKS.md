# Mesures de la phase 00.8

27 décembre 2026, Windows 10 x64, Temurin 21.0.13.1+2, Ryzen 5 3600, 16 Gio et disque SATA. Mesures observées sur ce poste avec des données synthétiques. Les pics indiquent le tas Java utilisé aux instants échantillonnés. La mémoire native, le cache du système et des pointes entre deux mesures peuvent s’ajouter. Les bancs du laboratoire utilisent le JAR final. Certains essais ont partagé la machine avec le conditionnement ou une autre vérification. Il n’y a pas de garantie de débit ni de comparaison statistique sur une seule paire.

## Corps de message déclaratif

[CodecBench](../scripts/CodecBench.java) valide d’abord mille lectures de chaque JSON avec égalité complète, puis chauffe le décodeur sur dix mille itérations. La structure simple comporte un UInt8 et un UInt16 sur trois octets. La seconde comporte un tableau de deux structures, chacune avec deux champs, suivi d’un texte UTF-8. Chaque itération vérifie chemins, positions, longueurs, valeurs, statut et reliquat. Les entrées sont comparées aux vecteurs hexadécimaux après la boucle. Les timings incluent ces assertions et excluent SQLite, l’affichage et la reconstruction TCP.

| Structure | Messages | Durée en ms | Messages/s | Pic en octets | Erreurs | Reliquat |
| --- | ---: | ---: | ---: | ---: | ---: | ---: |
| Simple | 1 000 | 2,865 | 349 016 | 33 979 408 | 0 | 0 |
| Simple | 10 000 | 56,048 | 178 418 | 36 306 944 | 0 | 0 |
| Simple | 100 000 | 98,773 | 1 012 420 | 42 141 624 | 0 | 0 |
| Simple | 1 000 000 | 559,402 | 1 787 624 | 41 890 064 | 0 | 0 |
| Imbriquée | 1 000 | 13,460 | 74 294 | 41 869 640 | 0 | 0 |
| Imbriquée | 10 000 | 73,753 | 135 587 | 26 200 176 | 0 | 0 |
| Imbriquée | 100 000 | 274,528 | 364 261 | 41 934 384 | 0 | 0 |
| Imbriquée | 1 000 000 | 1 145,085 | 873 298 | 42 981 520 | 0 | 0 |

La lecture, la validation et la comparaison de 1 000 profils simples ont pris 322,191 ms. Le profil imbriqué a pris 197,515 ms. L’ordre de passage et l’échauffement de la JVM influencent ces résultats.

## Découpage, transformations et atelier

| Banc | Volume | Durée | Débit par seconde | Pic de tas en octets | État |
| --- | ---: | ---: | ---: | ---: | --- |
| [Lecture fragmentée U16 BE](../scripts/LabBench.java) | 1 000 000 messages, 128 000 000 octets | 578,174 ms | 1 729 585 messages | 6 774 832 | PASS |
| GZIP | 100 000 blocs | 408,766 ms | 244 639 blocs | 65 043 984 | PASS |
| Extraction, Base64, GZIP, UTF-8, JSON | 10 000 chaînes | 138,658 ms | 72 120 chaînes | 65 667 864 | PASS |
| [Profil Orbite](../scripts/BenchProfiles.java) avec validation JSON | 1 000 | 272,546 ms | 3 669 profils | 43 703 856 | PASS |
| Deux révisions, 9 vecteurs, comparaison et écriture SQLite | 50 rapports | 23,252 s | 2,15 rapports | 42 823 472 | PASS |
| ZIP privé, écriture, relecture et contrôle des vecteurs | 50 archives | 1,234 s | 40,53 archives | 43 332 784 | PASS |
| [Éditeur JavaFX actif](../scripts/LabDesktopBench.java) | 250 000 messages | 1,283 s | 194 845 messages | 78 857 088 | PASS |

Aucune erreur ni octet inexpliqué sur les données positives des bancs de flux, compression et interface. Le jeu mixte Orbite conserve à chaque comparaison les [quatre refus voulus et 40 octets inexpliqués](PROTOCOL_VALIDATION.md). L’archive réimportée conserve chaque fixture bit pour bit. L’arrêt du découpage au huitième contrôle a pris 4,420 ms, préannulation de cent essais en 0,802 ms au total. Le test unitaire annule aussi après deux résultats et exige l’absence d’un rapport tronqué.

Pendant le décodage de 250 lots de 1 000 messages dans le travailleur du bureau, 214 sondes de la file JavaFX ont donné un 95e centile de 0,268 ms, maximum 0,922 ms. La fenêtre était ouverte sur le concepteur. Le banc ne dessine pas 250 000 lignes à la fois.

## Continuité des bancs historiques

- **Écoutes et SQLite**. [Référence dev.7](CAPTURE_RESULTS_00_8_BASELINE.csv) et [intégration dev.8](CAPTURE_RESULTS_00_8.csv) construites pour cette campagne. `LoadCheck.java` inchangé donne deux fois 100 000 reçus et enregistrés. Pour le million de charges de 128 octets, 94,031 s en référence, puis 79,905 s, 12 515 événements/s, tas 70 102 336 octets, stockage 273 424 384 octets. Chaque ligne a été relue. Même SHA-256 `89a73969f1f2a52a2c00b55b3c3700ec5e99a5d718bc9509a7d028a9781d48c9`, aucun incomplet ou rejet. Dernière page retrouvée en 42,4 ms dans le bureau. La phase précédente indiquait 83,334 s. La variation interdit de conclure à un gain systématique.
- **Charge et pannes**. Le scénario soutenu de 300 000 événements passe de 60,152 à 65,088 s. La série d’arrêt à 50 000 passe de 3,911 à 10,384 s pendant d’autres travaux sur disque. Les événements de ces deux séries ont tous été conservés. Les défauts provoqués sont visibles et réconciliés. Par exemple, la saturation simulée SQLite retrouve 1 025 enregistrements + 8 192 incomplets + 783 rejets sur 10 000. Durabilité inchangée. Continuer les répétitions en alternance avant de fixer un seuil de performance.
- **TCP**. [StreamBench](../scripts/StreamBench.java) reconstruit 1 000 000 segments de 128 octets en 1 123,17 ms puis vérifie en 150,33 ms. Tas 43 221 648 octets, navigation p95 0,0758 ms. Les 128 flux de 512 segments passent en 644,20 ms. Annulation 0,106 ms et nettoyage contrôlé.
- **Inspection**. [InspectionBench](../scripts/InspectionBench.java) a importé 100 002 trames en 8 827,65 ms, suivi 12,8 Mo en 1 308,62 ms, retrouvé une occurrence en 1 286,91 ms, rouvert et vérifié en 1 556,95 ms. [BinaryBench](../scripts/BinaryBench.java) a mesuré 886,31 Mio/s en recherche exacte, 227,13 Mio/s avec jokers, 241,18 Mio/s pour la comparaison par position et 189,16 Mio/s sur la sortie GZIP. Alignement et annulation vérifiés.
- **Fichiers et direct**. [DiscoveryBench](../scripts/DiscoveryBench.java) valide 10 000 PCAP en 922 ms, 10 000 PCAPNG en 887 ms, 100 000 PCAP en 4 317 ms et 1 000 000 en 32 461 ms. Sur le million, 30 806 paquets/s, 44 870 288 octets de tas, zéro rejet ou incomplet, pertes d’origine inconnues. [DiscoveryLiveBench](../scripts/DiscoveryLiveBench.java) avec Npcap 1.79, deux ports réservés sur 127.0.0.1 et filtre précis. 24 000 envois et réceptions UDP sur 120,007 s, 24 000 conservés, aucune perte rapportée, 59 parties, 16 867 associations au processus, intégrité SQLite vérifiée. Le test de coexistence ajoute 200 paquets pendant l’import de 100 000 autres et 400 événements d’écoute. [ObserveLoopback](../scripts/ObserveLoopback.java) valide le parcours guidé avec 36 octets utiles exacts dans une trame de 68 octets.
- **Analyse**. [AnalysisBench](../scripts/AnalysisBench.java) a développé 335 546 549 octets en 963,26 ms, cache 28,53 ms, pic 50 475 024 octets et annulation 0,286 ms. Le faux positif historique `abc.app` reste dans le résultat brut. Le test de bruit signale deux littéraux courts et aucun faux positif visible par défaut. La vérification indépendante des vecteurs retrouve 11 formats sur 11, 2 contrôles Unity, 4 noms et versions APK, 16 marqueurs, positions et encodages sur 16.
- **Transports**. [NetworkBench](../scripts/NetworkBench.java) valide 1 024 échanges TCP, 200 UDP, 192 chacun pour HTTP, HTTPS, WS et WSS. Douze pairs simultanés sur six écoutes ont réalisé 240 échanges en 46,96 ms. Fermeture de cette série en 7 869,12 ms, jusqu’à 15 883,80 ms dans le scénario TCP seul sous charge. Aucun rejet. Pic de tas 46 993 360 octets. Dix redémarrages et arrêt avec connexion en cours vérifiés.

### Deuxième passage après le conditionnement

Sur le JAR final, les six transports et les vérifications d’intégrité ont de nouveau réussi. Les 240 échanges simultanés ont pris 130,56 ms et leur arrêt 3 778,25 ms. Arrêt TCP en 4 857,04 ms, pic 49 424 480 octets. Les 50 comparaisons persistées ont pris 10,464 s, les 50 allers-retours ZIP 476,850 ms. Ces écarts confirment l’intérêt de surveiller la contention et les délais de fermeture. Les temps d’arrêt mesurés incluent la vidange du stockage.

## Reproduire sur Windows

Définir `JAVA_HOME` sur un JDK 21, utiliser un terminal PowerShell depuis la racine et un bureau interactif pour les essais JavaFX. Les fichiers de sortie doivent être neufs. La campagne utilise `target/baseline8` pour la révision Git `b9e7fcb`, `target/integration8` pour la première intégration et `target/windows-release` pour la distribution. Les historiques d’acquisition tournent sur les deux premières, les mesures du laboratoire et la nouvelle vérification des transports sur la dernière.

```powershell
.\mvnw.cmd -o -B -ntp "-Dotd.buildDirectory=target/integration8" "-Dotd.ui=true" clean verify
.\scripts\benchmark.ps1 -Build target/integration8 -TestDesktop
.\mvnw.cmd -o -B -ntp "-Dotd.buildDirectory=target/restart8" "-Dtest=ScannerRestartTest" "-Dotd.ui=true" "-Dotd.restartRounds=40" "-Dotd.scannerRaceRounds=300" clean test
.\scripts\package-windows.ps1 -TestDesktop
.\scripts\test-portable.ps1
$bin="$env:JAVA_HOME/bin"
$lib="target/windows-release/lib"
$run=New-Item -ItemType Directory -Path "out/measure-$([guid]::NewGuid())"
$cp="target/windows-release/OpenTheDoor.jar;$lib/*;$run"
& "$bin/javac.exe" -encoding UTF-8 -cp $cp -d $run scripts/CodecBench.java scripts/LabBench.java scripts/BenchProfiles.java scripts/LabDesktopBench.java scripts/StreamBench.java scripts/BinaryBench.java scripts/InspectionBench.java scripts/DiscoveryBench.java scripts/AnalysisBench.java scripts/NetworkBench.java scripts/DiscoveryCoexist.java scripts/DiscoveryLiveBench.java scripts/ObserveLoopback.java
& "$bin/java.exe" -Xms64m -Xmx192m -cp $cp CodecBench
& "$bin/java.exe" -Xms64m -Xmx192m -cp $cp LabBench
& "$bin/java.exe" -Xms64m -Xmx192m -cp $cp BenchProfiles "$run/profiles"
& "$bin/java.exe" -Xms64m -Xmx192m --module-path $lib --add-modules javafx.controls,javafx.swing -cp $cp openthedoor.desktop.LabDesktopBench "$run/fx"
& "$bin/java.exe" -Xms64m -Xmx192m -cp $cp StreamBench "$run/stream"
& "$bin/java.exe" -Xms64m -Xmx192m -cp $cp BinaryBench
& "$bin/java.exe" -Xms64m -Xmx192m -cp $cp InspectionBench "$run/inspect"
& "$bin/java.exe" -Xms64m -Xmx192m -cp $cp DiscoveryBench "$run/discovery"
& "$bin/java.exe" -Xms64m -Xmx192m -cp $cp AnalysisBench
& "$bin/java.exe" -Xms64m -Xmx256m -cp $cp NetworkBench "$run/network"
```

Tests séparés de capture avec Npcap déjà présent et des ports de test dédiés sur la boucle locale uniquement.

```powershell
& "$bin/java.exe" -Xms64m -Xmx192m -cp $cp DiscoveryCoexist --loopback "$run/discovery"
& "$bin/java.exe" -Xms64m -Xmx192m "-Dlab.extended=true" -cp $cp DiscoveryLiveBench --loopback
& "$bin/java.exe" -Xms64m -Xmx192m --module-path $lib --add-modules javafx.controls,javafx.swing -cp $cp openthedoor.desktop.ObserveLoopback --loopback "$run/observe"
```

Le test de migration utilise deux JAR distincts, selon [LabUpgrade](LAB_MIGRATION.md). Pour le corpus historique déjà constitué, la campagne a utilisé `.\scripts\validation\Measure.ps1 -Build target/integration8 -Run dev8-confirm` puis `python scripts/validation/CheckStudy.py out/dev8-confirm`. Les résultats d’essais restent privés sous `out`. Les deux CSV de référence ci-dessus ne contiennent que les compteurs synthétiques.
