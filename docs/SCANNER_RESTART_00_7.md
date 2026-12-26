# Relance du scanner et migration 00.7

Windows x64, Temurin 21.0.13.1+2, fichiers synthétiques, profil et bases temporaires isolés. Le contrôle de relance concerne le **Game Analyzer** et la navigation dans les investigations. Il ne lance aucun client importé.

## Diagnostic

Le [rapport 00.6](DELIVERY_00_6.md) signalait une entrée de journal manquante après annulation, relance de l’exemple et navigation vers Investigation. Le test d’origine attendait déjà le retour au repos. Deux phénomènes différents ont été examinés.

1. Un essai avec l’ancien contrôle de fichiers a reproduit la séquence graphique. L’exemple initial était enregistré. Après annulation puis retour au repos, la relance a signalé `IllegalStateException` et l’historique est resté à 1 au lieu de 2. Le journal JavaFX protège les chemins privés et ne contient pas la cause imbriquée.
2. Sur le JAR dev.6, un essai du service `Research` sans aucune annulation a lancé la même analyse en parallèle des lectures de la liste d’investigations, de leurs liens, de l’historique et des preuves. Sur les **300 premières itérations**, 2 analyses ont échoué pendant la recherche du cache et 298 ont abouti. Les deux traces aboutissent à `WorkspaceFiles.existing` avec `Invalid project file`. Le journal comporte 299 lignes en comptant l’exemple initial. Ce défaut existe donc même sans interruption.
3. Le contrôle de l’existence puis du type d’un fichier SQLite auxiliaire pouvait observer deux états différents si la dernière connexion le supprimait. Un premier essai avec une seule lecture d’attributs a aussi rencontré `AccessDeniedException` sur `project.sqlite-shm` sous Windows. Ces campagnes exploratoires ont été arrêtées après reproduction. La pile complète du premier incident de dev.6 reste inconnue.
4. Un autre défaut concernait les demandes **pendant** l’arrêt. La méthode de démarrage quittait immédiatement si la tâche précédente était encore active. Ce cas s’exerce de façon déterministe avec une demande de remplacement dans le même tour JavaFX.

## Changements

[WorkspaceFiles](../src/openthedoor/storage/WorkspaceFiles.java) vérifie chaque auxiliaire avec une lecture de type sans suivre les liens. Seule l’absence explicite d’un auxiliaire est admise. Un accès refusé entraîne au plus quatre nouvelles vérifications, avec des attentes demandées de 1, 2, 4 et 8 ms. Un refus persistant échoue. La base principale reste obligatoire. Aucune transaction n’est rejouée et les paramètres SQLite sont inchangés.

[AnalyzerPane](../src/openthedoor/desktop/AnalyzerPane.java) retient une seule relance explicite pendant l’arrêt, y compris un dépôt de fichier accepté dans cette période. La demande démarre lorsque la tâche précédente a quitté le service et fermé ses flux. Les demandes supplémentaires sont refusées. L’accord ponctuel pour un outil externe n’est pas reconduit. La relance laisse l’éditeur d’investigation ouvert. La fermeture retire la demande en attente, interrompt le travail en cours et attend sa sortie avant de libérer l’espace. Une transaction déjà validée reste enregistrée.

## Contrôles de relance

| Essai | Résultat |
| --- | --- |
| Interruption en calcul d’empreinte et pendant la lecture | **PASS** · 8 interruptions demandées dans le rappel de progression à partir de 1 Mio, sur une archive contenant une entrée de 8 Mio et un binaire de 32 Mio. Le second passage est identifié après la lecture complète de l’empreinte. Chaque relance sur le même service et le même exécuteur a écrit exactement une entrée. |
| Accès concurrent au cache | **PASS** · Même banc sur le JAR dev.6 avec la seule classe `WorkspaceFiles` corrigée placée en premier sur le chemin des classes. 300 analyses concurrentes avec les lectures, aucune erreur et 301 lignes avec l’exemple initial. Le test intégré dev.7 répète ce scénario 8 fois par défaut. |
| Bureau JavaFX et investigations | **PASS** · 40 annulations suivies de relances dans le passage final ciblé, dont 20 dans le même tour JavaFX et 20 après retour au repos. Vérification du journal propre à chaque tour, de la continuité de l’éditeur et du nombre de résultats. Les quatre tests ciblés ont pris 13,32 s au total. |
| Isolement et fermeture | **PASS** · Changement bloqué pendant l’arrêt puis réussi après retour au repos. La fermeture avec relance en attente conserve le compte de l’autre projet. La réouverture reprend le verrou. Les fichiers de test ont pu être supprimés. |
| Contrôle des chemins | **PASS** · Base absente refusée. Répertoires et jonctions Windows refusés aux trois emplacements `-wal`, `-shm` et `-journal`. Les jonctions ont été testées séparément sur des répertoires privés synthétiques. |
| Liens symboliques Windows | **NOT TESTED** · Privilège de création absent sur ce compte. Aucun privilège ajouté. |
| Dépôt depuis l’Explorateur et sélecteur natif | **NOT TESTED** · L’essai déclenche l’action de démarrage et le bouton d’annulation dans la vraie fenêtre JavaFX. |

Pour rejouer les contrôles avec une session graphique interactive et le JDK 21, utiliser [ScannerRestartTest](../src/test/java/openthedoor/desktop/ScannerRestartTest.java). Le test JavaFX dispose de sa propre JVM. Les deux propriétés de répétition sont facultatives. La suite ordinaire utilise 8 itérations de concurrence et 4 tours graphiques. Les itérations de stress augmentent la durée, qui dépend fortement du disque.

```powershell
.\mvnw.cmd -o -B -ntp "-Dtest=ScannerRestartTest" "-Dotd.ui=true" "-Dotd.restartRounds=40" "-Dotd.scannerRaceRounds=300" test
```

Le risque d’intermittence reste à surveiller. Les compteurs de ces campagnes concernent ce poste et ces scénarios. Ils ne mesurent pas la probabilité d’échec sur d’autres supports, ni l’effet d’un antivirus ou d’une panne d’alimentation. La vérification locale des chemins ne protège pas contre un remplacement hostile entre l’examen du fichier et son ouverture.

## Contrôle distinct de migration SQLite 7 → 8

[InspectionUpgrade](../scripts/validation/InspectionUpgrade.java) a été compilé contre dev.6, puis exécuté dans deux JVM avec les JAR dev.6 et dev.7. Le premier passage crée un dossier neuf, une analyse et deux investigations, dont une corrélation avec dix trames conservées de l’exemple 00.6. Une copie indépendante a reçu un compteur erroné.

| Contrôle | Verdict |
| --- | --- |
| Schéma 7 avant et après sauvegarde | **PASS** · Une sauvegarde antérieure automatique, version 7, vérifiée cellule par cellule et par définition de table avec SHA-256, hors disposition physique des pages. |
| Projet migré | **PASS** · Les 37 tables historiques concordent, les sept nouvelles sont vides. Contrôles d’intégrité SQLite et de clés étrangères réussis. |
| Restauration et réouverture | **PASS** · Nouveau projet avec les dix trames et deux investigations. Identité distincte, projet initial inchangé, aucune seconde migration, fichier de préférences identique octet par octet. |
| Défaut de compteur | **PASS** · La copie indiquant 11 trames pour 10 enregistrées est indisponible. Le schéma reste à 7, le compteur à 11. Aucune sauvegarde invalide publiée. |

Exemple de commande depuis la racine avec deux builds distincts et les commandes Java du JDK 21. Garder les deux répertoires `lib` de ces builds.

```powershell
$old = 'target/baseline7'
$new = 'target/windows-release'
$probe = "out/inspection-upgrade-$([guid]::NewGuid())"
New-Item -ItemType Directory -Path $probe | Out-Null
javac -encoding UTF-8 -cp "$old/OpenTheDoor.jar;$old/lib/*" -d $probe scripts/validation/InspectionUpgrade.java
java -cp "$probe;$old/OpenTheDoor.jar;$old/lib/*" openthedoor.desktop.InspectionUpgrade create "$probe/fixture"
java -cp "$probe;$new/OpenTheDoor.jar;$new/lib/*" openthedoor.desktop.InspectionUpgrade verify "$probe/fixture"
```
