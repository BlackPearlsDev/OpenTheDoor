# Migration réseau du schéma 5 au schéma 6

## À l’ouverture d’un espace dev.4

Fermez la version précédente et gardez assez d’espace disque pour une copie autonome de chaque projet et les fichiers temporaires SQLite. À l’ouverture, [ProjectStore](../src/openthedoor/storage/ProjectStore.java) obtient le verrou de l’espace et traite aussi les projets archivés. Pour chaque base à migrer, [Database](../src/openthedoor/storage/Database.java) demande une copie vérifiée par `VACUUM INTO`. La sauvegarde apparaît dans `backups/<id>-before-v6-<uuid>.sqlite` après validation. Si cette étape échoue, le projet reste indisponible et la migration ne démarre pas.

La transaction ajoute six tables dans [NetworkData](../src/openthedoor/storage/NetworkData.java). Les paramètres, les références aux sessions, les détails des connexions et des événements, les liens d’investigation et les diagnostics restent séparés des anciens BLOB. Une session historique reste consultable dans l’explorateur de sessions. Ses anciens octets ne suffisent pas à reconstituer des détails réseau jamais enregistrés.

Les sauvegardes peuvent contenir des données privées en clair. Conservez-les dans un emplacement protégé. Une [restauration](../src/openthedoor/storage/ProjectExchange.java) travaille sur une copie, vérifie le schéma obtenu, attribue un nouvel identifiant et réaffecte les sessions au nouveau projet. Le fichier `desktop.properties` appartient au profil et reste distinct de la sauvegarde d’un projet.

## Résultats du 26 décembre 2026

Le [programme de contrôle](../scripts/validation/NetworkUpgrade.java) a été compilé contre dev.4. Deux JVM Temurin 21.0.13.1+2 sous Windows ont exécuté successivement dev.4 et dev.5 dans un profil neuf. Les lectures réseau ont été simulées directement avec `SessionLogger`, sans serveur, socket, client importé ni configuration personnelle.

| Vérification | Résultat observé |
| --- | --- |
| Création en dev.4 | PASS · Schéma 5, un projet actif, un archivé, 23 observations et 6 adresses provenant de l’exemple intégré. |
| Migration en dev.5 | PASS · Les deux projets sont accessibles au schéma 6. Les six nouvelles tables sont vides et la colonne `event_details.alternatives` est présente. |
| Données historiques | PASS · Comparaison des empreintes logiques des 20 tables initiales, contrôle de l’identité, des préférences du projet, du quota, des notes et de l’état archivé. |
| Sessions | PASS · Deux sessions terminées, une connexion chacune, quatre événements par session. Les quatre BLOB de 1, 257, 4 097 et 131 103 octets correspondent exactement aux données générées, soit 135 458 octets. Les quatre autres contenus restent à `NULL` conformément au choix de confidentialité. |
| Investigation | PASS · Relecture de l’analyse et du rapport, de l’annotation d’une adresse, du statut et de la note d’une investigation épinglée, de ses liens vers une observation et la session renommée. |
| Profil | PASS · Langue française, thème clair, espace et projet actif relus via `Preferences`. Le fichier est identique octet par octet. |
| Sauvegarde et restauration | PASS · Deux copies automatiques et une sauvegarde manuelle au schéma 5, vérifiées puis restaurées dans trois projets distincts au schéma 6. Aucune modification des trois fichiers sources. Vérifications SQLite de l’intégrité et des clés étrangères. |
| Nouvelle ouverture | PASS · Cinq projets disponibles et toujours deux sauvegardes automatiques. |
| Échec de la sauvegarde | PASS · Dans un espace distinct, un compteur de session a été rendu incohérent sur une copie jetable. Le projet est indisponible, aucune sauvegarde n’est publiée et la base reste au schéma 5 sans table de paramètres réseau. |

Les empreintes SHA-256 portent sur les valeurs des lignes triées, avec une longueur par champ et une représentation distincte de `NULL`. Les champs d’identité qui changent à la restauration sont contrôlés séparément. Les données binaires font également l’objet d’une comparaison directe. Ce contrôle ne dépend pas de la disposition physique des pages SQLite.

Le journal local est `out/dev5-migration/results-current.txt`. Les JAR utilisés pour ce contrôle isolé ont les empreintes suivantes. Une compilation ultérieure peut produire une empreinte différente.

| Version | SHA-256 du JAR contrôlé |
| --- | --- |
| 3.0.0-dev.4 | `3EDD1F4A67ABBE907B02749737A5458A591A98FD0F3D3C078654F047505F0698` |
| 3.0.0-dev.5 | `599606DC4934BB6183C6128B36215BAC9B84A3179F9D0FC10F9EF6E3A65C3522` |

**NOT TESTED dans cet essai** · Panne matérielle, coupure pendant la migration, disque saturé, bases réelles, présentation graphique des données et montée en charge. Ces vérifications sur deux projets synthétiques ne mesurent pas la durée d’une migration volumineuse.

## Rejouer le contrôle sous Windows

Depuis la racine du dépôt avec un JDK 21, indiquez deux répertoires de compilation distincts contenant chacun `OpenTheDoor.jar` et `lib`. La première version correspond au commit `c4fc3fa`. Le script refuse de créer le profil dans un dossier existant et vérifie la version à chaque démarrage.

```powershell
$dev4 = (Resolve-Path 'out/dev5-migration/dev4').Path
$dev5 = (Resolve-Path 'out/dev5-migration/current/target/migrate5').Path
$run = (New-Item -ItemType Directory -Path "out/migration-$(New-Guid)").FullName
$oldHome = $env:OPENTHEDOOR_HOME
try {
    $env:OPENTHEDOOR_HOME = Join-Path $run 'profile'
    $classes = Join-Path $run 'control'
    $main = 'openthedoor.desktop.NetworkUpgrade'
    & "$env:JAVA_HOME/bin/javac.exe" -encoding UTF-8 -cp "$dev4/OpenTheDoor.jar;$dev4/lib/*" -d $classes scripts/validation/NetworkUpgrade.java
    if ($LASTEXITCODE) { throw 'Échec de compilation' }
    & "$env:JAVA_HOME/bin/java.exe" -cp "$classes;$dev4/OpenTheDoor.jar;$dev4/lib/*" $main create
    if ($LASTEXITCODE) { throw 'Échec de création en dev.4' }
    & "$env:JAVA_HOME/bin/java.exe" -cp "$classes;$dev5/OpenTheDoor.jar;$dev5/lib/*" $main upgrade
    if ($LASTEXITCODE) { throw 'Échec de migration en dev.5' }
} finally {
    $env:OPENTHEDOOR_HOME = $oldHome
}
```
