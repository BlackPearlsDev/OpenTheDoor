# Lire les messages de son jeu

Décompressez l’archive complète et ouvrez **OpenTheDoor.exe**. Java est inclus. Choisissez **Français** en bas à gauche si besoin. Dans **Vue d’ensemble**, le mode simple affiche **Mes messages**.

1. Déposez l’APK, l’EXE ou le dossier du jeu en haut de la fenêtre. Cliquez sur **Analyser et observer**. OpenTheDoor examine le client sur votre PC sans le lancer.
2. À la première observation, vérifiez l’application et l’appareil, ou l’adresse et le port proposés. Pour lire le contenu, choisissez **Analyse approfondie des messages**. Ce choix conserve dans votre projet les octets accessibles, qui peuvent être privés. **Informations de connexion** conserve seulement les renseignements sur les échanges. Un contenu écarté ne pourra pas être récupéré après coup.
3. Démarrez uniquement si vous avez l’autorisation d’observer la cible affichée. Attendez l’invitation dans la console, puis lancez le jeu vous-même et faites une action en ligne.
4. Regardez **Application**, **Sens** et **Serveur distant**. Cliquez sur une ligne pour lire le contenu disponible en dessous. **Détails** indique comment le nom a été obtenu. Pour un bloc inconnu, **Voir les données brutes** est facultatif. Un échange chiffré reste protégé. Cliquez sur **Arrêter** à la fin.

**Nouvel essai** réutilise en un clic le périmètre et le mode de conservation affichés tant qu’ils restent autorisés dans la fenêtre courante. **Modifier** permet de les revoir. Une autre cible ou une nouvelle ouverture du logiciel nécessite une confirmation. **Essais précédents** rouvre une observation sans redémarrer le réseau.

## Retrouver un échange

Le filtre **Mon jeu** apparaît par défaut si le jeu a été identifié avec une confiance élevée. Cliquez sur le compteur des applications non vérifiées pour les voir aussi. Un nom suivi de **?** reste incertain. Pour élargir l’affichage, choisissez **Tout le trafic enregistré** et effacez la recherche. Ces commandes ne modifient pas la capture. Sous Windows, la recherche du nom de processus est facultative et demande votre accord.

**Figer la vue** permet de lire tranquillement pendant que l’enregistrement continue. Utilisez **Avant** pour remonter plus loin puis **Revenir au direct**. Pour le partage, gardez l’export filtré par défaut. Les contenus sélectionnés peuvent contenir des secrets.

[Comment le nom et le serveur sont établis](APPLICATION_IDENTITY.md)

## Avec Nox

Démarrez Nox. Si nécessaire, choisissez **Vérifier mes émulateurs**, puis sélectionnez le bon appareil. Contrôlez le nom du package et la version. Si le jeu manque, **Installer mon jeu** nécessite une confirmation. Pour un XAPK, installez la version complète par sa source officielle.

Si PCAPdroid manque, utilisez **Configurer l’observation Android** puis confirmez l’installation dans Android. Si la boutique échoue, **Sans Google Play** ouvre la publication officielle sur GitHub après votre accord. Revenez dans OpenTheDoor et vérifiez de nouveau l’émulateur.

Utilisez un appareil de test autorisé sans VPN concurrent, blocage ou redirection active. Cliquez sur **Démarrer l’observation de mon jeu**. Touchez **Autoriser** dans PCAPdroid puis **OK** si Android demande un VPN local. Attendez le signal avant de lancer le jeu. À l’arrêt, confirmez si nécessaire et vérifiez que le VPN est fermé. Aucun fichier réseau à transférer.

## Comprendre ce qui a été reçu

Ouvrez **Diagnostic**. Comparez les trames reçues, acceptées, rejetées et enregistrées pour la session. Plus bas, vous trouverez les flux reconstruits, les trames sans contenu et les lignes visibles sur la page. Plusieurs trames peuvent former un seul message. Un aperçu limité laisse les octets enregistrés dans le projet.

Si la colonne indique **Application inconnue**, ouvrez **Détails**. Un UID égal à −1 signifie que PCAPdroid ne connaît pas le propriétaire. Sur Android 9 et antérieur, pendant l’observation autorisée, OpenTheDoor cherche aussi une connexion récente du jeu via ADB. Un nom suivi de **?** indique que l’attribution reste à confirmer. Un filtre demandé à Android ne garantit pas l’origine de chaque échange. Vérifiez le périmètre sur un appareil de test.

**Connexion interrompue avant tout message** indique une tentative TCP suivie d’une réinitialisation. Vérifiez le démarrage du serveur, puis l’adresse et le port de la version installée du jeu. La ligne décrit une tentative avec zéro octet applicatif. Il n’y a rien à décoder sur cet échange.

Un bloc dont les limites sont proposées peut contenir un document lisible. Les autres blocs restent binaires si leur format est inconnu. Pour TLS, vérifiez les destinations et les horaires avec le journal de votre propre serveur de test. [Comprendre les deux observations Nox](REAL_WORLD_CAPTURE_INVESTIGATION.md).

## Si la liste est vide

Consultez **Diagnostic** pendant l’observation. Une écoute locale reçoit ce que le client envoie déjà à ce PC. Une observation Windows sur une carte peut voir plusieurs applications partageant la même destination. **Paquets bruts** permet de vérifier tous les éléments enregistrés. Pour un essai sans jeu, choisissez **Essayer la démo** à l’accueil. Les données de cet exemple sont fictives.

[Guide de l’écran](SIMPLE_WORKSPACE.md) · [Android](ANDROID_LIVE_CAPTURE.md) · [Guide complet](USER_GUIDE_FR.md)
