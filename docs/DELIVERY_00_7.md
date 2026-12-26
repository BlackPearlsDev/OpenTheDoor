# OpenTheDoor 3.0.0-dev.7 · Livraison 00.7

27 décembre 2026 · Windows x64 · **GO conditionnel** pour les projets privés, les fichiers de capture autorisés et les tests locaux. La validation couvre le bureau Windows et la boucle locale. Il reste à qualifier les interfaces physiques et les véritables appareils ou émulateurs Android. Aucune erreur de reconstruction ni perte inexpliquée sur les corpus vérifiés.

## De l’EXE ou de l’APK aux premiers paquets

1. Lancez `E:\Logiciel_Dofus\java-2023-06\OpenTheDoor\out\OpenTheDoor\OpenTheDoor.exe`. Si vous utilisez le ZIP, extrayez le dossier entier avant de lancer l’exécutable.
2. Choisissez **Analyser un EXE ou un APK**. Après analyse, cliquez sur **Observer ce client**. Lisez la cible, le protocole et le port proposé. Un port déduit d’une URL reste à vérifier.
3. Choisissez **Capture ciblée** pour observer un client qui contacte déjà son serveur. Sélectionnez la connexion et vérifiez tout le périmètre. Pour un client configuré pour joindre 127.0.0.1 sur ce PC, utilisez **Écoute locale de test**. Pour un APK, préférez **Importer une capture autorisée** réalisée sur l’appareil.
4. Si vous souhaitez examiner les octets et avez le droit de les enregistrer, activez leur conservation avant le démarrage. En direct, confirmez le périmètre puis lancez le client vous-même et faites une action réseau.
5. Les premières lignes arrivent dans l’inspecteur. Arrêtez la collecte et attendez la sauvegarde. Sélectionnez une ligne puis **Révéler les octets**. Sur un flux TCP, utilisez **Suivre le flux**. Sans pilote ni client, **Inspecteur de paquets → Démo hors ligne** donne immédiatement 18 trames pour pratiquer.

L’outil ne lance pas un client importé. Une écoute locale ne détourne aucune communication vers le PC. Si aucun port ou protocole fiable ne ressort du fichier, la cible doit être vérifiée. Le filtre sur le seul port 443 peut inclure d’autres applications. Android et le poste hôte ne partagent pas nécessairement leur boucle locale. HTTPS et WSS passifs demeurent chiffrés. [Guide détaillé](PACKET_INSPECTOR_USER_GUIDE.md) · [Commandes](CLI_REFERENCE.md) · [Données et limites](PACKET_INSPECTOR.md).

## Distribution

| Élément | Valeur |
| --- | --- |
| Exécutable | `E:\Logiciel_Dofus\java-2023-06\OpenTheDoor\out\OpenTheDoor\OpenTheDoor.exe` |
| Archive | `out/OpenTheDoor-3.0.0-dev.7-windows-x64.zip` |
| Taille | 66 006 003 octets, soit 66,01 Mo |
| Empreinte | `out/OpenTheDoor-3.0.0-dev.7-windows-x64.zip.sha256` |
| SHA-256 | `334e1d2b1242a98d5142de8f159f78213c22be393ad11905181678c023d0c8d6` |
| Ancienne image | `out/OpenTheDoor-previous-20261227-003142` |

Java 21 et les guides sont fournis. Les six archives précédentes sont présentes. Le ZIP dev.6 conserve l’empreinte `2ab2b813045ef23d23951de85ac921d0416f6dc11f0bdade0de6f736613ba28c`. La configuration personnelle est inchangée. Aucun client du propriétaire, projet personnel ou service distant n’a été utilisé pour la recette. Aucun pilote, certificat ou module système installé. Aucun commit ni publication.

## Périmètre livré

- Assistant de choix de source, ciblage par transport, IP facultative et port, passage à l’inspecteur. Analyse statique limitée aux indices disponibles dans le fichier.
- Liste paginée, chronologie, provenance, suivi TCP, carte des données et des lacunes, deux directions, HEX virtualisé, interprétation de champs, recherche bornée et comparaison. L’interface sépare les résultats simples, les structures et les commandes expertes.
- Détection ou lecture de texte ASCII, UTF-8 et UTF-16, JSON, XML, DNS, HTTP/1.x et WebSocket dans les limites documentées. GZIP, ZLIB et DEFLATE brut explicite. Les résultats restent attachés à leur sélection. Les découpages par taille fixe, séparateur, longueur U16/U32 ou VarInt restent des hypothèses.
- Notes et statuts dans Investigation, référence d’origine et preuve de plage. Groupes manuels ou assistés, comparaisons enregistrées, profil de découpage, export V6 et export BIN séparé. Le ZIP partage seulement les métadonnées autorisées. Les corps privés, les octets reconstruits, auteurs et notes libres en sont exclus.
- Schéma 8 après sauvegarde vérifiée, une relance du scanner en attente pendant l’arrêt, contrôle des fichiers temporaires SQLite en concurrence. Aucun changement de durabilité SQLite.

## Contrôles de livraison

| Domaine vérifié | État | Preuves et portée |
| --- | --- | --- |
| Référence, compilation et non-régression | **PASS** | Base `888bab7` à 308/308. JDK 21, Maven verify et [conditionnement](../scripts/package-windows.ps1) avec tests JavaFX. 363/363, zéro erreur, échec ou test ignoré. Les 308 noms historiques ont été retrouvés, 55 cas supplémentaires. |
| Parcours depuis les clients de test | **PASS** | Le programme portable a proposé HTTPS sur TCP, port habituel 443 pour Orchid.exe et un import Android pour orchid.apk. Le [parcours JavaFX](../src/test/java/openthedoor/desktop/ObservationWorkflow.java) analyse un APK synthétique, constate la recommandation Android, sélectionne explicitement un serveur TCP sur ce PC et vérifie sept octets envoyés par un client de test. Recherche, navigation, note, comparaison et groupe sur la plage de cinq octets. |
| Capture guidée avec Npcap | **PASS** | [Essai JavaFX](../scripts/ObserveLoopback.java) sur configuration synthétique et port UDP réservé sur 127.0.0.1. Bascule vers la capture ciblée, confirmation, ouverture automatique au premier paquet, 68 octets dont 36 octets utiles vérifiés. |
| Corpus Analyzer, Unity, Android, APK et preuves | **PASS** | 11 formats sur 11, 2 contrôles Unity, 4 noms et versions APK, 16 marqueurs, positions et encodages. [Banc historique](../scripts/AnalysisBench.java) de 335 546 549 octets développés en 1 551,96 ms, cache 49,11 ms, pic 91 197 040 octets, annulation 0,548 ms. L’ancien faux positif de chaîne courte abc.app subsiste dans le résultat brut. Le test de bruit signale deux littéraux courts et zéro faux positif visible par défaut. |
| Six transports, TLS local et coexistence | **PASS** | [NetworkBench](../scripts/NetworkBench.java) vérifie TCP 1 024 échanges, UDP 200, HTTP, HTTPS, WS et WSS 192 chacun. Conflit de port isolé, 12 pairs actifs sur six écoutes pendant 240 échanges en 55,41 ms. Fermeture avec vidage en 4 231,20 ms pour la série mixte. Dix redémarrages et contrôle SQLite réussis. Pic de tas mesuré 47 144 160 octets. |
| Npcap réel | **PASS** | Npcap 1.79, deux sockets UDP contrôlés, filtre local ciblé. En 120 s, 24 000 envoyés, reçus, livrés, acceptés et enregistrés. Zéro rejet, troncature ou perte signalée. 3 840 000 octets, 59 parties, arrêt en 139,46 ms. Relecture des trames et intégrité SQLite réussies. 18 376 associations de processus, à titre indicatif. Pic de tas 35 411 024 octets. |
| Services simultanés | **PASS** | [DiscoveryCoexist](../scripts/DiscoveryCoexist.java) a conservé 200 trames en direct, 100 000 trames importées et 400 événements d’écoute simultanés. 13 lectures non vides, maximum 171,10 ms. Aucun rejet ou événement manquant signalé. |
| PCAP et PCAPNG, carte et corrélations | **PASS** | Import et réexport binaire identique après réouverture, jusqu’à un million de trames en 32,636 s pour l’import, pic 44 860 568 octets. Vues DNS, carte et liens d’investigation exercés en JavaFX. |
| Reconstruction TCP et intégrité | **PASS** | 23 tests ciblés avec trames, deux sens, désordre, duplications, retransmissions, chevauchements identiques ou contradictoires, trous, début ou fin absents, SYN/FIN/RST, réutilisation, tours de séquence et fragmentation signalée. [Oracle indépendant](../src/test/java/openthedoor/inspection/stream/StreamOracleTest.java) sur 32 scénarios duplex. Aucune divergence observée. |
| Offsets, provenance et frontières | **PASS** | Démo V2, trois flux réels synthétiques. Aller HTTP de 250 octets et retour de 54, 38 octets répétés. Deux requêtes reconnues. Deux plages binaires comparables et retour GZIP. Lacune de cinq octets entre alpha et omega, recherche à travers le trou refusée. Référence PCAPNG modifiée ou supprimée refusée. |
| Lecture HEX et numérique | **PASS** | Sélection de champs, surlignage, affichage privé, fenêtres de 16 Kio jusqu’à 1 Mio sur demande. Tests de conversion signée et non signée, deux ordres d’octets, flottants, booléens, VarInt, représentations textuelles et copie. |
| Recherche, comparaison et statistiques | **PASS** | Recherche exacte, masques, bits, Base64, nombres et expressions bornées. Motif traversant deux pages du flux, zéro occurrence dans les trames seules. Comparaison par position et alignement, 512 paires de contrôle, regroupement et hypothèses. |
| Décodeurs, découpage et compression | **PASS** | [17 tests binaires](../src/test/java/openthedoor/inspection/binary/BinaryToolsTest.java), corpus pseudo-aléatoire de 4 096 entrées, HTTP consécutif et chunked, WebSocket fragmenté, DNS, DTD refusées, contrôles de troncature, CRC, taille et ratio. U16_BE et GZIP vérifiés aussi dans l’interface. |
| Annotations, enquête, profil et confidentialité | **PASS** | Vérification de l’empreinte à la réouverture, ancre invalide refusée, groupe et comparaison persistants. Affichage privé réinitialisé entre sources. [Codex V6](../src/test/java/openthedoor/storage/InspectionShareTest.java) contient 51 entrées, liens par alias et filtrage. V5 conservé. |
| Migration et restauration | **PASS** | [Test sur les JAR dev.6 et final](../scripts/validation/InspectionUpgrade.java). Sauvegarde antérieure, 37 tables conservées, 7 nouvelles vides, dix trames et deux enquêtes, réouverture, préférences identiques, refus d’un compteur incohérent. |
| Annulation et relance du scanner | **PASS** | [Campagne](SCANNER_RESTART_00_7.md) de 8 interruptions ciblées, 40 relances JavaFX dont 20 immédiates et 300 analyses concurrentes sans erreur après correction. Ancien contrôle en échec 2 fois sur 300. Les essais ne prouvent pas la disparition de toutes les causes possibles. |
| Million de segments, recherche et réouverture | **PASS** | JAR final, moteur seul en 1,137 s, 128 Mo reconstitués, 43,27 Mo de tas échantillonné et 184 Mo de cache temporaire, SHA-256 conforme. Avec SQLite et PCAPNG, suivi de 100 002 trames en 1,130 s. Enquête rouverte en 18,79 ms, 885,86 ms avec vérification. |
| Million d’événements, mise en charge et pannes | **PASS** | 83,334 s et 42,32 Mo de tas sur build intégré en essai séparé. 227,380 s sous charge concomitante sur build intermédiaire. Les deux passages conservent le même million d’événements et la même empreinte. Les dix scénarios du [banc historique](CAPTURE_RESULTS_00_7.csv) équilibrent les compteurs, y compris les défaillances provoquées. |
| Investigation de la variabilité SQLite | **PASS** | Trois paires alternées, médianes de 74,007 s en dev.5 et 72,201 s en dev.6. Aucun surcoût systématique de 47 % établi. [Mesures, conditions et limites](RECONSTRUCTION_BENCHMARKS.md). |
| Interface et langues | **PASS** | Français et anglais, 1 467 clés par langue, contrôles des deux thèmes et de la disposition. Les colonnes principales tiennent de 1 280 × 720 à 2 560 × 1 440. Délai JavaFX p95 de 0,39 ms sur 100 000 trames et 0,31 ms pendant l’échange TCP. |
| Distribution autonome | **PASS** | 218 fichiers comparés entre dossier et ZIP, somme vérifiée. [Deux extractions](../scripts/test-portable.ps1), application principale et classique, fermeture, profil conservé, analyse et Markdown sans Java système. CLI embarquée vérifiée sur plan EXE et APK, démo, suivi, recherche, décodage de deux requêtes et export V6. |
| Interfaces physiques et appareil Android réel | **NOT TESTED** | Aucun test sur un réseau externe, un client commercial ou un émulateur. L’assistant Android privilégie le fichier autorisé de l’appareil. |
| Comparaison du suivi avec Wireshark ou tshark | **NOT TESTED** | Outils absents. L’oracle Java indépendant mesure les octets, trous et conflits. |
| Signature, autres systèmes et incidents physiques | **NOT TESTED** | Distribution locale non signée. Aucun test de panne électrique, de disque système saturé ou de lien symbolique Windows sous privilèges élevés. Les jonctions et les limites SQLite ont été testées séparément. |

## Incidents corrigés et limites restantes

Les premiers essais ont révélé un débordement à 920 × 640, une largeur de colonne insuffisante, une présélection de boucle locale absente au changement de méthode, un ancien contrôle concurrent des auxiliaires SQLite, une ambiguïté sur les répétitions d’expression régulière et un libellé ASCII incorrect. Ces cas ont été corrigés et contrôlés. Aucun contrôle final en **FAIL**.

Une communication contiguë sur la portion visible peut manquer de début ou de fin. Les fragments IP ne sont pas réassemblés. Un paquet hors du suivi initial peut manquer dans une reconstruction. Le premier octet observé est conservé en cas de conflit, avec retour possible aux autres originaux. Une lecture de listener reste une lecture applicative. La cartographie et les analyses sont bornées. Les résultats de recherche et les messages plus longs qu’une fenêtre nécessitent de tenir compte des limites. Voir [TCP](TCP_STREAM_RECONSTRUCTION.md), [intégrité](STREAM_INTEGRITY.md), [binaire](BINARY_ANALYSIS.md) et [décodeurs](DECODER_CAPABILITIES.md).

HTTP/2, HTTP/3, le décodage complet des extensions WebSocket, les corps HTTP dépendants d’un contexte inconnu et la décompression LZ4, Zstandard ou Brotli restent hors de la couverture annoncée. La décompression contrôlée est limitée à 1 Mio, ratio 128, une seconde par essai et deux niveaux. Aucune interprétation ne prouve le sens métier d’une valeur. Les preuves et le cache temporaire peuvent contenir des secrets. Préserver les originaux externes et les sauvegardes. Une ancienne version ne peut pas ouvrir le schéma 8.

## Suite

**Phase 00.8 — Protocol Lab & Custom Protocol Designer.** Commencer par des descriptions déclaratives sur des messages synthétiques connus. Préserver le lien aux octets d’origine, les limites de ressources et les incertitudes du découpage. Continuer les mesures sur le scanner et le disque et prévoir une recette sur appareil de test autorisé.

Configuration Codex recommandée pour la suite, `gpt-6.3-astra` avec `xhigh` pour la direction, les structures et la concurrence. Utiliser `medium` pour les lots indépendants et au plus quatre sous-agents selon les places disponibles, répartis entre Protocol, Network, Desktop et Security & QA.

## Proposition de commit en anglais

```text
Guide game client observation and add evidence-linked packet inspection

Recommend a capture, local listener or device recording from static client hints.
Reconstruct directional TCP streams with explicit gaps, conflicts and provenance.
Add bounded decoders, binary search, comparisons, annotations and Codex V6.
Migrate projects to schema 8 and stabilize scanner restart during SQLite activity.
Verify legacy workflows and ship the portable Windows development build.
```
