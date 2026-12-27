# Partager une étude du laboratoire · Codex V7

Le bouton **Exporter pour Codex** prépare un ZIP local. Relisez-le avant de le transmettre. Les tailles, les heures, les ports, les positions, les empreintes des fichiers analysés et la forme d’un protocole peuvent suffire à reconnaître un contexte. Aucun transfert en ligne n’est effectué.

Le ZIP contient 63 entrées. L’[archive V6](PACKET_INSPECTOR.md) reste disponible dans l’API. V7 reprend ses 51 noms et ajoute les douze documents ci-dessous. Le manifeste `openthedoor.codex/7` identifie la version du logiciel, les profils et leur dernière décision, les révisions, le nombre de rapports, les origines, les cohortes et le nombre d’échantillons distincts utilisés. Il distingue le nombre total de contre-exemples des résultats effectivement obtenus. Les profils archivés et les témoins retirés mais utilisés dans un ancien rapport sont signalés.

| Document | Questions à poser |
| --- | --- |
| PROTOCOL_PROFILES.json | Quelle est la dernière version de chaque profil et sa dernière appréciation sur cette version ? |
| PROTOCOL_DEFINITIONS.json | Quel transport, quel découpage et combien de messages et d’étapes par version ? |
| MESSAGE_STRUCTURES.json | Dans quel sens essayer chaque structure et combien de champs contient-elle au premier niveau ? |
| FIELD_DEFINITIONS.json | Quels types, positions, tailles, ordres des octets, références, tableaux et contraintes sont définis ? |
| FRAMING_VALIDATION.json | Combien d’échantillons et de messages ont été décodés et combien d’octets restent inexpliqués sur l’ensemble de la chaîne ? |
| DECODING_PIPELINES.json | Dans quel ordre appliquer les étapes et quelle plage extraire ? |
| PROTOCOL_TEST_RESULTS.json | Quel est le résultat de chaque échantillon de ce rapport et, en cas de comparaison, de la version de référence ? |
| PROTOCOL_HYPOTHESES.md | Quelle appréciation a été conservée pour chaque rapport ? |
| PROTOCOL_EVIDENCE.json | Quels échantillons proviennent d’une capture, d’une écoute locale ou d’une fixture synthétique ? Où se trouvent leurs plages et quel était leur état ? |
| SEQUENCE_ANALYSIS.json | Dans quel ordre temporel les échantillons d’une même série apparaissent-ils ? Quel est l’intervalle connu en millisecondes ? |
| PROFILE_VERSION_DIFF.json | Quels messages ont été ajoutés, retirés ou modifiés depuis la version de référence ? Le découpage ou la chaîne ont-ils changé ? |
| PROTOCOL_LIMITATIONS.md | Quelles limites appliquer aux résultats avant toute conclusion ? |

## Reprendre l’enquête

1. Joignez les alias `profile` et `version`. Suivez chaque message puis ses champs dans l’ordre `position`, à partir de zéro. Un champ imbriqué a pour parent un autre champ. Dans un corps décodé, un offset de −1 indique la lecture séquentielle. Une taille de −1 peut être naturelle, déduite ou variable.
2. Reliez chaque `report` aux résultats par `sample`, puis aux preuves et à la série. La colonne `other_version` désigne la référence. Les différences vont de cette référence vers `version`. Les résultats distinguent les comptes de messages, de champs en erreur et d’octets restants. Un échec après le découpage ne réfute pas nécessairement la frontière.
3. Pour une observation, cherchez les alias de source et de flux dans les données de capture ou d’écoute. Respectez la base de l’offset indiquée par `basis`. Une plage du flux reconstitué et une position dans le corps après transformation n’utilisent pas le même repère. Revalidez la source originale dans le projet privé.
4. Les heures manquantes sont placées à la fin de chaque série. Les égalités suivent l’ordre d’ajout. L’intervalle reste nul au sens JSON quand il est inconnu. La chronologie du ZIP est au niveau de l’échantillon. Le détail des messages contenus dans la même plage reste disponible dans le laboratoire. Une succession ne démontre aucun lien de causalité.

## Frontière de confidentialité

[LabShare](../src/openthedoor/storage/LabShare.java) réutilise le même instantané SQLite et les mêmes alias que la capture et l’inspection. Un nouveau sel à chaque export limite le rapprochement des alias entre ZIP. Les identifiants internes, noms, descriptions, auteurs, valeurs décodées, chaînes, étiquettes, littéraux des contraintes, séparateurs personnalisés, corps, preuves de plage et données synthétiques restent privés. Les codes inconnus donnent `UNKNOWN`. Les paramètres numériques structurels restent visibles. Le ZIP ne fournit pas un profil réimportable.

Les sources externes ne sont jamais relues pendant ce partage. Une preuve peut avoir expiré ou sa source avoir disparu depuis le test. Le statut enregistré se rapporte au corpus utilisé à cette date. Arrêtez les écritures pour comparer les différentes parties d’un projet dans un état stable. Le [transfert privé](LAB_MIGRATION.md) et les fichiers de profils sont des opérations distinctes.

## Vérification

**PASS** pour les contrôles de [LabShareTest](../src/test/java/openthedoor/storage/LabShareTest.java). Ils relisent les 63 entrées, analysent les documents JSON, vérifient les liens entre versions, compteurs, échantillons, champs et captures et recherchent les marqueurs privés synthétiques. Un export sans profil est accepté. Un nom déjà pris et une définition privée altérée sont refusés. Aucun ZIP partiel n’est publié dans ces essais.

**NOT TESTED** pour la résistance à un acteur disposant d’un accès concurrent au système de fichiers et pour la réidentification par croisement de métadonnées externes.
