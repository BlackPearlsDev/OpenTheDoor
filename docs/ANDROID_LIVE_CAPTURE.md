# Observer un jeu Android en direct

OpenTheDoor 3.0.0-dev.9.5 · [Compatibilité](EMULATOR_COMPATIBILITY.md) · [Données privées](CAPTURE_PRIVACY.md) · [Quick start](QUICK_START_EN.md)

Le propriétaire a reçu des communications Android avec son jeu en dev.9.2. Pour les versions dev.9.3 et dev.9.4, la liaison Nox et le client TCP du laboratoire ont été testés. La [relecture de deux observations réelles](REAL_WORLD_CAPTURE_INVESTIGATION.md) confirme que PCAPdroid peut fournir un UID inconnu sur toutes les trames enregistrées. La vérification du filtre avec deux applications de référence reste à faire.

## Premier essai

1. Déposez votre APK, cliquez sur **Analyser et observer** dans [Mes messages](SIMPLE_WORKSPACE.md). L’analyse se fait sans lancer le jeu. L’application recherche les appareils locaux et contrôle l’application et PCAPdroid. Si besoin, démarrez Nox, attendez son écran d’accueil puis cliquez sur **Vérifier mes émulateurs**.
2. Relisez le nom du jeu, le nom du package, l’appareil et la version. Si plusieurs appareils sont présents, choisissez le bon. Un écart de version exige un accord pour observer la version installée.
3. Si le jeu manque, utilisez **Installer mon jeu** uniquement pour un APK de confiance. Contrôlez l’appareil et le fichier dans la fenêtre de confirmation. Une application existante ou ses données bloquent l’installation assistée. Pour un jeu en plusieurs parties, installez la version complète par sa source officielle.
4. Si nécessaire, choisissez **Configurer l’observation Android**. Après votre accord, OpenTheDoor ouvre [PCAPdroid dans Google Play](https://play.google.com/store/apps/details?id=com.emanuelef.remote_capture) sur l’appareil ou la [page de publication officielle](https://github.com/emanuele-f/PCAPdroid/releases/latest). Choisissez **Installer** ou **Mettre à jour** dans Android. Gardez les protections de l’appareil actives. Si la boutique échoue, utilisez **Sans Google Play** pour ouvrir GitHub. Revenez dans OpenTheDoor puis cliquez sur **Vérifier mes émulateurs**.
5. Utilisez un appareil de test autorisé sans VPN concurrent. Un VPN Android peut remplacer celui qui était actif. Vérifiez dans PCAPdroid que vous n’avez activé ni filtrage, ni blocage, ni redirection de ports. Ne lancez pas une capture distincte dans PCAPdroid.
6. Choisissez les données à conserver puis **Démarrer l’observation de mon jeu**. OpenTheDoor vérifie la liaison et demande à PCAPdroid de cibler une seule application. Dans Android, lisez la demande de PCAPdroid et touchez **Autoriser** ou **Allow** si vous êtes d’accord. Si Android demande l’autorisation du VPN local, touchez **OK**. Android peut aussi demander l’accès au réseau local. Aucun accord n’est donné à votre place.
7. Attendez l’invitation à lancer le jeu. Lancez-le vous-même et faites une action en ligne. Regardez les destinations, ports, protocoles, volumes et nombres de paquets sauvegardés. Sélectionnez une ligne pour l’examiner. Le contenu disponible est lisible en dessous. Les valeurs potentiellement sensibles restent masquées par défaut.
8. Cliquez sur **Arrêter**. Si Android demande de confirmer l’arrêt dans PCAPdroid, acceptez puis vérifiez que le VPN est fermé. En cas de fermeture du programme ou de coupure, contrôlez directement l’indicateur de PCAPdroid avant de recommencer.

Dans la même fenêtre, **Nouvel essai** redémarre la préparation en un clic et peut réutiliser l’accord si les contrôles correspondent. Les confirmations du système et le lancement du jeu restent distincts.

## Ce qui est conservé

- Sur les anciennes versions d’Android (API 28 au plus), une vérification complémentaire par ADB lit uniquement les connexions de l’UID autorisé pendant l’observation. La confiance reste moyenne en cas de correspondance. **Diagnostic** distingue les résultats du fournisseur et de cette vérification.
- La version dev.9.5 demande les [extensions PCAPdroid](PCAPDROID_METADATA.md) au format PCAP classique. Le nom, le package, l’UID et la version disponibles restent privés dans le projet, même sans les corps des messages. [Comprendre la colonne Application](APPLICATION_IDENTITY.md).
- **Informations de connexion** conserve notamment les adresses, ports, volumes, protocoles et noms de domaine visibles. Le flux transite en mémoire pour être décodé. OpenTheDoor ne sauvegarde pas le corps des trames dans ce mode. Les journaux propres à Android ou PCAPdroid relèvent de ces logiciels.
- **Analyse approfondie des messages** autorise la conservation locale des octets accessibles pour l’inspecteur. Les données privées restent possibles, même si les octets sont masqués dans l’interface. Le chiffrement reste actif. Un nouvel essai peut reprendre ce choix sur le même périmètre affiché. Une nouvelle ouverture revient aux informations de connexion.
- Les adresses trouvées dans l’APK aident à rapprocher des échanges du projet. Les ports inconnus restent observables dans le périmètre de l’application. Une correspondance ne garantit ni l’identité du serveur ni celle du programme. Une application utilisant un identifiant Android partagé est refusée quand ce partage est signalé.
- Le stockage privé associe l’observation au projet, au package demandé et à une empreinte de l’identifiant ADB. Cette empreinte peut être reconnaissable. Le même identifiant peut être réutilisé après remplacement d’une instance. Vérifiez la sélection à chaque essai. La présélection repose sur une observation antérieure du même package dans le projet. Aucun consentement n’est mémorisé par OpenTheDoor.

## Si rien n’arrive

| Indication | Prochaine action |
| --- | --- |
| Appareil absent ou hors ligne | Attendez le démarrage. Sur un appareil de confiance, vérifiez l’accord de débogage et le profil principal. Actualisez la liste. |
| Jeu absent, inconnu ou version différente | Vérifiez le package de l’APK principal et la version réellement installée. Une identité ambiguë empêche le démarrage ciblé. |
| Liaison indisponible | Ouvrez **Autres méthodes et détails du fichier** et testez la liaison locale. Ce test échange un jeton temporaire sans activer le VPN. |
| Démarrage non confirmé | Vérifiez l’écran Android. Le délai de 90 secondes peut couvrir un refus, une demande non traitée ou un échec du fournisseur. Annulez toute demande encore affichée avant de recommencer. |
| Liaison établie, aucun paquet | Vérifiez que le jeu est ouvert sur cet appareil, que l’action utilise le réseau et que le filtre et le VPN sont actifs. Le fournisseur peut attendre les premières données pour envoyer l’en-tête. |
| Paquets présents, contenu indisponible | Vérifiez le mode d’enregistrement, les limites et le chiffrement. Des octets écartés ne se récupèrent pas en changeant d’affichage. |
| Coupure | Consultez les données déjà sauvegardées. Vérifiez l’arrêt de PCAPdroid et lancez une nouvelle observation. Les deux sessions restent distinctes. |

Une observation Android dure au plus dix minutes, préparation incluse, et est limitée à 64 Mio de données capturées. Les compteurs de pertes non transmis restent inconnus. Le volet replié offre aussi l’import d’un PCAP ou PCAPNG existant. Si une adresse numérique et un port explicite sont disponibles, Windows peut observer cette destination avec Npcap sur une carte que vous sélectionnez. Ce choix couvre tous les programmes correspondant au filtre.
