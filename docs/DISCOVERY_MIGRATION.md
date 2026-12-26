# Migration de dev.5 vers dev.6

## Préparer l’ouverture

Fermez l’ancienne version avant d’ouvrir l’espace. Prévoyez la place pour les copies des projets et les fichiers temporaires de SQLite. Les sauvegardes peuvent contenir en clair des adresses, des observations et des données binaires privées. Conservez-les dans un emplacement protégé.

[ProjectStore](../src/openthedoor/storage/ProjectStore.java) traite chaque projet, archives comprises. Avant de passer du schéma 6 au schéma 7, [Database](../src/openthedoor/storage/Database.java) demande une copie autonome par `VACUUM INTO`. La copie est contrôlée avant publication dans `backups/<id>-before-v7-<uuid>.sqlite`. Si le contrôle échoue, le projet reste indisponible et la migration ne démarre pas.

La transaction ajoute les tables et les index de [DiscoverySchema](../src/openthedoor/storage/DiscoverySchema.java). Les anciennes sessions des écouteurs restent consultables comme telles. Aucune trame réseau n’est créée à partir de ces événements. Une [restauration](../src/openthedoor/storage/ProjectExchange.java) travaille sur une copie de la sauvegarde, migre cette copie et affecte un nouvel identifiant au projet et à ses références de sessions. Les préférences du bureau demeurent séparées.

## Nouvelle exécution avec le JAR de livraison

**PASS** pour la répétition avec `target/windows-release/OpenTheDoor.jar` d’empreinte `0BF266017518830CEAFF3FD75F9E36C786B4AB3CA31EF6ACB459852F1F821330`. Journal `out/dev6-migration/check-01a2b448-7094-7681-a4dc-1c85575e92e6/results.txt`. Les mêmes assertions réussissent pour les sauvegardes, refus, restaurations, réouvertures, compteurs et contenus. Pour reproduire cette répétition, substituer `target/windows-release` à `target/engine6` dans la commande ci-dessous.

## Contrôle du 26 décembre 2026

Le [programme de contrôle](../scripts/validation/DiscoveryUpgrade.java) a été compilé contre dev.5 et exécuté dans deux JVM Windows distinctes avec le JDK 21.0.13.1+2. Les données viennent de l’exemple intégré et de deux sessions produites par `SessionLogger` et `NetworkData`. Les écouteurs ne sont jamais démarrés. Le contrôle n’ouvre aucun port et n’utilise aucun profil personnel.

| Vérification | Résultat observé |
| --- | --- |
| Création en dev.5 | PASS · Schéma 6, un projet actif, un archivé, 23 observations et six adresses. |
| Migration des deux projets | PASS · Identité d’origine et 26 tables historiques préservées. Les 11 nouvelles tables du schéma 7 sont vides. |
| Écouteurs | PASS · Deux configurations locales, TCP et UDP, deux sessions, deux pairs, deux contrôles synthétiques et huit événements avec leurs détails. Aucun redémarrage automatique. |
| Confidentialité | PASS · Les quatre contenus TCP de 1, 257, 4 097 et 32 003 octets correspondent exactement aux données générées, soit 36 358 octets. Les quatre contenus UDP restent à `NULL` selon le choix d’enregistrement de cette session. |
| Analyse et investigation | PASS · Rapport, annotation, notes, hypothèse, investigation épinglée et liens vers l’observation statique, les deux sessions et les deux événements sélectionnés. |
| Profil | PASS · Langue, thème, espace et dernier projet relus. Fichier de préférences inchangé octet par octet. |
| Sauvegardes | PASS · Deux copies automatiques et une manuelle au schéma 6 contrôlées puis restaurées dans trois projets distincts au schéma 7. Les fichiers sources restent identiques. |
| Réouverture | PASS · Cinq projets disponibles. Les deux seules sauvegardes automatiques sont celles de la première ouverture. |
| Refus avant migration | PASS · Trois copies jetables physiquement valides ont chacune une incohérence logique différente. Un compteur erroné, un détail d’événement absent ou un détail de pair absent rendent le projet indisponible. Aucune sauvegarde publiée, aucune table de découverte ajoutée et source inchangée au schéma 6 dans les trois cas. |

Les contrôles combinent `PRAGMA integrity_check`, la vérification des clés étrangères, les lectures par les services du projet et une empreinte SHA-256 par table historique. Chaque empreinte inclut la définition SQL et les valeurs des lignes triées, avec une longueur par champ et une représentation distincte de `NULL`. Les champs d’identité modifiés par la restauration sont contrôlés séparément. La disposition des pages SQLite n’intervient pas.

Le journal local est `out/dev6-migration/check-01a2b439-280e-754e-8b1e-9beed85391a9/results.txt`. Ces empreintes identifient les compilations contrôlées pendant cet essai.

| JAR | SHA-256 |
| --- | --- |
| `target/baseline6/OpenTheDoor.jar` · 3.0.0-dev.5 | `345636004025696B187C59EC132D272783FE77B60FB75B2720BBDA1E40C48D65` |
| `target/engine6/OpenTheDoor.jar` · 3.0.0-dev.6 | `1D5C6443A69CA190C605EBC2F97B481926FE4CC1BB724F744DB39C51BCEB4FDC` |

**NOT TESTED dans cet essai** · Panne matérielle, coupure pendant la migration, disque saturé, temps de migration d’une grande base, données personnelles et interface graphique. Les observations réseau simulées valident le stockage et la relecture.

## Rejouer le contrôle sous Windows

Depuis la racine avec un JDK 21, indiquez deux répertoires distincts contenant chacun `OpenTheDoor.jar` et `lib`. Le programme vérifie la version à chaque démarrage et crée un profil neuf sous `out/dev6-migration`.

```powershell
$dev5 = (Resolve-Path 'target/baseline6').Path
$dev6 = (Resolve-Path 'target/engine6').Path
$base = [IO.Directory]::CreateDirectory((Join-Path $PWD 'out/dev6-migration')).FullName
$run = (New-Item -ItemType Directory -Path (Join-Path $base "check-$(New-Guid)")).FullName
$oldHome = $env:OPENTHEDOOR_HOME
try {
    $env:OPENTHEDOOR_HOME = Join-Path $run 'profile'
    $classes = Join-Path $run 'control'
    $main = 'openthedoor.desktop.DiscoveryUpgrade'
    & "$env:JAVA_HOME/bin/javac.exe" -encoding UTF-8 -cp "$dev5/OpenTheDoor.jar;$dev5/lib/*" -d $classes scripts/validation/DiscoveryUpgrade.java
    if ($LASTEXITCODE) { throw 'Échec de compilation' }
    & "$env:JAVA_HOME/bin/java.exe" -cp "$classes;$dev5/OpenTheDoor.jar;$dev5/lib/*" $main create | Tee-Object -FilePath "$run/results.txt"
    if ($LASTEXITCODE) { throw 'Échec de création en dev.5' }
    & "$env:JAVA_HOME/bin/java.exe" -cp "$classes;$dev6/OpenTheDoor.jar;$dev6/lib/*" $main upgrade | Tee-Object -FilePath "$run/results.txt" -Append
    if ($LASTEXITCODE) { throw 'Échec de migration en dev.6' }
} finally {
    $env:OPENTHEDOOR_HOME = $oldHome
}
```
