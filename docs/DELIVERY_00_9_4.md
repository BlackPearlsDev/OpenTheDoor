# Livraison 00.9.4 · OpenTheDoor 3.0.0-dev.9.4

27 décembre 2026 · Windows x64 · base locale `f023a16`

**Version portable prête à essayer. Validation Android partielle.** Les 561 tests de la distribution ont réussi, dont les 535 historiques. Le transport Nox, l’identité du fournisseur installé et les métadonnées générées ont été contrôlés séparément. La capture par application avec deux APK installés reste à valider. La phase 00.10 reste suspendue.

[Prise en main](QUICK_START_FR.md) · [Identification](APPLICATION_IDENTITY.md) · [Métadonnées PCAPdroid](PCAPDROID_METADATA.md) · [Windows](WINDOWS_ATTRIBUTION.md) · [Couverture des décodeurs](SUPPORTED_DECODERS.md) · [Partage](CAPTURE_PRIVACY.md)

## Essayer la version

Depuis `E:\Logiciel_Dofus\java-2023-06\OpenTheDoor`, ouvrez `out\OpenTheDoor\OpenTheDoor.exe`. Sur un autre poste Windows x64, extrayez le ZIP complet et ouvrez l’exécutable dans son dossier. Java est inclus. Sauvegardez les projets importants avant migration. La première ouverture crée une sauvegarde de la base antérieure.

Déposez un client dans **Mes messages** puis cliquez sur **Analyser et observer**. Contrôlez la cible et la conservation. **Analyse approfondie des messages** garde les octets accessibles. Une fois l’observation prête et autorisée, lancez le jeu vous-même. Un clic sur une ligne montre le contenu lisible. **Détails** explique l’attribution et la provenance des valeurs. Le mode expert reste accessible pendant l’enregistrement.

## Ce que montre le logiciel

La capture d’écran suivante est issue de la véritable fenêtre JavaFX avec **fournisseur simulé**. Le jeu et le domaine de test sont générés. Les deux sens de l’échange HTTP désignent le même programme local et le même serveur. Une communication non attribuée reste signalée près du compteur.

![Filtre du jeu, serveur et requête lisible en simulation](ux/00.9.4/identity-messages.png)

| Vérification visuelle | Captures |
| --- | --- |
| Avant et après en 1280 × 720 | [dev.9.3 sans extension](ux/00.9.3/simulation-live.png) · [dev.9.4 avec extension simulée](ux/00.9.4/identity-small.png) |
| Preuve et filtres en 1366 × 768 | [Détails](ux/00.9.4/identity-details.png) · [Origine inconnue](ux/00.9.4/identity-unknown.png) · [Recherche](ux/00.9.4/identity-search.png) · [Vue figée](ux/00.9.4/identity-paused.png) · [Page précédente](ux/00.9.4/identity-older.png) |
| Communication réelle Nox vers écoute Windows | [Message JSON du client de test](ux/00.9.4/nox-received.png). Sans preuve d’application dans ce mode, le nom reste inconnu |
| Cas limites | [État vide](ux/00.9.4/windows-empty.png) · [Sans fournisseur simulé](ux/00.9.4/simulation-no-provider.png) · [Changement de version](ux/00.9.4/simulation-mismatch.png) · [Métadonnées seules](ux/00.9.4/windows-metadata.png) |
| Corps et lecture | [JSON](ux/00.9.4/windows-json.png) · [GZIP](ux/00.9.4/windows-gzip.png) · [Fragment](ux/00.9.4/windows-binary.png) · [Brut à la demande](ux/00.9.4/windows-raw.png) · [Protection possible](ux/00.9.4/windows-encrypted.png) |
| Anglais, thème clair | [1920 × 1080](ux/00.9.4/english-history.png) · [2560 × 1440](ux/00.9.4/english-wide.png) |

Les dimensions désignent la fenêtre demandée. Windows réserve une partie de la surface au cadre. Les 30 [captures](ux/00.9.4/) proviennent des profils de test. La comparaison visuelle utilise deux scénarios voisins. La mesure ci-dessous utilise rigoureusement le même PCAP.

## Compatibilité et attribution

| Expérience | Verdict | Ce qui a été constaté |
| --- | --- | --- |
| NoxPlayer 7.0.6.2 · Android 7.1.2 · API 25 | **PASS** | Une instance locale disponible. PCAPdroid 2.0.5 code 98 installé. Deux contrôles ciblés retrouvent le même UID du fournisseur. Résolution de son composant CaptureCtrl sans lancement. Le résolveur retrouve son package et sa version. |
| Nox vers le PC | **PASS** | Deux défis ADB et deux observations Windows de 9 trames, 436 octets chacune, zéro perte signalée et réouverture réussie. Le client TCP de test du shell a fourni un JSON lisible. Deux flux PCAP générés de 10 trames ont aussi traversé la liaison avec et sans conservation des corps. Pertes inconnues dans ces deux flux. |
| Deux applications réelles dans PCAPdroid | **NOT TESTED** | LabGame et LabOther absentes de l’instance. Les APK ont été analysés hors ligne. L’installation et le consentement VPN relèvent du propriétaire. Aucune capture VPN déclenchée et aucun paquet attribué à ces deux applications réelles. [Protocole de validation](ANDROID_CAPTURE_VALIDATION.md). |
| Fournisseur simulé et métadonnées générées | **PASS** | Sur 12 trames proposées, 10 associées au jeu et une à UID inconnu sont conservées. Une trame d’un autre UID est rejetée avant stockage. Quatre messages du jeu, deux dans chaque sens, et une ligne non vérifiée. Le filtre, la recherche, la conservation de la trame originale et l’identité après réouverture ont été vérifiés. 520 ajouts pendant la pause donnent 531 trames enregistrées et deux pages consultables. |
| Windows x64 et Npcap 1.79 | **PASS** sur boucle locale | 14 tests ciblés réussis. Processus Java reconnu en TCP et UDP, libellé de version retrouvé, 200 datagrammes distincts reçus sur 200 et zéro perte pilote. Le même propriétaire aux deux extrémités laisse le sens indéterminé. La comparaison d’EXE avec un seul côté local a utilisé un côté simulé. Carte physique et jeu tiers **NOT TESTED**. |

Le direct Android demande au fournisseur un seul package et les extensions PCAP classiques. L’[API officielle](https://github.com/emanuele-f/PCAPdroid/blob/v2.0.5/docs/app_api.md) et le [format de la version 2.0.5](https://github.com/emanuele-f/PCAPdroid/blob/v2.0.5/app/src/main/jni/core/pcap_dump.c#L333-L495) ont guidé cette intégration. Le PCAPNG est facultatif en import. Le nom court peut être tronqué. Le rapprochement avec l’UID contrôlé sur cet appareil permet le repli sur le package. Android 7.1.2 dépend notamment des tables réseau, du moment de mesure et de la délégation DNS à Android. L’absence de marqueur vérifiable ne prouve aucune identité. L’UID d’un paquet reçu concerne le propriétaire local de la communication.

Sous Windows, l’utilisateur peut autoriser la consultation des tables de propriétaires. Le PID et la date de démarrage distinguent les instances. Seule une correspondance TCP suffisamment précise permet une relation au jeu. La sélection automatique de **Mon jeu** exige une confiance élevée. Le filtre manuel reste disponible en confiance moyenne. Les domaines sont tirés de l’hôte HTTP, du nom TLS visible ou d’une observation DNS compatible dans le temps. Aucune résolution externe automatique.

## Mesure avant et après

L’ancien relevé du propriétaire compte 256 lignes, 28 flux et 21 destinations selon l’ancienne présentation. Les 24 DNS, 2 HTTP, 2 WebSocket, 2 TLS et 226 UNKNOWN décrivent cette fenêtre. Parmi les inconnus, 224 blocs étaient binaires et 2 tronqués. L’archive anonymisée ne peut départager datagramme, fragment TCP, début hors fenêtre, contenu protégé, compression, sérialisation non prise en charge ou défaut de reconnaissance. Seule une nouvelle lecture des preuves originales autorisées permettrait de ventiler ces causes. Aucun pourcentage de récupération ne peut en être déduit.

| Mesure sur données générées | dev.9.3 | dev.9.4 |
| --- | --- | --- |
| PCAP identique, 14 paquets dont une retransmission | 6 lignes, 2 UNKNOWN | 7 lignes, 2 DNS, 2 HTTP, 2 JSON à limites proposées, 1 hypothèse MessagePack |
| Réponse HTTP | Adresse du client local | `api.game.example:80` dans les deux sens |
| Noms d’application à l’import neuf du PCAP | Aucune colonne | 7 indices de confiance faible, sens technique conservé, aucun lien automatique au jeu |
| 21 entrées applicatives, étiquette attendue | 6 | 21 |
| Entrées entièrement UNKNOWN et lignes résultantes | 14 et 21 | 0 et 24 |
| Étiquettes sur 512 blocs témoins aléatoires TCP et UDP | 0 | 0 |

Empreinte commune du [PCAP généré](../scripts/validation/IdentityCorpus.java) — `bdeaa74e672d3901ff249eb3e38168645afbbad5e9ab8359211278a4c89f2174`. L’import neuf exploite les extensions présentes. La migration du projet dev.9.3 conserve les 14 paquets, recalcule les 7 lignes et laisse les identités historiques inconnues.

Le second [corpus](../scripts/validation/DecoderCorpus.java) mesure la reconnaissance. Les 21 résultats comprennent 5 lectures directes, 2 décompressions, 3 séries à préfixes de longueur plausibles, 7 hypothèses, 1 lecture Protobuf sans schéma, 1 échange TLS opaque et 2 compressions non ouvertes. Les 7 hypothèses incluent 2 en-têtes QUIC et 5 documents binaires. Une étiquette correcte ne garantit donc pas un contenu lisible.

- **Valeurs accessibles** — Sous-ensembles de MessagePack, CBOR, BSON, AMF0 et AMF3. Protobuf conserve les numéros et types filaires. LZ4 à blocs indépendants peut être décompressé dans les limites documentées. Les requêtes HTTP montrent davantage de valeurs et les préfixes de longueur peuvent séparer plusieurs documents.
- **Reconnaissance limitée** — HTTP/2 en clair fournit des informations sur les trames. Zstandard et la déclaration HTTP Brotli sont signalés sans décompression. QUIC v1 et v2 restent opaques. Le port 443 ne confirme aucun protocole. HTTPS, WSS et HTTP/3 ne sont pas déduits d’un simple canal protégé.
- **Limites** — La recherche porte sur la page courante. Une page lit au plus 512 événements et 2 Mio. Un début de message peut être hors page. Un événement peut produire plusieurs lignes et la vue en garde au plus 512. L’inspecteur reste la référence pour les preuves et limites d’octets. Le journal JSONL facultatif compare le texte affiché, masquage compris.

## Contrôles de livraison

| Contrôle | Verdict et portée |
| --- | --- |
| Régression | **PASS**. JDK 21.0.13.1+2, bureau actif. 561 tests, zéro échec, zéro erreur, zéro ignoré. Les 535 noms historiques sont présents. Les contrôles natifs séparés recouvrent certains tests de la suite et ne s’additionnent pas au total. |
| Annulation et relance du scanner | **PASS**. 4 tests, réglages 40 relances et 300 courses d’annulation. Le XAPK généré conserve l’empreinte de l’APK principal. Refus des chemins dangereux et des tailles excessives. |
| Stockage | **PASS**. Migration 10 vers 11 ci-dessus. Migration 9 vers 11 depuis dev.8, 50 tables préservées, 6 tables nouvelles vides, une sauvegarde, deux restaurations et trois preuves vérifiées. Base incohérente refusée, annulation des modifications après erreur, reprise du journal WAL et écriture suivante vérifiées. |
| Charge | **PASS** sur compilation intermédiaire fraîche `target/integration94`. 1 000 000 événements enregistrés en 86,778 s, zéro rejet ou incomplet. 300 000 en 60,124 s pour l’essai soutenu. Dernière page de 50 éléments disponible en 65,8 ms. Pannes de stockage, saturation et disque plein injectés avec rejets ou écritures incomplètes comptabilisés. Cette mesure concerne le collecteur. Le test de pagination simple utilise 531 trames. |
| Communication et confidentialité | **PASS**. TLS 1.3 local, 39 trames, zéro perte pilote, deux blocs opaques, aucun marqueur en clair. UDP guidé, 36 octets identiques. Préservation intégrale de la trame PCAPdroid, charge IP sans extension. Comparaison JSONL locale testée avec entrée exacte, absente, différente ou invalide. |
| Affichage | **PASS** pour les parcours automatisés et la relecture visuelle des cas principaux. Français sombre et anglais clair aux quatre dimensions indiquées, focus, clavier, console redimensionnée, retour du mode expert pendant le direct, préparation sans trafic, reprise, refus d’un périmètre modifié, parcours A à H, démo et reprise dans une autre JVM. **NOT TESTED** pour le lecteur d’écran et la sélection native du fichier JSONL. |
| Bureau portable, serveur et laboratoire | **PASS**. Démarrage, fermeture, migration des préférences, analyse et export Markdown, configuration invalide rejetée. Neuf vecteurs de protocole et comparaison de révisions. Export V8 de 75 entrées. Neuf cas serveur et projet Java autonome. Deux clients simultanés, compteurs indépendants 2 et 1, 12 trames entières sur 12. |
| Distribution | **PASS**. 264 fichiers identiques après extraction, 22 bibliothèques identiques à la base, 2 834 clés réparties en 15 paires anglais et français, 13 archives vérifiées. Aucune correspondance renvoyée par OSV pour les 34 coordonnées Maven interrogées. Ce contrôle ne couvre pas les composants Android externes. |

**Incidents corrigés.** Un premier essai de compilation a échoué sur un nom de variable dupliqué dans SimpleExport. Le premier scénario d’identité a également échoué sur le sens des réponses DNS. La génération de la trame de test confondait deux adresses du même préfixe. Elle vérifie maintenant l’adresse complète et la longueur IP. Les deux parcours ont réussi après correction. Un avertissement de nettoyage d’une bibliothèque SQLite temporaire occupée est apparu pendant un essai 2560 × 1440. La répétition avec dossier temporaire isolé a réussi sans cet avertissement.

## Changements et reproduction

- `android` et `discovery` portent le contrôle ciblé sur l’appareil, la lecture des métadonnées et les tables de processus. `storage` ajoute la table privée `capture_identity`, la projection par page, le correspondant, l’export et la comparaison volontaire. `inspection/auto` contient les lecteurs bornés. `desktop` et les ressources bilingues conservent le même écran.
- L’export `openthedoor.simple/2` porte sur la page, y compris les lignes filtrées. `APPLICATIONS.json` et `RECONSTRUCTION.json` utilisent les catégories et des alias. L’ajout de texte dans `PRIVATE_MESSAGES.json` exige sélection, option dédiée et confirmation. Des secrets peuvent subsister dans ce texte. Le masquage reste imparfait. Les trames PCAPdroid brutes peuvent aussi contenir un nom et un UID. Aucun envoi automatique.
- Les guides, les règles de contribution, la feuille de route, les décisions et les scripts de validation ont été actualisés. Aucune nouvelle dépendance. Aucune modification du scénario de référence `scripts/LoadCheck.java`.

Exécuter depuis la racine sur Windows avec JDK 21 et un profil de test. Pour comparer, conserver la compilation dev.9.3 et ses bibliothèques dans `target/baseline94`. Le scénario d’identité nécessite l’APK de laboratoire généré. Les étapes sur appareil et Npcap restent explicites et limitées au [laboratoire autorisé](../scripts/android-lab/README.md).

```powershell
.\mvnw.cmd -o -B -ntp "-Dotd.buildDirectory=target/integration94" "-Dotd.ui=true" clean verify
.\mvnw.cmd -o -B -ntp "-Dotd.buildDirectory=target/restart94" "-Dtest=ScannerRestartTest" "-Dotd.ui=true" "-Dotd.restartRounds=40" "-Dotd.scannerRaceRounds=300" clean test
.\scripts\benchmark.ps1 -Jdk out/tools/jdk-21.0.13.1+2 -Build target/integration94 -TestDesktop
.\scripts\audit-dependencies.ps1
.\scripts\package-windows.ps1 -Jdk out/tools/jdk-21.0.13.1+2 -TestDesktop
.\scripts\test-portable.ps1
.\scripts\validation\Compare94.ps1
.\scripts\validation\Test-Simple.ps1 -Mode windows
.\scripts\validation\Test-Simple.ps1 -Mode identity
.\scripts\validation\Test-Simple.ps1 -Mode identity -Width 1366 -Height 768
.\scripts\validation\Test-Simple.ps1 -Mode english
.\scripts\validation\Test-Simple.ps1 -Mode english -Width 2560 -Height 1440
.\scripts\validation\Test-Simple.ps1 -Mode simulation
.\scripts\validation\RunGuidedJourneys.ps1 -BuildDirectory target/windows-release -SmallWindow
.\scripts\validation\TestServerExport.ps1 -Jdk out/tools/jdk-21.0.13.1+2
```

Les essais explicites utilisent également `Test-Simple.ps1 -Mode device` et `-Mode nox`, `Test-Android.ps1 -Mode nox`, `DeviceMetadata --nox`, `Preflight93 --nox-probe`, `SimpleTls --loopback`, `ObserveLoopback --loopback` et `ServerUpgrade create` puis `verify`. Sondes Windows activées avec `-Dotd.npcap.loopback=true` selon le [guide](WINDOWS_ATTRIBUTION.md). Traces de travail locales sous `out/dev94-*.log` et `out/capture-20261227-211149`. Seules les captures d’écran de laboratoire sont jointes au dossier de livraison documentaire.

## Fichiers et suite

- `out/OpenTheDoor/OpenTheDoor.exe`
- `out/OpenTheDoor-3.0.0-dev.9.4-windows-x64.zip` · 67 131 193 octets
- `out/OpenTheDoor-3.0.0-dev.9.4-windows-x64.zip.sha256`
- SHA-256 `2c248f866bb4736519836eb0969efca3b02335b55f6980a22c6a677cb38a1c92`
- Ancienne image dans `out/OpenTheDoor-previous-20261227-211727`. Les douze ZIP précédents restent disponibles. Aucun commit ni publication.

**Commit proposé** — `feat(desktop): attribute local applications and reconstruct readable messages in the simple workspace`

**Prochaine vérification** — Après installation et autorisations par le propriétaire, appliquer la [recette croisée](ANDROID_CAPTURE_VALIDATION.md) sur Nox en ciblant tour à tour LabGame et LabOther. Contrôler les deux noms et UID, les marqueurs côté serveur, l’exclusion du témoin même sans filtre d’affichage, la direction et la réouverture. Modèle recommandé `gpt-6.3-astra` avec raisonnement `high` pour la validation croisée. La phase 00.10 reste suspendue.
