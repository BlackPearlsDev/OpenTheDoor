# Projets du laboratoire · Passage au schéma 9

## Avant l’ouverture

La version 3.0.0-dev.8 met à jour les projets existants de son espace. Prévoyez la place d’une copie privée complète par projet, les fichiers temporaires et le journal SQLite. Arrêtez les anciennes instances. Pour un retour à dev.7, conservez l’ancienne distribution ainsi que la copie antérieure. Le format 9 ne s’ouvre pas dans dev.7.

[ProjectStore](../src/openthedoor/storage/ProjectStore.java) obtient d’abord le verrou exclusif de l’espace. Avant une migration sur place, [Database](../src/openthedoor/storage/Database.java) fait produire une copie autonome par `VACUUM INTO`, vérifie l’intégrité, les clés étrangères et les compteurs disponibles et publie le fichier dans `backups`. Son nom comprend `before-v9`. Si le contrôle échoue, le projet demeure indisponible et conserve sa version. Les migrations suivantes sont transactionnelles. L’import d’une sauvegarde travaille sur une copie de préparation et conserve l’original. Son nouvel UUID remplace l’ancien dans les associations au projet.

## Données privées

Les six tables [du laboratoire](../src/openthedoor/storage/LabSchema.java) s’ajoutent aux 44 tables métier antérieures. L’identité du projet est portée par sa base SQLite. Toutes les structures, notes, exemples et valeurs décodées se trouvent en clair dans le projet et dans ses sauvegardes. Protégez ces fichiers. Pour un partage filtré, préférez l’[export Codex V7](CODEX_V7.md).

| Table | Fonction |
| --- | --- |
| lab_profiles | UUID local et état d’archivage. L’archivage détache les associations sans modifier les versions. |
| lab_versions | Définition déclarative complète et date par version. Le dernier numéro connu est exigé pour enregistrer une révision, même en cas d’édition simultanée. |
| lab_samples | Une plage d’origine et son empreinte ou une fixture synthétique et son empreinte. Les métadonnées indiquent groupe, série, sens, état d’intégrité et heure disponible. |
| lab_reports | Version de profil, moteur, horodatage, corpus, hypothèse, auteur, décision, limites et comparaison éventuelle. |
| lab_outcomes | Ordre et compteurs de chaque échantillon, preuve si disponible, diagnostic borné, résultats comparés sur le même échantillon. |
| lab_bindings | Association explicite d’une cible à une version précise. Un enregistrement ultérieur ne fait pas évoluer cette association. |

Les écritures passent par la même file équitable et les mêmes contrôles de quota que les autres opérations du projet. Une erreur de validation, de liaison ou de quota annule la transaction entière, y compris lors de l’import d’un profil avec exemples. Aucune modification du réglage `synchronous=FULL`. Aucun corpus n’est purgé automatiquement.

Retirer un échantillon inutilisé le supprime du laboratoire. Un échantillon déjà employé est conservé hors sélection pour permettre le rejeu de l’historique. Supprimer le profil retire versions, corpus, rapports et associations correspondants. Cette action préserve les captures, les annotations et les enquêtes antérieures. Les anciennes copies privées peuvent subsister et la suppression ne garantit aucun effacement physique.

L’intégrité complète vérifie les définitions, la continuité des versions, les preuves des fixtures, la cohérence des références, des effectifs et des clés. Les fichiers externes ne sont pas ouverts pendant cette vérification. La relecture d’une plage utilise [InspectionBook](../src/openthedoor/storage/InspectionBook.java) et son empreinte. Les rapports antérieurs survivent à la disparition d’une source. Son absence interdit de reproduire les octets. Un rejeu produit un nouveau résultat avec le moteur actuel. Les résumés précédents restent disponibles. La vérification locale ne protège pas contre un acteur capable de modifier à la fois les données et les empreintes.

## Plafonds

- 128 profils, 1 024 associations et 8 Mio cumulés de dernières définitions par projet. Chaque profil admet au plus 256 versions, 1 Mio par définition et 8 Mio d’historique de définitions.
- 256 échantillons par profil, témoins retirés inclus. Une plage ou une fixture mesure au plus 1 Mio. Leur somme est limitée à 16 Mio par profil.
- 256 échantillons par rapport. Le diagnostic privé compte au plus 65 536 unités UTF-16 par échantillon et le texte de comparaison au plus 1 048 576. Les textes d’un rapport sont limités à 6 Mio en UTF-8. Les plafonds du moteur s’appliquent en amont et une réduction d’aperçu est signalée.
- [LabStore](../src/openthedoor/storage/LabStore.java) rend au plus 100 rapports et 8 Mio de texte par page dans l’ordre inverse des enregistrements. Le curseur des pages précédentes exclut le dernier identifiant reçu.

## Vérification reproductible

Le programme [LabUpgrade](../scripts/validation/LabUpgrade.java) est compilé avec le JAR dev.7. Exécuter `create` avec ce JAR et un emplacement inexistant, puis `verify` avec le JAR dev.8 dans deux JVM distinctes. Les bibliothèques de chaque version doivent accompagner son JAR.

```powershell
$old = 'target/baseline8'
$new = 'target/windows-release'
$run = New-Item -ItemType Directory ("out/migration-" + [guid]::NewGuid())
javac -encoding UTF-8 -cp "$old/OpenTheDoor.jar;$old/lib/*" -d $run scripts/validation/LabUpgrade.java
java -cp "$run;$old/OpenTheDoor.jar;$old/lib/*" openthedoor.desktop.LabUpgrade create "$run/fresh"
java -cp "$run;$new/OpenTheDoor.jar;$new/lib/*" openthedoor.desktop.LabUpgrade verify "$run/fresh"
```

| Contrôle | Résultat observé |
| --- | --- |
| Compilation isolée de la couche de stockage sous JDK 21 | PASS pour les 53 tests historiques et les huit nouveaux contrôles [de stockage](../src/test/java/openthedoor/storage/LabStoreTest.java) et [de partage](../src/test/java/openthedoor/storage/LabShareTest.java). Aucun test ignoré. |
| Reprise dev.7 → dev.8 | PASS pour 44 définitions et contenus historiques comparés indépendamment, 18 trames conservées, six nouvelles tables vides, une copie automatique, deux restaurations et trois vérifications d’empreinte d’annotation. Les préférences sont identiques. |
| Échecs provoqués | PASS pour le refus de la copie incohérente, l’absence du dossier de sauvegarde et l’annulation de la migration après collision de nom. Le schéma reste à 8. |
| Quota et confidentialité | PASS pour l’import annulé, la restauration avec cible de projet remappée, le rejet des références étrangères et des preuves altérées, les suppressions, le rejeu et les marqueurs privés absents du ZIP. |
| Charge de stockage isolée | PASS avec `-Xmx96m`, 256 fixtures synthétiques de 65 536 octets, dix rapports de contrôle et 2 560 résultats injectés. Relecture en deux pages, export V7, contrôle d’intégrité et indépendance des annotations après suppression du profil. Cet essai ne mesure pas le décodage. Journal local `out/dev8-storage/check-separation/check.log`. |
| Panne électrique, saturation réelle du disque système, restauration depuis une base privée hostile | NOT TESTED. Accepter uniquement des sauvegardes de confiance. |

Une première vérification de développement recompilait seulement deux classes. Elle a signalé un mauvais suffixe de copie parce que le numéro de schéma est une constante intégrée à la compilation. Le contrôle final reconstruit toutes les classes concernées et exige bien le suffixe `before-v9`. Les résultats de la distribution figurent dans le [rapport 00.8](DELIVERY_00_8.md).
