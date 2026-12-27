# Lecture d’un corps de message · 00.8

[LabCodec](../src/openthedoor/lab/LabCodec.java) reçoit un profil, un nom de définition ou la chaîne vide, une direction, un corps complet présumé et un signal d’annulation. Le [service](../src/openthedoor/lab/LabService.java) applique auparavant les contrôles d’intégrité, le [découpage](FRAMING_ENGINE.md) et les [transformations](SUPPORTED_DECODERS.md). Il conserve le lien vers chaque corps. Aucune opération réseau dans le codec.

## Lire les positions

Une position commence à zéro dans le corps transmis au décodeur. Une structure imbriquée remet à zéro le repère des `offset` déclarés à chaque instance. Les positions des valeurs produites sont toutes exprimées dans le repère du corps. Les chemins `players[1].score` identifient les feuilles. Le début et la longueur d’un champ variable incluent son préfixe ou son délimiteur, sa valeur affichée les exclut.

Pour un corps sans transformation, la position originale correspond au début de la sélection, plus `bodyOffset`, plus la position de la feuille. Une transformation peut changer l’espace d’adressage. Le résultat conserve alors les coordonnées dérivées et le lien vers la sélection initiale. Il serait erroné d’ajouter directement une position décompressée à celle d’un paquet.

## Valeurs et contraintes

- Entiers signés en complément à deux et entiers non signés jusqu’à `18446744073709551615`. Représentation décimale. `VARINT` est un entier non signé LEB128 canonique de 64 bits, dix octets au maximum. Un dernier groupe nul superflu ou un dépassement sont invalides.
- Flottants binaires IEEE 754 de 32 et 64 bits. Représentation décimale Java qui préserve les valeurs finies et le zéro signé. NaN et infinis rejetés. Utilisez `BYTES` pour conserver un motif exceptionnel.
- `BOOLEAN` accepte 00 et 01. `ENUM` et `FLAGS` sont non signés, largeur par défaut de 1, ou 1, 2, 4 ou 8 octets explicites. Une valeur d’énumération absente ou un bit inconnu invalide le champ. Les nombres restent disponibles indépendamment des noms proposés.
- `BYTES` et `RESERVED` donnent de l’hexadécimal contigu. Une réserve a sa propre valeur. Un décalage qui saute des octets laisse ces octets inexpliqués.
- `ASCII`, `UTF8`, `UTF16LE` et `UTF16BE` utilisent les décodeurs stricts du JDK. Les caractères mal formés sont refusés. Une marque d’ordre des octets éventuellement présente est conservée comme donnée. Chaque longueur se compte en octets. Un délimiteur UTF-16 est recherché sur une frontière de deux octets depuis le début du champ.
- Les bornes et constantes portent sur chaque occurrence. Une feuille sans erreur a satisfait toutes ses contraintes déclarées. Une erreur de contrainte renseigne le chemin et son code. L’interprétation du corps s’arrête au premier champ en échec. Le service peut continuer sur la prochaine frontière complète établie indépendamment.

## Décision

Le mode automatique examine toutes les définitions de la direction choisie. `BOTH` en entrée laisse les deux directions possibles. Un choix explicite limite l’essai à la définition demandée. Une correspondance exacte a priorité sur une correspondance partielle, puis viennent les lectures incomplètes et invalides. Le nom de la première définition déclarée n’intervient jamais pour résoudre une égalité.

| Statut | Lecture |
| --- | --- |
| `SUCCESS` | Un seul candidat complet retenu. Tous les octets sont couverts, contraintes vérifiées. Cela n’établit aucune signification métier. |
| `PARTIAL` | Un seul meilleur candidat a lu ses champs et laisse une ou plusieurs plages inexpliquées. |
| `AMBIGUOUS` | Plusieurs meilleurs candidats complets, ou plusieurs partiels à défaut de complet. Noms disponibles, aucune valeur imposée. |
| `INCOMPLETE` | Des octets nécessaires ou une terminaison manquent. En cas d’égalité les noms restent disponibles, sans choix arbitraire. |
| `INVALID` | Structure ou contrainte en défaut. Un message inconnu en mode automatique conserve un nom vide. Le mode explicite permet d’inspecter chaque structure en détail. |
| `UNSUPPORTED` | Aucune définition applicable, limite de taille, de temps ou de travail. Un candidat impossible à terminer dans les limites peut cacher une ambiguïté et interdit un succès automatique. |

Le nombre d’octets expliqués cumule les feuilles acceptées. Le reste comprend les trous, les octets d’un champ en défaut et la fin non lue. Sans interprétation unique, le corps entier reste inexpliqué. Le bilan d’un flux compte séparément les octets laissés par le découpage. Évitez de sommer des longueurs source et dérivées.

## Bornes et vérification

Un corps tient dans 1 Mio. Au plus 4 096 éléments développés par candidat, structures incluses. Budget partagé de 32 768 visites par appel, vérification coopérative de l’interruption et d’un délai de deux secondes entre les champs, les itérations et pendant la recherche d’un séparateur. Les conversions primitives du JDK finissent leur opération bornée avant le contrôle suivant. L’annulation remonte via `CancellationException`. Le contrôle réutilisable en mémoire ne concerne que l’identité du dernier profil immuable validé par le thread, référencé faiblement. Aucun corps ou résultat conservé en cache par ce moteur.

[LabCodecTest](../src/test/java/openthedoor/lab/LabCodecTest.java) compare des vecteurs littéraux, 512 tirages avec ByteBuffer comme référence numérique, 4 096 corps pseudo-aléatoires, des substitutions interdites, des limites, des profils malformés et un corps de 1 Mio. [CodecBench](../scripts/CodecBench.java) vérifie les valeurs, chemins, positions, restes et intégrité des vecteurs simples et imbriqués. Voir le [format](PROTOCOL_DEFINITION_FORMAT.md), [l’encodeur](ENCODER_ENGINE.md) et les [mesures](PROTOCOL_BENCHMARKS.md).
