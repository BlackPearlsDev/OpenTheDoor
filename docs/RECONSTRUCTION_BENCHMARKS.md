# Mesures de reconstruction, inspection et stockage · 00.7

27 décembre 2026. Windows 10 x64 build 19045, Ryzen 5 3600, 16 Gio, disque SATA ST1000DM010. Temurin 21.0.13.1+2 et SQLite JDBC 3.55.0.0. Les pics indiquent le tas Java échantillonné dans le processus concerné. La mémoire native, le cache Windows, les allocations intermédiaires entre sondes et la place physique réellement réservée peuvent différer. Les temps sont locaux et sensibles à la concurrence. Toutes les mesures ci-dessous sont **PASS** pour l’intégrité du scénario indiqué. La vitesse n’a pas de seuil d’acceptation global.

## Assemblage seul

Le [banc TCP](../scripts/StreamBench.java) du JAR Windows produit des trames Ethernet IPv4, des charges déterministes de 128 octets, un SYN et un FIN par flux. Il inverse périodiquement deux segments et commence près du bouclage des numéros. Le chronomètre d’assemblage exclut la référence en ordre logique, SQLite, la lecture du fichier de capture, la relecture SHA-256 et JavaFX. Après échauffement de 2 048 segments, chaque série est exécutée une fois. Le cache inclut les octets uniques et 56 octets par entrée de chronologie.

| Charges utiles | Durée ms | Segments/s | Pic tas en octets | Cache en octets | Relecture SHA ms | Navigation p95 ms |
| --- | ---: | ---: | ---: | ---: | ---: | ---: |
| 10 000 | 35,69 | 280 214 | 37 215 568 | 1 840 112 | 1,62 | 0,1406 |
| 100 000 | 157,74 | 633 947 | 42 059 256 | 18 400 112 | 15,90 | 0,0911 |
| 1 000 000 | 1 137,09 | 879 440 | 43 273 384 | 184 000 112 | 132,91 | 0,0815 |
| 128 flux ouverts × 512 | 214,41 | 305 665 | 45 548 248 | 12 072 960 | 11,60 | 0,0468 |

Les 128 000 000 octets reconstitués du grand flux ont l’empreinte attendue `2b3f99a37855fa684bd95e883b56b33e96a90595011426faed61882bb7c5da78`. Un passage antérieur à compilation isolée a donné 1 298,41 ms pour la même empreinte. La navigation comprend la plage et la recherche des observations d’origine. Le contrôle d’annulation à l’ajout suivant a pris 1,103 ms. Le répertoire des temporaires était vide après fermeture. Les 128 assembleurs partagent une JVM et sont alimentés tour à tour. Ce test ne mesure pas 128 traitements parallèles.

## Parcours complet depuis PCAPNG

[InspectionBench](../scripts/InspectionBench.java) sur le JAR final. Un fichier PCAPNG référencé, 100 002 trames, 100 000 charges, une direction et 12 800 000 octets uniques. Import et indexation en 3 600,51 ms. Suivi en 1 129,62 ms avec contrôle du fichier, lecture SQLite, assemblage et persistance du résumé. Cache de 18 400 112 octets, base de 13 619 200 octets, pic de tas de 64 692 744 octets. L’empreinte `9743927807c7e7d0bc87d7efe275deb984ff4a8ef30e48c23d14997e21026e2d` coïncide avec la référence générée en ordre logique.

Une recherche HEX a trouvé exactement un motif de 16 octets à la position 1 048 568, à cheval sur deux pages et deux segments. La recherche indépendante dans les trames seules a trouvé zéro occurrence. Temps avec nouvelle reconstruction de 1 082,68 ms. Réouverture de l’enquête avec lecture de la note en 18,79 ms. Temps cumulé avec reconstruction et vérification de son ancre de 885,86 ms. Les résultats d’un fichier référencé impliquent des relectures complètes de contrôle. Sur un disque plus lent ou un fichier plus gros ces coûts peuvent dominer.

## Analyse binaire

[BinaryBench](../scripts/BinaryBench.java) sur le JAR final et des tableaux en mémoire. Les débits concernent les octets du tableau testé ou la sortie pour GZIP. La recherche exhaustive d’une capture a aussi le coût de la lecture, des contrôles et, le cas échéant, de la reconstruction.

| Série | Durée ms | Débit Mio/s | Pic tas en octets |
| --- | ---: | ---: | ---: |
| HEX, 128 × 1 Mio | 149,497 | 856,20 | 6 774 840 |
| Joker, 128 × 1 Mio | 493,191 | 259,53 | 7 261 424 |
| Comparaison par position, 32 × 1 Mio | 141,654 | 225,90 | 9 437 184 |
| Alignement, 24 × 1 500 octets | 185,566 | 0,19 | 34 603 008 |
| GZIP, 32 × 512 Kio en sortie | 80,114 | 199,72 | 32 802 776 |
| HTTP, 5 000 × 87 octets | 68,041 | 6,10 | 58 984 248 |

Le scénario d’annulation binaire a demandé 1,354 ms. Les [plafonds et méthodes](BINARY_ANALYSIS.md) sont indépendants des débits mesurés.

## Investigation SQLite sur le million d’événements

Les valeurs historiques 69,152 s en dev.5 et 101,623 s en dev.6 venaient de campagnes distinctes. [CompareListener7.ps1](../scripts/validation/CompareListener7.ps1) compare les JAR dev.5 et dev.6 sur le même poste, même volume, même JDK, mêmes bibliothèques de stockage et garanties WAL et FULL. Chaque passage démarre une JVM `-Xms64m -Xmx192m`, échauffe 10 000 enregistrements puis enregistre un million d’événements de 128 octets dans un projet neuf, sans capture native. Ordre 5/6, 6/5, 5/6. Les [six lignes](LISTENER_PAIRS_00_7.csv) utilisent le point décimal normalisé. Le script fixe désormais la culture pour les deux valeurs décimales du système. La colonne de temps disque représente le delta du compteur brut Windows PercentDiskWriteTime, divisé par dix millions. Ce cumul concerne le volume E entier pendant échauffement, écriture et relecture. Il inclut l’activité étrangère et ne mesure aucune requête particulière.

| Version | Trois durées en secondes | Médiane | Moyenne | Écart type échantillon | Débit moyen événements/s | Pic tas max | Base en octets |
| --- | --- | ---: | ---: | ---: | ---: | ---: | ---: |
| dev.5 | 74,007 · 71,481 · 94,543 | 74,007 | 80,010 | 12,649 | 12 693 | 42 304 048 | 273 260 544 |
| dev.6 | 72,201 · 71,971 · 80,417 | 72,201 | 74,863 | 4,811 | 13 393 | 42 307 368 | 273 330 176 |

Les médianes de temps d’écriture du volume sont de 6,407 s et 6,014 s. Au dernier couple, les compteurs montent à 71,567 s et 26,617 s. L’activité totale d’écriture passe d’environ 666–670 Mo sur les deux premières paires à 740 et 688 Mo. La différence de taille de base est de 69 632 octets. Le journal d’événements n’effectue aucune insertion dans les tables de découverte ou d’inspection pour ce scénario. Il n’y a pas de double stockage des charges dans les tables de schéma 7. Le coût individuel du commit et la répartition des écritures de Windows par processus restent **NOT TESTED**. Trois paires ne permettent ni d’attribuer une cause unique ni de garantir une performance identique. Le surcoût historique de 47 % ne se reproduit pas de façon stable.

Sur dev.7 intégré, même échauffement et aucun autre banc lancé en parallèle, le million a pris **83,334 s**, soit 12 000 événements/s, tas 42 320 240 octets et base 273 367 040 octets. Écritures de volume 696 963 072 octets et 14,272 s cumulées. Médiane des requêtes paginées 2,549 ms. Les sept passages ont la même empreinte `89a73969f1f2a52a2c00b55b3c3700ec5e99a5d718bc9509a7d028a9781d48c9` et zéro événement incomplet ou rejeté.

## Charges historiques et interface

[Le banc complet](../scripts/benchmark.ps1) sur le build intermédiaire dev.7 a partagé le disque avec des compilations, essais JavaFX et tests du scanner. Le million a pris **227,380 s**, 4 398 événements/s, avec la même empreinte et les mêmes compteurs. Les conditions diffèrent aussi par l’échauffement et la taille initiale du tas. Les [dix scénarios](CAPTURE_RESULTS_00_7.csv) restent visibles, y compris les échecs de stockage, saturation et disque plein simulé qui doivent déclarer leurs pertes. Identité vérifiée dans chaque cas entre reçus et somme des enregistrements, incomplets et rejets. L’essai soutenu de 300 000 événements a pris 77,973 s, la fermeture sous charge a conservé 50 000 événements. Réouverture de 100 000 enregistrements en 465 ms. Relecture JavaFX de la dernière page du million en 49,9 ms après ouverture de l’espace en 10 246,5 ms. Test historique mémoire réduite, 100 000 événements consignés en 92 ms après lecture de 134 217 757 octets développés en 407 ms.

Le [banc de découverte](../scripts/DiscoveryBench.java) sur le build intégré a importé puis réexporté des PCAP et PCAPNG synthétiques et vérifié les octets sur disque après réouverture. 10 000 trames PCAP en 1,123 s, 10 000 PCAPNG en 0,788 s sur quatre interfaces, 100 000 PCAP en 3,157 s, un million en 32,636 s soit 30 641 trames/s. Pic du dernier essai 44 860 568 octets de tas. Fichier 76 000 024 octets et base 134 643 712 octets. Aucun rejet, trou de stockage ou troncature. Il s’agit d’un corpus répétitif de test, distinct du flux de données reconstitué.

Dans la suite du paquet final, l’import JavaFX de 100 000 trames a duré 1 848 ms. Délai de distribution des 88 tâches témoins au percentile 95 de 0,39 ms et maximum 6,35 ms. Pendant les échanges TCP, 4 096 blocs de 128 octets avec pause volontaire par lot, délai p95 de 0,31 ms et maximum 12,40 ms sur 64 tâches témoins. Ces mesures ne couvrent pas le rendu GPU. Les fenêtres 1 280 × 720, 1 366 × 768, 1 920 × 1 080 et 2 560 × 1 440 ont affiché 849 pixels de colonnes par défaut, pour des largeurs de tableau de 1 012, 1 098, 1 652 et 2 292 pixels. Les vues HEX avaient respectivement 618 × 231, 661 × 255, 938 × 411 et 1 258 × 591 pixels, journal masqué.

## Reproduire les essais locaux

Depuis la racine du dépôt avec le JDK 21 et un build Windows vérifié, choisir un dossier neuf sur un volume privé.

```powershell
$dir = "out/inspection-$([guid]::NewGuid())"
New-Item -ItemType Directory -Path $dir | Out-Null
$cp = "target/windows-release/OpenTheDoor.jar;target/windows-release/lib/*;$dir"
javac -encoding UTF-8 -cp $cp -d $dir scripts/StreamBench.java scripts/BinaryBench.java scripts/InspectionBench.java
java -Xms64m -Xmx192m -cp $cp StreamBench "$dir/streams"
java -Xms64m -Xmx192m -cp $cp BinaryBench
java -Xms64m -Xmx192m -cp $cp InspectionBench "$dir/input"
```

Les bancs de capture native ne font pas partie de cette procédure hors ligne. Voir les [contrôles de livraison](DELIVERY_00_7.md) pour la portée des essais actifs.
