# OpenTheDoor 3.0.0-dev.9.3 · Guide Windows

**Première utilisation** — [Démarrage en une page](QUICK_START_FR.md). Dans [Mes messages](SIMPLE_WORKSPACE.md), déposez le client puis cliquez sur **Analyser et observer**. Vérifiez le périmètre et choisissez les données à conserver avant le premier départ. Lancez votre jeu quand la console vous y invite. Cliquez sur une ligne pour lire son contenu. [Observation dans Nox](ANDROID_LIVE_CAPTURE.md).

Les procédures détaillées ci-dessous décrivent le **Mode expert**, accessible en haut à droite. En mode simple, le dépôt prépare la lecture et attend votre confirmation.

## Créer un serveur sans programmation

Ouvrez **Serveurs → Démarrer → Démo Orbite**, cliquez sur **Enregistrer** puis **Tests → Lancer les tests**. Les neuf cas fonctionnent sans connexion. Dans **Simulateur**, avancez pas à pas. Dans **Éditeur visuel**, modifiez les blocs pour essayer vos propres réponses. Pour ouvrir un port sur ce PC, validez vos changements puis passez dans **En direct → Démarrer**. Arrêtez après l’essai. Consultez le [guide des serveurs](SERVER_BUILDER_USER_GUIDE_FR.md), la [migration](SERVER_MIGRATION.md) et les [exports privés](SERVER_EXPORTER.md).

## Comprendre un échange

Dans l’inspecteur, sélectionnez des octets puis **Comprendre ce flux**. Dans **Protocol Lab**, choisissez une règle de découpage puis créez des champs dans **Structure**. Enregistrez le profil, ouvrez **Tests et historique**, ajoutez la sélection et répétez avec des exemples différents. Pour vous entraîner sans connexion, choisissez **Protocol Lab → Accueil → Explorer la démo**. Consultez le [guide illustré par la démo](PROTOCOL_LAB_USER_GUIDE_FR.md).

**Import / Export** crée des fichiers privés qui peuvent contenir vos constantes et descriptions. Utilisez **Exporter pour Codex** pour produire une étude filtrée. Relisez-la avant tout partage.

## De votre client aux premiers paquets

1. Dans **Vue d’ensemble**, cliquez sur **Analyser un EXE ou un APK**. Choisissez un fichier de test autorisé. L’outil le lit localement et ne le lance jamais.
2. Dans **Analyse du jeu**, cliquez sur **Observer ce client**. Vérifiez la cible proposée, le transport et la provenance du port. Une référence dans un fichier peut concerner un site auxiliaire. Si le transport reste inconnu, consultez la configuration de test.
3. Pour un client qui contacte déjà son serveur, choisissez **Capture ciblée** avec Npcap et une interface adaptée. Une adresse IP connue permet de limiter le filtre. Un port seul couvre aussi d’autres applications. Pour un client de test configuré pour joindre 127.0.0.1 sur ce PC, utilisez **Écoute locale de test**. Pour un APK, préférez **Importer une capture autorisée** réalisée sur l’appareil.
4. Si vous avez besoin des octets et le droit de les conserver, activez leur conservation avant le démarrage. Autorisez le périmètre puis démarrez. En direct, lancez le client vous-même et effectuez une action réseau. Ouvrir une écoute ne détourne aucune connexion. HTTPS et WSS restent chiffrés en observation passive.
5. Les premiers événements apparaissent dans **Inspecteur de paquets**. Arrêtez la collecte et attendez la sauvegarde. Sélectionnez une ligne puis **Révéler les octets**. Sur un flux TCP, choisissez **Suivre le flux** et contrôlez les lacunes avant de rechercher, comparer ou annoter.

Pour débuter sans pilote, utilisez **Inspecteur de paquets → Démo hors ligne**. Le [parcours détaillé](PACKET_INSPECTOR_USER_GUIDE.md) explique les trois flux, la carte, les formats, les groupes et les plages privées. Le ZIP Codex V8 conserve les résultats enregistrés, avec des alias. Votre projet et ses sauvegardes peuvent contenir des secrets.

## Découvrir les communications en cinq étapes

1. Dans un projet de test, ouvrez **Analyse du jeu** et analysez [discovery-client.json](examples/discovery-client.json), fourni dans le dossier docs/examples. Vous pouvez aussi commencer directement par la démo.
2. Ouvrez **Découverte réseau → Assistant de découverte**. Gardez **Exemple hors ligne**, vérifiez le périmètre et démarrez. Aucun pilote nécessaire. Les dix trames restent dans le projet.
3. Examinez les deux flux et la vue DNS. La réponse associe api.game.example à 198.51.100.42 pendant 120 secondes. Un flux TCP atteint cette adresse. Le nom est aussi visible dans HTTP.
4. Dans les corrélations, ouvrez le paquet puis la preuve du client. Si vous avez analysé le fichier après la capture, recalculez les rapprochements. L’avis que vous inscrivez reste distinct de l’indice automatique.
5. Ouvrez la carte. Faites glisser la vue et choisissez une destination pour retrouver ses paquets. Le volume règle l’épaisseur des liens. Le regroupement concerne la page affichée.

### Avec vos propres données

- Importez ou déposez un seul PCAP ou PCAPNG local autorisé. Par défaut, le projet conserve une référence, les métadonnées et le SHA-256. Gardez le fichier en place. La copie facultative conserve les octets capturés des trames, sans reproduire le conteneur. Après une interruption, **Reprendre l’import** exige le même original et une empreinte déjà calculée. L’annulation avant cette empreinte exige un nouvel import.
- Pour le direct sous Windows x64, choisissez une interface et le port d’un service de test autorisé. Le pilote facultatif vient du [site de Npcap](https://npcap.com/). Contrôlez le filtre, les limites et le périmètre avant de confirmer. L’attribution du processus est un indice facultatif. **Figer la vue** laisse l’enregistrement actif. Arrêtez puis attendez la sauvegarde.
- Dans **Android et diagnostic**, consultez les limites du poste ou importez une capture Android compatible. Aucun réglage d’appareil n’est changé.
- Vérifiez erreurs, troncatures, rejets et pertes. Indisponible signifie inconnu. Les données chiffrées et les messages répartis sur plusieurs trames peuvent masquer le domaine. Un rapport JSON, CSV ou Markdown utilise des alias pour toute la capture sélectionnée. Le filtre visuel ne la réduit pas. Un PCAP ou PCAPNG brut peut contenir des secrets. Supprimer la capture préserve l’original externe et les sauvegardes.

## Essayer le réseau en une minute

1. Dans **Vue d’ensemble**, cliquez sur **Essayer un exemple**. Confirmez la conservation de ce message de démonstration. Un serveur TCP démarre sur ce PC avec un port libre.
2. Dans **Moniteur réseau → Données**, sélectionnez une ligne puis **UTF-8**. Retrouvez le même exemple JSON en réception et en émission. **Figer l’affichage** laisse le stockage actif.
3. Dans **Écoutes**, sélectionnez le serveur et choisissez **Client de test**. Cliquez sur **Connecter**, saisissez du texte sans secret et choisissez **Envoyer**. Vérifiez la réponse et sa durée. Fermez le client.
4. Cliquez sur **Nouvelle écoute**, choisissez UDP et gardez le port 0. Enregistrez puis démarrez la seconde écoute. Les deux fonctionnent ensemble. Essayez **Diagnostic**, puis **Tout arrêter**. Le projet garde les réglages sans démarrer de serveur à sa réouverture.

Les réglages avancés donnent accès à l’adresse, aux limites, aux délais et à TLS. Gardez 127.0.0.1 pour un essai sur ce PC. Une autre interface peut exposer le service à d’autres appareils. Pour HTTP, configurez une réponse avant de tester sa méthode et son chemin. Une route absente renvoie 404 par défaut. Pour WS, le chemin initial est /ws. Pour HTTPS ou WSS, **Certificats** permet de créer un fichier PKCS#12 local ou de vérifier un fichier autorisé. Choisissez un mot de passe unique de 8 à 256 caractères ASCII imprimables. Gardez le fichier et son mot de passe privés. Sélectionnez ce fichier dans les réglages du serveur puis saisissez le mot de passe pour le démarrage et le client. Le certificat de démonstration couvre uniquement la boucle locale et localhost. Aucun magasin système ne change.

Dans **Connexions**, sélectionnez un correspondant pour retrouver les événements. UDP n’établit pas de connexion. Des datagrammes peuvent se perdre avant réception. **Données** lit les octets enregistrés par pages de 4 Kio et propose le formatage JSON ou XML jusqu’à 64 Kio. Les vues texte peuvent couper un caractère en limite de page. HEX conserve la valeur de chaque octet. Un format suggéré reste une hypothèse. Depuis **Adresses**, préparez une écoute locale ou associez une session à une hypothèse. Reliez ensuite une ligne de données à l’enquête. Seul l’utilisateur confirme ou réfute une hypothèse.

## Premier essai d’analyse

1. Si vous avez reçu un ZIP, cliquez dessus avec le bouton droit, choisissez **Extraire tout**, puis ouvrez le dossier **OpenTheDoor**. Gardez les dossiers `app` et `runtime` à côté du programme.
2. Double-cliquez sur **OpenTheDoor.exe**. Java est fourni. Le démarrage n’ouvre aucun port.
3. En bas à gauche, cliquez sur **Français**. La langue et le thème sont mémorisés dans votre profil Windows, sous `.openthedoor/desktop.properties`.
4. Cliquez sur **Essayer un exemple**. L’application fabrique et analyse une petite archive de test. Vous devez voir trois URL et trois domaines, sans contacter ces adresses.
5. Dans **Synthèse**, tapez `wss://` dans le champ de recherche. Sélectionnez le résultat puis **Voir les preuves**. Choisissez une ligne pour voir son fichier, son encodage et sa position s’ils sont connus.

## Analyser un fichier autorisé

Dans **Analyse du jeu**, cliquez sur **Choisir un fichier** ou déposez un fichier. L’analyse démarre immédiatement. Elle choisit ses lecteurs selon le contenu. Aucun programme importé n’est lancé. **Annuler** interrompt la lecture. Une analyse terminée rejoint l’historique du projet. Si son empreinte et les réglages correspondent à un résultat existant, le logiciel le réutilise.

- **Synthèse** indique le format, la durée de lecture initiale et les premières sources. Un moteur inconnu est un résultat possible. Une adresse peut venir de la documentation ou d’un composant secondaire. Les fragments courts isolés dans un binaire inconnu peuvent apparaître par hasard. Cochez la case annoncée dans la synthèse pour les voir. Ils restent consultables dans Adresses et Preuves.
- **Fichiers** permet de parcourir les archives imbriquées. Sélectionnez un fichier pour ses tailles, son empreinte et ses aperçus limités. Filtrez les configurations, les manifestes ou les bibliothèques. Un fichier partiellement lu peut contenir d’autres informations.
- **Technologies** regroupe les indices de moteurs, de bibliothèques et de protocoles. Cherchez une seconde preuve indépendante. Un nom de classe ne prouve aucune connexion.
- **Chaînes** affiche du texte lisible par pages. La recherche ordinaire ignore les majuscules. Les expressions régulières sont limitées à 128 caractères, sans accolades ni références arrière. Le CSV masque les valeurs sauf accord explicite. Une valeur exportée peut contenir un secret.
- **Preuves** permet de remonter à l’observation. **Épingler** crée une hypothèse liée, de statut inconnu. Donnez-lui ensuite un nom et ajoutez vos notes.

## Comprendre la synthèse

La fin des tâches indique que les lectures prévues sont terminées. Le détail de la couverture indique combien de fichiers ont livré des structures lisibles. Un fichier seulement reconnu compte parmi les non pris en charge. La recherche de chaînes peut encore y trouver des pistes. Un champ ignoré ou un quota atteint peut masquer une autre piste. Une absence de résultat reste indéterminée.

1. Consultez le nom, la version et les technologies possibles. Si plusieurs identités se contredisent, vérifiez les manifestes des fichiers.
2. Ouvrez **Guide et limites**. Examinez les fichiers importants et les rôles proposés. Utilisez **Preuves** pour revoir les fragments douteux, y compris les chaînes courtes entourées d’octets binaires.
3. Depuis une preuve, rejoignez le fichier source. La position est comptée en octets à partir de zéro, après décompression. Certains indices désignent un champ entier. Un rôle probable est une hypothèse. Une observation de session et une annotation personnelle ont une origine distincte.
4. Si vous avez besoin d’un contrôle indépendant du nom et de la version d’un APK de confiance, ouvrez **Analyseurs**. La procédure d’installation est affichée sur place. Vérifiez le SDK local, sa provenance et son empreinte avant de donner votre accord pour la prochaine analyse. L’outil facultatif AAPT2 lit une copie réduite dans un dossier temporaire. Cherchez `aapt2` dans les preuves. Les contrôles réussis peuvent être repris du cache. Les archives contenant plusieurs APK utilisent les lecteurs intégrés.

## Reprendre l’investigation

1. Dans **Investigation**, choisissez une hypothèse ou cliquez sur **Nouvelle hypothèse**. Saisissez un titre et cliquez sur **Enregistrer**.
2. Choisissez **Associer des preuves**, puis une analyse. Recherchez un mot, maintenez Ctrl pour sélectionner plusieurs lignes et cliquez sur **Associer la sélection**. Répétez avec une autre version. Vous pouvez aussi associer une session existante. Cette association est votre choix, sans vérification automatique du trafic.
3. Enregistrez une justification et une évaluation. **Chronologie** conserve les changements. Dans **Adresses**, vous pouvez aussi modifier une catégorie et noter votre justification.
4. Analysez une autre version dans le même projet. Dans **Comparer les versions**, choisissez A puis B et lancez la comparaison. Cliquez sur un changement pour lire les deux valeurs. Une différence de réglages peut également expliquer un écart.

**Exporter le rapport** propose Markdown, HTML, JSON et CSV. Choisissez un nouveau nom. Les adresses, noms de fichiers et textes libres sont masqués. Les empreintes et les tailles restent visibles. Le résumé historique du projet et le rapport de la ligne de commande peuvent contenir des chemins et des adresses.

**Mode expert** modifie les analyses suivantes jusqu’au changement de projet ou à la fermeture. Vous pouvez choisir les familles d’analyse, limiter la mémoire utilisée par les résultats et ajouter une règle par ligne, par exemple `example.test=API`. Les réglages initiaux autorisent 1 Gio pour le fichier, 512 Mio par entrée, 1 Gio décompressé au total, deux niveaux imbriqués sous la racine, 20 000 entrées et 10 000 chaînes. Le texte en flux peut dépasser les 16 premiers Mio réservés aux structures. Les ZIP chiffrés, multivolumes et ZIP64 ne sont pas pris en charge. Un format reconnu peut rester partiel. Les métadonnées IL2CPP couvertes se limitent à certaines structures des versions 24, 27, 29, 31 et 112. Le profil 112 testé provient de Unity 6000.7.0f1 WebGL.

Les aperçus, chaînes, notes et chemins sont enregistrés localement en clair. Gardez le projet et les sauvegardes privés. Avant d’ouvrir un ancien projet, conservez si possible une sauvegarde créée avec la version précédente. Avant une migration sur place, OpenTheDoor crée et contrôle une copie privée dans le dossier `backups`. Gardez assez d’espace libre pour un double du projet. Si la copie échoue, le projet reste indisponible et son schéma est préservé. La migration vers le schéma 8 est automatique et la version précédente ne peut pas ouvrir le nouveau schéma.

## Retrouver son travail

Un premier projet est créé au démarrage. Cliquez sur **Projets** puis **Nouveau projet** ou **Modifier**. Donnez-lui un nom et ajoutez vos notes et hypothèses. Le dernier projet utilisé se rouvre automatiquement. Pour en changer, arrêtez l’écoute, attendez la fin des traitements, sélectionnez un nom et cliquez sur **Ouvrir**.

- **Dupliquer les réglages** crée un projet vide avec la configuration d’écoute rapide et la limite du projet. **Archiver** conserve les données. Sélectionnez un projet archivé puis **Réactiver** pour le rouvrir. Une suppression confirmée est définitive.
- **Fichiers et rapports** conserve les chemins et empreintes des fichiers analysés. Après un déplacement, sélectionnez le fichier puis **Retrouver…**. Le nouveau fichier doit avoir la même empreinte. Les originaux ne sont ni copiés ni supprimés. L’exemple intégré ne laisse aucun fichier client.
- **Adresses** réunit les découvertes. Cherchez une adresse, un fichier ou une annotation. Ouvrez **Détails et notes**, corrigez la catégorie et enregistrez. Une nouvelle analyse ajoute ses sources et garde vos annotations.

## Vérifier une connexion locale

1. Dans **Diagnostic**, laissez le port 8080 puis cliquez sur **Tester le port**. Si le port est occupé, essayez 8081. Le résultat vaut au moment du test.
2. Dans **Moniteur réseau → Écoute rapide**, choisissez **HTTP/1.1** et le même port. Gardez le dossier de réponses fourni. Si vous changez de dossier, choisissez uniquement un dossier réservé aux fichiers publics de test.
3. Cliquez sur **Démarrer l’écoute**. Dans votre navigateur, ouvrez [la réponse de test](http://127.0.0.1:8080/default.json). Adaptez le numéro si vous avez changé le port. Le navigateur doit afficher du texte contenant « request received by OpenTheDoor ».
4. Essayez un fichier absent. La réponse attendue est 404. Vérifiez les compteurs puis cliquez sur **Arrêter l’écoute**. Le navigateur peut aussi demander sa propre icône.

Seuls les clients de ce PC peuvent se connecter à cette écoute. TCP reçoit des fragments sans répondre. HTTP reste en clair, même sur le port 443. Pour HTTPS ou WSS, utilisez les écoutes gérées avec un certificat local. Le volume HTTP compte les corps des requêtes et réponses. Si le nombre de journaux incomplets augmente, ralentissez le client puis recommencez.

ADB et Npcap sont facultatifs. Le diagnostic peut consulter la liste des appareils du service ADB local déjà actif.

## Lire une capture

Chaque écoute JavaFX crée une session. Par défaut, le projet conserve les métadonnées et les tailles. Pour un essai autorisé uniquement, cochez **Garder les octets bruts** avant le démarrage. Cette option se désactive à l’arrêt. HTTP conserve alors les corps. Un fragment TCP peut correspondre à une partie de message ou à plusieurs messages.

En cas d’alerte, ralentissez le client de test. Arrêtez l’écoute, attendez que le compteur **En attente** tombe à zéro puis vérifiez les nombres **Incomplets** et **Rejetés**. Une session interrompue peut avoir perdu des événements en mémoire dont le nombre est inconnu. Si le disque est plein, libérez de la place avant de relancer une nouvelle session.

Ouvrez **Sessions** pour rechercher, trier ou renommer une session et lire ses événements par pages. Pour comparer, sélectionnez une première ligne, cliquez sur **Comparer**, puis répétez avec une autre ligne. **Exporter ZIP** produit les statistiques et un tableau des événements. Les données brutes nécessitent une sélection supplémentaire. Elles peuvent contenir des secrets.

## Sauvegarder et partager

Dans **Projets → Stockage et transferts**, **Changer de dossier** ouvre un autre espace et laisse le précédent sur place. Par défaut, les données se trouvent sous `%USERPROFILE%\.openthedoor\workspace`. Gardez-les sur un disque local, hors du dossier de l’application. **Vérifier l’intégrité** contrôle la base. **Récupérer de l’espace** compacte les données restantes après une suppression. Le quota initial est de 4 Gio par projet. Gardez une marge pour le journal de la base et les sauvegardes. Aucun effacement automatique.

- **Exporter le projet** crée une sauvegarde privée non chiffrée, captures comprises. **Importer un projet** restaure une copie indépendante. Utilisez uniquement des sauvegardes fiables. Les archives clientes restent séparées.
- **Exporter les réglages** et **Importer les réglages** transfèrent le mode, le port et la limite dans un projet neuf. Choisissez toujours un nouveau nom de fichier.
- **Exporter pour Codex** crée un ZIP local de 75 fichiers au format V8 avec un manifeste, le dernier inventaire, les indices et les différences comptées entre les deux dernières analyses détaillées. Il remplace les adresses par des alias et écarte les notes libres, les noms, les chemins, les fichiers clients et les captures brutes. Le résumé réseau comprend les transports, les volumes, les contrôles, les hypothèses et l’intégrité. Arrêtez les écoutes et captures puis vérifiez les statistiques avant tout partage. Aucun fichier n’est envoyé automatiquement.

## Reprendre l’ancien environnement

L’**Éditeur classique** ouvre une fenêtre séparée en anglais. Elle conserve le proxy TCP, les réglages avancés et les rapports historiques. Pour reprendre un profil, conservez une sauvegarde et placez une copie de `config.properties` dans le dossier de lancement avec vos dossiers de test. Relisez les réglages avant de démarrer. Les anciens profils peuvent ouvrir l’accès à d’autres appareils ou enregistrer des données privées. Les boutons d’analyse et de démarrage de l’éditeur classique enregistrent les champs du formulaire.

Dans **Stockage et transferts**, **Reprendre le mode et le port** lit un ancien profil local. L’interface JavaFX garde l’écoute sur ce PC et laisse l’enregistrement brut désactivé. Pour mettre à jour le programme, extrayez la nouvelle version dans un autre dossier. Gardez vos fichiers, rapports et configurations séparément. Cette version de développement n’est pas signée.
