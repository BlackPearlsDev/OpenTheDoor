# Export pour Codex V8

L’archive `openthedoor.codex/8` contient **75 fichiers**. Les 63 entrées du [format V7](CODEX_V7.md) restent disponibles, avec le manifeste général actualisé. Douze entrées décrivent les serveurs et les scénarios. Leurs données proviennent du même instantané SQLite que celles des captures, de l’inspecteur et du laboratoire. Pour rapprocher ces données des autres modules, arrêtez les écritures avant l’export.

Un ZIP Codex permet de relire la structure et les résultats enregistrés. Pour exécuter un scénario, utilisez son export privé. Les deux archives ont des objectifs et des règles de confidentialité différents.

## Lire un scénario

1. Dans `SERVER_EXPORT_MANIFEST.json`, relevez la version du producteur, le format, les exclusions, les limites et les totaux de tests. Chaque élément de `revisions` associe un alias de serveur et une version à ses scénarios, à ses profils embarqués et au résultat de validation statique.
2. Repérez la version courante dans `SERVER_INVENTORY.json`. Les serveurs archivés figurent aussi dans cet inventaire. Le compteur `simulation_items` indique combien de valeurs locales sont présentes.
3. Dans `SERVER_DEFINITIONS.json`, cherchez le couple `server` et `version`. Consultez les transports, le cadrage, les limites, les références aux profils et les tailles des exercices. Le champ `ephemeral` indique une demande de port automatique. Les détails d’écoute restent privés.
4. Suivez chaque liaison `listener` vers `SCENARIO_DEFINITIONS.json`. L’alias `scenario` indique le graphe à lire dans `SCENARIO_GRAPHS.json`. Partant d’un événement, suivez les arêtes `NEXT`, `YES` ou `NO`. Les positions, types de blocs, paramètres présents, opérateurs et formats de réponse aident à retrouver les décisions. Une valeur inconnue peut provenir d’un brouillon invalide.
5. Rapprochez `requires_state` et `to_state` des états initiaux, terminaux et autorisés de `STATE_MACHINES.json`. Consultez dans `VARIABLE_DEFINITIONS.json` les types, les portées et la présence de valeurs initiales. Une condition sur un littéral privé exige une vérification locale.
6. Consultez `SCENARIO_VALIDATION.json` pour la validation faite au moment de l’export. Les diagnostics sont limités aux 512 premiers et leurs détails privés sont retirés. Une validation réussie peut comporter des avertissements. Le validateur ne démarre aucun serveur.
7. Reliez `SCENARIO_TEST_RESULTS.json` à `SERVER_RUNTIME_SUMMARY.json` par `run`. Les résultats portent sur la révision exécutée. Les totaux comptent les exécutions individuelles, y compris les répétitions. Une mesure absente est représentée par `null`. Les rapports historiques ne décrivent pas les sessions en cours.
8. Dans `SCENARIO_VERSION_DIFF.json`, rapprochez `previous` et `version`. La comparaison porte sur deux versions consécutives du même serveur. Les changements de paramètres, de conditions et de réponses sont signalés sans révéler les littéraux. Lisez aussi `SERVER_LIMITATIONS.md`, inclus dans le ZIP.

Les références aux profils et messages utilisent les mêmes alias que le laboratoire dans cette archive. Un profil embarqué peut être absent du laboratoire. Si plusieurs versions partagent le même alias, vérifiez le numéro de version et le contenu local avant de conclure à une correspondance. Des identifiants en double dans un brouillon invalide peuvent produire des liens ambigus.

## Confidentialité

[ServerShare](../src/openthedoor/storage/ServerShare.java) reconstruit les lignes à partir de valeurs autorisées, de mesures numériques et d’alias produits avec un aléa propre à chaque ZIP. Aucune définition privée complète n’est sérialisée dans ces entrées. Les noms, auteurs, identifiants d’origine, adresses, chemins, routes, certificats, clés, en-têtes, requêtes, corps, modèles, valeurs, notes, empreintes privées et diagnostics libres sont exclus. Les collections de simulation et les variables persistantes sont absentes du partage.

Les formes de graphe, durées et fréquences peuvent permettre une identification indirecte. Relisez le ZIP avant envoi. Les exports privés et sauvegardes SQLite contiennent les données complètes en clair. Conservez-les localement.

[ServerShareTest](../src/test/java/openthedoor/storage/ServerShareTest.java) vérifie toutes les entrées avec des marqueurs synthétiques, des données encodées, des brouillons invalides et des références au laboratoire. Il contrôle aussi la rotation des alias, le refus d’écraser un fichier, l’absence d’archive partielle en cas de corruption et la distinction entre compteurs nuls et inconnus.
