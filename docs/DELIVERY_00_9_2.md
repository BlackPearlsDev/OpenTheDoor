# Livraison 00.9.2 · OpenTheDoor 3.0.0-dev.9.2

27 décembre 2026 · Windows x64 · base Git locale `917ed7f`

**Version portable prête pour la recette. Validation du direct par application bloquée.** Sur le Nox disponible, le jeu de contrôle et PCAPdroid sont absents. Aucune installation ni autorisation Android effectuée à la place du propriétaire. La liaison avec Nox fonctionne. La réception ciblée, l’exclusion d’une autre application et la reprise avec le véritable fournisseur restent à mesurer. La phase 00.10 demeure suspendue.

[Essayer avec Nox](ANDROID_LIVE_CAPTURE.md) · [Mesures, captures d’écran et recette à deux applications](ANDROID_CAPTURE_VALIDATION.md) · [Compatibilité et sources](EMULATOR_COMPATIBILITY.md) · [Démarrage FR](QUICK_START_FR.md) · [Quick start EN](QUICK_START_EN.md)

## Ouvrir la version livrée

Sur cette machine, ouvrir `E:\Logiciel_Dofus\java-2023-06\OpenTheDoor\out\OpenTheDoor\OpenTheDoor.exe`. Ailleurs, décompresser l’archive complète avant d’ouvrir l’exécutable. Java est inclus.

1. Démarrer Nox, déposer l’APK autorisé et choisir **Analyser mon jeu → Observer ce client**. Vérifier l’instance, le package et la version.
2. Suivre l’action proposée. Si le jeu manque, contrôler le fichier et l’appareil avant de confirmer l’installation. Si PCAPdroid manque, **Configurer l’observation Android** ouvre sa page officielle après accord. Installer dans Android et choisir **Vérifier mes émulateurs**. Utiliser une instance de test sans VPN concurrent, blocage ou redirection active.
3. Conserver les **Informations de connexion** ou autoriser **Analyse approfondie des messages** pour inspecter les octets accessibles. Cliquer sur **Démarrer l’observation de mon jeu**. Confirmer **Autoriser** dans PCAPdroid puis **OK** si Android demande l’accès VPN. Attendre l’invitation avant de lancer le jeu dans Nox.
4. Faire une action en ligne. Vérifier les compteurs, examiner une ligne, revenir au direct et arrêter. Vérifier aussi la fermeture du VPN, surtout après une interruption. L’assistant de diagnostic indique la prochaine vérification.

**Deux clics depuis les résultats** mesurés en simulation après préparation, avec appareil préidentifié, même version et réglage par défaut. Le choix de conserver les octets ajoute un clic. Les éventuels choix d’instance et autorisations Android ainsi que le lancement du jeu sont séparés. Aucune saisie d’IP ou de port, aucun transfert manuel de PCAP pour ce parcours.

## Pourquoi la version précédente s’arrêtait à un fichier

En dev.9.1, le plan d’un APK aboutissait à la méthode Android. L’inventaire comptait des transports ADB joignables. Il n’associait ni instance choisie ni application installée à une source de capture. Le guide regroupait ensuite Android et l’import de fichier. L’outil complet ouvrait aussi le sélecteur. Le direct du moteur se limitait aux interfaces Windows de Npcap. Aucun service ne pouvait demander l’observation à Android puis recevoir un flux continu. Sur Nox, la traduction d’adresses empêche d’en déduire le package à partir du trafic Windows seul.

## Changements livrés

| Ensemble de fichiers | Changement |
| --- | --- |
| `src/openthedoor/android`, `discovery/nativecap/NoxWindows` et `WinApi` | Inventaire local ADB, distinction entre installation, exécution et accès, contrôle du jeu et du fournisseur. Choix de l’appareil. Installation confirmée d’un APK seul, sans remplacement. Contrôle du fichier et de l’identité au démarrage |
| `AndroidPlan`, `AndroidLive` | Préparation selon l’état réel. Demande à PCAPdroid ciblée sur un package. Vérification du chemin local par jeton puis liaison TCP inverse ADB temporaire. Service et connexion requis avant le lancement du jeu. Demande d’arrêt limitée au service identifié |
| `discovery/AndroidPcap`, `CaptureService`, `pcap/PcapReader`, `storage/Capture*`, `DiscoveryStore` et `ObservationStatus` | Acquisition progressive PCAP 2.4, Ethernet ou IP brut, horodatage, limitation de charge et état des pertes. Stockage par projet dans le schéma 10, inspection des preuves et des flux, choix de conservation appliqué à l’écriture |
| `desktop/AndroidPreparation`, `AndroidObservation`, `GuideMonitor`, `GuidedPane`, `ObservePanel` et `DiscoveryDetails` | Étape Préparer et suivi dans le guide, accès depuis les outils complets, aide au diagnostic, destinations et rapprochement avec les indices statiques. L’import PCAP ou PCAPNG est dans le volet secondaire |
| `messagesAndroid`, `messagesGuide`, `messagesDiscovery`, `messagesObserve` et `messagesTools` | Messages français et anglais. Les deux modes d’enregistrement remplacent la case ambiguë |
| `src/test`, `scripts/android-lab` et `scripts/validation/GuidedJourneys.java` | Tests du fournisseur, de l’inventaire, de la conservation et des échecs. Deux APK témoins et un récepteur visuel local séparés de l’image portable |
| `pom.xml`, `core/Workbench`, `scripts/package-windows.ps1` et guides | Version, documentation intégrée, décisions, sécurité, feuille de route et critères de recette |

Le direct par application utilise l’[API publique PCAPdroid](https://github.com/emanuele-f/PCAPdroid/blob/master/docs/app_api.md) et le serveur ADB local existant. TCP conserve l’ordre des trames. Le [tableau de compatibilité](EMULATOR_COMPATIBILITY.md) précise les versions, les licences et les solutions étudiées. PCAPdroid, ADB et Npcap ne sont pas redistribués. Npcap reste une autre méthode facultative, sur interface choisie, adresse numérique, port et transport explicites. D’autres programmes peuvent partager cette destination.

### Limites et protections

- Le filtre par package est demandé au fournisseur. Les correspondances avec les adresses et ports de l’APK sont des indices. Elles ne prouvent pas l’origine d’un paquet. Les destinations inconnues restent possibles. Le lecteur examine jusqu’à 512 indices et 256 flux récents pour les rapprochements.
- Profil Android principal, 16 transports ADB locaux au maximum. Sur cette machine, NoxPlayer 7.0.6.2 avec Android 7.1.2 API 25 est accessible. La compatibilité du VPN avec cette instance et son architecture reste à essayer. Un identifiant partagé détecté bloque le ciblage. Une version différente demande un accord.
- Le code demande une capture sans root, déchiffrement TLS, proxy SOCKS ni blocage QUIC ou DNS privé. Les règles personnelles de PCAPdroid doivent être contrôlées dans l’application. L’arrêt ou le refus peut exiger une vérification Android. Aucun certificat, pare-feu, réglage DNS ou fichier APK modifié.
- Collecte sur la boucle locale, file plafonnée à 4 096 paquets et 8 Mio, trames limitées à 65 535 octets. Maximum de 10 minutes, préparation incluse, et 64 Mio par observation Android. Attente du fournisseur limitée à 90 secondes. Une perte non communiquée reste inconnue. Les rejets et erreurs locales sont séparés.
- Les métadonnées peuvent contenir des noms visibles et des destinations privées. Les corps de trames ne sont enregistrés dans le projet qu’avec le choix approfondi. Le masquage de l’inspecteur est indépendant. L’historique propre à PCAPdroid reste sous son contrôle. L’empreinte de l’identifiant ADB et le package demandé restent privés. Voir [confidentialité](CAPTURE_PRIVACY.md).

## Résultats des contrôles

| Contrôle | Verdict | Mesure |
| --- | --- | --- |
| Recette réelle dev.9.1 | **FAIL** | Nox détecté, aucun chemin pour le direct Android |
| Nox réel et trafic du laboratoire | **PASS** | Liaison bidirectionnelle. Deux sessions Npcap de 9 trames chacune, 872 octets en tout, marqueurs retrouvés et réouverture vérifiée |
| Flux synthétique via Nox réel | **PASS** | Deux fois 10 trames par ADB, politique de conservation et octets vérifiés. Pertes amont inconnues |
| Jeu installé et PCAPdroid réels | **NOT TESTED** | 0 paquet attribué. Installations et autorisations indispensables. Deuxième application, filtrage, arrêt et reprise à vérifier |
| Parcours simulés | **PASS** | Départ, données reçues avant l’arrêt, inspection, diagnostic, deux sessions, cas négatifs et nouvelle observation après rupture. [Détail des preuves](ANDROID_CAPTURE_VALIDATION.md) |
| Référence et version distribuée | **PASS** | 492/492 en dev.9.1, puis 512/512 sur la distribution dont les 492 noms historiques. 0 échec, 0 erreur, 0 ignoré. Analyse, six transports, inspection, laboratoire, scénarios, SQLite et exports couverts par la suite |
| Parcours guidés et ergonomie | **PASS** sur scénarios contrôlés | A à H, démo, dossier, mode passif, reprise dans une seconde JVM. Clavier et focus contrôlés par les sondes JavaFX. FR sombre et EN clair, dimensions demandées de 1280 × 720, 1366 × 768, 1920 × 1080 et 2560 × 1440. Captures relues. **NOT TESTED** pour une recette humaine complète et un lecteur d’écran |
| Charge et reprise | **PASS** | Référence inchangée de 100 000 événements. 1 000 000 conservés en 92,983 s, dernière page de 50 éléments disponible en 59,9 ms. 300 000 en charge continue. Rejets attendus en saturation, panne d’écriture et disque plein. Mesure sur la compilation candidate |
| Annulation du scanner | **PASS** | 4 tests, réglages de 40 redémarrages et 300 courses d’annulation |
| Migration depuis dev.8 | **PASS** | 50 tables préservées, 5 nouvelles vides, 2 restaurations, 3 preuves, préférences identiques, récupération WAL, retour arrière sur erreur |
| Écoute et serveur exporté | **PASS** | UDP guidé natif sur boucle locale. Serveur indépendant, 9 tests hors ligne, 2 clients simultanés, 12/12 trames entières |
| Langues et dépendances | **PASS** | 2 641 clés par langue, 22 bibliothèques d’exécution identiques. Aucun résultat OSV pour les 34 coordonnées Maven vérifiées. Vérification limitée à cette requête |
| Distribution | **PASS** | Deux extractions, ouverture et fermeture de l’interface et de l’éditeur classique, projet existant, CLI, analyse, exports, neuf cas serveur et neuf vecteurs de protocole. 255 fichiers identiques entre ZIP et image. Onze empreintes ZIP contrôlées |
| Données et publication | **PASS** | Profils isolés, configuration personnelle intacte, images précédentes conservées. Aucun commit, envoi distant ou publication |

Les essais intermédiaires ont révélé un accès incorrect à la constante du fournisseur, la perte possible du premier caractère sur le terminal Nox et des attentes erronées des sondes graphiques. Le contrôle initial de la fenêtre du laboratoire suivait le lanceur au lieu du processus de la fenêtre. Ces défauts ont été corrigés et les contrôles concernés ont été relancés. Les deux marqueurs du serveur ont été vérifiés depuis Windows. Cette mesure est distincte du test d’attribution Android.

## Reproduction technique

Depuis la racine, JDK 21 x64 et bureau Windows interactif. Les répertoires isolent les compilations. La référence a été mesurée sur les sources dev.9.1 avant les modifications. Le script de charge utilise `target/candidate92` après une compilation propre de cette cible.

```powershell
.\mvnw.cmd -o -B -ntp "-Dotd.buildDirectory=target/verify92" "-Dotd.ui=true" clean verify
.\mvnw.cmd -o -B -ntp "-Dotd.buildDirectory=target/restart92" "-Dtest=ScannerRestartTest" "-Dotd.ui=true" "-Dotd.restartRounds=40" "-Dotd.scannerRaceRounds=300" clean test
.\scripts\benchmark.ps1 -Jdk out/tools/jdk-21.0.13.1+2 -Build target/candidate92 -TestDesktop
.\scripts\audit-dependencies.ps1
.\scripts\package-windows.ps1 -Jdk out/tools/jdk-21.0.13.1+2 -TestDesktop
.\scripts\test-portable.ps1
.\scripts\validation\RunGuidedJourneys.ps1 -BuildDirectory target/windows-release -SmallWindow
.\scripts\validation\TestServerExport.ps1 -Jdk out/tools/jdk-21.0.13.1+2
.\scripts\android-lab\Test-Android.ps1 -Jdk out/tools/jdk-21.0.13.1+2 -Mode simulation
```

La sonde `scripts/validation/ServerUpgrade.java` crée une base de test en dev.8 puis la vérifie avec la version livrée. Les mesures Android réelles demandent les modes explicites décrits dans le [laboratoire](../scripts/android-lab/README.md). Les traces de référence se trouvent sous `out/dev92-*.log`, en particulier `dev92-baseline92.log`, `dev92-package.log`, `dev92-gates.log`, `dev92-portable.log`, `dev92-migrate-windows-release.log` et `dev92-export.log`. Résultats du banc dans `out/capture-20261227-174646`. Aucun projet privé dans la distribution.

## Livrables

- `out/OpenTheDoor/OpenTheDoor.exe`
- `out/OpenTheDoor-3.0.0-dev.9.2-windows-x64.zip` · 66 910 912 octets
- `out/OpenTheDoor-3.0.0-dev.9.2-windows-x64.zip.sha256`
- SHA-256 `3217f27bdbea4931f90cd9cfad33abf79d719fa4015fbddff5ed7059a2a6cf11`
- Ancienne image dans `out/OpenTheDoor-previous-20261227-175832` et dix archives précédentes conservées.

**Commit proposé** — `feat(android): guide per-app observation over local ADB and stream PCAP into the inspector`

**Prochaine tâche** — Terminer la [recette sur les deux applications](ANDROID_CAPTURE_VALIDATION.md) avec le propriétaire. Maintenir les plugins en pause jusqu’à validation humaine. Configuration recommandée pour cette vérification, `gpt-6.3-astra` avec raisonnement `high` pour l’intégration et la sécurité, `medium` pour les retouches de présentation indépendantes.
