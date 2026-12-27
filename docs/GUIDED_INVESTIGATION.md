# Reprendre une investigation guidée

## Choisir le client

Choisissez le fichier principal du jeu, par exemple un EXE ou un APK. Le logiciel le laisse à son emplacement. Si vous déposez un dossier, la sélection peut proposer jusqu’à 12 fichiers parmi les 2 048 premières entrées du répertoire. Cette liste se base sur les noms. Le logiciel ne parcourt pas les sous-dossiers. Si votre jeu est absent, sélectionnez directement son fichier. Les dossiers complets et les bibliothèques situées à côté du fichier ne sont pas analysés ensemble.

L’aperçu identifie un format possible à partir de 64 Kio au maximum au début du fichier. Pour les archives ZIP classiques, il consulte aussi la fin du fichier et un répertoire central de 4 Mio au maximum, sans décompresser les membres. Par exemple, la présence du manifeste Android à la racine permet de proposer APK même si le fichier porte une autre extension. L’aperçu peut rester générique ou être contredit par l’analyse. Les fichiers vides, les chemins UNC, les liens détectés et les fichiers au-delà de la limite par défaut de 1 Gio sont refusés à cette étape.

## Comprendre l’intégrité et les découvertes

L’empreinte SHA-256 est calculée lors de l’analyse. Pour une première lecture, le logiciel compare cette empreinte à celle calculée pendant le parcours du fichier. Quand un résultat est déjà disponible pour le même contenu et les mêmes réglages, il vérifie l’empreinte du fichier avant de réutiliser les données en cache. Un nouvel essai produit une nouvelle entrée datée. Ces contrôles ne garantissent ni l’authenticité d’une signature APK ou Windows, ni l’innocuité du jeu. Le logiciel n’exécute aucun fichier importé.

La synthèse reprend les observations de cette analyse. Si le nom déclaré manque, elle conserve le nom du fichier. Les architectures peuvent concerner différentes bibliothèques du paquet. Un moteur ou un environnement d’exécution détecté reste un indice. Une adresse peut désigner une publicité, une mise à jour ou une documentation. Sa présence ne prouve aucune communication.

La couverture compte les éléments inventoriés, y compris le fichier principal. Elle distingue les éléments entièrement traités par les lecteurs disponibles, partiels, ignorés, non pris en charge ou invalides. Ces nombres ne mesurent pas la proportion d’octets compris. Le signal de limite de traitement est distinct de ces catégories. Voir [l’analyse hors ligne](ANALYZER_ARCHITECTURE.md) et [les formats pris en charge](SUPPORTED_FORMATS.md).

## Fermer puis reprendre le projet

Le projet garde l’étape, le fichier sélectionné, l’analyse choisie, le mode de démonstration, la méthode et la référence d’une session locale V2 ou d’une capture. Les 24 derniers essais enregistrés sont conservés avec leur date, leur résultat et leurs références d’origine. Ce rattachement indique ce que vous avez choisi d’étudier. Il ne prouve pas qu’un paquet provient du jeu.

La reprise ne démarre aucune écoute et ne relit pas le contenu du client. L’analyse enregistrée reste consultable après déplacement ou suppression du fichier. Pour une nouvelle analyse, sélectionnez un fichier disponible. Si vous avez réassocié un fichier dont l’empreinte correspond, le parcours reprend ce chemin. Si vous supprimez la capture ou la session choisie, la reprise retire cette sélection et revient au plus tard à la préparation de l’observation. Les essais passés restent historiques. Une entrée de reprise illisible ramène à la première étape et laisse les analyses intactes.

## Stockage et confidentialité

Le schéma SQLite reste en version 10. Une seule ligne privée de type GUIDE, version v1, dans research_history conserve la progression. Chaque remplacement passe par une transaction du projet soumise au quota. Le chemin en attente est limité à 8 192 caractères. Après analyse, la référence mène au chemin déjà conservé dans les artefacts du projet. Les codes de méthode, d’action et de résultat sont limités à 64 caractères. La lecture du document est limitée à 64 Kio. Aucune charge utile ni copie du client n’y est stockée.

Cette ligne est exclue du journal des hypothèses et des exports de partage. Une duplication de réglages repart à zéro. Une sauvegarde SQLite privée contient la progression et les chemins en clair. Conservez-la sur un support protégé. Voir [le stockage des projets](STORAGE_ARCHITECTURE.md).

## Vérification

[GuidedInvestigationTest](../src/test/java/openthedoor/storage/GuidedInvestigationTest.java) utilise uniquement des fichiers synthétiques temporaires, une capture de démonstration et un client TCP sur la boucle locale. Il couvre les extensions trompeuses, le choix dans un dossier, le cache, la reprise après réouverture, les références supprimées, l’isolation des projets, la confidentialité des exports, la restauration privée, les données de reprise endommagées et le retour d’octets binaires à l’identique. Ces contrôles ne mesurent pas la couverture de jeux commerciaux ni la capture native sur une interface physique.
