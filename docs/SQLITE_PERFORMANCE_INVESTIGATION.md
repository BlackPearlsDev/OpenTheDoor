# SQLite · Investigation des performances 00.4

**PASS pour l’intégrité. Cause du ralentissement indéterminée.** Sur dix paires de mesures, la durée de dev.3 augmente de 1,15 % à la médiane des écarts relatifs et de 15,91 % à leur moyenne. Deux passages à plus de 11 s pèsent fortement sur cette moyenne. La dispersion interdit d’annoncer un coût uniforme de 10 % ou une optimisation acquise.

## Protocole reproductible

[CompareStorage.ps1](../scripts/CompareStorage.ps1) et [CaptureBench.java](../scripts/CaptureBench.java) utilisent deux installations préservées sur le même poste Windows 10 19045, Ryzen 5 3600, 16 Gio, disque SATA ST1000DM010, volume E. Temurin 21.0.13.1+2 x64, `-Xms64m -Xmx192m`, une JVM neuve par passage. Le premier passage de chaque paire alterne dev.2 et dev.3. Chaque JVM traite d’abord 10 000 événements de chauffe sur un projet séparé, puis 100 000 blocs déterministes de 128 octets, soit 12 800 000 octets utiles. Même banc, charge, chemin de travail parent, WAL, synchronous FULL et contrôles après écriture. Durée de production et de vidage de la file, hors vérification binaire. Échantillonnage du tas Java toutes les 100 ms. Taille mesurée en additionnant base, WAL et SHM présents.

Les [20 lignes brutes](SQLITE_PAIRS_00_4.csv) sont conservées sans exclusion. SHA-256 des JAR dev.2 `df186c90ee59e43f89599cae911517979198c2f36dedf1f5e30f186538c0fc80` et dev.3 `320ded0ba964523956d80920a060138154fbd48e1456eab62921ca33b9bec3fc`. Les services de fond, compilations concurrentes, tâches de maintenance du système et caches disque n’ont pas été isolés. Aucune purge de cache ou modification système. La comparaison porte sur cette machine.

| Mesure | dev.2 | dev.3 |
| --- | ---: | ---: |
| Durée moyenne (s) | 7,5949 | 8,7511 |
| Médiane (s) | 7,5005 | 7,6695 |
| Écart-type d’échantillon (s) | 0,5139 | 1,9537 |
| Minimum et maximum (s) | 6,987 à 8,562 | 7,295 à 12,388 |
| Débit moyen (événements/s) | 13 219 | 11 864 |
| Débit médian (événements/s) | 13 333 | 13 040 |
| Débit minimal et maximal | 11 679 à 14 313 | 8 072 à 13 707 |
| Moyenne des pics du tas (octets) | 41 747 292 | 42 066 387 |
| Pic maximal du tas (octets) | 42 119 992 | 42 145 552 |
| Stockage par passage (octets) | 27 402 240 | 27 459 584 |
| Incomplets et rejetés | 0 | 0 |

Pour chaque paire, le delta est (temps dev.3 / temps dev.2 − 1) × 100. Écart-type 28,68 points, minimum −7,31 %, maximum +74,18 %. Quatre paires favorisent dev.3. Différence de temps médiane +0,083 s, moyenne +1,1562 s. Les rapports entre moyennes et entre médianes de groupe sont différents des moyennes ou médianes de ces ratios. Les deux premières paires montrent les plus grandes différences, dans les deux ordres d’exécution. Les 20 lectures ont retrouvé exactement `af5bc87949a36d3a3277ce36ec46aebda5c40dffb1925e3f64f778920eb71850`.

## Ce que l’on peut attribuer

La comparaison locale des révisions 011446b et c719613 ne montre aucun changement des paquets capture et log ni du scénario CaptureBench. Le schéma 4 ajoute des tables d’investigation et leurs index. Le supplément constant de stockage mesuré est de 57 344 octets. Ces index ne portent pas sur les événements réseau. Les requêtes d’investigation et le cache d’analyse ne sont pas sollicités par ce trajet synthétique. Le banc utilise des bases neuves. Il ne chiffre pas la migration d’une base existante. Aucune différence de politique de transactions, de file d’attente, de journalisation ou de synchronisation n’a été relevée sur le chemin d’écriture comparé.

Les latences de verrouillage, de synchronisation physique, du GC, de checkpoint, les files d’attente disque et la concurrence entre processus n’ont pas été mesurées séparément. **NOT TESTED** pour l’attribution de ces coûts et la répétition sur un disque au repos après redémarrage. Aucune modification du moteur de capture ni diminution de garantie. Prochaine mesure utile, séries indépendantes sur poste au repos, journalisation des pauses JVM, délais de commit et charge du disque avec horodatages alignés.

## Référence dev.4

Le [banc Windows](../scripts/benchmark.ps1) a vérifié deux fois le million de blocs, 128 000 000 octets utiles. Première lecture 91,493 s, seconde 77,131 s. Les deux donnent `89a73969f1f2a52a2c00b55b3c3700ec5e99a5d718bc9509a7d028a9781d48c9`. Les [résultats de la seconde passe](CAPTURE_RESULTS_00_4.csv) correspondent à la construction Windows avant suppression d’un doublon textuel dans les traductions. Le code de capture est inchangé.

- **PASS** pour 1 000 000 reçus, enregistrés et relus, 0 incomplet et 0 rejeté. Moyenne 12 965 événements/s, pointe échantillonnée 24 038, tas maximal 18 852 504 octets, stockage 273 219 584 octets. Pagination médiane 2,148 ms, maximum 4,342 ms. Dernière page de 50 éléments disponible dans le bureau en 71,3 ms après ouverture de l’espace en 2 054,7 ms.
- **PASS** pour le scénario soutenu de 300 000 événements en 60,141 s, arrêt avec 50 000 écritures, TCP de boucle locale et réouverture dans une nouvelle JVM. TCP regroupe ici 80 000 productions en 168 lectures. Seuls les octets et les compteurs correspondants sont comparables. L’essai du million est une injection contrôlée dans le journal.
- **PASS** pour le décompte en défaillance imposée. Sur 10 000 événements chaque fois, stockage interrompu 1 547 écrits, 8 192 incomplets, 261 rejetés. Saturation 16 écrits, 9 984 rejetés. Disque plein simulé 1 537 écrits, 8 192 incomplets, 271 rejetés. Ces essais provoquent volontairement des pertes visibles. Aucune perte silencieuse mesurée.
