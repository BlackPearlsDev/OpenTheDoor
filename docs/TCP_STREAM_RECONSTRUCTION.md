# Reconstruction TCP · 00.7

L’inspection reconstruit uniquement les octets disponibles d’un flux choisi. Deux directions indépendantes s’affichent selon l’orientation du [suivi des flux](CORRELATION_ENGINE.md). Quand le début manque, la première paire observée peut ne pas révéler le rôle réel de chaque extrémité.

## De la trame à la charge utile

[Frames](../src/openthedoor/inspection/stream/Frames.java) s’appuie sur la validation du [décodeur de capture](DECODERS_00_6.md). Chaque champ localisable conserve la couche, le nom, l’offset depuis le premier octet capturé et la longueur. La longueur utile tient compte de la liaison, des balises VLAN, de la taille effective des en-têtes IPv4 et TCP, des extensions IPv6 et de la longueur UDP. Le bourrage Ethernet reste hors charge utile. Un champ indisponible ne reçoit aucune position inventée.

- Un paquet IP fragmenté ne fournit pas de segment reconstitué. L’inspection signale la possibilité de fragments associés selon le point d’observation et les adresses. L’association est prudente, car les ports peuvent manquer. Une extension IPv6 de fragmentation atomique ne nécessite pas de réassemblage.
- Un datagramme UDP reste indépendant. Si la capture est tronquée, la longueur annoncée et les octets disponibles diffèrent.
- Pour TCP, la séquence est non signée sur 32 bits. Le numéro d’acquittement est affiché quand le drapeau ACK est présent. Un ACK peut concerner un segment invisible. Il n’apporte pas la charge utile manquante. Les contrôles sans données figurent dans la chronologie.
- Les paquets écartés par le suivi initial, notamment certains résultats INVALID de décodage applicatif, restent inspectables individuellement si les octets sont disponibles. Ils peuvent manquer dans le flux. Le réassemblage ne peut pas ressusciter une observation perdue ou rattacher des trames arbitraires.

## Source et séparation

[InspectionService](../src/openthedoor/storage/InspectionService.java) lit une source terminée, un flux et une seule section, interface et pile de VLAN. Le lecteur d’une référence vérifie l’empreinte de l’original. Si le projet n’a conservé que des métadonnées et qu’aucune référence utilisable n’existe, l’inspection de la charge est indisponible. Les entrées restent dans l’ordre des paquets du fichier ou de la session.

[TcpAssembler](../src/openthedoor/inspection/stream/TcpAssembler.java) contrôle la paire orientée adresses/ports de chaque trame TCP. Il refuse un changement de paire, une autre origine SYN incompatible ou des données hors des bornes SYN et FIN observées. Les identifiants de capture et de flux font partie du contexte fourni par l’appelant. Une réutilisation de ports sans transition visible peut rester ambiguë. Le découpage historique peut également séparer certains SYN retransmis tardivement. On ne fusionne pas automatiquement des flux venant d’autres observations.

Pour un listener TCP, chaque lecture a une position dans la suite ordonnée de sa direction. Les lectures absentes de taille connue créent une lacune de cette taille. Une session incomplète ou avec rejets n’autorise pas cette concaténation car une lecture entière de longueur inconnue peut manquer. Les fragments n’ont aucun numéro de séquence ni ACK réseau. Le moteur interdit le mélange de ces lectures avec des segments capturés.

## Ordre et chevauchements

1. [StreamSide](../src/openthedoor/inspection/stream/StreamSide.java) étend les séquences dans des coordonnées signées sur 64 bits, indépendamment par sens. Il utilise l’écart signé modulo 2³² par rapport à la borne la plus avancée. La valeur exactement à mi-espace est ambiguë et provoque STREAM_AMBIGUOUS_SEQ. Les sauts réels ou retards de 2³¹ positions ou plus ne peuvent pas être résolus avec certitude. Plusieurs passages par zéro sont traités si les écarts successifs restent interprétables.
2. SYN consomme une position avant la charge utile. FIN consomme une position après. Aucun de ces contrôles n’ajoute d’octet. Les drapeaux et ACK sont conservés séparément. RST indique une rupture observée, sans reconstruire de fin ordonnée.
3. Les segments sont placés selon leur séquence logique. Dans une zone déjà disponible, chaque nouvelle copie est comparée octet par octet. La première observation du fichier est retenue pour la lecture. Les divergences deviennent des zones CONFLICT et les observations contradictoires restent identifiables via les numéros de paquet. Cette politique ne prétend pas reproduire le choix d’un système distant.
4. Les offsets sont normalisés après la dernière observation. Le zéro désigne la première position explicite de la direction, déduite du SYN si présent ou des données disponibles et de leurs longueurs déclarées. Une capture peut commencer au milieu d’une connexion. L’absence de fin ne fixe aucune longueur de queue hypothétique.
5. Les trous intérieurs séparent les îlots d’octets. La lecture se termine au premier trou. Une lecture commencée dans une lacune renvoie zéro octet. Les intervalles disponibles de part et d’autre ne doivent pas être recollés lors d’une recherche, d’un décodage ou d’une comparaison. Voir les [états d’intégrité](STREAM_INTEGRITY.md).

Une suite de données contiguës reste un flux d’octets. Les frontières d’un message requièrent un décodeur ou une hypothèse distincte. Un flux TLS ou WSS passif demeure chiffré. Aucun mécanisme de déchiffrement ou récupération de clé n’intervient.

## Lecture progressive et provenance

Les deux directions et leur [chronologie](../src/openthedoor/inspection/stream/StreamTimeline.java) utilisent trois fichiers temporaires privés à fermeture automatique. Ils contiennent les octets uniques dans chaque direction et un index de 56 octets par observation. Un trou n’alloue aucune plage de remplissage. Les octets de copies contradictoires restent dans la source originale. Le cache est reconstruisible, privé et en clair pendant l’utilisation. Il faut fermer l’assembleur après usage. La fermeture ne garantit pas un effacement physique du support.

Après `finish()`, les opérations suivantes utilisent des offsets et indices à partir de zéro.

| Opération | Résultat |
| --- | --- |
| `read(reverse, offset, max)` | Au plus 1 Mio, sans traverser de lacune. Un conflit rend la première valeur observée. |
| `ranges(reverse, offset, limit)` | Intervalles AVAILABLE, GAP ou CONFLICT. Le premier commence exactement à l’offset demandé si la position existe. |
| `timeline(index, limit)` | Ordre original, paquet, temps éventuel, sens, séquence, ACK, drapeaux, offset logique, début physique de la charge, longueur, duplications et contradictions. Un contrôle sans charge peut s’afficher à la borne du flux. |
| `sources(reverse, offset, length, limit)` | Premières observations contribuant à la plage, y compris les copies et contradictions. Au plus la limite demandée. Utiliser la chronologie paginée pour rechercher d’autres copies. |

Chaque page est limitée à 4 096 résultats. Pour un offset logique P à l’intérieur d’un segment, l’offset de l’octet dans la trame est `frameOffset + P − offset`. La définition d’une ancre doit aussi conserver projet, source, flux, sens et version de reconstruction.

Les [fichiers](../src/openthedoor/inspection/stream/ScratchFile.java) ont des tampons d’écriture de 64 Kio. Les lectures par position ne chargent pas la totalité du flux. Les références en mémoire restent bornées à 65 536 morceaux physiques et 16 384 zones de conflit par direction. Un flux très désordonné peut atteindre cette limite avant un flux continu de même taille. Les autres plafonds sont 8 000 000 observations et 4 Gio de cache par assemblage, avec une vérification prudente avant insertion. Une limite ou une écriture en échec interrompt l’assemblage sans publier d’intégrité partielle trompeuse.

## Vérification

Les tests [FramesTest](../src/test/java/openthedoor/inspection/stream/FramesTest.java), [TcpAssemblerTest](../src/test/java/openthedoor/inspection/stream/TcpAssemblerTest.java) et [StreamOracleTest](../src/test/java/openthedoor/inspection/stream/StreamOracleTest.java) couvrent les trames synthétiques, les deux directions, les bornes, le désordre, les duplications, l’absence d’octets, l’annulation et les comparaisons différentielles. Le [banc de reconstruction](../scripts/StreamBench.java) vérifie séparément les données générées par SHA-256 et la navigation par offset. Le [rapport de mesures](RECONSTRUCTION_BENCHMARKS.md) distingue les temps du moteur de ceux de la persistance.
