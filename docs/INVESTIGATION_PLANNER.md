# Choisir comment observer un jeu

Après l’analyse, **Observer ce client** ouvre une proposition. Vérifiez le nom du jeu, la méthode et le périmètre. **Démarrer l’observation** autorise uniquement l’action affichée. OpenTheDoor laisse le jeu fermé. Lancez-le vous-même quand le tableau de bord indique que l’observation est prête.

## Quelle méthode choisir ?

| Proposition | Pourquoi elle apparaît | Que vérifier |
| --- | --- | --- |
| Écoute locale | Un réglage indique explicitement une adresse de boucle locale, un port et un protocole pris en charge. | Le jeu doit effectivement envoyer ses données à cette adresse sur cet ordinateur. Une écoute locale ne détourne aucun trafic. |
| Observation passive | Une destination distante fournit des indices exploitables et Npcap signale au moins une interface utilisable. | Vérifiez votre autorisation, la carte proposée, le transport et le port. Le filtre peut inclure d’autres applications. |
| Import Android | Le format du client ou le contenu de l’archive indique une application Android. | Produisez une capture autorisée sur votre appareil, transférez le fichier PCAP ou PCAPNG et sélectionnez-le dans OpenTheDoor. |
| Import d’une capture | Le fournisseur est indisponible ou aucune interface adaptée n’est proposée. | Ouvrez un fichier autorisé déjà enregistré. La lecture reste hors ligne. |
| Vérification manuelle | Il manque une donnée essentielle, les indices sont trop faibles ou seuls des services annexes ont été trouvés. | Vérifiez les réglages du jeu, consultez les preuves ou importez une capture. |

Un port trouvé dans un fichier reste un indice. Le protocole et le rôle du serveur peuvent varier selon la version, la région ou l’étape du jeu. L’absence de résultat peut aussi refléter les [limites de lecture du client](SUPPORTED_FORMATS.md).

## Comment la recommandation est calculée

[InvestigationPlanner](../src/openthedoor/inspection/InvestigationPlanner.java) réutilise les candidats d’[ObservationPlan](../src/openthedoor/inspection/ObservationPlan.java). Les publicités, services tiers, mises à jour et références documentaires restent consultables. Ils sont exclus du démarrage proposé. Un port isolé ne détermine jamais le transport.

- Les formats APK, APKS, AAB, APKM, XAPK et DEX, ainsi qu’un APK trouvé dans une archive, privilégient la lecture hors ligne. Une adresse locale dans l’APK peut concerner l’appareil lui-même. La présence d’ADB est un indice d’installation. Une action distincte peut demander le nombre d’appareils autorisés et d’émulateurs Android reconnus à un service ADB déjà ouvert sur `127.0.0.1:5037`. Un échec laisse la réponse inconnue. Aucun numéro de série n’est conservé. Aucune commande n’est envoyée aux appareils.
- L’écoute guidée exige `127.0.0.1` ou `localhost`, un port écrit dans le client, un champ réseau ou un fichier de configuration et un niveau de confiance moyen ou élevé. Les choix sont TCP, UDP, HTTP, HTTPS, WS et WSS. Le chemin WebSocket doit être interprétable. HTTPS et WSS passent par la [configuration d’une identité TLS locale](TLS_CONFIGURATION.md). Aucune conversion automatique en clair, aucune installation de certificat, aucune modification du jeu ou du système.
- À distance, le moteur demande un transport connu et un port exploitable. Les ports habituels 80 et 443 pour HTTP, WS, HTTPS et WSS restent distingués des ports explicites. Une hypothèse de faible confiance exige un port explicite ou un flux compatible déjà vu. Les interfaces indisponibles, inactives ou de boucle locale sont écartées de cette proposition. Une interface énumérée peut encore refuser l’ouverture.
- Parmi les choix exploitables, le moteur privilégie une adresse ou un domaine déjà vu avec le même transport et le même port de destination, puis les réglages identifiés et les ports explicites. Il examine jusqu’à 4 096 flux issus des 16 dernières captures directes ou importées terminées, y compris les résultats partiels ou limités. Les démonstrations intégrées sont exclues. Une correspondance concerne le projet. Elle ne prouve ni le rôle du serveur, ni l’identité du processus, ni l’origine d’un fichier importé.

Le moteur ne résout aucun nom de domaine. Pour `udp://192.0.2.10:5544`, le filtre proposé est `udp and host 192.0.2.10 and port 5544`. Une adresse numérique invalide ne doit jamais élargir le filtre. Pour un nom comme `https://api.game.example`, la proposition `tcp and port 443` peut couvrir **toutes les applications utilisant ce port sur la carte choisie**. Si cette portée dépasse votre autorisation, utilisez les paramètres avancés pour la réduire ou importez un fichier déjà ciblé.

La capture guidée est limitée à 60 secondes et 64 Mio, avec au plus 65 535 octets par paquet. Les données brutes et l’attribution de processus sont désactivées par défaut. L’import conserve une référence au fichier et des métadonnées. Gardez le fichier original pour pouvoir inspecter ses octets. Consultez les [règles de confidentialité](CAPTURE_PRIVACY.md).

## Ce que montre le tableau de bord

[ObservationStatus](../src/openthedoor/storage/ObservationStatus.java) lit les mesures du service sélectionné et les 25 derniers événements enregistrés. La liste ne contient aucun corps de message, chemin de fichier ou numéro de série. Les adresses, ports et horaires restent privés. Les liens vers l’inspecteur utilisent la session ou la capture d’origine et la séquence de l’événement. Réouvrir un projet ne lance aucune observation.

| Mesure | Écoute locale | Capture ou import |
| --- | --- | --- |
| Activité | Connexions, messages ou fragments entrants et octets reçus | Flux, paquets remis au moteur et octets enregistrés |
| Sauvegarde | Événements enregistrés et en attente dans les deux sens, réponses comprises | Paquets enregistrés et en attente |
| Dernière activité | Heure du dernier événement entrant enregistré | Dernier horodatage connu dans la capture, éventuellement absent |
| Destinations | Adresse et port de l’écoute ayant reçu les messages | Destinations des flux selon le moteur de capture |
| Pertes | Les pertes réseau ne sont pas mesurées par cette écoute | Valeur inconnue si le fournisseur ne la transmet pas |

En direct, le démarrage du fil de travail précède l’activation de la carte. Le tableau reste en préparation jusqu’au signal du fournisseur après installation du filtre. Une observation prête sans événement indique une attente. Un refus d’ouverture, une erreur de stockage ou un conflit de port demandent une vérification distincte. Un compteur nul ne permet pas de conclure que le jeu est hors ligne.

Un réglage local identique et inactif peut être réutilisé. Chaque démarrage crée une nouvelle session. Un résultat historique se relit par cet identifiant, même si le port est réutilisé. Les compteurs entrants d’une session rouverte portent sur les événements enregistrés. Les rejets ou écritures incomplètes sont signalés séparément. Une lecture TCP peut contenir un fragment de message ou plusieurs messages. Voir [l’intégrité des flux](STREAM_INTEGRITY.md).

La démonstration guidée utilise le modèle **OpenTheDoor · Nova DEMO**. Elle ouvre une écoute TCP sur la boucle locale avec un port attribué par le système, un seul client à la fois et l’écho désactivé. Les sessions et l’inspecteur indiquent ce nom suivi des huit premiers caractères de l’identifiant. Cette étiquette décrit le contexte du test. Un autre programme local pourrait également joindre cette écoute. L’étiquette seule ne permet donc pas d’attribuer tous les messages à l’exemple.

## Vérification ciblée de la phase 00.9.1

**PASS** pour 15 tests JUnit sous JDK 21 dans [InvestigationPlannerTest](../src/test/java/openthedoor/inspection/InvestigationPlannerTest.java) et [ObservationStatusTest](../src/test/java/openthedoor/storage/ObservationStatusTest.java). Les contrôles utilisent un EXE synthétique sans code, un APK généré, des PCAP et PCAPNG de référence, un inventaire injecté, des réponses ADB simulées et des échanges TCP et UDP sur la boucle locale. Ils vérifient notamment l’absence de données, la collision de port, le refus de TLS sans certificat, la conservation binaire autorisée, la lecture sans copie du corps, les dates inconnues, le marquage du modèle de démonstration et la reprise de la bonne session.

**NOT TESTED** dans cette série pour une acquisition native sur carte physique, un appareil Android réel, un émulateur réel ou un jeu commercial. Ces tests de service restent distincts de la recette visuelle.
