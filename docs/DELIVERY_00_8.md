# Livraison 00.8 · OpenTheDoor 3.0.0-dev.8

27 décembre 2026 · Windows x64 · **GO conditionnel** pour le laboratoire hors ligne, l’étude privée de données autorisées et les tests locaux. Le parcours graphique est utilisable avec les données synthétiques fournies, y compris sans capture active. Les validations externes sur matériel et les formats avancés restent ouverts.

## Première utilisation

1. Lancez `E:\Logiciel_Dofus\java-2023-06\OpenTheDoor\out\OpenTheDoor\OpenTheDoor.exe`. Pour la version ZIP, extrayez le dossier entier.
2. Choisissez **Protocol Lab → Explorer la démo**. Dans **Structure**, la ligne `name` montre Nova. Le champ occupe les octets 4 à 7 du corps, soit 6 à 9 du message complet. **Original** affiche aussi le préfixe de longueur. Double-cliquez sur un champ pour le modifier, puis utilisez **Annuler**.
3. Dans **Générer**, cliquez sur **Générer et vérifier**. Dans **Tests et historique**, sans sélectionner de ligne, lancez **Tester**, puis **Comparer** avec v1. Les quatre refus sont attendus. La v2 ajoute le message Orbit. **Différences** affiche la modification et les anciens résultats. **Enregistrer** conserve une nouvelle révision.
4. Pour votre propre client, ouvrez **Analyser un EXE ou un APK → Observer ce client**. Vérifiez le protocole et le port proposés. Choisissez une capture ciblée autorisée pour une connexion existante, une écoute locale pour un client configuré pour joindre ce PC ou une capture importée depuis Android. Autorisez la conservation des octets si nécessaire. Démarrez la collecte puis lancez le client vous-même.
5. Arrêtez la collecte, attendez la sauvegarde et ouvrez **Inspecteur de paquets**. Sélectionnez une trame ou suivez le flux TCP. Révélez les octets, sélectionnez une plage, puis cliquez sur **Comprendre ce flux**. Enregistrez le profil, ajoutez des exemples différents et conservez les contre-exemples. Voir le [guide utilisateur](PROTOCOL_LAB_USER_GUIDE_FR.md).

Une écoute locale ne redirige aucune connexion. Une cible trouvée dans le fichier peut concerner un service auxiliaire. L’outil ne déduit pas le fonctionnement complet d’un jeu et ne déchiffre aucun trafic. Les profils et captures privés demeurent locaux. L’export Codex V7 écrit un fichier à relire avant partage.

## Ce que contient le laboratoire

- **Éditeur graphique** avec profils par projet et bibliothèque de copies locales, création, modification, duplication, suppression confirmée, archivage, restauration, comparaison de révisions et éditeur JSON strict. Création de champs à la souris depuis le HEX, déplacement, imbrication, contraintes, descriptions, aperçu, annuler et rétablir. Les conditions et chemins complexes demandent la syntaxe courte du [format](PROTOCOL_DEFINITION_FORMAT.md). Aucun script ni code à compiler.
- **Champs** entiers signés et non signés de 8 à 64 bits, flottants finis de 32 et 64 bits, booléens, énumérations, drapeaux, octets, réserves, ASCII, UTF-8, UTF-16 LE et BE, VarInt non signé, tableaux et structures. Ordre BE ou LE. Taille fixe, préfixée, délimitée, restante ou définie par une valeur antérieure.
- **Frontières** pour sélection unique, taille fixe, séparateur, NUL, CRLF, longueurs de 8, 16 ou 32 bits, VarInt, position et en-tête paramétrés, longueurs inclusives ou exclusives, objets et tableaux JSON. Un en-tête supplémentaire doit être fourni pour le générer. Une seule règle commune par profil. Les hypothèses affichent les incompatibilités.
- **Transformations disponibles** pour plage, HEX, Base64, texte, JSON, XML, GZIP, ZLIB et DEFLATE brut. Les signatures LZ4 et Zstandard et les indices historiques AMF restent des signaux partiels. Aucun décodeur générique MessagePack, CBOR, BSON, Protobuf, AMF ou Brotli. Aucune inférence de schéma ni d’interprétation métier. [Étude des bibliothèques et licences](SUPPORTED_DECODERS.md).
- **Tests privés** avec hypothèse, limites, auteur du profil, groupes, résultats individuels, diagnostics de champs, ambiguïtés et reliquats. Comparaison de séquences et rejeu d’une référence conservée. Le verdict est limité au corpus concerné. Le ZIP de partage retire les éléments sensibles selon les [règles V7](CODEX_V7.md).
- **Associations** de versions à un projet, une session, un flux, une écoute ou un client local. Interprétation à l’ouverture des événements sélectionnés et analyse facultative de la réponse du client local. Le récepteur n’attend jamais le décodeur. Aucune automatisation de réponse serveur.

## Fichiers et décisions

La [synthèse technique](PROTOCOL_LAB.md) détaille les composants réemployés. Les ajouts principaux se trouvent dans `src/openthedoor/lab`, les vues `desktop/Lab*` et les services `storage/Lab*`. Les intégrations touchent le bureau, l’inspecteur, le client local, la commande `--inspect`, le partage et le stockage. Les tests, scripts, guides, traductions, fichiers de version et de suivi ont été actualisés. Aucune dépendance d’exécution ajoutée. Licence du projet MIT. L’archive contient les avis de Java, OpenJFX, Netty, stockage, RE2/J et JNA. Les approches de [Kaitai Struct](https://doc.kaitai.io/user_guide.html) ont été étudiées sans embarquer son compilateur.

## Distribution vérifiée

| Élément | Valeur |
| --- | --- |
| Exécutable | `E:\Logiciel_Dofus\java-2023-06\OpenTheDoor\out\OpenTheDoor\OpenTheDoor.exe` |
| Archive | `E:\Logiciel_Dofus\java-2023-06\OpenTheDoor\out\OpenTheDoor-3.0.0-dev.8-windows-x64.zip` |
| Fichier de contrôle | `out/OpenTheDoor-3.0.0-dev.8-windows-x64.zip.sha256` |
| SHA-256 du ZIP | `bfe29909b1e9cd478f331e7dd9f50e463bb82af401d39e27efda4bb9a6e6ecb0` |
| Taille | 66 281 917 octets, soit 66,28 Mo |
| SHA-256 du JAR livré | `8763738479a782d3aac9f88105df27e64b5618641c426ccc50013f09ae9dc82e` |
| Image dev.7 conservée | `out/OpenTheDoor-previous-20261227-142402` |

Les 230 fichiers du ZIP ont été comparés individuellement à l’installation. Les sept précédentes archives passent le contrôle de leurs empreintes respectives. `config.properties` et `scripts/LoadCheck.java` sont inchangés. Tous les essais utilisent des données de test et des profils temporaires. Aucun client importé exécuté, projet personnel ouvert, pilote ou certificat installé. Aucun commit ni publication.

## Contrôles de livraison

| Domaine | État | Preuve, résultat et portée |
| --- | --- | --- |
| Compilation, tests historiques et ajouts | **PASS** | Base `b9e7fcb`, 363/363. Première intégration 426/426. Construction Windows finale avec JDK 21 et JavaFX, 428/428, zéro échec, erreur ou test ignoré. Les 363 identifiants historiques sont présents et 65 tests ajoutés. [Commandes et mesures](PROTOCOL_BENCHMARKS.md). |
| Interface et création de profil | **PASS** | Le [parcours JavaFX](../src/test/java/openthedoor/desktop/LabWorkflow.java) part d’une sélection de deux octets, ajoute un champ en HEX, annule, enregistre, ouvre la démo, contrôle les valeurs, modifie la définition, refuse un JSON invalide, génère, compare et enregistre une troisième version. Vérification des captures française sombre et anglaise claire, dont une petite fenêtre. |
| Structure, types, contraintes et références | **PASS** | [29 tests du codec](../src/test/java/openthedoor/lab/LabCodecTest.java) avec 512 vecteurs numériques, 4 096 mutations et un aller-retour de 1 Mio. Ordres, signes, précision, chemins, positions imbriquées, limites, tableaux, options, constantes, dépendances circulaires, ambiguïtés et entrées inconnues. |
| Découpage, fragmentation, données manquantes | **PASS** | Préfixes, tailles, en-têtes et délimiteurs testés. Neuf tests du découpage et 16 000 essais de fragmentation supplémentaires sur les huit règles. Le suivi refuse une sélection traversant une lacune. Un flux contradictoire ne reçoit pas de décodage valide. |
| Décodage et génération | **PASS** | [Vecteurs indépendants](PROTOCOL_VALIDATION.md). Six messages complets sur cinq échantillons positifs. Aller-retour binaire exact dans les deux sens lorsque la structure est complète. Une troncature et trois rejets attendus dans les quatre cas négatifs, 40 octets inexpliqués conservés et deux diagnostics de constante. |
| Transformations et compression | **PASS** | Sept tests du pipeline. Lecture GZIP puis JSON dans la fenêtre avec contrôle de la sortie exacte. Limites de ratio, profondeur, taille, faux marqueurs et erreurs de format. Les transformations ne sont pas inversées à la génération. |
| Hypothèses et corpus distinct | **PASS** | Les exemples de développement dupliqués en validation ne suffisent pas. Deux positifs réservés à la validation sur Orbite v2. Le témoin accepté à tort réfute la structure. Une limite de ressources bloque la validation. Le contrôle porte sur l’empreinte de chaque sélection entière. |
| Persistance, révisions et séquences | **PASS** | Comparaison v1/v2 sur les mêmes références, échec attendu en v1, intervalles, ordre temporel, historiques immuables et rejeu après retrait. 50 comparaisons persistées d’affilée puis répétition. Essai isolé de stockage de 256 exemples sur 16 Mio et 2 560 résultats injectés sous 96 Mio. |
| Migration SQLite | **PASS** | [Migration](LAB_MIGRATION.md) refaite de la référence vers le JAR final. Sauvegarde vérifiée avant schéma 9. 44 tables historiques inchangées, six nouvelles tables vides, 18 trames, trois preuves vérifiées, deux restaurations, réouverture, préférences identiques et refus d’une base incohérente. |
| Inspecteur et enquêtes | **PASS** | Lecture depuis les trames et flux avec preuve, annotation au bon décalage, retour aux données brutes, plages devenues indisponibles, séparation entre positions originales et dérivées. |
| Écoutes, clients de test et TLS local | **PASS** | [Intégration UDP](../src/test/java/openthedoor/lab/LabIntegrationTest.java) avec associations client, écoute, session, projet et flux. Corps original identique après erreur de décodage. TCP, UDP, HTTP, HTTPS, WS et WSS testés ensemble avec conflit de port isolé, dix redémarrages et arrêt sous charge. |
| Fichiers et partage | **PASS** | Import d’une nouvelle identité, ZIP synthétique contrôlé, refus des entrées hors liste, des captures et de l’écrasement. JSON, CSV et Markdown produits. Export [V7](CODEX_V7.md) à 63 entrées sans marqueurs privés, contrôlé aussi dans le portable. V6 conservé en API. |
| Sécurité et dépendances | **PASS** | Schéma fermé, JSON malformé, dépassements, références interdites, XML avec accès externe refusé, décompression excessive, annulation et refus de données opaques. Aucun avis retourné par la requête OSV sur 34 coordonnées publiques. Les 22 JAR d’exécution sont identiques à dev.7. Ce contrôle ne certifie pas les composants natifs. |
| Mémoire, temps et annulation | **PASS** | Détails dans les [mesures](PROTOCOL_BENCHMARKS.md). Un million de corps simples en 559,402 ms et imbriqués en 1 145,085 ms. Zéro erreur ou reliquat sur ces vecteurs. Pic du banc imbriqué au million de 42 981 520 octets. 250 000 messages avec le bureau actif, p95 de la file 0,268 ms, tas 78 857 088 octets. Arrêt pendant le test sans rapport incomplet. |
| Débit historique et intégrité binaire | **PASS** | Un million d’événements SQLite en 79,905 s, référence du jour 94,031 s. Empreintes identiques. Import du million de trames en 32,461 s. Reconstruction du million de segments en 1,123 s. Échecs provoqués de stockage et saturation comptabilisés séparément. |
| Parcours depuis les clients de test | **PASS** | L’exécutable portable indique une capture ciblée pour Orchid.exe avec HTTPS sur TCP, port 443 déduit. Pour orchid.apk il recommande le parcours Android. Les indices bruts incluent aussi la chaîne `4.2.0.0` sans protocole connu. La suggestion principale reste une piste. La capture guidée sur 127.0.0.1 conserve exactement 36 octets utiles. |
| Scanner, Unity, Android et concurrence | **PASS** | Vérification indépendante des 11 formats, des 16 marqueurs et de leurs positions et encodages. Huit interruptions ciblées, 300 relances en concurrence avec Investigation, 40 redémarrages JavaFX dont 20 immédiats, changement de projet et fermeture. |
| Capture, graphe et historique | **PASS** | Import PCAP et PCAPNG, reconstruction, recherches et affichage conservés. Deux minutes de capture Npcap, 24 000/24 000 sur les seuls ports de test réservés. Coexistence avec import et écoute, carte et filtres du bureau. Les pertes inconnues demeurent sans estimation. |
| Traductions | **PASS** | 1 842 clés uniques par langue. Neuf paires strictement identiques, dont 274 clés pour l’éditeur et 98 pour les résultats. Les codes et les chemins de champs restent techniques. |
| Installation autonome | **PASS** | [Essai portable](../scripts/test-portable.ps1) sur deux extractions avec le même profil temporaire et sans Java système dans le chemin. Ouvertures du bureau et de l’éditeur classique, fermetures propres, préférences conservées, aucune écoute au démarrage, démo et comparaison, import JSON, partage, analyse APK synthétique et rejet d’une configuration invalide. |
| Appareils et réseaux physiques, Nox, Flash/AIR, second PC, Windows sans pilote installé | **NOT TESTED** | Le laboratoire hors ligne ne démarre aucune capture. Les tests ont été exécutés sur un poste où Npcap est présent. |
| Sélecteurs de fichiers Windows et parcours manuels exhaustifs | **NOT TESTED** | Contrôles des services d’import, export et copie et parcours graphique principal automatisé. Aucun essai exhaustif des dialogues du système. |
| Formats P1 avancés, coupure électrique, disque système réellement plein | **NOT TESTED** | Les candidats de bibliothèque ne sont pas embarqués. Les pannes et le quota testés sont simulés. |

### Incidents et réserves

Une déclaration Java invalide a bloqué une première compilation de travail. Un ancien contrôle graphique ciblait le mauvais champ de taille. Un essai partiel de migration réutilisait une constante compilée de la version précédente. Une erreur de syntaxe a bloqué la première lecture du script portable enrichi. Ces incidents ont été corrigés et les contrôles concernés sont repassés. Aucun échec ouvert parmi les contrôles exécutés.

Les temps de vidange restent variables. Sur le même poste, deux arrêts mixtes ont pris 7,87 s et 3,78 s. La mesure du million ne garantit pas les temps sous charge. Le diagnostic historique d’une chaîne courte pouvant ressembler à un domaine subsiste dans les données brutes. Les résultats statistiques ne remplacent pas une validation métier indépendante. Une archive de profil est privée par défaut. Un changement de fichier original peut empêcher le rejeu sans supprimer le rapport.

## Suite proposée

**Phase 00.9 — Visual Server Builder & Local Scenario Engine**. Commencer par une transition manuelle entre deux messages synthétiques d’un profil enregistré, un contrôle des conditions, une réponse locale explicite et un journal de test. Conserver la séparation entre acquisition et interprétation. Avant la version stable, prévoir la recette sur appareil et interface physique et poursuivre les mesures de temps de fermeture.

Configuration Codex recommandée pour la suite, `gpt-6.3-astra` avec `xhigh` pour la direction, les transitions, la concurrence et les contrôles de sécurité. Utiliser `medium` pour les lots indépendants et au plus quatre sous-agents selon les places disponibles, répartis entre Server Builder, Protocol, Desktop et Security & QA.

## Proposition de commit en anglais

```text
Add a visual Protocol Lab with versioned profiles and evidence-backed tests

Design message fields from packet selections and compare framing hypotheses.
Decode bounded structures, generate synthetic fixtures and replay saved test sets.
Keep original observations separate from derived data and profile revisions.
Migrate private projects to schema 9 and add redacted Codex V7 exports.
Verify the portable Windows build and preserve historical inspection workflows.
```
