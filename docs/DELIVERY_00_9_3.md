# Livraison 00.9.3 · OpenTheDoor 3.0.0-dev.9.3

27 décembre 2026 · Windows x64 · base locale `b5d617d`

**Version portable prête pour la recette humaine.** Le premier JSON du client Windows de laboratoire se lit en quatre clics après le dépôt. Un nouvel essai identique en demande deux, sélection comprise. Les essais Nox distinguent la communication réelle avec l’émulateur, le fournisseur simulé et la capture par application. Cette dernière reste à valider sur cette version. **Phase 00.10 suspendue.**

[Démarrage rapide](QUICK_START_FR.md) · [Mes messages](SIMPLE_WORKSPACE.md) · [Lecture automatique](AUTOMATIC_PACKET_ANALYSIS.md) · [Confidentialité](CAPTURE_PRIVACY.md) · [Direct Android](ANDROID_LIVE_CAPTURE.md)

## Essayer la version

Depuis le dépôt, ouvrir `out/OpenTheDoor/OpenTheDoor.exe`. Ailleurs, extraire intégralement `out/OpenTheDoor-3.0.0-dev.9.3-windows-x64.zip` avant de lancer OpenTheDoor. Java est inclus.

1. Déposer l’APK, l’EXE ou le dossier du jeu dans **Vue d’ensemble**. Cliquer sur **Analyser et observer**. Un dépôt seul ne lance aucun programme et n’ouvre aucune écoute.
2. Relire le périmètre. Pour étudier les messages, choisir **Analyse approfondie des messages** puis autoriser le démarrage. Les octets accessibles peuvent contenir des informations privées. Par défaut, **Informations de connexion** les écarte définitivement.
3. Si Android le demande, autoriser la capture dans l’émulateur. Attendre le signal, lancer le jeu soi-même et faire une action en ligne. Cliquer sur un message pour lire ce qui est disponible. Terminer avec **Arrêter**.

## Nombre d’actions

Le dépôt, le lancement manuel du jeu et les autorisations du système sont comptés séparément. La cible de laboratoire est unique et les prérequis sont disponibles. Le décompte historique vient du [parcours précédent](DELIVERY_00_9_2.md), des [essais du guide](USABILITY_TESTS.md) et de ses commandes. Il donne une borne basse jusqu’aux octets. Il ne chiffre pas un décodage manuel dans le laboratoire.

| Depuis le dépôt | Avant, guide 00.9.2 | Maintenant, écran unique |
| --- | --- | --- |
| Premier démarrage, informations de connexion | 3 clics | 2 clics |
| Premier démarrage avec contenu | 4 clics | 3 clics |
| Lire du contenu après le démarrage | Au moins 2 actions pour examiner et révéler, puis suivi et décodage selon le flux | 1 sélection pour le JSON reconstitué et mis en forme |
| Total avec contenu | Au moins 6 actions | **4 clics**, aucun menu |
| Essai identique encore autorisé | Non mesuré | **1 clic** pour redémarrer, **1** pour lire |

La trace Windows contient le dépôt, **Analyser et observer**, le choix de conservation, la confirmation et la sélection du JSON. Un nouveau dépôt du même fichier vérifié dans la même fenêtre réutilise également l’accord. Le projet reste celui que l’utilisateur a choisi. En l’absence de projet, le bureau crée un projet local. Le contenu de chaque observation est séparé. Aucun accord n’est restauré au démarrage. Un changement de cible ou de version peut ajouter une confirmation. Les installations, le choix entre plusieurs appareils et les demandes Android varient selon le poste.

## Captures de l’application

[Comparer les écrans dans la galerie hors ligne](ux/00.9.3/index.html). Captures JavaFX de fenêtres réelles. Les noms, adresses et contenus sont des données de laboratoire. Les vues Android indiquées comme simulées utilisent un fournisseur de test.

| Avant | Après |
| --- | --- |
| [Direct avec barre en sept étapes](ux/00.9.2/simulation-live.png) et [inspecteur](ux/00.9.2/simulation-inspector.png) | [Même source Android simulée dans Mes messages](ux/00.9.3/simulation-live.png) |
| Dépôt et préparation | [Accueil](ux/00.9.3/windows-empty.png) · [Client déposé](ux/00.9.3/windows-ready.png) · [Consentement](ux/00.9.3/windows-consent.png) · [Attente](ux/00.9.3/windows-listening.png) |
| Lecture et contrôle | [JSON](ux/00.9.3/windows-json.png) · [GZIP](ux/00.9.3/windows-gzip.png) · [Binaire](ux/00.9.3/windows-binary.png) · [Exemple TLS synthétique](ux/00.9.3/windows-encrypted.png) · [Découvertes](ux/00.9.3/windows-findings.png) |
| Confidentialité et sessions | [Sans contenu](ux/00.9.3/windows-metadata.png) · [Arrêt](ux/00.9.3/windows-stopped.png) · [Réouverture](ux/00.9.3/windows-history.png) · [Anglais clair](ux/00.9.3/english-history.png) |
| Préparation Android simulée | [Fournisseur absent](ux/00.9.3/simulation-no-provider.png) · [Accord](ux/00.9.3/simulation-approval.png) · [Attente](ux/00.9.3/simulation-waiting.png) · [Version différente](ux/00.9.3/simulation-mismatch.png) |
| Terminal Nox réel | [Réception du JSON de contrôle sur l’écoute Windows](ux/00.9.3/nox-received.png) |

![Message JSON reconstitué dans la vue simple](ux/00.9.3/windows-json.png)

## Ce qui fonctionne automatiquement

- L’écran orchestre l’analyse existante, la recherche d’indices et le choix d’une méthode. Il présente le périmètre avant le démarrage. En cas d’ambiguïté, l’utilisateur garde le choix. L’écoute locale ne reçoit que ce qui lui est adressé. La capture passive filtrée Windows peut inclure d’autres programmes partageant la même destination.
- L’enregistreur sauvegarde d’abord les éléments autorisés. Un lecteur indépendant traite les données disponibles, regroupe les flux et réassemble TCP dans les deux sens. Retransmissions, trous et conflits limitent l’interprétation. Les acquittements sans contenu disparaissent de la vue simplifiée quand les en-têtes sont disponibles. **Paquets bruts** conserve l’accès à la source enregistrée.
- La liste affiche les formats reconnus, les fragments, les blocs inconnus et les échanges chiffrés. Une sélection affiche le détail. Les valeurs suspectes sont masquées. Leur détection peut être imparfaite. La case **Données sensibles** demande un accord local. Copier utilise le presse-papiers du système.
- Les filtres, les découvertes, le diagnostic et la console se trouvent sur le même écran. Les sens A et B restent indépendants des rôles supposés. Le mode expert et le tutoriel sont facultatifs. Les outils avancés utilisent la même observation.
- L’export **Codex** produit localement un résumé filtré de la fenêtre et des indices. La sélection explicite ajoute le résumé du message choisi. Aucun octet brut ni valeur privée décodée dans ce format. Les tailles, comptes et protocoles peuvent rester reconnaissables. L’export expert V8 demeure accessible.

## Formats éprouvés et limites

Sur des données de test, la suite couvre ASCII, UTF-8 et UTF-16, JSON et XML validés, HTTP, DNS, WebSocket accessible, GZIP, ZLIB et DEFLATE avec indice explicite. L’assemblage et le décodage n’interprètent automatiquement un profil du laboratoire qu’avec une association pertinente, une validation sur corpus et un résultat complet. Une longueur plausible seule reste une hypothèse. Le JSON fragmenté et le GZIP contenant du JSON ont aussi été lus directement dans la fenêtre Windows. Les blocs inconnus restent en HEX et ASCII. TLS reste opaque.

Le lecteur traite les 512 événements récents, jusqu’à 2 Mio au total et 1 Mio par élément, pour 512 lignes au maximum. Une structure dont le début est sorti de la fenêtre peut être incomplète. Le détail, les essais de profils et la décompression sont bornés. Le nombre dans l’historique reflète la dernière fenêtre analysée. Les 1 000 observations référencées les plus récentes sont proposées dans cette liste. Les sources précédentes restent dans les outils avancés. Voir les [limites détaillées](AUTOMATIC_PACKET_ANALYSIS.md).

## Recette et non-régression

| Contrôle | Verdict | Mesure |
| --- | --- | --- |
| Windows, client de laboratoire | **PASS** | Fichier PE généré sans code ni point d’entrée et client TCP Java séparé. Aucune exécution du fichier. Dépôt sans écoute. Attente réelle de dix secondes sans ligne inventée. Deux lectures pour un JSON de 87 octets. GZIP, bloc binaire, texte, enveloppe TLS synthétique, filtre, diagnostic et vue brute vérifiés |
| Continuité et confidentialité | **PASS** | Message reçu pendant le mode expert et lu au retour. Quatre essais distincts, réouverture sans écoute. Réimport identique autorisé en un clic. Modification du fichier suivie d’une nouvelle demande, informations de connexion par défaut et aucun contenu affiché |
| Windows, capture locale réelle | **PASS** | Npcap limité à des ports de contrôle sur 127.0.0.1. Datagramme UDP de 36 octets retrouvé identique. Aller-retour TLS 1.3 réel, 39 trames, aucune perte rapportée, deux blocs opaques, marqueur absent du détail. Identité éphémère locale, aucune installation de certificat |
| Nox réel, prérequis | **PASS** | NoxPlayer 7.0.6.2, Android 7.1.2 API 25, une instance accessible, PCAPdroid 2.0.5 code 98 installé. Identité et version des APK et du XAPK de contrôle vérifiées. Liaison locale testée. L’absence du jeu bloque l’observation |
| Nox réel, transport | **PASS** | Deux envois contrôlés par le client TCP du terminal Android, deux observations distinctes, JSON `NOX_LAB` avec score 42. Dans un essai indépendant, deux observations Npcap de neuf trames chacune, 436 octets par essai et zéro perte rapportée. Ce sont des échanges de laboratoire reçus côté Windows |
| Android, données synthétiques | **PASS** | Dix trames ont produit deux messages DNS et deux messages HTTP dans la vue simple. Fournisseur manquant, alternative à la boutique, reprise et blocage sur version modifiée contrôlés. Deux flux PCAP de dix trames chacun transmis séparément via le vrai Nox, avec puis sans conservation. Perte amont inconnue |
| Nox, jeu ciblé avec le vrai PCAPdroid | **NOT TESTED** | Les deux applications de contrôle sont absentes. Aucune installation, autorisation VPN ou exécution d’un jeu personnel. L’essai réel signalé par le propriétaire sur la 00.9.2 ne valide pas cette livraison. Filtrage exclusif et arrêt réel du VPN à confirmer |
| Référence et distribution | **PASS** | 512/512 sur la base dev.9.2, 535/535 sur la version livrée, aucun échec, aucune erreur et aucun test ignoré. Les 512 couples classe et nom sont présents. Les six transports, l’intégrité des flux, les profils et les scénarios figurent dans la suite |
| Affichage | **PASS** sur sondes | Français sombre et anglais clair, dimensions demandées 1280 × 720, 1366 × 768, 1920 × 1080 et 2560 × 1440. Sélection au clavier, focus, agrandissement et réduction de la console, captures relues. Guide facultatif A à H, démo, plan passif, dossier et reprise dans une seconde JVM. **NOT TESTED** pour une recette humaine complète, les lecteurs d’écran et une carte réseau externe |
| Charge du collecteur | **PASS** | Sur la compilation propre `target/check93`, `LoadCheck.java` inchangé, 100 000 événements de référence sans perte. 1 000 000 enregistrés en 101,218 s, dernière page en 71 ms. 300 000 en charge continue. Rejets attendus et comptabilisés sur panne d’écriture, saturation et disque plein |
| Lecture automatique | **PASS** sur corpus généré | Sur la sonde de développement, 60 000 événements DNS persistés, fenêtre de 512 lignes en 27 ms de médiane après initialisation. Mesure de 468 ms sur de nombreux flux TCP indépendants. La vue peut prendre du retard sur l’enregistrement |
| Annulation et migration | **PASS** | 40 redémarrages et 300 courses d’annulation configurés, 4 tests réussis. Base dev.8 migrée du schéma 9 au 10, 50 tables conservées, 5 nouvelles vides, 2 restaurations, 3 preuves, préférences identiques, récupération WAL et retour arrière sur erreur |
| Serveur autonome | **PASS** | Projet Java exporté et compilé indépendamment, 9 tests hors ligne, 2 clients simultanés, 12 trames entières sur 12, compteurs distincts |
| Ressources et dépendances | **PASS** | 15 paires de ressources, 2 738 clés par langue. 22 bibliothèques d’exécution identiques à la référence. La requête OSV n’a renvoyé aucun signalement sur les 34 coordonnées Maven contrôlées. Cette mesure est limitée à la requête |
| Distribution portable | **PASS** | CLI et bureau sans Java système, éditeur classique, redémarrage avec projet et préférences, analyse d’archive, import et export des profils et scénarios, 9 vecteurs du laboratoire, 9 cas serveur, 75 entrées Codex V8 et refus de configuration invalide. 261 fichiers identiques entre image et extraction. 12 empreintes d’archives vérifiées |

### Incidents rencontrés

Une première compilation de travail a échoué sur un type JavaFX. Une autre a perdu la console technique attendue par le test de redémarrage du scanner. Les deux consoles sont désormais distinctes et les contrôles ont été rejoués. La première sonde Nox a rencontré une commande refusée puis une fermeture de canal trop précoce. Elle envoie maintenant un message fixe sur l’entrée du client de contrôle. Les restrictions ADB sont inchangées. Les sondes attendent aussi la présence effective de la table.

Le premier contrôle portable sous charge a expiré en attendant la fenêtre classique. Le même script relancé sur la même archive a réussi. La relecture des captures a révélé que le premier fragment ASCII pouvait empêcher l’annonce ultérieure du JSON. La console distingue maintenant le fragment du document reconnu. Une assertion vérifie cette annonce. Lors du contrôle final, SQLite a signalé un fichier temporaire de bibliothèque encore verrouillé pendant les essais simultanés. Les contrôles ont réussi. Un nouveau contrôle de l’archive dans un dossier temporaire isolé a réussi sans ce signalement.

## Fichiers et vérification

| Ensemble | Rôle |
| --- | --- |
| `desktop/SimpleWorkspace`, `SimpleMessages`, `Workspace`, `GuidedPane`, `GuideMonitor` | Écran unique, consentement, historique, lecture asynchrone, console, passage aux outils partagés |
| `desktop/AndroidPreparation`, `AndroidObservation` et `android/AndroidDevices` | Vérification de l’appareil, alternative officielle à la boutique et reprise conditionnelle |
| `inspection/auto/AutoDecode` et `AutoView`, `storage/AutoWindow`, `AutoMessages` et `AutoProfiles` | Reconstruction et présentation bornées à partir des enregistrements persistés |
| `storage/SimpleHistory`, `SimpleExport` | Signets privés et export local filtré, sans migration supplémentaire |
| `resources/openthedoor/desktop`, `pom.xml`, `core/Workbench` et `scripts/package-windows.ps1` | Libellés anglais et français, thèmes, version et documentation embarquée |
| `src/test`, `scripts/validation` et `scripts/android-lab` | Non-régression, données de contrôle, captures d’écran, transport, TLS et vérifications Android |
| `AGENTS.md`, mission, architecture, décisions, sécurité, feuille de route, journal, guides et galerie | Règle permanente du parcours unique et critères de recette |

Depuis la racine avec JDK 21, bureau Windows interactif et données de laboratoire. Chaque scénario utilise un profil temporaire. Les anciens dossiers de compilation doivent être préservés si l’on veut conserver leurs rapports.

```powershell
.\mvnw.cmd -o -B -ntp "-Dotd.buildDirectory=target/check93" "-Dotd.ui=true" clean verify
.\mvnw.cmd -o -B -ntp "-Dotd.buildDirectory=target/restart93" "-Dtest=ScannerRestartTest" "-Dotd.ui=true" "-Dotd.restartRounds=40" "-Dotd.scannerRaceRounds=300" clean test
.\scripts\benchmark.ps1 -Jdk out/tools/jdk-21.0.13.1+2 -Build target/check93 -TestDesktop
.\scripts\audit-dependencies.ps1
.\scripts\package-windows.ps1 -Jdk out/tools/jdk-21.0.13.1+2 -TestDesktop
.\scripts\test-portable.ps1
.\scripts\validation\Test-Simple.ps1 -Mode windows
.\scripts\validation\Test-Simple.ps1 -Mode english
.\scripts\validation\Test-Simple.ps1 -Mode english -Width 2560 -Height 1440
.\scripts\validation\Test-Simple.ps1 -Mode simulation
.\scripts\validation\RunGuidedJourneys.ps1 -BuildDirectory target/windows-release -SmallWindow
.\scripts\validation\TestServerExport.ps1 -Jdk out/tools/jdk-21.0.13.1+2
```

Le test de simulation utilise `out/android-lab/nox/LabGame.apk`. Sur l’instance autorisée et la passerelle du [laboratoire Nox](../scripts/android-lab/README.md), les modes explicites `device` et `nox` de `Test-Simple.ps1` vérifient les prérequis et le transport. Le mode `nox` de `Test-Android.ps1` contrôle les échanges sur la boucle locale et les données de synthèse par ADB. Les sondes `SimpleTls --loopback`, `ObserveLoopback --loopback`, `Preflight93 --nox-probe` et `ServerUpgrade create` puis `verify` utilisent des répertoires neufs. Traces locales sous `out/dev93-*.log` et `out/capture-20261227-202554`. Les fichiers de profil et de capture restent en dehors du dépôt et de la distribution.

## Livrables

- `out/OpenTheDoor/OpenTheDoor.exe`
- `out/OpenTheDoor-3.0.0-dev.9.3-windows-x64.zip` · 67 029 533 octets
- `out/OpenTheDoor-3.0.0-dev.9.3-windows-x64.zip.sha256`
- SHA-256 `71fc7dee24c8f1ba89164b565484fdfdb42a7c3464cb24333fb86f286f6cca50`
- Image dev.9.2 conservée dans `out/OpenTheDoor-previous-20261227-203134`. Onze archives antérieures préservées. Aucun commit ni publication.

**Commit proposé** — `feat(desktop): unify observation and automatic message analysis in one workspace`

**Prochaine vérification** — Refaire la [recette avec les deux applications de laboratoire](../scripts/android-lab/README.md) dans Nox, après installation et autorisations par le propriétaire. Vérifier la réception du marqueur du jeu, l’exclusion du témoin, l’arrêt, le nouvel essai et la lecture sans quitter l’écran. Maintenir 00.10 en pause. Pour cette intégration, modèle recommandé `gpt-6.3-astra` avec raisonnement `high`, puis `medium` pour les retouches visuelles isolées.
