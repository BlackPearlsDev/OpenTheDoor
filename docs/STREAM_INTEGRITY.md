# Intégrité d’un flux · 00.7

L’intégrité est estimée séparément pour les sens aller et retour à partir d’une seule observation. Une suite contiguë indique que les positions comprises entre les limites observées sont présentes. Le système ne sait pas si tous les paquets émis ont atteint la sonde, si le flux entier a été capturé ou si le destinataire a reçu exactement ces octets.

## Interpréter le résultat

| État | Condition dans l’ordre de priorité | Conséquence |
| --- | --- | --- |
| CONFLICTING | Au moins un octet a été observé avec deux valeurs différentes à la même position. | La vue conserve la première observation. Revenez aux paquets concurrents. Des lacunes distinctes peuvent aussi exister. |
| GAPPED | Une ou plusieurs plages à l’intérieur de l’étendue connue n’ont aucun octet disponible. | La lecture s’arrête à chaque trou. La position et la taille du trou restent consultables. |
| UNKNOWN | Aucune observation dans ce sens, ou uniquement des contrôles sans données, SYN ni FIN. | Les octets de cette direction restent indéterminés. |
| PARTIAL | Bornes manquantes, RST, troncature de charge, avertissement d’incomplétude ou fragments IP potentiellement associés. | La partie visible peut être contiguë. Les lectures d’une écoute locale ne prouvent pas les bornes TCP. |
| CONTIGUOUS | SYN et FIN observés dans ce sens, sans lacune, contradiction ni avertissement d’incomplétude connu. | La portion reconstituée est continue. Ceci ne confirme aucune frontière applicative. |

Ces catégories sont déterministes. Elles ne constituent pas une probabilité ni un indicateur cryptographique. Les pertes inconnues du fournisseur restent inconnues dans la [capture](CAPTURE_ENGINE.md). Une perte mesurée peut être sans rapport avec le flux sélectionné. Elle appelle une qualification prudente. Les bornes d’un flux avec SYN et FIN ne prouvent pas la réception d’un accusé de fermeture.

## Compteurs par direction

| Champ | Mesure |
| --- | --- |
| `segments` | Observations de la direction, contrôles compris. Une lecture locale est un fragment de données livré au listener. |
| `observed` | Octets de charge effectivement disponibles dans les observations, répétitions comprises. |
| `unique` | Nombre de positions logiques disposant d’au moins un octet observé. |
| `duplicate` | Octets supplémentaires identiques à la première valeur observée à la même position. |
| `conflicts` | Octets supplémentaires différents de la première valeur. Une même position peut contribuer plusieurs fois. |
| `overlaps` | Toutes les observations supplémentaires d’une position déjà remplie, identiques ou contradictoires. |
| `retransmissions` | Segments non vides dont la charge complète est déjà couverte à l’identique. Une copie de capture peut produire le même effet. Un chevauchement partiel compte dans les octets, sans augmenter ce nombre. |
| `length` | Étendue de la première position connue à la fin de la dernière plage annoncée. Elle comprend les trous. |
| `gaps`, `missing` | Nombre de lacunes distinctes et somme de leurs tailles. Le nombre exact de segments originaux perdus reste inconnu. |
| `startKnown`, `endKnown`, `reset`, `fragmented` | SYN observé, FIN observé, RST observé et possibilité de fragmentation IP, respectivement. |

Chaque direction vérifie `observed = unique + duplicate + conflicts`, `overlaps = duplicate + conflicts` et `length = unique + missing`. La couverture observable vaut `unique / length` pour une étendue non nulle. Sans étendue, la couverture reste indéfinie. Une contradiction peut coexister avec une couverture de 100 %.

### Exemples

- `ABC` à l’offset 0 puis `FG` à l’offset 5 donnent deux plages disponibles et une lacune de deux octets. L’étendue vaut sept. Le lecteur placé à zéro renvoie seulement `ABC`.
- `ABCDE` puis `XDYFG` à l’offset 2 donnent dix octets observés et sept positions uniques. Le D est répété, X et Y contredisent C et E. La lecture proposée donne `ABCDEFG` avec deux zones marquées et les deux sources consultables.
- Une lecture du listener de taille 24 dont la conservation des données était désactivée crée un intervalle sans octet disponible de longueur 24. Aucun zéro n’est ajouté.

## Contrôles effectués

**PASS** pour 23 tests ciblés JDK 21, journal `out/dev7-network/final.log`. Ils comprennent 2 048 mutations de trame, des troncatures, des offsets avec VLAN et options, la séparation de deux connexions avec la même paire, le désordre, plusieurs passages de la séquence par zéro, des FIN et SYN portant des données et la détection d’un volume excessif de zones contradictoires.

**PASS** pour le contrôle différentiel [StreamOracleTest](../src/test/java/openthedoor/inspection/stream/StreamOracleTest.java). Le test génère 32 scénarios bidirectionnels de 120 observations de charge utile chacun. Le modèle de référence place chaque octet dans une cellule dont la position est connue avant découpage. Il compare les données restituées, lacunes, répétitions, conflits et bornes aux résultats du moteur d’intervalles. Ce modèle est indépendant de l’algorithme de placement du moteur, mais relève de la même suite de tests du projet.

**PASS** pour les flux synthétiques de 10 000, 100 000 et 1 000 000 de segments, avec références SHA-256 calculées sur la source avant inversion partielle. Les 128 flux simultanés sont également vérifiés. [Banc de test](../scripts/StreamBench.java) et [protocole](RECONSTRUCTION_BENCHMARKS.md).

**NOT TESTED** pour une comparaison de réassemblage avec Wireshark, tshark, tcpflow ou tcptrace, absents des emplacements consultés. La validation des en-têtes en phase 00.6 ne mesure pas la reconstruction. Aucune conclusion sur la politique réelle d’un système distant en cas de chevauchement contradictoire.

Voir aussi [la reconstruction TCP](TCP_STREAM_RECONSTRUCTION.md).
