# Serveurs et scénarios · Passage au schéma 10

## Ouvrir un espace existant

Fermez les autres instances. Prévoyez la place d’une copie privée de chaque projet, du journal SQLite et des fichiers temporaires. Pour revenir à dev.8, gardez sa distribution et la copie antérieure. La version dev.8 refuse les projets déjà passés au schéma 10.

[ProjectStore](../src/openthedoor/storage/ProjectStore.java) obtient le verrou de l’espace. Pour chaque projet à migrer sur place, [Database](../src/openthedoor/storage/Database.java) demande à [ProjectExchange](../src/openthedoor/storage/ProjectExchange.java) une copie autonome par `VACUUM INTO`. Le contrôle vérifie l’intégrité SQLite, les clés étrangères, les compteurs et les invariants applicables à la version source. Le fichier est publié dans `backups` avec le suffixe `before-v10-<uuid>.sqlite`. Si cette étape échoue, le projet demeure indisponible et conserve sa version. La migration suivante est transactionnelle, numéro de schéma inclus. Un conflit de table annule les changements.

Pour restaurer une sauvegarde de confiance, importez le fichier SQLite autonome dans l’espace choisi. La restauration migre une copie, vérifie le schéma et l’intégrité, puis attribue un nouvel identifiant au projet. La copie d’origine reste disponible. Pour une restauration avec dev.8, utilisez une sauvegarde prise avant la migration vers le schéma 10.

## Contenu privé

[ServerSchema](../src/openthedoor/storage/ServerSchema.java) ajoute cinq tables aux 50 tables métier existantes. Chaque projet dispose de sa propre base.

| Table | Contenu |
| --- | --- |
| `servers` | Identifiant local du serveur et indicateur d’archivage. |
| `server_versions` | Date en millisecondes UTC, définition JSON complète du serveur et empreinte SHA-256. La définition contient auteur, description, liaisons, profils épinglés, graphes, positions, états, variables et tests. |
| `server_runs` | Rapport associé à une version immuable, horodatage, statut, note et mesures facultatives. Une mesure absente reste inconnue. |
| `server_results` | Ordre, nom de l’exercice, statut, durée en microsecondes, attendu, obtenu et diagnostic privé. |
| `simulation_items` | Collection, clé, type déclaré et valeur par serveur. La collection réservée `_runtime` contient les variables explicitement persistées. |

[ServerStore](../src/openthedoor/storage/ServerStore.java) vérifie la forme JSON, l’identité et le numéro des versions. Un brouillon peut comporter des erreurs de graphe. Le moteur valide les règles avant exécution. Une écriture exige le numéro de la dernière révision. Restaurer une ancienne définition ajoute une révision et conserve les rapports existants. Archiver suspend les écritures. Supprimer un serveur supprime ses versions, rapports et valeurs privées par cascade. Les captures, annotations et profils du laboratoire restent indépendants. Cette action ne garantit aucun effacement physique des pages SQLite ni des sauvegardes.

Chaque entrée de simulation est traitée comme donnée et reste liée à son serveur. Les noms de collection et de clé sont liés par paramètres SQL. Une collection apparaît avec sa première entrée et disparaît avec sa dernière. La réinitialisation retire les données de simulation, y compris les variables persistées. Les rapports et définitions restent disponibles. Les sessions transitoires restent en mémoire. Si une ancienne variable ne correspond plus à la définition, vérifiez les données avant de les réinitialiser ou de relancer sans persistance.

Les fichiers du projet, les sauvegardes et les exports privés conservent les contenus en clair. N’y placez aucun secret réel. Pour un partage filtré, consultez [Codex V8](CODEX_V8.md).

## Limites et reprise

Les écritures utilisent la file du projet, les transactions SQLite, le mode WAL, `synchronous=FULL` et le quota de l’espace utilisé par le projet. Un échec de quota annule toute la transaction. Un rapport et le remplacement des variables persistantes peuvent être enregistrés dans la même transaction. Aucun historique n’est automatiquement purgé pour faire de la place.

- Au plus 64 serveurs par projet, archives comprises. Le cumul des dernières définitions est limité à 16 Mio et l’ensemble des définitions à 64 Mio par projet. Un serveur accepte 128 révisions et 16 Mio de définitions au total. Une définition mesure au plus 2 Mio en UTF-8.
- Au plus 1 024 rapports par serveur et 16 Mio de texte privé cumulé. Le stockage renvoie jusqu’à 100 rapports par page, du plus récent au plus ancien. Un rapport accepte 1 024 résultats et 4 Mio de texte privé. Chaque note, attendu, obtenu ou diagnostic est limité à 256 Kio en UTF-8.
- Au plus 1 024 entrées de simulation et 8 Mio cumulés de valeurs par serveur. Collection et clé sont limitées chacune à 256 octets et la valeur à 256 Kio en UTF-8. Les limites du moteur s’ajoutent lors de la restauration de variables.
- Le contrôle d’intégrité complet vérifie la continuité des versions, les empreintes des définitions, les dépendances, les volumes, l’ordre et les effectifs des résultats. L’empreinte détecte une modification du contenu. Elle ne prouve pas l’identité de l’auteur.

## Vérification reproductible

Compilez [ServerUpgrade](../scripts/validation/ServerUpgrade.java) avec le JDK 21 et le JAR dev.9. Dans deux JVM distinctes, créez un projet synthétique avec le JAR dev.8 puis vérifiez-le avec le JAR dev.9. Adaptez les deux chemins aux distributions disponibles.

```powershell
$old = 'target/baseline9'
$new = 'target/windows-release'
$run = New-Item -ItemType Directory ("out/migration-" + [guid]::NewGuid())
javac -encoding UTF-8 -cp "$new/OpenTheDoor.jar;$new/lib/*" -d $run scripts/validation/ServerUpgrade.java
java -cp "$run;$old/OpenTheDoor.jar;$old/lib/*" openthedoor.desktop.ServerUpgrade create "$run/fresh"
java -cp "$run;$new/OpenTheDoor.jar;$new/lib/*" openthedoor.desktop.ServerUpgrade verify "$run/fresh"
```

Le contrôle d’interruption démarre un processus dédié qui crée un projet jetable, valide une première révision et force l’écriture de pages WAL pendant l’insertion SQL d’une deuxième version. Le processus s’arrête brutalement avant le commit, avec le code attendu 87. À la réouverture, seule la première version doit être lisible. Le contrôle vérifie l’intégrité et enregistre à nouveau la deuxième version.

| Contrôle isolé sur données générées | Résultat |
| --- | --- |
| Stockage sous JDK 21 | PASS pour les 61 tests historiques et neuf nouveaux contrôles, aucun ignoré, avec `./mvnw.cmd -o -B -ntp '-Dtest=openthedoor.storage.*Test' clean package` dans une copie isolée. |
| Migration dev.8 vers dev.9 | PASS. Les définitions et les lignes des 50 tables historiques restent identiques. Les cinq nouvelles tables sont vides. Les 18 trames, deux versions de profil, neuf résultats et les préférences sont conservés. Une copie automatique, deux restaurations et trois vérifications de preuve ont réussi. |
| Échecs provoqués | PASS. Une incohérence de compteur bloque la sauvegarde, une collision de table annule la migration, une interruption avec pages WAL non validées laisse la dernière version validée intacte. |
| Quota, isolation et partage | PASS pour [les tests du stockage](../src/test/java/openthedoor/storage/ServerStoreTest.java) et [du ZIP](../src/test/java/openthedoor/storage/ServerShareTest.java). Le refus d’une ligne de résultat annule aussi le remplacement des variables. |
| Charge du stockage sous `-Xmx96m` | PASS. 128 révisions, 128 rapports, 4 096 résultats injectés et 1 024 valeurs de 8 Kio. Refus des éléments excédentaires, lecture des deux pages de rapports, intégrité et export de 75 fichiers. Mesure locale de 3 683 ms pour le ZIP. Cette mesure inclut la validation et exclut l’exécution des scénarios. |
| Coupure électrique, saturation réelle du disque, sauvegarde hostile | NOT TESTED. Acceptez uniquement des sauvegardes privées de confiance. |

Un premier passage de la suite à 70 tests a signalé un échec de décodage UTF-8 du journal du processus enfant de `RecoveryTest` sous Windows. L’échec ne s’est reproduit ni lors de la reconstruction suivante ni lors de quatre exécutions supplémentaires de `CrashProbe`. Les quatre reprises ont conservé la ligne validée et écarté la ligne non validée. La cause de l’erreur d’encodage reste inconnue.
