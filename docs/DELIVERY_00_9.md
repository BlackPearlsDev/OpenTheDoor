# Livraison 00.9 · OpenTheDoor 3.0.0-dev.9

27 décembre 2026 · Windows x64 · **GO conditionnel** pour concevoir et essayer des serveurs locaux avec des clients contrôlés. Les essais de cette phase ne suffisent pas à certifier un réseau réel, une autre installation Windows ou le comportement métier d’un jeu.

## Recette utilisateur

1. Lancez `E:\Logiciel_Dofus\java-2023-06\OpenTheDoor\out\OpenTheDoor\OpenTheDoor.exe`. Si vous utilisez l’archive, extrayez le dossier entier.
2. Choisissez **Serveurs → Démarrer → Démo Orbite → Enregistrer**. Dans **Tests**, cliquez sur **Lancer les tests**. Le résultat attendu est **PASS 9/9**. Aucun port ne s’ouvre pendant cet essai.
3. Dans **Simulateur**, sélectionnez **READY / 2**. Avancez avec **Pas à pas**, puis **Exécuter ou reprendre**. Le résultat attendu est `00 01 81` et l’état READY. Continuez avec PING, INC et GET dans la même session. Après un seul INC, GET doit répondre `00 05 83 00 00 00 01`. Double-cliquez sur une transition pour atteindre le bloc.
4. Pour votre propre serveur, revenez dans **Démarrer**, gardez PING et PONG ou changez-les, puis choisissez **Créer et simuler**. Modifiez le bloc de réponse, observez l’échec du test si la valeur a changé et adaptez la règle ou l’attente. Enregistrez la nouvelle version.
5. Pour recevoir de vrais échanges de test, confirmez **En direct → Démarrer**. Relevez le port attribué sur 127.0.0.1. Utilisez le client de test. Pour le modèle TCP PING, transmettez `50 49 4e 47 0d 0a` en HEX. Activez au préalable la conservation des octets uniquement si nécessaire. Examinez la connexion, puis arrêtez l’écoute.
6. Dans **Fichiers et historique**, choisissez **Projet autonome Java 21** et **Tout sélectionner** pour inclure les cas synthétiques. Relisez le contenu, exportez, puis suivez le [guide du projet autonome](SERVER_EXPORTER.md).

Pour l’ancien parcours depuis un EXE ou un APK, choisissez **Analyser un EXE ou un APK → Observer ce client**. Vérifiez le protocole et le port proposés. Une écoute locale reçoit uniquement ce qu’un client configuré lui adresse. Pour du trafic existant, utilisez une observation autorisée et ciblée, ou importez une capture Android. Ouvrez ensuite **Inspecteur de paquets → Comprendre ce flux**, enregistrez le profil puis choisissez **Créer un scénario serveur de test** dans Protocol Lab. Le profil transféré conserve sa version. Le scénario initial reste sans réponse. Aucune redirection, exécution de client importé, déduction automatique de règles métier ou levée de protection.

## Contenu livré et intégration

- [Assistant et éditeur](VISUAL_SERVER_BUILDER.md) dans `src/openthedoor/desktop/Server*` et ressources bilingues. Neuf modèles, gestion par projet, graphe interactif, sélection multiple, liens, déplacement, zoom, grille, recherche, disposition, copie, annulation et rétablissement. Gestion des états, variables, réponses, versions, archives, historique et collections. [Guide pas à pas](SERVER_BUILDER_USER_GUIDE_FR.md).
- [Définition versionnée](SCENARIO_DEFINITION_FORMAT.md), compilateur, [interpréteur](SCENARIO_ENGINE.md), curseur pas à pas, tests, comparaison et export dans `src/openthedoor/scenario`. Une définition immuable pilote les formulaires et le comportement exécuté. Priorité explicite, rejet des ambiguïtés et cycles, budgets par événement, annulation et publication atomique. [Portées et types](SESSION_CONTEXT.md), [transitions](STATE_MACHINE_ENGINE.md) et [référence des blocs](SCENARIO_NODE_REFERENCE.md).
- Les 22 blocs couvrent START, CONNECT, DISCONNECT, MESSAGE, HTTP, UDP, WS, TIMEOUT, ERROR, IF, SET, ADD, RESET, STATE, WAIT, LOG, SEND, CLOSE, STOP, FAIL, POINT et COMMENT. Décodage à l’entrée, champs, conversion typée et longueur via les expressions bornées, encodage par SEND. Réponses texte, JSON, XML, HEX, écho, profil et fichier de test copié en HEX dans la définition.
- [Transports](SCENARIO_TRANSPORTS.md) avec `network/ListenerApplication`, `NetworkService`, gestionnaires Netty existants et `lab/LabFraming`. Les lecteurs, clients, sessions, flux et preuves de l’inspecteur restent les sources des observations. HTTP sans réponse explicite donne 404. Pour HTTPS et WSS, sélectionnez un certificat de test dans l’application.
- [Stockage](SERVER_MIGRATION.md) dans `storage/Server*` et `Database`. Sauvegarde vérifiée avant schéma 10, cinq tables supplémentaires, historique immuable, restauration dans une nouvelle version, données de simulation distinctes des captures. Les compteurs persistants sont facultatifs. Le rapport final et les valeurs persistantes sont enregistrés ensemble.
- [CLI](CLI_REFERENCE.md), [partage V8](CODEX_V8.md), export privé et composants de `distribution/scenario`. La distribution inclut les guides, un schéma et l’exemple fictif. Mise à jour du POM, de la version, des scripts de conditionnement, des tests et des documents de suivi. Aucune dépendance d’exécution ajoutée.

## Contrôles de livraison

| Contrôle | Statut | Preuve |
| --- | --- | --- |
| Référence et compilation | PASS | Base `a0bc3b5`, JDK 21, 428 tests. Première intégration 465. Construction finale 468/468, dont 40 nouveaux tests, aucun échec ni test ignoré. Les 428 noms historiques sont présents. L’assertion CLI sur le nombre de fichiers suit le passage à V8. Le contrôle direct V7 reste en place. |
| Création et édition visuelles | PASS | Assistant, ajout d’un second scénario START → STOP, liaison, prévisualisation HEX, navigation après erreur, annulation, rétablissement, deux versions, écoute et variable. Deux thèmes et deux langues, 920 × 640 et 1280 × 800. |
| Validation et exécution déterministe | PASS | Tests des cycles, références, limites, états, priorités, branches, types, annulation, retour arrière, encodage, décodage, erreurs attendues et inconnus. 17 cas sur les neuf modèles. |
| Simulation, débogueur, tests | PASS | Pas à pas puis reprise, état READY, neuf cas Orbite, comparaison binaire complète, HTTP, nombres et structure JSON, refus d’un test sans critère ou interrompu. [Méthode](SCENARIO_TESTING.md). |
| Isolation et concurrence | PASS | Deux sockets simultanés comparés à deux sessions simulées, compteurs indépendants et fermeture. Essai concurrent de 8 × 100 sessions. Persistance sur consentement et autre serveur vide. Démarrage en attente annulé avant ouverture. |
| Moteur réseau et Protocol Lab | PASS | TCP fragmenté et concaténé, UDP, HTTP, HTTPS, WS et WSS. Clients JDK indépendants. Délai, expiration, profil incompatible et écoute conflictuelle. Transfert depuis le labo sans bloc SEND. |
| Versions, données et migration | PASS | 50 tables préservées, nouvelle sauvegarde, deux restaurations, vérification des preuves, refus d’une base incohérente, annulation d’un conflit et récupération après interruption WAL. Écriture de la v2 après reprise. |
| Protection des données et limites | PASS | Rejet des clés inconnues, doublons, liens non locaux et fichiers trop grands. Exports ne remplaçant pas de fichier. Tests de fuite V8 sur données générées. 22 bibliothèques d’exécution identiques à dev.8, aucune correspondance OSV retournée sur 34 coordonnées Maven au contrôle ponctuel. |
| Export privé, CLI et Codex | PASS | Archive, import en copie, 75 entrées V8 dont douze nouvelles, tests de confidentialité et rapports rattachés à la révision. |
| Serveur Java indépendant | PASS | L’exécutable livré a produit le ZIP autonome en 2 684 ms. Compilation avec le JDK 21 puis Maven hors ligne. Deux exécutions de la suite à 9/9. Deux clients JDK distincts ont validé douze trames complètes, des compteurs de 2 et 1, deux fins de flux et une sortie normale. |
| Mesures historiques et intégrité | PASS | Un million d’événements SQLite, un million de paquets PCAP, un million de segments TCP et un million de corps de chaque type. Même empreinte pour les quatre passages de stockage. Saturation et pannes provoquées avec bilan explicite. |
| Observation, inspection et scanner | PASS | 24 000 datagrammes sur Npcap local, import PCAPNG, parcours guidé de 36 octets utiles, recherche, comparaison, preuves, annotations, annulation et réouverture. 300 relances en concurrence et 40 redémarrages JavaFX. Les 11 formats, 16 marqueurs, positions et encodages ont été vérifiés indépendamment. L’exécutable livré suggère une observation passive HTTPS sur TCP 443 pour Orchid.exe et le parcours Android pour orchid.apk. Deux faux positifs subsistent dans le bruit synthétique de 32 Mio. |
| Interface et traductions | PASS | 2 231 clés par langue dans 11 paires sans doublon. File JavaFX mesurée pendant 100 000 événements. |
| Distribution portable | PASS | Lancement JavaFX puis classique, extraction dans un second dossier, projet et préférences conservés sous un profil temporaire. Pas de Java système dans le PATH. Import, analyse, rapport, suite Orbite, copie et archive V8 vérifiés. Les 245 fichiers installés correspondent au ZIP. |
| Appareils et réseaux externes | NOT TESTED | Android réel, Nox, Android Emulator, Ethernet et Wi-Fi physiques, seconde machine Windows, Windows sans Npcap installé. Aucun appel de capture nécessaire pour simuler et servir. |
| Limites des expériences | NOT TESTED | Coupure électrique, disque physique plein, tous les sélecteurs natifs, variantes Unity supplémentaires, Flash et AIR, signature Windows et charge prolongée en environnement tiers. |

## Mesures et incidents

Voir [les bancs et commandes](SERVER_BENCHMARKS.md), les résultats de [référence](CAPTURE_RESULTS_00_9_BASE.csv), les séries [A](CAPTURE_RESULTS_00_9_A.csv), [B](CAPTURE_RESULTS_00_9_B.csv) et la [mesure isolée](CAPTURE_RESULTS_00_9_ISOLATED.csv).

- Moteur isolé, un million de PING en 1,301 s, 768 698 événements/s, p95 de 1,5 µs, tas échantillonné de 49,2 Mio. Profil avec état et compteur, 29 214/s sur quatre clients et deux moteurs. Les durées varient avec la charge. L’éditeur visible a traité 100 000 messages en 1,981 s avec p95 de la file JavaFX de 0,207 ms.
- Premier banc réseau TCP avec capture brute et SQLite, 10 000 réponses sur 10 000 attendues, huit clients sur deux instances, 918,2 échanges/s, 157,03 Mio de tas échantillonné, p95 de 1,411 ms. Arrêt avec vidange de 4,253 s. Arrêt sous saturation volontaire en 343 ms avec 4 092 trames abandonnées comptabilisées et un client refusé. Nouveau passage sur le JAR final, 10 000 échanges en 10,233 s, 977,2/s, p95 de 1,202 ms, pic échantillonné de 45,04 Mio et fermeture en 4,084 s. Les données en base correspondent aux octets reçus par les clients. Zéro rejet, erreur ou trame incomplète en charge normale. Arrêt sous saturation en 267 ms, 4 093 rejets explicitement comptés.
- SQLite au million, 83,319 s avant modification, 93,539 et 93,780 s avec activité concurrente, 85,516 s en passage isolé, soit +2,6 % par rapport à la référence rejouée. Le débit historique n’est pas garanti. Sur le même poste, import PCAP en 45,151 s, reconstruction en 1,655 s et décodages simple et imbriqué en 352 et 1 065 ms. Le temps de fermeture du banc TCP historique a atteint 16,621 s.
- **FAIL intermédiaires corrigés ou rejoués**. Une initialisation prématurée du panneau de suivi a bloqué une compilation. Elle a été corrigée avant les passages complets. Un contrôle de récupération isolé a rencontré une erreur de lecture UTF-8 d’un journal Windows. La cause n’a pas été reproduite lors de quatre sondes. Le test fixe désormais explicitement l’encodage du processus enfant. Les contrôles intégrés ont réussi. Une erreur de synchronisation du script de mesure a superposé des contrôles à la seconde série SQLite. Un passage supplémentaire isolé est conservé séparément.

## Limites et suite

Les conditions sont des comparaisons bornées. Combinez plusieurs blocs IF pour les branches composées. L’expiration est configurée par écoute. Les sous-scénarios appelables, les groupes persistants et la minicarte ne sont pas fournis. Le graphe permet la sélection multiple et les points de transition. Les structures imbriquées complexes demandent encore une définition JSON. La prévisualisation dynamique utilise le simulateur. L’historique à l’écran couvre 512 événements récents par instance et les extraits privés sont bornés. Les valeurs persistantes sont sauvegardées à l’arrêt normal. Le lanceur Java livré séparément exige le JDK 21 et ne transporte aucun certificat. Pour HTTPS et WSS, utilisez le bureau. La suite Maven de l’export s’exécute par la commande ServerTest séparée.

Conserver au suivi les variations SQLite, les fermetures sous charge, la signature, les appareils et les formats avancés MessagePack, CBOR, BSON, Protocol Buffers, AMF, LZ4, Zstandard et Brotli. Aucune extension tierce, place de marché, intégration MCP, automatisation IA ou redirection automatique développée.

## Distribution et reproductibilité

- Application `out/OpenTheDoor/OpenTheDoor.exe`. Archive `out/OpenTheDoor-3.0.0-dev.9-windows-x64.zip` de 66 681 006 octets, soit 66,68 Mo. Fichier de contrôle adjacent `.zip.sha256`. Empreinte SHA-256 `1d85e0d8a081e0ad005f057057d64a2e5f8dba275274cc3fef45a7c2dcb6ffe0`.
- Exemple autonome `out/Orbite-3.0.0-dev.9-java21.zip` de 18 924 927 octets. Empreinte SHA-256 `226025184b6a61bb3f6c9cdec56ab26d9d1e9df8b8b4b3a16f7e037e4fe637f8`. Les 29 entrées contiennent les composants, les scripts, les notices et les tests fictifs. L’archive ne contient ni JavaFX ni données d’un projet personnel.
- Ancienne installation préservée dans `out/OpenTheDoor-previous-20261227-155321`. Empreintes des huit archives précédentes vérifiées. Licence OpenTheDoor MIT. Avis de l’environnement Java, OpenJFX, Netty, SQLite JDBC, Gson, RE2/J et JNA fournis selon le contenu distribué. Les deux ZIP restent locaux. L’exécutable Windows est non signé.

```powershell
.\mvnw.cmd -o -B -ntp "-Dotd.buildDirectory=target/baseline9" "-Dotd.ui=true" clean verify
.\mvnw.cmd -o -B -ntp "-Dotd.buildDirectory=target/restart9" "-Dtest=ScannerRestartTest" "-Dotd.ui=true" "-Dotd.restartRounds=40" "-Dotd.scannerRaceRounds=300" clean test
.\scripts\validation\Measure.ps1 -Build target/verify9 -Run dev9-confirm
python scripts/validation/CheckStudy.py out/dev9-confirm
.\scripts\package-windows.ps1 -Jdk out/tools/jdk-21.0.13.1+2 -TestDesktop
.\scripts\test-portable.ps1
.\scripts\validation\TestServerExport.ps1 -Jdk out/tools/jdk-21.0.13.1+2
```

Pour la référence, utiliser le dépôt à `a0bc3b5` dans une copie séparée. Pour chaque répétition, employer un nouveau dossier de données. Le test du portable utilise son propre `OPENTHEDOOR_HOME`. Les rapports et jeux de test personnels n’entrent pas dans le dépôt. Le filtre de validation des tests CLI est inchangé sauf pour le passage de 63 à 75 entrées. Aucune modification du client, des certificats installés, du réseau global ou de la configuration personnelle. Aucun commit ni publication.

**Commit proposé** — `Add visual local server workflows, deterministic scenario testing and standalone Java exports`

**Prochaine mission** — Phase 00.10 · Plugin Ecosystem & Extensibility Framework. Commencer par des contrats versionnés, la déclaration de permissions, l’isolation, la révocation et une extension d’exemple fournie avec le produit. Configuration recommandée pour Codex, `gpt-6.3-astra` avec `xhigh` pour la direction, la sécurité, l’isolation et la concurrence. Utiliser `medium` pour les lots indépendants et au plus quatre sous-agents.
