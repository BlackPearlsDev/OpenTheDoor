# OpenTheDoor 3.0.0-dev.1 · Guide Windows

## Premier essai en une minute

1. Si vous avez reçu un ZIP, cliquez dessus avec le bouton droit, choisissez **Extraire tout**, puis ouvrez le dossier **OpenTheDoor**. Gardez les dossiers `app` et `runtime` à côté du programme.
2. Double-cliquez sur **OpenTheDoor.exe**. Java est fourni. Le démarrage n’ouvre aucun port.
3. En bas à gauche, cliquez sur **Français**. La langue et le thème sont mémorisés dans votre profil Windows, sous `.openthedoor/desktop.properties`.
4. Cliquez sur **Essayer un exemple**. L’application fabrique et analyse une petite archive de test. Vous devez voir trois URL et trois domaines, sans contacter ces adresses.
5. Tapez `wss://` dans le champ de recherche. Une seule ligne reste visible. Cliquez sur la ligne puis sur **Copier l’adresse**. Le chemin de droite indique où l’adresse a été trouvée.

## Analyser un fichier autorisé

Déposez un fichier sur l’accueil ou cliquez sur **Choisir une archive**. Les formats APK, XAPK, APKS, APKM, AAB, ZIP et JAR sont lus comme des archives ZIP classiques. Le programme ne lance aucun fichier du client. L’analyse peut être annulée. Les derniers résultats réussis restent en mémoire jusqu’à la fermeture.

Cliquez sur un titre pour trier la table. Le programme repère des chaînes de caractères. Une adresse peut venir d’une documentation ou d’un service inutilisé. Elle ne prouve aucune connexion. L’empreinte SHA-256 permet de comparer deux fichiers.

**Exporter en Markdown** crée un résumé en anglais, lisible avec le Bloc-notes. Choisissez un fichier .md distinct. L’export concerne l’analyse entière, même si vous avez filtré la table. Il affiche au plus 40 URL, 25 domaines et 30 chemins et signale les omissions. Les identifiants placés avant le domaine et les paramètres des URL sont supprimés. Des noms, chemins et adresses peuvent encore être sensibles. Relisez le rapport avant partage.

Les archives chiffrées, fractionnées ou ZIP64 ne sont pas prises en charge. Limites par défaut de 1 Gio pour le fichier, 512 Mio par entrée, 1 Gio décompressé au total, deux niveaux imbriqués sous la racine et 20 000 entrées. Au plafond de 20 000 résultats, une mention indique que la liste est partielle. Pour une erreur de lecture, vérifiez le format et les droits d’accès.

## Vérifier une connexion locale

1. Dans **Diagnostic**, laissez le port 8080 puis cliquez sur **Tester le port**. Si le port est occupé, essayez 8081. Le résultat vaut au moment du test.
2. Dans **Écoute locale**, choisissez **HTTP/1.1** et le même port. Gardez le dossier de réponses fourni. Si vous changez de dossier, choisissez uniquement un dossier réservé aux fichiers publics de test.
3. Cliquez sur **Démarrer l’écoute**. Dans votre navigateur, ouvrez [la réponse de test](http://127.0.0.1:8080/default.json). Adaptez le numéro si vous avez changé le port. Le navigateur doit afficher du texte contenant « request received by OpenTheDoor ».
4. Essayez un fichier absent. La réponse attendue est 404. Vérifiez les compteurs puis cliquez sur **Arrêter l’écoute**. Le navigateur peut aussi demander sa propre icône.

Seuls les clients de ce PC peuvent se connecter à cette écoute. TCP reçoit des fragments sans répondre. HTTP reste en clair, même sur le port 443. Aucun HTTPS, WSS ou déchiffrement n’est fourni. Le volume HTTP compte les corps des requêtes et réponses. Si le nombre de journaux incomplets augmente, ralentissez le client puis recommencez.

ADB et Npcap sont facultatifs. Leur présence indique uniquement la détection de fichiers locaux. Aucune capture passive, connexion à un émulateur ou modification Windows ne se produit.

## Reprendre l’ancien environnement

L’**Éditeur classique** ouvre une fenêtre séparée en anglais. Elle conserve le proxy TCP, les réglages avancés et les rapports historiques. Pour reprendre un profil, conservez une sauvegarde et placez une copie de `config.properties` dans le dossier de lancement avec vos dossiers de test. Relisez les réglages avant de démarrer. Les anciens profils peuvent ouvrir l’accès à d’autres appareils ou enregistrer des données privées. Les boutons d’analyse et de démarrage de l’éditeur classique enregistrent les champs du formulaire.

La fenêtre JavaFX n’importe pas automatiquement ces options. Elle écoute uniquement sur ce PC et ne conserve aucun corps brut. Pour mettre à jour le programme, extrayez la nouvelle version dans un autre dossier. Gardez vos fichiers, rapports et configurations séparément. Cette version de développement n’est pas signée.
