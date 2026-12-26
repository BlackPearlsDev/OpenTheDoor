# Corpus de validation de la capture 00.6

Le corpus sépare les octets construits en mémoire, les fichiers de test générés, les exports réellement produits par le logiciel et les paquets observés sur la boucle locale. Il ne contient aucun client de jeu, identifiant personnel, trafic de tiers ou capture d'émulateur. Les adresses de documentation et le domaine réservé `api.game.example` n'ont donné lieu à aucune connexion. Les exemples sont reconstruits à partir des sources, sans capture privée dans le dépôt.

## Ce qui a été testé

| Source et méthode | Résultat et limites |
| --- | --- |
| [ExampleFrames](../src/openthedoor/discovery/decode/ExampleFrames.java), génération déterministe | **PASS**. Dix trames Ethernet IPv4, deux UDP DNS et huit TCP avec échange HTTP. Sommes de contrôle calculées, bourrage hors des paquets IP. Horodatage initial de 1 700 000 000 000 ms, intervalle de 25 ms. Deux flux. |
| [DecoderTest](../src/test/java/openthedoor/discovery/decode/DecoderTest.java) | **PASS**, onze tests isolés. Ethernet, VLAN, boucle locale, IP brut, en-têtes Linux, ARP, IPv4, IPv6, extensions, fragmentation, TCP, UDP, contrôle et limites. DNS compressé, adresses A et AAAA, CNAME, réponses et TTL. HTTP, mise à niveau et métadonnées TLS observables. Le ClientHello du JDK est produit sans socket. Les données TLS générées par le JDK peuvent varier. |
| Troncatures et mutations de DecoderTest | **PASS**. Préfixes stricts des dix trames vérifiés comme incomplets ou incorrects. 4 096 itérations avec graine 6006, entrées aléatoires et mutations. Cette campagne bornée ne démontre pas l'absence de défaut sur toute entrée possible. |
| [PcapTest](../src/test/java/openthedoor/discovery/pcap/PcapTest.java), octets construits indépendamment de l'écrivain | **PASS**, six tests isolés. Ordres d'octets différents, échelles et décalages de temps, sections et interfaces multiples, blocs inconnus, options privées, paquets tronqués, fichiers incomplets ou invalides, annulation et refus des conversions impossibles. Voir la [matrice de compatibilité](PCAP_COMPATIBILITY.md). |
| Lecture indépendante hors ligne avec la bibliothèque Npcap | **PASS** sur quatre fichiers de 1 000 paquets, moitié tronqués, en PCAP et PCAPNG avec temps en µs ou ns. Résultats et limites dans la [matrice](PCAP_COMPATIBILITY.md). |
| [DiscoveryBench](../scripts/DiscoveryBench.java) | **PASS** pour l'égalité binaire par SHA-256 des fichiers d'entrée et des réexports contrôlés. PCAP de 10 000, 100 000 et 1 000 000 de paquets, PCAPNG de 10 000 paquets répartis sur deux sections avec deux interfaces chacune et résolutions µs et ns. Ces grands fichiers répètent une trame ACK, leur diversité fonctionnelle est faible. [Mesures](CAPTURE_BENCHMARKS_00_6.md). |
| [NpcapTest](../src/test/java/openthedoor/discovery/nativecap/NpcapTest.java) | **PASS**, sept tests unitaires avec doubles natifs. Pannes d'ouverture, absence simulée, filtre, longueurs, statistiques, propriétaires ambigus et libération des ressources. |
| [NpcapLoopbackIT](../src/test/java/openthedoor/discovery/nativecap/NpcapLoopbackIT.java) et [DiscoveryLiveBench](../scripts/DiscoveryLiveBench.java) | **PASS** en conditions réelles sur Windows x64, Npcap 1.79, `127.0.0.1` et ports éphémères réservés au laboratoire. Aucun trafic d'une autre carte. Les résultats détaillés et la procédure figurent dans [l'intégration Npcap](NPCAP_INTEGRATION.md). |

## Reproduire la comparaison indépendante

Depuis la racine du dépôt, après construction avec le JDK 21, utiliser un répertoire neuf pour le banc. Le script Java génère aussi les grands fichiers et leurs espaces de travail SQLite. Le contrôle Python peut être relancé séparément sur les cinq fichiers de démonstration déjà générés. Pour la validation du 26 décembre 2026, Python 3.12.2 disposait de dpkt 1.9.8 dans `out/dev6-reference`. Cette bibliothèque de contrôle externe ne fait pas partie du produit. Le script ne télécharge rien. Si dpkt est déjà installé dans l'environnement de test, la ligne PYTHONPATH peut être omise.

```powershell
.\mvnw.cmd -o -B -ntp "-Dtest=DecoderTest,PcapTest,NpcapTest" test
$lab = Join-Path $env:TEMP ("otd-corpus-" + [guid]::NewGuid())
java -cp "target/OpenTheDoor.jar;target/lib/*" scripts/DiscoveryBench.java $lab
$env:PYTHONPATH = (Resolve-Path out/dev6-reference).Path
python -B scripts/validation/CompareCapture.py $lab
```

Le [contrôle Python](../scripts/validation/CompareCapture.py) lit les deux exports du projet de démonstration avec les lecteurs PCAP et PCAPNG de dpkt. Il relit aussi les en-têtes pour retrouver les longueurs originales et les temps entiers que les itérateurs simplifient. Une fois l'égalité des dix trames démontrée, il décode leurs octets communs, vérifie les sommes IPv4, TCP et UDP, puis compare les vues `packets.tsv`, `dns.tsv` et `flows.tsv`. Ces vues proviennent des lectures du stockage par OpenTheDoor.

Le contrôle s'applique spécifiquement à ce jeu de données Ethernet à une interface, en petit-boutiste, avec temps en microsecondes. La limite de 64 Kio par fichier du script évite de lui faire lire les grands fichiers du banc. Le rapprochement des flux est reconstruit dans le script à partir des tuples bidirectionnels et des FIN observés. Pour cette comparaison, le premier paquet fixe le sens aller et le numéro du flux, les volumes incluent les en-têtes et le bourrage Ethernet. Les conventions de présentation comme le numéro de segment, l'état `VALID` et le libellé `BOTH_FIN` sont des attentes fixées pour cet exemple. dpkt ne fournit pas ces libellés OpenTheDoor.

| Export de démonstration | Octets | SHA-256 du fichier complet |
| --- | ---: | --- |
| `demo.pcap` | 908 | `28696b3d8dccef3f8ab5808297f5d17d8435eec4da3367d7d2bb663a1ce3d70b` |
| `demo.pcapng` | 1 112 | `cde5e060e5a67b1731cf94090764d465095fbf4d31b92a851749bfd8d35a74a1` |

Les tailles des conteneurs diffèrent à cause des en-têtes et blocs propres à chacun. Ils portent exactement les mêmes 724 octets de trames, dans le même ordre, avec les mêmes longueurs originales et les mêmes horodatages. Aucune divergence de contenu n'a été relevée.

| Contrôle | Constat |
| --- | --- |
| Paquets | **PASS**. 10 lignes, 180 champs, 0 écart. IPv4, adresses, ports, transports, protocoles applicatifs, temps en ms, longueurs et références de flux concordent. |
| DNS | **PASS**. 3 lignes, 30 champs, 0 écart. Une question dans la requête, la même question dans la réponse et un enregistrement A `api.game.example` vers `198.51.100.42` de TTL 120 s. L'identifiant DNS relie la réponse à la requête du paquet 1. |
| HTTP | **PASS**. dpkt lit une requête `GET /` HTTP/1.1 avec l'en-tête Host `api.game.example` puis une réponse 204. Le protocole et le domaine du flux concordent. La méthode et le statut sont contrôlés contre le scénario attendu, ces deux champs ne figurent pas dans les trois vues. |
| Flux | **PASS**. 2 lignes, 32 champs, 0 écart. UDP de `192.0.2.10:51002` à `192.0.2.53:53`, 2 trames, 76 et 92 octets sur 25 ms. TCP de `192.0.2.10:51001` à `198.51.100.42:80`, 8 trames, 276 et 280 octets sur 175 ms avec deux FIN. |

Cinq contrôles négatifs sur des copies temporaires séparées ont tous été rejetés. Une inversion de bit à l'index 95 dans le PCAP provoque un écart des octets entre formats. La même opération dans le PCAPNG modifie la longueur originale. Dans les vues, le remplacement du premier port 51002 par 51003, du TTL 120 par 121 ou du total émis 276 par 277 produit chacun un écart dans la ligne et la colonne attendues.

## Vérification d'une capture de laboratoire réelle

Le test natif court a relevé 200 numéros de datagramme distincts, un témoin hors filtre exclu et une fin de lecture sans trafic. Dans un second essai, la chaîne complète a observé un seul flux entre deux sockets UDP connectées de l'application de test pendant environ onze secondes. Le pilote indiquait 2 200 paquets reçus et 0 perte déclarée. L'application a livré, accepté et enregistré 2 200 paquets, sans rejet ni troncature.

Après la fermeture de [DiscoveryLiveBench](NPCAP_INTEGRATION.md), remplacer `<test_dir>` par le chemin temporaire affiché par ce banc. Le contrôle supplémentaire lit uniquement le projet de laboratoire fermé et ne lance aucune capture.

```powershell
python -B scripts/validation/CompareCapture.py --live-lab "<test_dir>"
```

**PASS** pour les 2 200 en-têtes de boucle locale DLT_NULL, IPv4 et UDP décodés avec dpkt, les adresses et ports de la paire réservée, les longueurs de 160 octets, les numéros et les 128 octets de charge utile de chaque datagramme. Les totaux du flux correspondent aux 352 000 octets conservés. Le contrôle de temps porte sur la conversion des microsecondes stockées en millisecondes et sur les bornes du flux. Il ne mesure pas l'exactitude de l'horloge du pilote.

## Vérification prolongée

**PASS** avec le paramètre JVM `-Dlab.extended=true` du banc en boucle locale et le contrôle `CompareCapture.py --extended-lab <test_dir>`. Les 24 000 trames DLT_NULL IPv4/UDP et leurs charges utiles concordent sur 3 840 000 octets en 120 secondes. Les vérifications courtes ont été répétées pour les deux réexports du JAR de livraison, avec les mêmes 242 champs sans divergence. Les quatre fichiers de volume sont également égaux par SHA-256. Journaux `out/dev6-reference-extended.log` et `out/dev6-dpkt-release.log`.

## Limites de référence

Wireshark et tshark étaient introuvables dans le PATH et les emplacements habituels de ce poste. Leur comparaison est **NOT TESTED**. Les lectures avec dpkt et la bibliothèque Npcap constituent deux autres contrôles indépendants aux périmètres précisés ci-dessus. La comparaison dpkt du scénario HTTP et DNS ne couvre ni les requêtes réparties sur plusieurs segments TCP ni les variantes TLS, VLAN, IPv6 et PCAPNG multi-interface testées en interne. **NOT TESTED** pour toute capture réelle d'un émulateur, du Wi-Fi ou d'un réseau physique. Aucun résultat de boucle locale ne valide ces environnements.
