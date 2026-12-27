# OpenTheDoor · Parcours guidé facultatif

Depuis la version 3.0.0-dev.9.3, [Mes messages](SIMPLE_WORKSPACE.md) ouvre directement la liste, la lecture et la console. **Analyser et observer** automatise la préparation. Les étapes ci-dessous restent accessibles via **Parcours guidé**.

Le bouton du haut ouvre le projet courant. Le second permet de changer de mode. Les rubriques à gauche conservent leur place. Le journal en bas peut être ouvert ou réduit. Faites glisser sa bordure pour ajuster sa hauteur.

| Étape | Question | Action et résultat vérifiable |
| --- | --- | --- |
| 1 · Importer | Quel client étudier ? | Déposez un fichier local ou choisissez-le. Un dossier mène à une sélection limitée au premier niveau. L’aperçu indique les informations reconnues avant lecture complète. |
| 2 · Analyser | Que lit le logiciel ? | **Analyser mon jeu** lance la lecture locale. Le compteur suit les octets traités, y compris les lectures successives. **Annuler** attend la libération du fichier. |
| 3 · Résultats | Que sait-on déjà ? | Comparez le format, la plateforme, le moteur, le processeur, les adresses et la couverture. Les indices ne prouvent aucun échange. Les fichiers remarquables et l’empreinte sont repliés. **Voir les preuves** retrouve la source. |
| 4 · Préparer | Comment voir les échanges ? | **Observer ce client** déclenche une proposition motivée. Relisez le périmètre et vérifiez votre autorisation. **Démarrer l’observation** lance la méthode prête. Autres cas dans le [guide des recommandations](INVESTIGATION_PLANNER.md). |
| 5 · Observer | Le jeu a-t-il envoyé quelque chose ? | Lancez le jeu après confirmation. Les compteurs, le dernier échange et les événements enregistrés se mettent à jour. L’état d’écriture tient compte des deux sens. **Faire un diagnostic** ne génère aucun trafic de test. |
| 6 · Examiner | Qu’a-t-on effectivement enregistré ? | Un clic sur la ligne ou Entrée ouvre directement l’événement dans l’inspecteur détaillé. L’affichage des octets est séparé de l’autorisation d’enregistrer. Revenez au direct pour arrêter. |
| 7 · Aller plus loin | Comment tester une interprétation ? | Comparez les messages dans le laboratoire puis préparez une simulation. Dans la démonstration, décodez Nova, revenez au guide et créez un brouillon à partir du profil. Démarrer un serveur reste une décision distincte. |

## Quatre situations fréquentes

- **Client Windows avec une adresse locale configurée.** Seul le trafic destiné au port choisi arrive. Si le port est occupé, l’erreur est affichée. Un test local indépendant choisit un port libre pour votre propre client.
- **Serveur distant.** Le guide propose un filtre et une connexion si l’environnement le permet. Pour un nom de domaine, le filtre peut couvrir d’autres services sur ce port. Si le périmètre est trop large, utilisez un enregistrement autorisé plus précis.
- **Client Android.** Dans Préparer, choisissez l’appareil, vérifiez l’application puis suivez le bouton proposé. Le [direct Android](ANDROID_LIVE_CAPTURE.md) passe par une liaison locale testée avant le démarrage. L’installation et les autorisations sont distinctes. Les alternatives restent repliées.
- **Fichier sans indice exploitable.** Vérifiez les configurations disponibles dans les preuves ou apportez un PCAP. Ne concluez pas à l’absence de réseau.

## Retrouver son travail

Revenez par les étapes numérotées. La dernière investigation guidée est mémorisée par projet. Reprenez-la depuis la vue d’ensemble. Les analyses précédentes restent dans l’historique expert et les enregistrements dans Sessions ou Inspecteur. Une reprise après fermeture retrouve la source enregistrée, sans relancer le réseau. L’inspecteur propose les échanges disponibles, avec le contenu de nouveau masqué.

[Démarrage rapide](QUICK_START_FR.md) · [Stockage du parcours](GUIDED_INVESTIGATION.md) · [Recette](USABILITY_TESTS.md)
