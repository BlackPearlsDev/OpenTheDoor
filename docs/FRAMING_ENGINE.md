# Délimiter les messages · Phase 00.8

Un client peut envoyer un message en plusieurs morceaux ou plusieurs messages dans un seul envoi. Le découpage, aussi appelé *framing*, cherche où chaque message commence et finit. Choisir la bonne règle exige plusieurs exemples et la vérification des octets que la règle laisse de côté.

## Premier essai avec la démonstration

Sélectionnez Nova, Orbit 42 et Véga dans l’assistant. Comparez les résultats, puis examinez la règle de longueur sur deux octets en ordre BE. Pour Nova, `00 08` annonce huit octets de corps. Le message entier occupe les positions 0 à 9. Le premier champ du corps commence en position 2 dans la sélection et en position 0 dans le corps. Dans le groupe fragmenté, les trois lectures de 1, 5 et 11 octets donnent deux messages de 10 et 7 octets.

Ajoutez l’exemple tronqué `00 08 01 11`. Il reste quatre octets visibles, dont deux pour le préfixe. Six octets supplémentaires seraient nécessaires pour former un message complet. L’assistant les laisse absents. Ajoutez aussi `00 01 FF`. Le découpage paraît compatible, mais aucune des deux structures de la démonstration ne reconnaît ce type de message. Vérifiez séparément le découpage et les champs dans le [laboratoire](PROTOCOL_LAB.md).

## Règles

Les positions commencent à zéro. `min` et `max` bornent la taille totale, en-tête ou délimiteur compris, de 1 à 1 048 576 octets. Les valeurs d’un préfixe sont toujours non signées. Seuls les contrôles pertinents pour la règle choisie participent au découpage.

| Règle | Interprétation et limites |
| --- | --- |
| `SINGLE` | L’utilisateur déclare la sélection comme un message isolé. Ce choix seul ne fournit aucune preuve de frontière. |
| `FIXED` | `size` octets par message. Les octets restants forment un fragment à examiner. |
| `DELIMITER` | Première occurrence exacte de 1 à 64 octets en hexadécimal. Les espaces entre octets sont acceptés. La recherche tient compte des préfixes qui se chevauchent. Aucun échappement implicite. |
| `NUL` et `CRLF` | Délimiteur `00` ou `0D 0A`. Comme pour `DELIMITER`, le corps exclut le délimiteur. Un corps vide est possible. |
| `LENGTH` | Préfixe de 1, 2 ou 4 octets (`width`), en ordre BE ou LE. BE place d’abord l’octet de poids fort, LE l’octet de poids faible. |
| `VARINT` | Préfixe LEB128 non signé, 7 bits utiles par octet. Trois octets au maximum suffisent pour la limite de taille. Toute représentation non minimale est refusée. |
| `JSON` | Objets ou tableaux UTF-8 successifs. Les crochets et accolades des chaînes, y compris les échappements, restent dans le texte. Les blancs après un objet lui sont rattachés. Le moteur valide chaque document avec le [lecteur JSON](DECODER_CAPABILITIES.md) avant de le rendre. Les valeurs scalaires isolées et la marque BOM en début de flux sont hors de cette règle. |

Pour les deux préfixes, `offset` positionne le premier octet de longueur depuis le début de chaque message. Avec `header = 0`, le corps commence juste après le préfixe. Une autre valeur impose un en-tête fixe contenant le préfixe. Si `inclusive` est activé, la longueur annoncée inclut cet en-tête. Sinon, le moteur l’ajoute en arithmétique étendue avant de vérifier les bornes. Un préfixe hors limites arrête la lecture au début du message en cause.

L’encodeur synthétique [LabFraming.wrap](../src/openthedoor/lab/LabFraming.java) vérifie que le résultat constitue exactement un message. Il refuse un corps contenant une frontière prématurée. Pour un en-tête avec des octets en plus du préfixe, l’API exige un modèle complet fourni par l’appelant et remplace uniquement la longueur. La génération graphique sans modèle refuse ce cas. Le préfixe VarInt inclusif est recalculé jusqu’à obtenir la plus petite largeur cohérente.

## Résultats et intégrité

- `split` traite une plage contiguë. `splitFragments` lit les fragments d’une même direction, déjà ordonnés et dédupliqués. `Cursor` traite les lectures successives sans conserver tous les corps. Les positions des lectures sont relatives à la sélection. Appeler `finish` une seule fois après la dernière lecture.
- Chaque `Part` contient la position et la taille du message entier, puis la position et la taille du corps dans la même sélection. Seuls les messages complets passent à l’étape suivante. Une transformation crée un nouvel espace de positions. La sélection source garde sa référence dans [l’inspecteur](PACKET_INSPECTOR.md).
- `SUCCESS` signifie que tous les octets fournis appartiennent à des messages complets. Une sélection vide donne `INCOMPLETE`. `remaining` compte les octets fournis qui ne figurent dans aucun message complet, y compris ceux d’un préfixe invalide. Il exclut les octets absents.
- `INCOMPLETE` indique une fin de lecture prématurée. `INVALID` signale une longueur ou une structure rejetée. `UNSUPPORTED` signale certaines limites du lecteur JSON. Une erreur de grammaire et certaines limites internes de JSON peuvent partager un même diagnostic de rejet.
- `GAPPED` arrête le découpage au trou. `CONFLICTING` indique une contradiction signalée ou une lecture revenant en arrière. Le résultat groupé retire les messages touchés par une contradiction tardive. Le consommateur du curseur doit écarter les résultats provisoires en cas de contradiction. Le [moteur d’intégrité](STREAM_INTEGRITY.md) reste responsable de détecter les désaccords TCP avant ce traitement. Les frontières n’enlèvent aucun avertissement de capture.
- Le mode groupé accepte jusqu’à 16 Mio, 65 536 lectures et 65 536 messages. `PART_LIMIT` interrompt le découpage avec un reliquat explicite. Le curseur accepte des coordonnées jusqu’à 2 147 483 647 octets. `OFFSET_LIMIT` évite tout dépassement. La durée est contrôlée par lecture, avec un budget de cinq secondes, et l’annulation coopérative est vérifiée au moins tous les 4 096 octets. Le laboratoire impose aussi ses propres limites par essai.

## Interpréter les suggestions

L’assistant essaie NUL, CRLF, JSON, les préfixes fixes et VarInt à la position zéro avec et sans en-tête inclus. Il essaie aussi jusqu’à huit tailles fixes observées au moins deux fois. Il ne cherche pas chaque diviseur possible. Configurez directement les en-têtes spéciaux ou les délimiteurs personnalisés pour les comparer. La règle en cours peut être affichée même si elle ne donne aucune correspondance.

Un échantillon compte comme compatible si le découpage explique sa totalité. L’assistant compte les messages complets, les fins incomplètes, les échantillons incompatibles et les octets disponibles inexpliqués. Les contre-exemples sont les indices de la sélection, à partir de zéro dans l’API et de un dans la table. Une règle de découpage compatible peut coexister avec une charge incorrecte, un flux partiel ou une concordance fortuite.

Les suggestions automatiques sur plusieurs échantillons nécessitent au moins deux concordances et une majorité stricte. Elles sont classées par nombre de concordances puis par reliquat croissant. Avec un seul échantillon, `ONE_SAMPLE` accompagne les possibilités affichées. `CORPUS_ONLY` limite le résultat au corpus choisi. Aucun de ces états ne valide une hypothèse. Les doublons ne constituent pas une confirmation indépendante. L’absence de suggestion cohérente est un résultat normal.

`compare` accepte jusqu’à 32 règles, 256 échantillons et 16 Mio cumulés. Le contrôle de temps intervient entre échantillons après dix secondes. Les [tests synthétiques](../src/test/java/openthedoor/lab/LabFramingTest.java) couvrent notamment les positions, les deux ordres, les fragmentations, les conflits et les contre-exemples. [LabBench](../scripts/LabBench.java) vérifie les positions des deux plages sur un million de messages et l’intégrité du bloc source par SHA-256.
