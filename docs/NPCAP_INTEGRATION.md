# Capture facultative avec Npcap

## Utilisation

Le lecteur PCAP et PCAPNG et les fonctions historiques fonctionnent sans pilote de capture. Pour observer une communication locale autorisée en direct, utiliser Windows x64, Java 21 et une installation existante de Npcap. En cas d'absence, le [site officiel de Npcap](https://npcap.com/) fournit l'installateur, les conditions d'utilisation et la documentation. OpenTheDoor ne fournit aucun composant Npcap, ne lance aucun installateur et ne modifie aucun réglage réseau.

1. Actualiser les interfaces. Vérifier l'adresse du laboratoire et l'état de la carte. Pour deux applications sur le même Windows, chercher l'interface de boucle locale. Une interface d'hôte ne donne aucune garantie de visibilité sur le trafic d'une machine invitée.
2. Choisir une seule interface et saisir un filtre de collecte. Pour deux sockets UDP d'essai réservées sur les ports 23456 et 34567, la forme la plus précise est `udp and src host 127.0.0.1 and dst host 127.0.0.1 and src port 23456 and dst port 34567`. Substituer les ports du laboratoire. Cette expression ne couvre que ce sens de communication.
3. Définir les limites et lancer explicitement la capture. La conservation intégrale des octets et la recherche du processus sont facultatives et désactivées par défaut. Les adresses, horaires et noms observables peuvent constituer des données personnelles même sans octets bruts.
4. La pause de l'affichage laisse l'acquisition active. Pour terminer, arrêter la capture et attendre la fin de l'écriture. Examiner les compteurs de la source, les rejets, les troncatures, les lignes incomplètes et le nombre enregistré avant toute conclusion.

Le filtre est un sous-ensemble numérique de BPF, limité à 256 caractères ASCII imprimables. Il faut au moins une cible `host` ou `port`. Un port décimal entre 1 et 65535 requiert `udp` ou `tcp` en tête. Pour un laboratoire isolé, deux formes plus larges sont `host 192.0.2.10` ou `udp port 23456`. Les directions `src` et `dst` sont possibles, seules les conjonctions `and` sont admises. Les noms DNS et de services, les clauses contradictoires de direction, les adresses non spécifiées ou multicast, les plages, les alternatives et les sélections globales sont refusés. IPv4 exige quatre composantes décimales sans zéro superflu. IPv6 accepte la notation hexadécimale avec deux-points, sans zone ni suffixe IPv4. La validation locale précède la compilation native. Un filtre invalide ou refusé arrête l'ouverture.

## Décision de dépendances

| Option évaluée | Maintenance et licences | Constat et décision |
| --- | --- | --- |
| [Pcap4J Core 1.8.2](https://central.sonatype.com/artifact/org.pcap4j/pcap4j-core/1.8.2) | MIT. Le [journal de la branche v1](https://github.com/kaitoy/pcap4j/blob/v1/CHANGES.md) date la version étudiée du 17 août 2019. | Le [projet](https://github.com/kaitoy/pcap4j) propose la capture Windows via JNA avec SLF4J et une bibliothèque pcap native. Ses API de décodage recoupent les lecteurs internes. Compatibilité de cette version sur Java 21 x64, débit, exceptions et libération des ressources en charge **NOT TESTED**. Non embarqué. |
| [JNA Core 5.17.0](https://github.com/java-native-access/jna/releases/tag/5.17.0) | [Apache 2.0 ou LGPL 2.1 et suivantes](https://github.com/java-native-access/jna/blob/5.17.0/LICENSE). Le [journal amont](https://github.com/java-native-access/jna/blob/master/CHANGES.md) documente aussi des versions ultérieures. | Retenu et essayé sur Java 21 Windows x64. Le JAR fournit son pont natif `jnidispatch`. Aucune dépendance `jna-platform`. Le projet reste responsable de la compatibilité des structures x64, de la gestion des retours et de la fermeture des ressources. |
| [Npcap](https://npcap.com/guide/npcap-devguide.html) installé séparément | Licence distincte. La [redistribution OEM](https://npcap.com/oem/redist) relève d'une autorisation spécifique. Vérifier les conditions applicables pour un déploiement professionnel. | Le direct utilise le service `npcap` et les DLL système `wpcap.dll` et `Packet.dll`. Seule la version 1.79 a été mesurée ici. Les tests de performance ci-dessous concernent cette combinaison. |

## Diagnostic avant l'ouverture

Le fournisseur vérifie le système et consulte en lecture seule le service, le paramètre `AdminOnly` et, si nécessaire, le jeton du processus courant. Si ce paramètre est inaccessible, la vérification des droits est conservatrice. Aucune demande d'élévation, de démarrage du pilote ou de modification du registre n'est effectuée par OpenTheDoor.

Le chemin est construit à partir de `GetSystemDirectoryW`. Le fournisseur refuse les chemins locaux de substitution, les liens symboliques et les chemins non canoniques des fichiers Npcap. Il charge `System32\Npcap\wpcap.dll` par chemin absolu avec les options de [LoadLibraryExW](https://learn.microsoft.com/en-us/windows/win32/api/libloaderapi/nf-libloaderapi-loadlibraryexw) limitant la recherche de dépendances au répertoire de la DLL et à System32. Aucun repli volontaire sur le répertoire courant ou le PATH. La vérification d'identité repose sur le répertoire système protégé et le texte de `pcap_lib_version`. L'application ne vérifie pas la signature Authenticode à chaque lancement.

| Code | Signification et conduite |
| --- | --- |
| `READY` | Le service est actif, le contrôle préalable des droits passe et la bibliothèque donne une version Npcap. L'ouverture de la carte choisie reste à vérifier. |
| `UNSUPPORTED` | L'implémentation native vise Windows x64. Les imports restent disponibles. |
| `ABSENT` | Service introuvable ou fichiers attendus manquants. Vérifier l'installation avec l'administrateur du poste. |
| `DRIVER_STOPPED` | Le pilote n'est pas en cours d'exécution. Consulter l'administrateur. |
| `PERMISSION` | Contrôle d'accès insuffisant ou accès refusé. Ne pas contourner les permissions de l'installation. |
| `LOAD_ERROR`, `INCOMPATIBLE` | Erreur de chargement, de liaison ou bibliothèque non identifiée comme Npcap. Vérifier la distribution x64. |
| `ENUMERATION`, `INTERFACE`, `ACTIVATE` | Liste inaccessible, carte disparue ou activation refusée. Actualiser les interfaces et contrôler leur état. |
| `FILTER`, `SNAPLEN`, `LINK`, `NONBLOCK` | Cible refusée, taille invalide, type de liaison non géré ou mode non bloquant indisponible. Aucune lecture dans ces cas. |
| `HEADER`, `READ` | En-tête incohérent ou erreur de lecture. Examiner le résultat partiel et les compteurs. |

La commande d'inventaire associe les interfaces Java aux informations [GetIfEntry2](https://learn.microsoft.com/en-us/windows/win32/api/netioapi/nf-netioapi-getifentry2) et [MIB_IF_ROW2](https://learn.microsoft.com/en-us/windows/win32/api/netioapi/ns-netioapi-mib_if_row2) par index puis aux identifiants Npcap par GUID. La boucle locale bénéficie d'un rapprochement spécifique. Sans pilote, les cartes connues de Java restent visibles et indisponibles pour la capture. L'état opérationnel et la présence dans l'inventaire Npcap sont deux indications distinctes. Ethernet, Wi-Fi, PPP, tunnel et interface virtuelle proviennent des caractéristiques signalées par le système. Un tunnel peut servir à un VPN. Ni le nom ni une interface virtuelle ne suffisent à identifier un VPN, un émulateur ou une application invitée.

## Acquisition et comptabilité

Seuls les noms locaux NPF avec GUID ou `\Device\NPF_Loopback` présents lors de la nouvelle énumération sont admis. Le [guide Npcap](https://npcap.com/guide/npcap-devguide.html) décrit la boucle locale `DLT_NULL`. Le fournisseur accepte aussi `DLT_EN10MB`, y compris le Wi-Fi présenté sous cette forme par le pilote. Aucun mode moniteur, mode promiscuous, envoi de trame ou appel de capture distante. Une interface principale occupée peut perdre des paquets même sur une machine rapide.

La session configure un tampon de 1 Mio, un délai de 50 ms et une limite de lecture de 64 à 262 144 octets par paquet. Après activation, elle installe le filtre natif avant la première lecture et le réévalue avant toute copie en Java. Une divergence produit `FILTER_MISMATCH`. Le [mode non bloquant](https://npcap.com/guide/wpcap/pcap_setnonblock.html) permet de consulter le signal d'arrêt même sans trafic. Une lecture vide est suivie d'une attente de 2 ms. L'horodatage conserve les microsecondes de la source et les longueurs originale et capturée sont distinctes. Le fil propriétaire libère le filtre compilé et le descripteur dans des blocs `finally`. La file, les limites globales et la persistance appartiennent au [moteur de capture](CAPTURE_ENGINE.md).

Les champs [pcap_stats](https://npcap.com/guide/wpcap/pcap_stats.html) `ps_recv` et `ps_drop` sont lus en entiers non signés de 32 bits environ chaque seconde et à l'arrêt. Il s'agit des dernières valeurs fournies, susceptibles de reboucler. Le périmètre et le moment du comptage dépendent de la source, du filtrage et des tampons en attente. En cas d'échec final, `STATS_UNAVAILABLE` signale l'indisponibilité et un échantillon antérieur peut subsister. Aucune perte inconnue n'est convertie en zéro. `ps_ifdrop` n'est pas exploité. Un compteur nul n'exclut ni les pertes avant observation, ni les rejets applicatifs. Le nombre remis à OpenTheDoor se contrôle séparément des totaux acceptés et enregistrés.

## Attribution facultative des processus

Le traitement en direct peut consulter les tables locales IPv4 ou IPv6 suivantes. Les imports n'interrogent jamais l'état courant du poste pour attribuer un ancien paquet.

- [GetExtendedTcpTable](https://learn.microsoft.com/en-us/windows/win32/api/iphlpapi/nf-iphlpapi-getextendedtcptable) recherche les deux adresses et ports, dans les deux sens, pour une connexion compatible. Les états d'écoute, de fermeture définitive et TIME_WAIT sont exclus. Confiance moyenne.
- [GetExtendedUdpTable](https://learn.microsoft.com/en-us/windows/win32/api/iphlpapi/nf-iphlpapi-getextendedudptable) indique le propriétaire d'une liaison locale. Une correspondance exacte sur l'adresse et le port locaux garde une confiance faible car le pair distant n'est pas fourni.

Le résultat est un indice séparé avec PID, nom de fichier du processus, source, heure de consultation et confiance. La recherche est limitée à 16 lectures logiques par seconde, avec un cache de 250 ms, une table de 2 Mio au maximum et trois tentatives de dimensionnement. Une observation vieille de plus de 1,5 s ou en avance de plus de 50 ms est ignorée. La date de démarrage doit précéder le paquet et la consultation. Sont notamment écartés les PID concurrents, les liaisons UDP génériques, les adresses locales au lien, les processus disparus ou inaccessibles. L'absence d'indice donne « Processus inconnu ». Des connexions brèves, la réutilisation d'un port ou d'un PID, la traduction d'adresses et la virtualisation peuvent encore fausser ou empêcher l'association. Aucune mémoire privée n'est lue, aucun code n'est injecté.

## Validation du 26 décembre 2026

Windows 10 x64 build 19045, Temurin 21.0.13.1+2, JNA 5.17.0 et Npcap 1.79 déjà installé. Tests exclusivement sur des sockets réservées à `127.0.0.1` et des ports éphémères. Aucune capture sur les autres cartes. L'option explicite ci-dessous active les deux tests d'intégration, exclus du cycle ordinaire.

```powershell
.\mvnw.cmd -o -B -ntp "-Dotd.npcap.loopback=true" "-Dtest=NpcapTest,NpcapLoopbackIT" clean test
```

| Contrôle | Résultat |
| --- | --- |
| Sept tests unitaires, doubles de l'API native | **PASS**. Validation des filtres, erreurs de chargement, refus de droits, libération sur erreur, cohérence des en-têtes et compteurs, ambiguïté des propriétaires. |
| UDP direct | **PASS**. 200 datagrammes de 128 octets reçus par la socket et 200 séquences distinctes observées. Un envoi témoin hors filtre a été exclu. `ps_recv=200`, `ps_drop=0`. 1 592,08 ms avec temporisation et attente finale de 350 ms. |
| TCP au repos | **PASS**. Fin après 252,40 ms pour une cible de 250 ms, ouverture incluse. Le processus Java d'essai a été retrouvé en TCP et UDP. |
| Machine sans Npcap ou sans autorisation, pilote arrêté | **NOT TESTED** en conditions réelles. Les doubles de test couvrent les erreurs de chargement et de permission. |
| Ethernet physique, Wi-Fi, VPN, invité, IPv6 en direct et saturation du pilote | **NOT TESTED** en conditions réelles. Aucune extrapolation à ces cas. |

Après construction, lancer séparément le banc avec le JDK 21 depuis la racine du dépôt. Le test exige `--loopback`, crée un nouveau projet temporaire, refuse tout autre argument et conserve son projet synthétique dans le répertoire affiché. Les octets et l'attribution sont activés uniquement pour contrôler le résultat sur ce flux de laboratoire.

```powershell
java -Xmx256m -cp "target/OpenTheDoor.jar;target/lib/*" scripts/DiscoveryLiveBench.java --loopback
```

Le test **PASS** du JAR intermédiaire `target/engine6/OpenTheDoor.jar` a utilisé les mêmes options avec les bibliothèques de `target/engine6/lib`. Le générateur et la réception applicative occupaient deux sockets UDP connectées l'une à l'autre. Le filtre fixait les deux adresses et les deux ports dans un seul sens. L'émission a commencé après l'enregistrement de l'interface filtrée. Le débit visé était de quatre paquets toutes les 20 ms.

| Mesure | Valeur |
| --- | --- |
| Émission et réception applicative | 2 200 envois et 2 200 réceptions sur 11 001,26 ms, soit 199,98 paquets/s |
| Pilote au dernier relevé | 2 200 reçus, 0 perte déclarée |
| OpenTheDoor | 2 200 remis, 2 200 acceptés, 2 200 enregistrés. Aucun rejet, paquet tronqué, incomplet ni incident de pression sur la file. |
| Durée rapportée par la session et attente d'arrêt | 11 354 ms et 174,94 ms entre la demande et le retour final. Les intervalles se recouvrent. |
| Maximum échantillonné de la file | 19 paquets |
| Tas Java échantillonné au début et au maximum | 27 555 456 et 35 366 688 octets, pour le processus complet du banc. Mémoire native non mesurée. |
| Réouverture SQLite | Base intègre, 1 flux, 1 destination, 6 segments logiques, 352 000 octets de trames et 1 052 672 octets de projet selon `usedBytes` |
| Intégrité | Les 2 200 tuples, numéros, longueurs et charges utiles de 128 octets ont été contrôlés dans l'ordre après réouverture. |
| Indices de processus | 1 569 lignes attribuées au processus Java du test, toutes de confiance faible. Les autres paquets restent sans attribution. |

Ces mesures caractérisent une charge modérée en boucle locale. Le débit maximal, les pertes avant observation, l'arrêt sous forte charge et l'endurance ne sont pas établis par cet essai. Voir aussi les [bancs de la phase 00.6](CAPTURE_BENCHMARKS_00_6.md).
