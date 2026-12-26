# OpenTheDoor 3.0.0-dev.2 · Guide Windows

## Premier essai en une minute

1. Si vous avez reçu un ZIP, cliquez dessus avec le bouton droit, choisissez **Extraire tout**, puis ouvrez le dossier **OpenTheDoor**. Gardez les dossiers `app` et `runtime` à côté du programme.
2. Double-cliquez sur **OpenTheDoor.exe**. Java est fourni. Le démarrage n’ouvre aucun port.
3. En bas à gauche, cliquez sur **Français**. La langue et le thème sont mémorisés dans votre profil Windows, sous `.openthedoor/desktop.properties`.
4. Cliquez sur **Essayer un exemple**. L’application fabrique et analyse une petite archive de test. Vous devez voir trois URL et trois domaines, sans contacter ces adresses.
5. Tapez `wss://` dans le champ de recherche. Une seule ligne reste visible. Cliquez sur la ligne puis sur **Copier l’adresse**. Le chemin de droite indique où l’adresse a été trouvée.

## Analyser un fichier autorisé

Déposez un fichier sur l’accueil ou cliquez sur **Choisir une archive**. Les formats APK, XAPK, APKS, APKM, AAB, ZIP et JAR sont lus comme des archives ZIP classiques. Le programme ne lance aucun fichier du client. L’analyse peut être annulée. Chaque analyse réussie ajoute un rapport au projet. Vérifiez le message « Analyse enregistrée » dans Activité. Si le stockage échoue, exportez la vue actuelle avant de fermer.

Cliquez sur un titre pour trier la table. Le programme repère des chaînes de caractères. Une adresse peut venir d’une documentation ou d’un service inutilisé. Elle ne prouve aucune connexion. L’empreinte SHA-256 permet de comparer deux fichiers.

**Exporter en Markdown** crée un résumé en anglais, lisible avec le Bloc-notes. Choisissez un fichier .md distinct. L’export concerne l’analyse entière, même si vous avez filtré la table. Il affiche au plus 40 URL, 25 domaines et 30 chemins et signale les omissions. Les identifiants placés avant le domaine et les paramètres des URL sont supprimés. Des noms, chemins et adresses peuvent encore être sensibles. Relisez le rapport avant partage.

Les archives chiffrées, fractionnées ou ZIP64 ne sont pas prises en charge. Limites par défaut de 1 Gio pour le fichier, 512 Mio par entrée, 1 Gio décompressé au total, deux niveaux imbriqués sous la racine et 20 000 entrées. Au plafond de 20 000 résultats, une mention indique que la liste est partielle. Pour une erreur de lecture, vérifiez le format et les droits d’accès.

## Retrouver son travail

Un premier projet est créé au démarrage. Cliquez sur **Projets** puis **Nouveau projet** ou **Modifier**. Donnez-lui un nom et ajoutez vos notes et hypothèses. Le dernier projet utilisé se rouvre automatiquement. Pour en changer, arrêtez l’écoute, attendez la fin des traitements, sélectionnez un nom et cliquez sur **Ouvrir**.

- **Dupliquer les réglages** crée un projet vide avec la même configuration d’écoute et la même limite. **Archiver** conserve les données. Sélectionnez un projet archivé puis **Réactiver** pour le rouvrir. Une suppression confirmée est définitive.
- **Fichiers et rapports** conserve les chemins et empreintes des fichiers analysés. Après un déplacement, sélectionnez le fichier puis **Retrouver…**. Le nouveau fichier doit avoir la même empreinte. Les originaux ne sont ni copiés ni supprimés. L’exemple intégré ne laisse aucun fichier client.
- **Adresses** réunit les découvertes. Cherchez une adresse, un fichier ou une annotation. Ouvrez **Détails et notes**, corrigez la catégorie et enregistrez. Une nouvelle analyse ajoute ses sources et garde vos annotations.

## Vérifier une connexion locale

1. Dans **Diagnostic**, laissez le port 8080 puis cliquez sur **Tester le port**. Si le port est occupé, essayez 8081. Le résultat vaut au moment du test.
2. Dans **Écoute locale**, choisissez **HTTP/1.1** et le même port. Gardez le dossier de réponses fourni. Si vous changez de dossier, choisissez uniquement un dossier réservé aux fichiers publics de test.
3. Cliquez sur **Démarrer l’écoute**. Dans votre navigateur, ouvrez [la réponse de test](http://127.0.0.1:8080/default.json). Adaptez le numéro si vous avez changé le port. Le navigateur doit afficher du texte contenant « request received by OpenTheDoor ».
4. Essayez un fichier absent. La réponse attendue est 404. Vérifiez les compteurs puis cliquez sur **Arrêter l’écoute**. Le navigateur peut aussi demander sa propre icône.

Seuls les clients de ce PC peuvent se connecter à cette écoute. TCP reçoit des fragments sans répondre. HTTP reste en clair, même sur le port 443. Aucun HTTPS, WSS ou déchiffrement n’est fourni. Le volume HTTP compte les corps des requêtes et réponses. Si le nombre de journaux incomplets augmente, ralentissez le client puis recommencez.

ADB et Npcap sont facultatifs. Leur présence indique uniquement la détection de fichiers locaux. Aucune capture passive, connexion à un émulateur ou modification Windows ne se produit.

## Lire une capture

Chaque écoute JavaFX crée une session. Par défaut, le projet conserve les métadonnées et les tailles. Pour un essai autorisé uniquement, cochez **Garder les octets bruts** avant le démarrage. Cette option se désactive à l’arrêt. HTTP conserve alors les corps. Un fragment TCP peut correspondre à une partie de message ou à plusieurs messages.

En cas d’alerte, ralentissez le client de test. Arrêtez l’écoute, attendez que le compteur **En attente** tombe à zéro puis vérifiez les nombres **Incomplets** et **Rejetés**. Une session interrompue peut avoir perdu des événements en mémoire dont le nombre est inconnu. Si le disque est plein, libérez de la place avant de relancer une nouvelle session.

Ouvrez **Sessions** pour rechercher, trier ou renommer une session et lire ses événements par pages. Pour comparer, sélectionnez une première ligne, cliquez sur **Comparer**, puis répétez avec une autre ligne. **Exporter ZIP** produit les statistiques et un tableau des événements. Les données brutes nécessitent une sélection supplémentaire. Elles peuvent contenir des secrets.

## Sauvegarder et partager

Dans **Projets → Stockage et transferts**, **Changer de dossier** ouvre un autre espace et laisse le précédent sur place. Par défaut, les données se trouvent sous `%USERPROFILE%\.openthedoor\workspace`. Gardez-les sur un disque local, hors du dossier de l’application. **Vérifier l’intégrité** contrôle la base. **Récupérer de l’espace** compacte les données restantes après une suppression. Le quota initial est de 4 Gio par projet. Gardez une marge pour le journal de la base et les sauvegardes. Aucun effacement automatique.

- **Exporter le projet** crée une sauvegarde privée non chiffrée, captures comprises. **Importer un projet** restaure une copie indépendante. Utilisez uniquement des sauvegardes fiables. Les archives clientes restent séparées.
- **Exporter les réglages** et **Importer les réglages** transfèrent le mode, le port et la limite dans un projet neuf. Choisissez toujours un nouveau nom de fichier.
- **Exporter pour Codex** crée un ZIP local de sept fichiers. Il remplace les adresses par des alias et écarte les notes libres, les noms, les chemins, les fichiers clients et les captures brutes. Vérifiez les statistiques avant tout partage. Aucun fichier n’est envoyé automatiquement.

## Reprendre l’ancien environnement

L’**Éditeur classique** ouvre une fenêtre séparée en anglais. Elle conserve le proxy TCP, les réglages avancés et les rapports historiques. Pour reprendre un profil, conservez une sauvegarde et placez une copie de `config.properties` dans le dossier de lancement avec vos dossiers de test. Relisez les réglages avant de démarrer. Les anciens profils peuvent ouvrir l’accès à d’autres appareils ou enregistrer des données privées. Les boutons d’analyse et de démarrage de l’éditeur classique enregistrent les champs du formulaire.

Dans **Stockage et transferts**, **Reprendre le mode et le port** lit un ancien profil local. L’interface JavaFX garde l’écoute sur ce PC et laisse l’enregistrement brut désactivé. Pour mettre à jour le programme, extrayez la nouvelle version dans un autre dossier. Gardez vos fichiers, rapports et configurations séparément. Cette version de développement n’est pas signée.
