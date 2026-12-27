# Recette Android · 3.0.0-dev.9.5

**Verdict du 27 décembre 2026 · NO GO pour l’attribution réelle.** Le diagnostic porte sur [deux sessions du propriétaire](REAL_WORLD_CAPTURE_INVESTIGATION.md) relues hors ligne. Les installations et autorisations restent sous son contrôle.

| Contrôle | Résultat et portée |
| --- | --- |
| Appareil et fournisseur | **PASS** pour la lecture ciblée. NoxPlayer 7.0.6.2, Android 7.1.2 API 25, PCAPdroid 2.0.5 code 98 installé, activité de contrôle résolue, UID stable. Une seule instance active. |
| Packages des deux jeux | **PASS** pour les deux installations et leurs UID distincts avec versions disponibles. Aucun partage déclaré. La consultation ciblée des connexions de l’UID est autorisée par le système. Aucune correspondance de paquet en direct testée. |
| Extensions réelles | **PASS** pour le lecteur indépendant et le lecteur Java sur 260 trames conservées. **FAIL** pour l’identité individuelle, UID −1 sur 260 trames sur 260. |
| Appartenance au jeu de chaque paquet et filtre exclusif | **FAIL** pour la preuve d’appartenance sur les deux sessions. **NOT TESTED** pour l’application effective de la liste du VPN au moment de ces sessions. |
| Deux applications de référence et fournisseur installé | **NOT TESTED**. Les deux APK de test sont disponibles sous Windows et absents de l’instance au dernier contrôle. Aucun accord VPN donné à la place du propriétaire. |
| Serveur de référence Avatar et connexion de laboratoire | **NOT TESTED**. Les sources autorisées confirment HTTP sur 8080 et la route `POST /login`. Le flux correspondant échoue avant le premier message. Les journaux disponibles datent d’octobre. Le propriétaire n’a pas de session de laboratoire disponible pour cet essai. |

## Prochain contrôle décisif

Installer dans Nox les deux fichiers `out/android-lab/nox/LabGame.apk` et `LabOther.apk` fournis par le projet. Ne pas remplacer une installation. Utiliser une instance de laboratoire avec le propriétaire présent. Vérifier la cible effective dans PCAPdroid, l’indicateur VPN Android et son arrêt. Dans le dépôt, suivre `scripts/android-lab/REAL95.md`. La commande sans option d’autorisation exécute seulement l’autotest hors ligne.

La commande de terrain est `.\scripts\android-lab\Test-Real95.ps1 -Jdk out/tools/jdk-21.0.13.1+2 -Target Both -AuthorizedNoxLab`. Le propriétaire autorise le VPN et touche **Envoyer un message de test** sur l’application indiquée à chaque étape. Le serveur sur boucle locale doit voir Game, Other, Game puis Other, Game, Other. Pour chaque série, seule la cible doit être présente dans l’export réel avant le filtre du projet. Les preuves attendues incluent l’identité dans les deux sens, le libellé, les octets et les messages du serveur, la segmentation réelle, les résultats après réouverture et le second démarrage. L’absence de séparation effective de la salutation empêche de valider la fragmentation. Une simple correspondance de connexion ne valide pas l’UID fourni par PCAPdroid.

## Historique de la version 3.0.0-dev.9.4

**État du 27 décembre 2026 pour dev.9.4** — Sur NoxPlayer 7.0.6.2 avec Android 7.1.2, PCAPdroid 2.0.5 code 98 est installé. Deux contrôles ADB ciblés ont retrouvé le même UID du fournisseur et la résolution de son activité CaptureCtrl a réussi sans lancement. Les deux applications du laboratoire étaient absentes. Le contrôle de transport a réussi, l’exclusion entre deux applications réelles reste **NOT TESTED**. Voir le [rapport 00.9.4](DELIVERY_00_9_4.md) et les [conditions d’identification](PCAPDROID_METADATA.md).

## Compléter la validation avec deux applications

Suivre la [recette autorisée](../scripts/android-lab/README.md) après installation par le propriétaire. Effectuer un premier essai en ciblant LabGame puis un second en ciblant LabOther. Pour chaque essai, générer les deux marqueurs côté serveur. Retrouver dans la capture uniquement celui de l’application choisie, contrôler son UID et son nom dans **Détails**, les deux sens, le serveur, le compteur de lignes non vérifiées et la réouverture après arrêt. Élargir le filtre d’affichage à **Tout le trafic enregistré** avant de vérifier l’exclusion. Un succès de la liaison seule ne suffit pas.

## Historique de la version 3.0.0-dev.9.2

27 décembre 2026 · [Livraison](DELIVERY_00_9_2.md) · [Prise en main](ANDROID_LIVE_CAPTURE.md) · [Limites par appareil](EMULATOR_COMPATIBILITY.md)

**Recette du jeu dans Nox bloquée.** Nox répond et la liaison a fonctionné. Ni l’application de contrôle ni PCAPdroid ne sont installés sur l’instance disponible. L’installation et les accords Android appartiennent au propriétaire. **Zéro paquet attribué à une application Android réelle.** Le test d’exclusion de la seconde application reste ouvert. La phase 00.10 reste suspendue.

## Ce qui a circulé

Chaque ligne désigne une expérience différente. Les compteurs ne se cumulent pas.

| Source | Mesure | Verdict et portée |
| --- | --- | --- |
| Jeu installé → PCAPdroid → OpenTheDoor | 0 paquet reçu de cette source. Aucun démarrage autorisé | **NOT TESTED**. Impossible de valider la sélection par application, les autorisations VPN et l’arrêt du fournisseur réel |
| Client Android de test lancé dans Nox → boucle locale Windows, observée par Npcap | 9 puis 9 trames TCP, 436 octets par essai, 18 trames et 872 octets au total. 0 perte signalée par le compteur disponible | **PASS** pour ces deux échanges réels, leurs marqueurs et la réouverture des deux observations. L’adresse et le port n’identifient pas un jeu |
| Flux généré → Nox réel → liaison ADB inverse → récepteur Android Windows | 10 puis 10 trames IP, 584 octets par essai, pertes du fournisseur inconnues | **PASS** pour le transport et l’acquisition progressive. Données synthétiques injectées pendant la session. Première trame identique octet par octet en mode approfondi. Aucun corps accessible en mode connexion |
| Fournisseur simulé → interface JavaFX de la distribution | 10 puis 10 trames par parcours complet, arrêt et deux identifiants de session | **PASS** pour les écrans, la persistance et l’inspection dans la simulation. Aucune conclusion sur la réalité du filtre Android |
| Test Windows indépendant, UDP sur la boucle locale | 1 trame de 68 octets dont 36 octets de contenu identiques | **PASS** pour le parcours Windows guidé |

La sonde Nox a vérifié la route de laboratoire, réservé un port temporaire sur la boucle locale Windows, limité Npcap au port et au transport concernés et attendu les réponses `OTD_NOX_LAB_1` puis `OTD_NOX_LAB_2`. Le client est l’utilitaire de test du système Android. Ce test n’exécute aucun fichier importé. Le second essai utilise le transport ADB et un flux PCAP 2.4 généré en mémoire avec les horodatages du laboratoire. Aucun fichier de capture n’est transféré. Un test de liaison séparé compare un jeton aléatoire complet sans activer de VPN ni créer de session de jeu.

## Environnement réel et étapes de recette

NoxPlayer 7.0.6.2 actif sur Windows x64, Android 7.1.2, API 25, x86 et compatibilité ARM 32 bits déclarée. L’instance a été reconnue par le propriétaire du port ADB local, le processus NoxVMHandle. Le serveur ADB local de Nox répond. Google Play est installé. Android Emulator et le SDK sont présents, sans autre instance active. Le profil de test OpenTheDoor est isolé.

| Étapes | Résultat sur l’instance réelle |
| --- | --- |
| 1 à 3 · import, analyse, package | **PASS**. `LabGame.apk`, version 1.0, code 1, `org.openthedoor.lab.game` et empreinte contrôlée |
| 4 · appareil | **PASS**. Une instance Nox accessible, vérification de la liaison depuis Préparer |
| 5 · application | **PASS** pour la détection de l’absence du jeu et de PCAPdroid. Lecture de version et d’identifiant pour une application témoin déjà présente. **NOT TESTED** pour la présence du jeu installé |
| 6 · configuration | **PASS** pour l’aller-retour local. **NOT TESTED** pour l’installation assistée réelle, l’accord du fournisseur et le VPN |
| 7 à 10 · démarrage, lancement du jeu, réception, affichage | **NOT TESTED** avec une application installée. Les tests de transport et d’interface séparés sont listés ci-dessus |
| 11 à 14 · inspection, persistance, arrêt, deuxième observation | **NOT TESTED** pour le parcours PCAPdroid réel. Tests de ces opérations réussis avec les sources identifiées dans le tableau |
| Attribution négative | **NOT TESTED**. Il faut démontrer l’envoi réussi depuis deux applications installées vers le même serveur pendant la même observation |

### Cas difficiles

- **PASS en simulation** pour les deux instances sans sélection implicite, le changement de cible, la version différente bloquée jusqu’à confirmation, l’appareil non autorisé, le démarrage sans réponse, l’absence de trafic, la rupture de liaison, Nox fermé et le redémarrage avec 10 trames. La demande sans réponse ne déclenche aucun arrêt d’un autre service.
- **NOT TESTED en réel** pour le refus VPN, la fermeture de l’instance du propriétaire, la coupure de PCAPdroid, plusieurs Nox, les appareils physiques et Android Emulator. La commande Android de démarrage ne distingue pas toujours le refus explicite d’une demande ignorée. Le diagnostic invite à vérifier l’écran après le délai de 90 secondes.
- **FAIL en développement, corrigé et retesté**. Le terminal Nox pouvait perdre le premier caractère d’une réponse. Des sauts de ligne précèdent maintenant la valeur vérifiée. Le jeton entier reste obligatoire. La sonde de test attend maintenant les événements du direct pendant qu’il est actif. Elle établit ses préconditions avant le premier inventaire.

## Captures d’écran

La [préparation précédente](ux/00.9.1/journey/B-plan.png) montre le parcours de repli. La capture réelle avec Nox détecté et le jeu absent est conservée localement dans `out/dev92-device-windows-release/test/device-link.png` pour ne pas versionner l’identifiant d’appareil.

Les captures suivantes montrent de véritables fenêtres de la version livrée, alimentées par **une simulation**. Les compteurs et les destinations sont des données de test.

| Étape | Écrans |
| --- | --- |
| Préparer | [Composant manquant](ux/00.9.2/simulation-setup.png) · [Prêt](ux/00.9.2/simulation-ready.png) · [Choix approfondi](ux/00.9.2/simulation-deep.png) |
| Confirmer | [Demande Android](ux/00.9.2/simulation-consent.png) · [Invitation à lancer le jeu](ux/00.9.2/simulation-waiting.png) |
| Observer | [Direct en français](ux/00.9.2/simulation-live.png) · [Direct en anglais](ux/00.9.2/simulation-live-en.png) · [Inspecteur](ux/00.9.2/simulation-inspector.png) |
| Diagnostiquer | [Diagnostic](ux/00.9.2/simulation-diagnostic.png) · [Aucun trafic](ux/00.9.2/simulation-quiet.png) · [Accord en attente](ux/00.9.2/simulation-timeout.png) · [Interruption](ux/00.9.2/simulation-disconnected.png) |
| Vérifier l’appareil | [Version différente](ux/00.9.2/simulation-version.png) · [Appareil non autorisé](ux/00.9.2/simulation-unauthorized.png) · [Nox fermé](ux/00.9.2/simulation-closed.png) |

**Actions mesurées en simulation** après la synthèse, sur appareil déterminé et version concordante. Deux clics pour **Observer ce client → Démarrer l’observation de mon jeu**. Trois avec le choix de l’analyse approfondie. La sélection parmi plusieurs appareils, un écart de version, l’installation, les accords Android et le lancement du jeu sont des actions distinctes.

## Recette à terminer sans terminal

Utiliser cette seule instance de laboratoire dont la passerelle NAT `172.16.75.2` a été vérifiée vers la boucle locale Windows. Les APK sont spécifiques à ce réseau. Le [laboratoire](../scripts/android-lab/README.md) fournit le protocole et les sources. Ces outils restent hors de l’archive grand public.

1. Ouvrir `out/android-lab/nox/LaboratoireNox/LaboratoireNox.exe` et conserver sa fenêtre. Le serveur de contrôle s’arrête après cinq minutes ou seize messages. Le relancer si nécessaire. Sur l’instance autorisée, installer les deux applications de test avec accord explicite. Ne remplacer aucune application.
2. Analyser `out/android-lab/nox/LabGame.apk` dans OpenTheDoor. Cliquer sur **Observer ce client** et vérifier Nox et le package. Choisir **Configurer l’observation Android** si nécessaire. Installer PCAPdroid depuis la page officielle présentée, puis **Vérifier mes émulateurs**. Utiliser une instance sans autre VPN, redirection ou blocage actif.
3. Choisir **Analyse approfondie des messages** pour ce test. Démarrer. Accepter les demandes affichées dans Android uniquement si le périmètre est correct. Attendre l’invitation avant d’ouvrir les applications.
4. Appuyer une fois sur **Envoyer un message de test** dans OTD Lab Game, puis dans OTD Lab Other. Le serveur doit confirmer `LAB_GAME` et `LAB_OTHER`. Examiner les données de l’observation. Rechercher les deux marqueurs sur toute la session. Seul `LAB_GAME` doit y figurer. Sans les deux confirmations côté serveur, le test d’exclusion ne permet pas de conclure.
5. Arrêter, vérifier la fermeture du VPN, rouvrir l’observation et vérifier le contenu. Relancer une nouvelle observation, répéter les envois et relever séparément les nombres de paquets, d’octets, les pertes disponibles et les deux identifiants. Tester ensuite refus et interruption sur l’instance de laboratoire. Ne jamais approuver une demande tardive après annulation.

| APK de cette génération | SHA-256 |
| --- | --- |
| LabGame.apk | `159d7bb9bc5c705ac51a1de7dbc2b627de2985501ddf4420397604fc6d2f0f46` |
| LabOther.apk | `254ac96ce1142bb80f932697e8d683d291d63a4a5c38bc24e53deba3ec001ed9` |

## Reproduire les mesures de développement

Le [script de validation](../scripts/android-lab/Test-Android.ps1) exécute les classes de la distribution, dans un nouveau profil local par essai. Les modes `simulation`, `english` et `refusal` utilisent un fournisseur de test. Le mode `device` vérifie un Nox autorisé et la liaison. Le mode `nox` exige cette passerelle de laboratoire et Npcap. Aucun de ces modes n’installe d’application et aucun ne valide seul la capture PCAPdroid.

Les journaux locaux de référence sont `out/dev92-device-windows-release.log`, `out/dev92-nox-windows-release.log`, `out/dev92-loopback-windows-release.log`, `out/dev92-simulation-windows-release.log`, `out/dev92-english-windows-release.log` et `out/dev92-refusal-windows-release.log`. Les dossiers homonymes contiennent les projets de test. `out/dev92-nat.log` vérifie la destination de contrôle depuis Nox et `out/dev92-labwindowsmoke-confirm.log` les deux marqueurs du serveur Windows.
