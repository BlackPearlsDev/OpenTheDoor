# Analyse binaire · 3.0.0-dev.7

L’inspecteur travaille sur la sélection. Commencez par vérifier [l’intégrité du flux](STREAM_INTEGRITY.md), son sens et les positions disponibles. Les opérations du [moteur Java](../src/openthedoor/inspection/binary/BinaryTools.java) utilisent des fenêtres contiguës de 1 Mio maximum. Les positions commencent à zéro, en octets. L’intervalle de position `x` et de longueur `n` contient les positions de `x` à `x+n-1`. Une position dans un résultat local s’ajoute à celle du début de la sélection.

## Lire quelques octets

Sélectionnez `01 02`. Le premier entier non signé de 16 bits vaut 258 en ordre réseau (BE), 513 en ordre inverse (LE). Ces calculs seuls ne permettent pas d’en déduire une longueur ou un identifiant. Le [lecteur](../src/openthedoor/inspection/binary/BinaryReader.java) ne propose que les largeurs disponibles depuis le début de la sélection.

- Entiers signés et non signés sur 8, 16, 32 et 64 bits. Flottants sur 32 et 64 bits. Les types sur plusieurs octets sont présentés dans les deux ordres.
- Booléen si le premier octet est 0 ou 1. VarInt non signé de type LEB128 sur 1 à 10 octets, en forme minimale. `AC 02` donne 300. Les préfixes incomplets ou débordant 64 bits sont écartés.
- Bits sur 32 octets maximum. Texte ASCII, UTF-8, UTF-16LE et UTF-16BE selon validité. L’aperçu limite le texte à 128 caractères et remplace les contrôles. L’onglet des interprétations lit les 512 premiers octets de la sélection.
- La copie explicite propose HEX avec espaces, HEX compact, Base64, texte UTF-8 strict, tableau Java d’octets signés ou tableau JSON d’entiers de 0 à 255. Ces copies et les aperçus peuvent contenir des secrets. Le presse-papiers sort du périmètre des [protections du projet](CAPTURE_PRIVACY.md).

## Rechercher

| Mode du moteur | Exemple | Cible |
| --- | --- | --- |
| `TEXT` | `café` | Octets UTF-8 exacts, casse conservée |
| `HEX` | `43 ?? 54` | Le joker remplace exactement un octet |
| `BITS` | `01000001 00000000` | Groupes de 8 bits, alignés sur des octets |
| `BASE64` | `QVk=` | Octets du motif décodé |
| `REGEX` | `[A-Z]{2,3}\x00` | Deux ou trois majuscules ASCII puis un octet nul |
| `UINT16_LE` | `258` | Séquence `02 01` |
| `FLOAT32_BE` | `1.0` | Séquence `3F 80 00 00` |

Les types numériques acceptés par le moteur sont `INT` et `UINT` suivis de 8, 16, 32 ou 64, et `FLOAT32` ou `FLOAT64`. Le suffixe `_LE` ou `_BE` précise l’ordre. Le défaut est BE. Les flottants sont comparés selon leur codage binaire exact.

[Queries](../src/openthedoor/inspection/binary/Queries.java) borne la saisie à 8 192 caractères et le motif décodé à 1 024 octets ou 256 octets avec joker. Les expressions RE2/J utilisent une projection ISO-8859-1 qui conserve les positions des octets. Limite de 256 caractères et 256 octets de largeur maximale. Points, classes simples, alternatives et répétitions finies sont possibles. Les groupes, ancres, répétitions illimitées et motifs acceptant une chaîne vide sont refusés.

Les résultats peuvent se chevaucher. La [recherche dans le projet](../src/openthedoor/storage/InspectionSearch.java) traite chaque source séparément, conserve un recouvrement de la largeur maximale moins un octet entre fenêtres adjacentes et le réinitialise à chaque lacune. Une recherche de paquet se limite au paquet, en-têtes compris pour une capture. Sélectionnez le flux reconstruit dans un seul sens pour chercher à cheval sur des segments. Le service limite les résultats à 10 000 par demande au maximum. Il renvoie le nombre de données indisponibles et signale quand le plafond est atteint. Le contexte HEX reste local.

## Comparer deux sélections

`POSITION` compare le même décalage des deux côtés et compte la fin excédentaire comme insertion ou suppression. `ALIGNED` minimise les opérations d’édition, au coût de 1 par modification, insertion ou suppression. Exemple avec `abcdef` et `abcdXef` en ASCII. Par position, deux octets changent et le second texte a un octet final de plus. Après alignement, les six octets sont préservés et une insertion est repérée à la position 4.

Le [comparateur](../src/openthedoor/inspection/binary/Differences.java) retire d’abord les extrémités communes pour l’alignement. Si la matrice restante dépasserait quatre millions de cases, `POSITION_LIMIT` signale le retour au calcul par position. En cas d’égalité des coûts, la diagonale est prioritaire. Le rapport détaille au plus 4 096 plages et l’indique quand la liste est tronquée. Les totaux couvrent les deux entrées entières.

Pour deux textes UTF-8 valides de 64 Kio au plus chacun, le rapport donne l’égalité ou le nombre de points de code communs au début. Pour deux [conteneurs JSON valides](DECODER_CAPABILITIES.md), l’ordre des clés est ignoré, l’ordre des tableaux est conservé et les nombres équivalents sont normalisés. Le rapport distingue égalité, valeurs modifiées, structure modifiée et comparaison indisponible. Il ne contient ni contenu textuel, ni octets bruts, ni noms de propriétés.

## Comparer un groupe ou explorer un format inconnu

Le moteur accepte 1 à 256 échantillons, 16 Mio au total. Il fournit la distribution des tailles, la fraction d’ASCII imprimable (tabulations et retours de ligne compris) et l’entropie de Shannon en bits par octet sur l’ensemble des échantillons. L’entropie ne permet pas de trancher la question du chiffrement.

À partir de deux échantillons, les positions présentes et identiques partout sont constantes. Les positions absentes d’un membre sont variables. Les préfixes et suffixes communs sont mesurés indépendamment et peuvent se chevaucher. `RANGE_LIMIT` indique que la liste atteint 4 096 plages. `REPEATED_PAIRS_N` compte les paires d’octets distinctes vues au moins deux fois sur les premiers 4 096 octets de chaque échantillon, y compris au sein d’un seul membre. Leurs valeurs restent privées. Une signature de compression est un indice à vérifier avec le [décompresseur](DECODER_CAPABILITIES.md).

## Tester une hypothèse de découpage

Le [moteur de découpage](../src/openthedoor/inspection/binary/FramingProbe.java) part du début exact de la sélection. Il propose une taille fixe positive, un délimiteur HEX de 1 à 64 octets (`0D 0A` pour CRLF), une longueur non signée de 16 ou 32 bits BE ou LE, ou une longueur VarInt. La longueur annoncée décrit le corps seul. Les plages proposées excluent les préfixes et les délimiteurs. Le compteur `consumed` les inclut.

Sur `00 01 41 00 02 42 43`, `U16_BE` propose un octet à la position 2 puis deux à la position 5. Deux découpages complets ou plus sans reste donnent `HYPOTHESIS`. Un seul donne `INSUFFICIENT`. Un reste donne `PARTIAL`. Un préfixe VarInt incorrect donne `INVALID`. Une taille excessive ou plus de 4 096 parties donne `LIMIT`. Les indices automatiques de préfixe et de fin de ligne LF s’appliquent au premier échantillon. Vérifiez la même règle sur d’autres observations avant de lui attribuer une signification.

## Mesures locales

Exécution isolée avec JDK 21.0.13.1+2 sous Windows, tas de 64 à 192 Mio. Le [programme de mesure](../scripts/BinaryBench.java) génère ses données avec une graine fixe et vérifie chaque résultat. Quatre passages de chauffe par opération chronométrée, sauf l’annulation. Le maximum de tas utilisé est échantillonné toutes les 2 ms et inclut les objets antérieurs encore en mémoire. Un passage complet a été mesuré. Les résultats décrivent ce processus, hors disque, capture, SQLite et JavaFX.

| Contrôle | Quantité | Durée en ms | Mio/s | Tas observé en octets | Verdict |
| --- | --- | ---: | ---: | ---: | --- |
| Recherche HEX | 128 × 1 Mio | 143,417 | 892,50 | 6 773 816 | PASS |
| Recherche avec joker | 128 × 1 Mio | 583,479 | 219,37 | 7 258 288 | PASS |
| Annulation au quatrième contrôle | 8 192 octets parcourus | 1,612 | — | — | PASS |
| Comparaison par position | 32 × 1 Mio à gauche | 80,158 | 399,21 | 9 437 184 | PASS |
| Alignement avec insertion et modification | 24 × 1 500 contre 1 501 octets | 201,554 | 0,17 | 32 629 864 | PASS |
| GZIP vérifié octet par octet | 32 × 512 Kio en sortie | 83,826 | 190,87 | 32 386 632 | PASS |
| Deux réponses HTTP successives | 5 000 × 87 octets | 83,058 | 4,99 | 58 502 616 | PASS |

Pour reproduire la mesure dans une copie de travail isolée, avec JDK 21 dans le PATH et après `.\mvnw.cmd clean verify`, utilisez PowerShell.

```powershell
$cp = 'target/OpenTheDoor.jar;target/lib/*;target/bench'
javac -encoding UTF-8 -cp $cp -d target/bench scripts/BinaryBench.java
java -Xms64m -Xmx192m -cp $cp BinaryBench
```
