# Livraison 00.9.5 · OpenTheDoor 3.0.0-dev.9.5

27 décembre 2026 · Windows 10 x64 · base locale `8cf3802` · Java 21.0.13.1+2

**NO GO pour la validation Android complète.** La dev.9.4 reste refusée par le propriétaire (2/5). La nouvelle version explique l’absence de message sur la tentative TCP d’Avatar et corrige des alertes trompeuses sur Transit. L’attribution individuelle a échoué sur les deux captures historiques. L’isolation entre deux applications réelles dans le VPN n’a pas encore été démontrée. Les plugins, MCP et 00.10 restent suspendus.

[Enquête détaillée](REAL_WORLD_CAPTURE_INVESTIGATION.md) · [Validation Android](ANDROID_CAPTURE_VALIDATION.md) · [Paramètres et sources PCAPdroid](PCAPDROID_METADATA.md) · [Guide rapide](QUICK_START_FR.md)

## Ce que les captures réelles permettent d’établir

| Étape | Avatar Fight Reborn | Transit King Tycoon |
| --- | ---: | ---: |
| Reçues par le lecteur PCAP | 32 | 611 |
| Rejetées avant stockage | 6 | 377 |
| Acceptées puis persistées | 26 sur 26 | 234 sur 234 |
| Extensions PCAPdroid intactes avec UID −1 | 26 | 234 |
| Flux observés, dont flux TCP avec données | 2 dont 1 | 5 dont 3 |
| Trames sans contenu applicatif | 15 | 125 |
| Octets TCP utiles selon le lecteur indépendant | 2 086 | 256 970 |
| Somme des tailles source des lignes produites | 2 086 | 256 970 |
| Lignes dev.9.4 | 2 | 8 |
| Lignes dev.9.5 avant filtres | 3 dont 1 échec TCP | 64 dont 2 échecs TCP |
| Applications établies sur ces lignes | 0 | 0 |

**Avatar.** L’APK du dossier autorisé `AvatarFightServer/custom_client` contient une URL HTTP correspondant exactement à la destination privée sur 8080. Cette adresse appartient au PC lors de la vérification. La version installée diffère de celle du fichier. Le code du serveur attend notamment `POST /login`. Le client de la conversation observée envoie deux SYN de même séquence à 994 ms d’intervalle. Une réinitialisation TCP avec l’accusé attendu arrive à 2 001 ms. La tentative s’arrête avant tout octet HTTP. Les deux blocs TLS vers `api-new.bignox.com` relèvent d’un flux distinct sur 443. Aucun des deux flux n’a de preuve d’identité individuelle. Le nom de domaine seul ne révèle pas son propriétaire.

Aucun service n’écoutait sur TCP 8080 lors de la vérification ultérieure. Le serveur indisponible est une explication plausible. La capture n’identifie pas la source du refus. Les journaux du projet s’arrêtent le 11 octobre. Le propriétaire n’a pas de session de laboratoire disponible. On ignore ce que le serveur a reçu le 27 décembre. Le projet de référence n’a subi aucune modification. Aucun jeu lancé, aucune donnée de compte lue dans une base et aucune règle dédiée à un jeu.

**Transit.** Les séquences utiles conservées ne présentent aucun trou. L’ancienne logique traitait un rejet hors périmètre comme une lacune dans chaque conversation. L’aperçu limité à 2 048 octets pouvait aussi suggérer une perte. Deux blocs TLS, deux lignes HTTP et deux fermetures WebSocket sont distingués. Les sondes de longueur existantes couvrent deux autres blocs de 2 962 et 246 513 octets dans les deux sens, sans reste. Les 35 et 21 limites proposées sont des hypothèses. Un document JSON est lisible, 55 corps restent binaires, dont un aperçu limité. Deux tentatives sans données donnent chacune une ligne d’échec TCP.

**Attribution.** Les deux observations se terminent en état partiel avec un indicateur d’autre UID. Zéro saturation, limite de volume non atteinte et aucune écriture incomplète. Le chemin de rejet de dev.9.4 permet de rattacher les 383 exclusions à une différence d’UID. Aucun de ces contenus ou UID exclus n’a été conservé. Aucun moyen de prouver si le fournisseur s’est trompé sur l’un d’eux. Les 260 trames conservées ont une longueur originale égale à la longueur reçue et un CRC correct. Le projet restitue l’UID −1 fourni dans chaque extension. Les pertes antérieures au lecteur restent inconnues.

**Paramètres constatés.** PCAP classique, Ethernet, limite annoncée de 32 768 octets et extensions effectivement présentes. La commande de démarrage demande un package, le VPN local, l’export TCP par ADB, sans root ni déchiffrement. Les choix réellement appliqués au démarrage historique et l’exclusivité ne peuvent pas être prouvés par ces fichiers. `full_payload=false` est conservé dans les deux modes. Sur les fonctions natives 2.0.5 testées hors appareil, le journal passe de 1 024 à 2 562 octets selon ce réglage. Les quatre enregistrements PCAP restent identiques avec 2 562 octets utiles. Le test comparatif sur l’application installée reste **NOT TESTED**.

## Ce qui change dans l’outil

- `AndroidLive`, `AndroidDevices`, `AndroidResolver`, `AndroidSockets` et `Coverage` vérifient la cible, la version et les libellés. Sur Android jusqu’à l’API 28, une connexion récente de l’UID sélectionné peut corroborer une extension intègre qui porte −1. Transport, adresses, ports, sens, instance et heure doivent correspondre. L’indice reste de confiance moyenne avec un point d’interrogation. Un relevé peut manquer une connexion courte. La réouverture n’interroge aucun appareil.
- `Pcapdroid`, `PcapReader`, `CaptureJob`, `ApplicationEvidence` et `CaptureDiagnostics` distinguent échec de lecture, extension, nom, UID, attribution, rejet et stockage. Le schéma 12 ajoute des compteurs privés. Les anciennes sessions gardent leurs preuves et leurs inconnues.
- `AutoWindow`, `AutoOrigins`, `AutoMessages` et `AutoDecode` relisent le contexte TCP indépendamment de la page, au maximum 4 Mio et 4 096 événements de chaque côté. Le décodeur travaille sur au plus 1 Mio contigu. Une limite atteinte, une lacune ou un conflit sont distincts. Aucune invention d’octets, de rôle distant ou de nouveau format.
- `SimpleWorkspace`, `SimpleMessages`, `SimplePipeline` et `SimpleMessageDetails` présentent sur le même écran les informations accessibles, l’explication de l’identité et les ouvertures interrompues. Le diagnostic sépare les totaux de session, la page consultée et les lignes filtrées. Un SYN suivi d’un RST avec l’accusé attendu, sans données, est un diagnostic de transport avec zéro octet utile.
- Les contrôles supplémentaires se trouvent dans `scripts/validation` et `scripts/android-lab`. Les résultats d’essai, journaux et APK privés restent hors du dépôt.

## Contrôles et limites

| Contrôle | Verdict | Mesure |
| --- | --- | --- |
| Deux sessions Android réelles | **PASS** pour la lecture et les octets retenus | Lectures Python indépendante et Java concordantes. Aucun contenu transmis ou reproduit. |
| Nom et propriétaire des trames réelles | **FAIL** | Aucun UID individuel utilisable sur 260. La vérification complémentaire ne peut pas être appliquée rétroactivement. |
| NoxPlayer 7.0.6.2 · Android 7.1.2 · PCAPdroid 2.0.5 code 98 | **PASS** pour l’environnement et le transport | Une instance active, composants résolus, deux packages de jeux et UID vérifiés. Lecture ciblée des connexions disponible. Deux contrôles de liaison ADB et deux captures Windows de 9 trames et 436 octets avec zéro perte pilote. JSON reçu du client local de test Nox. |
| LabGame et LabOther installées, VPN, exclusion croisée, comparaison au serveur et seconde session | **NOT TESTED** | Les deux APK de référence sont présents sous Windows et absents de Nox. Installation et autorisation VPN réservées au propriétaire. Autotest hors ligne réussi, sans portée sur le fournisseur installé. |
| Serveur Avatar et compte de laboratoire contemporain | **NOT TESTED** | Sources et journaux historiques accessibles. Aucun journal pour l’essai concerné. Sur un contrôle HTTP généré distinct, 14 fragments, 246 octets, formulaire et JSON lisibles. |
| Moteur générique | **PASS** pour les contrôles exécutés | APK réel analysé sans exécution, libellé et package retrouvés, analyse limitée. APK, XAPK et EXE de test, séquences en désordre, coupures, doublons, conflits, identités mixtes, interruption et relance du scanner avec 40 relances et 300 courses d’annulation. Le corpus de 21 entrées retrouve 21 formats attendus, dont des hypothèses. Aucune étiquette sur 512 entrées de bruit. |
| Suite de distribution | **PASS** | 579 tests, aucun échec, aucune erreur et aucun ignoré. Les 561 noms historiques sont présents. Les contrôles ciblés recoupent la suite. |
| Stockage | **PASS** | 11 → 12 avec une sauvegarde, 11 trames, 4 lignes nommées et une inconnue. 10 → 12 avec 14 trames et aucun nom fabriqué. 9 → 12 avec 50 tables préservées, 7 nouvelles vides, deux restaurations, trois preuves vérifiées, reprise WAL et retour arrière sur erreur. |
| Charge sur la compilation intermédiaire fraîche `target/rc95` | **PASS** | Un million d’événements en 82,132 s sans rejet ni écriture incomplète. 300 000 en 60,096 s en charge soutenue. Dernière page disponible en 128,2 ms. Saturation, panne et disque plein injectés et comptabilisés. Cette mesure concerne le collecteur. |
| Windows et confidentialité | **PASS** sur boucle locale | 14 tests ciblés. Npcap 1.79, 200 datagrammes distincts reçus sur 200, zéro perte pilote. Propriétaire Windows TCP et UDP. TLS 1.3, 39 trames, deux blocs protégés sans marqueur en clair. UDP guidé, 36 octets identiques. Carte physique et EXE de jeu tiers **NOT TESTED**. |
| Portable, laboratoire, serveur autonome | **PASS** | Installation portable extraite et testée avec profil temporaire. 9 vecteurs de protocole et 9 scénarios serveur. Export autonome vérifié avec deux clients, compteurs indépendants 2 et 1, 12 trames entières sur 12. |
| Bibliothèques et distribution | **PASS** | 22 bibliothèques inchangées. Aucun résultat OSV sur 34 coordonnées au contrôle effectué. 2 887 clés dans 15 paires anglais et français. 266 fichiers identiques à l’extraction. Empreintes des 14 archives vérifiées. |
| Interface | **PASS** pour les parcours exécutés | Un essai initial a expiré car deux écritures TCP sont arrivées en une lecture. Le test attend désormais de voir le premier fragment avant de transmettre le suivant. Relance réussie sans assouplir la vérification de reconstruction. Français sombre, anglais clair, clavier, focus, console, historique, changement de version et parcours A à H. Lecteur d’écran et boîte native de choix JSONL **NOT TESTED**. |

## Vérification visuelle

Les captures JavaFX utilisent des données de laboratoire. L’écran de préparation Nox montre l’appareil réel sans installation. La ligne TCP et les identités de démonstration sont générées. Les conclusions sur les deux jeux reposent sur les enregistrements réels examinés séparément.

[Avant](ux/00.9.4/identity-messages.png) · [Après](ux/00.9.5/identity-messages.png) · [Diagnostic](ux/00.9.5/identity-pipeline.png) · [Connexion interrompue](ux/00.9.5/identity-reset.png) · [Préparation Nox](ux/00.9.5/device-setup.png) · [Échange Nox local](ux/00.9.5/nox-received.png) · [1280 × 720](ux/00.9.5/windows-empty.png) · [1366 × 768](ux/00.9.5/identity-approval.png) · [1920 × 1080](ux/00.9.5/english-history.png) · [2560 × 1440](ux/00.9.5/english-wide.png) · [Version différente](ux/00.9.5/simulation-mismatch.png)

## Commandes de vérification

Depuis la racine, avec le JDK 21 du projet et des profils temporaires isolés. Le script de distribution appelle le wrapper avec `clean verify` et les contrôles du bureau. Les essais Nox et Npcap sont explicites sur les seules liaisons locales de test. L’autotest sans option de terrain n’ouvre pas le VPN.

```powershell
.\mvnw.cmd -o -B -ntp "-Dotd.buildDirectory=target/baseline95" "-Dotd.ui=true" clean verify
.\scripts\benchmark.ps1 -Jdk out/tools/jdk-21.0.13.1+2 -Build target/rc95 -TestDesktop
.\scripts\audit-dependencies.ps1
.\scripts\package-windows.ps1 -Jdk out/tools/jdk-21.0.13.1+2 -TestDesktop
.\scripts\test-portable.ps1
.\scripts\validation\Compare94.ps1 -Jdk out/tools/jdk-21.0.13.1+2
.\scripts\validation\Test-Simple.ps1 -Mode identity -Width 1366 -Height 768
.\scripts\validation\Test-Simple.ps1 -Mode windows
.\scripts\validation\RunGuidedJourneys.ps1 -BuildDirectory target/windows-release -SmallWindow
.\scripts\validation\TestServerExport.ps1 -Jdk out/tools/jdk-21.0.13.1+2
.\scripts\android-lab\Test-Real95.ps1 -Jdk out/tools/jdk-21.0.13.1+2
```

Le premier contrôle Maven portait sur la référence dev.9.4 avant modifications. Les autres contrôles comprennent `Test-Simple` en anglais, simulation, appareil et Nox, `Test-Android -Mode nox`, `Preflight93 --nox-probe`, `DeviceMetadata --nox`, `SimpleTls --loopback`, `ObserveLoopback --loopback` et les [contrôles Npcap explicites](WINDOWS_ATTRIBUTION.md). Les outils `AuditTrailers.py` et `ReadOnly95.java` ont vérifié séparément les sessions fermées. `CheckPcapdroidPayload.py` vérifie les fonctions natives. `Upgrade95` et `ServerUpgrade` contrôlent les migrations. Les traces locales restent sous `out/dev95-*.log` et `out/capture-20261227-225738`. Une première distribution de travail a servi aux parcours historiques, anglais, transport, contrôles Windows et export autonome. Après l’ajout de la ligne d’échec TCP, la distribution finale a repassé la suite complète, les parcours simple Windows et identité, la migration depuis dev.9.4, la relecture des deux captures, le contrôle du portable et l’autotest Android. Les erreurs de développement rencontrées ont été corrigées avant la livraison, dont une séquence de test incohérente et un type d’horodatage de test.

## Lancer et poursuivre

À partir de `E:\Logiciel_Dofus\java-2023-06\OpenTheDoor`, ouvrez `out\OpenTheDoor\OpenTheDoor.exe`. Java est inclus. Sur un autre PC, décompressez l’archive complète. Conservez la sauvegarde précédant le passage au schéma 12 pour un retour à une version antérieure. Ouvrez **Essais précédents** pour revoir les captures sans activer le réseau. Pour un nouvel essai, déposez le client, choisissez **Analyser et observer**, vérifiez la cible et la conservation, puis lancez le jeu vous-même quand l’outil est prêt. Sélectionnez une ligne pour le contenu et **Diagnostic** pour les compteurs.

- `out/OpenTheDoor-3.0.0-dev.9.5-windows-x64.zip` · 67 193 418 octets
- SHA-256 `6fd83c08c72770ee1d0060bde9826fa72025bdd7727b3a5f0087626f0c15f568`
- Image dev.9.4 préservée dans `out/OpenTheDoor-previous-20261227-230231`. Les treize archives antérieures sont conservées.

**Prochaine vérification** — Installer les deux [applications de référence](../scripts/android-lab/REAL95.md) avec le propriétaire, puis effectuer le contrôle croisé. Refaire Avatar avec le serveur de test disponible, une version de client correspondante et un compte dédié. Modèle recommandé `gpt-6.3-astra` avec raisonnement élevé. Aucun commit ni publication.

**Commit proposé** — `fix(capture): trace Android attribution, explain TCP opening resets and reconstruct streams across pages`
