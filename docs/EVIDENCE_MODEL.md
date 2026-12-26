# Preuves et décisions · Phase 00.6

Les [rapprochements](CORRELATION_ENGINE.md) séparent l’adresse trouvée dans le client, le paquet enregistré, la règle utilisée et l’avis de l’enquêteur. La [version V5](CAPTURE_PRIVACY.md) ajoute onze fichiers à la V4.

## Savoir ce que l’on peut conclure

Une adresse dans une configuration établit qu’elle y figure. Son utilisation par le jeu, sa disponibilité et sa fonction demandent des observations supplémentaires. Les hypothèses automatiques sont des règles explicables. Les rangs LOW, MEDIUM et HIGH ne sont pas des probabilités.

| Statut | Sens |
| --- | --- |
| CONFIRMED | Observation lisible ou décision humaine explicite sur une hypothèse |
| LIKELY | Plusieurs indices cohérents ou un indice structurel pertinent |
| POSSIBLE | Piste à vérifier |
| UNKNOWN | Pas assez d’information ou limite du lecteur |
| REFUTED | Hypothèse réfutée par l’utilisateur, sans effacement de la source |

Une valeur `Fact` porte le type, la clé, la valeur, le chemin virtuel, la position, la longueur en octets, l’encodage, le contexte et le statut. `@` représente la racine. `!/` sépare les conteneurs. Les offsets sont locaux au fichier décompressé et commencent à zéro. −1 signifie indisponible. Un champ transformé peut désigner toute la zone d’origine. La position n’est jamais déduite d’un nombre de caractères UTF-16. Les enregistrements bornés ne sont pas une copie exhaustive du client.

`research_runs` rattache le numéro de lecture au cache du projet. `inventory` contient la provenance, les empreintes et de courts aperçus. `observations` identifie chaque preuve par cache et position. `inferred_roles` conserve l’interprétation du moteur à la date du calcul. Plusieurs observations distinctes peuvent viser la même adresse. Une nouvelle lecture du même cache, une chaîne dupliquée ou la lecture brute et structurée du même champ ne constituent pas automatiquement des preuves indépendantes.

L’explorateur d’adresses agrège les origines par analyse, valeur et chemin, selon le journal historique. Une annotation manuelle conserve la correction et sa justification. La table `research_history` conserve chronologiquement les analyses détaillées, les corrections de catégorie, les modifications des hypothèses et l’ajout ou le retrait des liens. Les décisions antérieures à la migration n’ont pas d’historique reconstitué.

## Continuité

**Épingler** crée une hypothèse de statut inconnu liée à la ligne sélectionnée. L’espace **Investigation** permet de nommer la question, écrire une note, changer son statut et ajouter plusieurs preuves d’une ou plusieurs analyses. Le lien désigne l’analyse et l’ordinal de l’observation. Les sessions sont associées manuellement au niveau de la session entière. La recherche retourne jusqu’à 100 sessions récentes par filtre. La suppression d’une session retire les liens actifs. Cela ne modifie pas les décisions humaines. Les sauvegardes du projet incluent toutes ces données.

## Rapports et confidentialité

Le projet, ses aperçus, les chaînes et les sauvegardes SQLite sont privés et en clair. Les textes sensibles ne peuvent pas tous être reconnus automatiquement. Le résumé Markdown historique de la CLI et du journal local peut contenir des chemins et des adresses. L’export du rapport V2 utilise des alias locaux, des empreintes, des mesures numériques et un vocabulaire fermé. Les noms, URLs, contenus libres, aperçus et notes privés restent dans le projet. Même une empreinte publique peut identifier une version connue.

- JSON conserve `summary` et `rows` avec identifiants `file-N`, `proof-N` et `endpoint-N`. Pour un FILE, le champ file désigne son conteneur. Pour une observation, il désigne sa source. Le champ related rattache une occurrence d’adresse au rôle correspondant.
- Markdown et HTML présentent la synthèse, les fichiers, les rôles, les preuves techniques, les avertissements et l’état des hypothèses. Les longues séries de chaînes, classes et méthodes restent dans le JSON ou le CSV. Le HTML est autonome et n’exécute aucun script.
- Le CSV du rapport contient les lignes structurées. Le CSV filtré des chaînes contient par défaut la provenance pseudonymisée, la catégorie, la longueur et l’encodage. Une case décochée par défaut autorise explicitement les valeurs locales. Le programme neutralise les préfixes courants de formule et double les guillemets. Relire le fichier avant tout envoi.
- L’export historique Codex V2 garde les sept documents historiques et ajoute le manifeste, l’inventaire, les technologies, le rapport moteur, les rôles, les observations, les hypothèses, les différences, les limites et les prochaines étapes. Les alias des hôtes sont propres au ZIP. Le détail porte sur la dernière analyse enrichie. Les adresses, sessions et hypothèses sont celles du projet. Les liens anciens sont comptés. VERSION_DIFF compare les deux dernières lectures, même si elles ont un contenu identique. Ce ZIP de 17 fichiers ne suffit pas pour restaurer le projet. Aucun téléversement.
- Le socle **Codex V3** comprend 21 documents. ANALYSIS_COVERAGE.json détaille la dernière analyse enrichie. ANALYZER_CAPABILITIES.json sépare les capacités du logiciel actuel des lecteurs ayant effectivement produit des preuves. VALIDATION_SUMMARY.md précise la portée des observations. PRIORITY_FINDINGS.json retient les rôles potentiels BACKEND, LOGIN et API dont la confiance dépasse LOW. Une priorité reste une hypothèse.
- Reliez le champ related de ROLE à une première preuve, puis cherchez toutes les preuves dont related correspond à ref du rôle. L’alias file mène à l’empreinte de l’inventaire. Les versions antérieures au schéma 5 ne reçoivent pas de provenance inventée. Les annotations et les compteurs réseau sont séparés. Les catégories présentes dans l’historique global peuvent incorporer des choix humains. Les valeurs d’adresse et le contexte libre restent privés.
- FRAGMENT garde une chaîne suspecte hors de la liste des adresses. L’examiner dans les preuves permet d’identifier une éventuelle omission. Un décalage négatif désigne une position indisponible. Pour un champ transformé, la plage peut désigner la structure parente. L’horodatage de la consultation et les chemins complets restent locaux.


## Phase 00.5 network observations

A session link identifies a recording associated by the investigator. A specific observation adds its committed event sequence. The foreign keys in schema 6 prevent pairing an event with the wrong session. Multiple observations may support the same hypothesis. Linking one never changes its status. The [network guide](NETWORK_ENGINE.md) describes the eight additional Codex V4 files, how to join their aliases and why a test server cannot establish the purpose of an endpoint seen in static data.
