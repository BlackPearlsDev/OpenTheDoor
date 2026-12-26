# Mesures de découverte et de non-régression · 00.6

Le 26 décembre 2026 sur Windows 10 x64, Ryzen 5 3600, 16 Gio, disque SATA ST1000DM010, Temurin 21.0.13.1+2. Les temps proviennent d’essais individuels. Le disque est partagé avec la compilation et les contrôles du poste. Les pics de tas sont des échantillons de la JVM complète, sans mémoire native ni cache système. Ces chiffres ne fixent aucun débit garanti.

## Imports avec le JAR de livraison

[CSV de découverte](DISCOVERY_RESULTS_00_6.csv) · [Programme reproductible](../scripts/DiscoveryBench.java) · [Validation indépendante](CAPTURE_VALIDATION_CORPUS.md). Tas de 64 à 192 Mio. Fichiers référencés, sans copie des corps. Le chronomètre part avant le lancement et s’arrête après la finalisation. Il inclut les contrôles SHA-256. La génération, la réouverture et le réexport se mesurent hors chronomètre. La taille SQLite indique le fichier de base à la fermeture du service.

| Format et paquets | Durée | Paquets/s | Pic tas en octets | SQLite en octets | Source en octets |
| --- | ---: | ---: | ---: | ---: | ---: |
| PCAP 10 000 | 1,057 s | 9 461 | 24 075 336 | 1 568 768 | 760 024 |
| PCAPNG 10 000 | 1,219 s | 8 203 | 32 774 968 | 1 613 824 | 920 184 |
| PCAP 100 000 | 5,464 s | 18 302 | 44 205 768 | 13 578 240 | 7 600 024 |
| PCAP 1 000 000 | 45,994 s | 21 742 | 44 998 504 | 134 606 848 | 76 000 024 |

**PASS** pour les quatre essais. Dans chaque cas, transmis, acceptés et enregistrés égalent le nombre attendu. Aucun rejet, paquet tronqué ou incomplet. Les pertes antérieures à la production d’un fichier restent inconnues. Chaque base est rouverte et contrôlée, la dernière page lue et le réexport comparé octet par octet puis par SHA-256. Deux sections PCAPNG de deux interfaces chacune donnent quatre flux. Les PCAP répètent un ACK TCP sur un flux. Ces fichiers mesurent le volume avec peu de diversité.

Le premier banc du moteur, avant le contrôle SHA-256 supplémentaire après lecture, a mesuré 37,901 s pour le million et 44 903 584 octets de tas. Le résultat de livraison ci-dessus inclut la vérification supplémentaire et une charge disque différente. Les deux mesures ne permettent pas d’isoler l’effet de cette vérification.

## Observation réelle et concurrence

- **PASS** pour [Npcap 1.79](NPCAP_INTEGRATION.md) sur la boucle locale uniquement. Deux sockets réservées, règle UDP directionnelle sur leurs deux ports et leurs deux adresses 127.0.0.1. Le premier essai indépendant a écarté le marqueur d’un autre port. Le banc intégré court a vérifié 2 200 datagrammes en 11 s.
- **PASS** pour [l’essai de deux minutes](../scripts/DiscoveryLiveBench.java). 24 000 envois et réceptions applicatives de 128 octets à 200/s, 120 000,45 ms de trafic, 120 381 ms de session. Npcap indique 24 000 observés et 0 perte. 24 000 transmis, acceptés et enregistrés. Aucun rejet, incomplet, paquet tronqué ou refus pour pression. Pic de file échantillonné à 154, tas de 16 701 560 à 35 462 920 octets, arrêt en 162,09 ms, projet de 8 896 512 octets. Les 3 840 000 octets de trames couvrent 59 segments logiques. Après réouverture, les séquences et charges concordent. 16 914 indices Windows de processus UDP ont retrouvé la JVM, tous de confiance faible. Les autres paquets restent sans attribution. La limite de deux minutes ne démontre pas une endurance de plusieurs heures.
- **PASS** pour [l’essai simultané réel](../scripts/DiscoveryCoexist.java) sur le JAR de livraison. Le listener UDP a reçu et renvoyé 200 messages, soit 400 événements et 2 000 octets. Le filtre Npcap a ciblé le sens aller. 200 observés, transmis, acceptés et enregistrés, 7 400 octets avec en-têtes, 0 perte indiquée. En parallèle, l’import PCAP a enregistré 100 000/100 000 en 1,996 s. Les 11 lectures Session Explorer communes aux deux activités ont retourné des lignes. Maximum de 197,90 ms sur les requêtes. Base intègre, aucun rejet ou incomplet. Ce test n’est pas le chronométrage isolé du tableau.
- **PASS** pour le lanceur CLI extrait, sans Java système dans le PATH. Import et réexport binaire identique des deux démos, deux flux par fichier, puis 100 datagrammes ciblés sur deux sockets locales. Npcap indique 100 observés, 0 perte, 100 enregistrés, 0 rejet et fin sur durée à 6 137 ms. Métadonnées seules.

## Annulation, disque et saturation

[DiscoveryTest](../src/test/java/openthedoor/storage/DiscoveryTest.java) dans la compilation finale.

| Scénario | Observations et verdict |
| --- | --- |
| Annulation et reprise | **PASS**. 3 107 paquets validés en 85 ms avant arrêt. Réouverture, vérification de la source, reprise en 522 ms jusqu’à 50 000 paquets. Un flux et réexport identique. |
| Quota de 16 Mio | **PASS**. 4 096 acceptés, 3 072 enregistrés, 1 024 incomplets et état ERROR avec QUOTA. Le premier essai classait à tort cette panne comme PARTIAL, ce qui empêchait la reprise. Correction vérifiée. |
| SQLITE_FULL | **PASS**. Plafond max_page_count sur la connexion de test, erreur SQLite 13 et annulation de tout le lot, interface comprise. Un paquet accepté, zéro enregistré et un incomplet. Disque système réellement rempli **NOT TESTED**. |
| Saturation provoquée | **PASS**. Droit d’écriture retenu, fournisseur simulé. 20 000 transmis, 4 097 acceptés et enregistrés, 15 903 rejets explicites, aucun incomplet. Les valeurs 20 031 et 31 du fournisseur sont injectées. Elles ne mesurent pas Npcap. |
| Référence altérée | **PASS**. Refus du réexport et absence de fichier public incomplet. L’autre import en copie reste exploitable. |

## Listeners et affichage

[CSV historique rejoué](CAPTURE_RESULTS_00_6.csv). La première compilation du moteur a validé 1 000 000 événements de 128 octets en 79,372 s, 12 599 événements/s, 67 951 640 octets de tas échantillonné. Après vidage, aucun rejet, aucune attente, aucun incomplet. La relecture de la dernière page atteint la séquence 1 000 000 en 115,8 ms après ouverture du bureau de contrôle. Le test soutenu a persisté 300 000 événements en 60,267 s et le test d’arrêt 50 000 en 8,369 s. Les scénarios historiques de saturation, panne et disque plein présentent des rejets ou incomplets explicitement comptés dans le CSV.

**PASS** pour la répétition du million sur le JAR final. 101,623 s, 9 840 événements/s, tas échantillonné de 16 362 328 octets, stockage de 273 330 176 octets. Les 7 743 événements encore en attente au début de la fermeture ont été vidés. 1 000 000 événements reçus et enregistrés, aucun rejet ou incomplet. Les deux passages retrouvent l’empreinte historique `89a73969f1f2a52a2c00b55b3c3700ec5e99a5d718bc9509a7d028a9781d48c9`. Ce second essai a partagé le disque avec d’autres vérifications. Le débit du stockage est distinct du débit des imports et de la capacité du réseau.

[NetworkBench](../scripts/NetworkBench.java) sur le JAR de livraison, **PASS** pour les six écoutes, le conflit de port isolé, 16 pairs TCP, dix redémarrages et la fermeture sur connexion ouverte. Les séries ont vérifié 1 024 échanges TCP, 200 UDP, 192 par transport HTTP, HTTPS, WS et WSS. En charge mixte, six écoutes × deux pairs × vingt échanges ont pris 51,57 ms, puis l’arrêt groupé 4 362,52 ms. Le tas a culminé à 46 849 432 octets échantillonnés. La durée d’arrêt varie avec le disque. La barre de sauvegarde montre le reste à enregistrer, puis le résultat. Aucun abandon volontaire de données en attente.

**PASS** pour l’interface de livraison. Sur 100 000 trames PCAPNG, 4 025 ms, 185 sondes JavaFX, p95 de 7,25 ms et maximum de 12,52 ms. Sur 4 096 échanges TCP, 3 176 ms, 64 sondes, p95 de 0,90 ms et maximum de 9,83 ms. Ce sont des délais de tâches, sans mesure du nombre d’images par seconde. L’[essai de développement](DISCOVERY_UI.md) donne une répétition distincte.

## Reproduire sur des données de laboratoire

Après compilation de la version Windows, utiliser un nouveau dossier de sortie. Le premier bloc fonctionne hors ligne avec le JDK 21. Pour la comparaison, dpkt 1.9.8 doit être disponible dans l’environnement Python de test.

```powershell
$cp = 'target/windows-release/OpenTheDoor.jar;target/windows-release/lib/*;out/lab6'
& "$env:JAVA_HOME/bin/javac.exe" -encoding UTF-8 -cp $cp -d out/lab6 scripts/DiscoveryBench.java scripts/DiscoveryLiveBench.java scripts/DiscoveryCoexist.java
& "$env:JAVA_HOME/bin/java.exe" -Xms64m -Xmx192m -cp $cp DiscoveryBench out/lab6-inputs
python scripts/validation/CompareCapture.py out/lab6-inputs
```

Le bloc suivant ouvre uniquement des sockets de laboratoire sur la boucle locale. Il demande une observation réelle avec une installation Npcap existante. Utiliser uniquement sur un poste autorisé.

```powershell
& "$env:JAVA_HOME/bin/java.exe" -Xms64m -Xmx256m "-Dlab.extended=true" -cp $cp DiscoveryLiveBench --loopback
& "$env:JAVA_HOME/bin/java.exe" -Xms64m -Xmx256m -cp $cp DiscoveryCoexist --loopback out/lab6-inputs
```

Les sorties locales figurent dans `out/dev6-discovery-release.log`, `out/dev6-endurance.log`, `out/dev6-coexist.log`, `out/dev6-extracted.log`, `out/dev6-network-release.log`, `out/dev6-million-release.log`, `out/dev6-package.log` et `out/dev6-portable.log`. Les dossiers de laboratoire et les fichiers binaires restent hors du dépôt.
