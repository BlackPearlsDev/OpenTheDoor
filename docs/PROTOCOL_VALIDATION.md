# Valider une structure sans confondre lecture et interprétation

## La démonstration Orbite

Les vecteurs positifs sont des suites d’octets écrites indépendamment du générateur de champs. Seul le document GZIP est compressé par le JDK lors de la création. [Sources](../src/openthedoor/lab/LabService.java) et [vérifications](../src/test/java/openthedoor/lab/LabIntegrationTest.java).

La longueur initiale occupe deux octets, poids fort en premier. Elle désigne le corps. Dans Beacon, `01` est suivi d’un entier non signé de 16 bits en ordre inverse, puis de la longueur du nom en octets et du nom UTF-8. Orbit commence par `02` puis un entier non signé de 32 bits, poids fort en premier. La version 1 connaît seulement Beacon. La version 2 ajoute Orbit.

| Échantillon | Rôle | Vérité de référence |
| --- | --- | --- |
| Nova | Développement | `00 08 01 11 00 04 4e 6f 76 61`. Niveau 17, nom de quatre octets. |
| Orbit 42 | Développement | `00 05 02 00 00 00 2a`. Échec de reconnaissance en v1 puis succès en v2. |
| Véga | Validation | `00 09 01 01 01 05 56 c3 a9 67 61`. Niveau 257, quatre caractères, cinq octets. |
| Orbit 256 | Validation | `00 05 02 00 00 01 00`. Valeur 256. |
| 1 + 5 + 11 | Développement | Trois lectures reconstruisent deux messages complets de 10 et 7 octets. La démo vérifie leur découpage avant conservation du résultat contigu. |
| … | Incompatible | Quatre octets disponibles, message inachevé. |
| 0xFF | Contre-exemple | Une frontière valide, deux constantes incompatibles. Le type reste inconnu. |
| 0xFFFF | Incompatible | Le préfixe dépasse la limite de 4 096 octets. |
| GZIP → JSON | Incompatible avec Orbite | Document indépendant de 32 octets. GZIP puis JSON permet de vérifier `{"level":17}`. |

Les neuf lignes donnent dix messages ou fragments. La v2 reconnaît les six messages attendus, laisse un fragment incomplet et rejette trois entrées. Les 40 octets inexpliqués proviennent de 4 + 1 + 3 + 32. Le préfixe du message inconnu a bien été expliqué. Un seul échantillon peut donner plusieurs messages. Deux définitions refusent la constante FF. Chaque diagnostic de champ compte séparément.

## Règles d’appréciation

- Un essai utilise une version enregistrée, les identifiants sélectionnés et les octets revérifiés. Une sélection vide dans le tableau signifie toutes les lignes. Les rôles proviennent du stockage. Une erreur ou une annulation avant la transaction ne publie aucun rapport partiel.
- Les exemples de développement et de validation doivent être entièrement reconnus. Une entrée incompatible ou un contre-exemple entièrement reconnu réfute l’hypothèse testée. `REFUTED` traduit une contradiction dans les attentes de cet essai. Les refus attendus restent affichés.
- Un résultat inexploitable ou sans positif donne `UNKNOWN` en l’absence de contradiction. Un succès sur les seules données de travail donne au mieux `POSSIBLE`. Un exemple distinct réservé à la validation accompagné d’un autre succès donne `LIKELY`. Deux empreintes distinctes de validation absentes du groupe de développement peuvent donner `VALIDATED_ON_CORPUS`. Cette appréciation s’applique aux seuls exemples testés.
- L’empreinte porte sur l’échantillon entier. Deux extractions différentes d’un même échange peuvent se recouvrir. Réservez des sessions réellement indépendantes pour la validation. Le logiciel ne garantit ni indépendance statistique ni sens métier. Gardez aussi des exemples négatifs.
- Le détail sépare le reliquat de découpage et celui de chaque décodage. Après transformation, les tailles concernent des espaces différents. Leur somme décrit le travail restant, sans fournir une position ou une couverture du flux initial. Les diagnostics privés bornés indiquent `LIMIT` quand un aperçu est coupé. Les compteurs et les références restent utilisables.
- Les séquences ont un ordre temporel stable, avec les dates manquantes à la fin. Deux messages d’un même échantillon n’ont pas d’intervalle inventé. Un flux reconstruit sans date unique conserve une heure inconnue. Une corrélation temporelle ne détermine aucun comportement serveur.
- Les rapports antérieurs restent consultables après modification du profil. Le rejeu produit un nouveau rapport et vérifie à nouveau les preuves. Une capture supprimée ou un fichier modifié est indisponible. Les définitions, résultats et diagnostics antérieurs restent consultables. Aucun moteur historique n’est chargé dynamiquement.

## Bornes et contrôles

Une sélection de 1 Mio, au plus 1 024 messages affichés par sélection, un seuil de 16 384 champs cumulés et 8 Mio de traces avant le message suivant. La dernière transformation traitée reste soumise à ses propres plafonds. Une séquence est limitée à 65 536 entrées. Annulation coopérative, budgets de 2 secondes pour le codec, 5 pour le pipeline, 10 par sélection et 120 par essai. Ces contrôles s’effectuent aux points de progression. Un appel de fichier ou de base de données en cours peut retarder un arrêt. Les limites de [stockage](LAB_MIGRATION.md), de [découpage](FRAMING_ENGINE.md) et de [formats](SUPPORTED_DECODERS.md) sont indépendantes.

La campagne couvre l’oracle d’octets, les entiers signés et non signés, les valeurs flottantes, les deux ordres, les options, références, tableaux, structures, longueurs, ambiguïtés, entrées malformées, limites et annulations. Elle confronte aussi les résultats à ByteBuffer, aux codecs texte du JDK et aux flux compressés de référence. Consultez les [tests](../src/test/java/openthedoor/lab), les [mesures](PROTOCOL_BENCHMARKS.md) et le [rapport final](DELIVERY_00_8.md).
