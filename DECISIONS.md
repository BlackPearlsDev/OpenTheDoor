# Décisions techniques · 00.1 à 00.9.5

| Décision | Motivation et conséquence |
| --- | --- |
| 00.9.5 · Preuve | Les 260 extensions relues portent l’UID −1. Une connexion ciblée récente sur le même appareil fournit au plus une confiance moyenne. Aucun retraitement ne transforme le périmètre demandé en propriétaire. |
| 00.9.5 · Conservation | Le schéma 12 conserve les compteurs sans les octets exclus. Garder `full_payload=false` dans les deux modes, car l’[expérience native](docs/PCAPDROID_METADATA.md) distingue journal interne et PCAP. |
| 00.9.5 · Reconstruction | Le diagnostic distingue trou de séquence, rejet hors périmètre, limite de contexte et aperçu raccourci. Le découpage binaire cohérent dans les deux sens reste une hypothèse. |
| 00.9.5 · Échec de connexion | Une réponse RST avec l’accusé attendu après un ou plusieurs SYN identiques, sans contenu, justifie une ligne TCP de diagnostic. Les noms, adresses et ports des applications de référence ne font partie d’aucune règle du moteur. |
| 00.9.4 · Attribution | [PCAP classique étendu](docs/PCAPDROID_METADATA.md) en direct, PCAPNG facultatif en import. Le schéma 11 conserve les indices d’origine. Un filtre de collecte ne prouve pas l’identité du propriétaire. |
| 00.9.4 · Analyse | Les limites de page restent explicites. Une hypothèse binaire exige une consommation complète. Les valeurs Protobuf sans schéma conservent leurs numéros. Pas de nouvelle bibliothèque de désérialisation. |
| 00.9.4 · Partage | Les alias et mesures de la page sont distincts du texte privé facultatif. Double accord pour inclure des valeurs sélectionnées. |
| 00.9.3 · Écran unique | Un clic enchaîne l’analyse et la préparation. Un accord récent peut être réutilisé après vérification du même périmètre. Le guide est facultatif. |
| 00.9.3 · Lecture | [Vue dérivée](docs/AUTOMATIC_PACKET_ANALYSIS.md) hors du réseau et de JavaFX. Les paquets originaux, le sens observé et les fragments restent distincts. |
| 00.9.3 · Données | Historique privé par source. Export simple filtré distinct de V8. Aucune migration. |
| 00.9.2 · Android | Une sonde de liaison distingue l’accès ADB de la réception. La demande à PCAPdroid cible un package via son API publique. L’autorisation et l’exécution du jeu restent humaines. [Alternatives](docs/EMULATOR_COMPATIBILITY.md) |
| 00.9.2 · Persistance | Flux PCAP sur TCP local, limites du direct et preuve par identifiant de capture. L’empreinte du transport et le package demandé restent dans le projet. Un paquet seul ne prouve pas l’application. |
| 00.9.2 · Recette | Les trames synthétiques, le trafic réseau du laboratoire et l’observation d’une application ont des verdicts distincts. [Validation](docs/ANDROID_CAPTURE_VALIDATION.md) |
| 00.9.1 · Parcours | Mode simple par défaut, mêmes services et accès aux outils complets. La recette mesure les actions et exige un contrôle visuel. |
| 00.9.1 · Réseau | Seul le démarrage explicite autorise le périmètre affiché. La présence d’un port ne prouve aucun trafic. Les observations et la démonstration sont distinguées dès l’enregistrement. |
| 00.9.1 · Reprise | Un signet privé par projet réutilise le schéma 10. Ni les octets ni le consentement au réseau ne font partie des préférences. |
| 00.8 · Description | JSON fermé, références antérieures et tailles bornées. Les idées de séquence, de condition et de sous-structure de [Kaitai Struct](https://doc.kaitai.io/user_guide.html) guident la conception. Aucun compilateur, script, import de code ou module KSY chargé. |
| 00.8 · Source | La lecture du laboratoire suit la persistance. Le flux, la session, l’écoute puis le projet déterminent la priorité des associations. L’analyse du client de test est explicite et séparée. |
| 00.8 · Révisions | Profils et résultats privés dans le schéma 9. Une copie globale entre projets reçoit un nouvel identifiant à l’import. Les contre-exemples acceptés réfutent le résultat et les doublons ne renforcent pas la validation. Le ZIP V7 omet les noms, constantes, corps, libellés, notes et chemins privés. |
| 00.7 · Observation | Analyse statique puis décision explicite. Capture par port et éventuellement IP numérique, écoute locale sur boucle locale ou import Android. Aucun lancement du client. |
| 00.7 · Flux | Deux sens, premier octet observé retenu, preuve des conflits, fichier temporaire privé et index borné. Aucun remplissage des trous. [Règles](docs/STREAM_INTEGRITY.md) |
| 00.7 · Données | Schéma 8, empreintes privées des plages et liens vers les enquêtes. V6 partage des résultats dérivés avec alias. [Architecture](docs/PACKET_INSPECTOR.md) |
| 00.6 · Capture | JNA 5.17.0 sous Apache 2.0, Npcap facultatif et externe, lecteurs Java hors ligne. [Choix et alternatives](docs/NPCAP_INTEGRATION.md) |
| 00.6 · Données | Référence SHA-256 par défaut, copie des trames sur accord, statistiques absentes laissées inconnues, liens entre preuves consultables. [Moteur](docs/CAPTURE_ENGINE.md) |
| D01 · Java 21 et Maven Wrapper | Remplacer les listes manuelles de sources et le classpath non reproductible. Les scripts restent des entrées compatibles. Le JAR actif est dans target avec son dossier lib. Les deux binaires historiques suivis par Git sont préservés, exclus du build et du ZIP. |
| D02 · Paquets Java par responsabilité | Stabiliser les interfaces avec des tests avant d’introduire plusieurs artefacts Maven. Sept anciennes classes directement dans net étaient exclues par les deux builds et sans appelant. Les implémentations actives restent sous net.http, net.tcp, net.proxy et detect. |
| D03 · Deux bureaux durant la migration | JavaFX est le démarrage par défaut. Swing reste accessible via --ui et Éditeur classique pour ne pas perdre l’édition des propriétés, le proxy ou la lecture d’anciens rapports. Il ouvre son propre processus. |
| D04 · Paramètres séparés | La fenêtre guidée n’active ni le profil historique ni l’enregistrement de corps. La CLI lit explicitement les profils. Les valeurs invalides déclenchent une erreur avant ouverture du port. Une configuration absente passée explicitement ne déclenche plus de démarrage par défaut. |
| D05 · Éléments de preuve | Empreinte du fichier, première source par adresse, limites et hypothèses explicites. Un domaine sans port ni transport ne suggère aucun serveur. HTTP sur 443 reste HTTP. |
| D06 · Entrées et stockage bornés | Lecture ZIP sans extraction, limites explicites et annulation. Métadonnées par défaut. Conservation brute seulement sur activation. Une file bornée protège les threads réseau et compte les pertes. Le format historique par fichiers reste temporaire. |
| D07 · Réponses HTTP | 404 en l’absence de route. Un fichier default.json répond seulement à /default.json. La suppression du faux succès modifie volontairement les tests reposant sur le fallback implicite. |
| D08 · Distribution | Image jpackage avec runtime jlink et lanceur CLI séparé. Un ancien dossier de build portable est conservé sous un nom horodaté. Le ZIP n’inclut aucun profil local. La publication reste manuelle. |

## Phase 00.2

| Décision | Motivation et conséquence |
| --- | --- |
| D09 · Profil indépendant | Le dossier du profil conserve langue, thème, chemin de travail et dernier UUID par emplacement. Changer de dossier ouvre un autre espace. L’ancien reste intact. |
| D10 · Une base SQLite par projet | Verrou exclusif de l’espace, schéma versionné, WAL, validation complète et clés étrangères. Chaque sauvegarde privée est autonome. La restauration génère un nouvel UUID. |
| D11 · Données brutes facultatives | Une référence session et séquence désigne un BLOB dans la transaction de l’événement. Les essais à un million d’événements justifient ce premier choix simple. Aucune comparaison avec des segments externes effectuée. |
| D12 · Pression et comptage | File limitée à 8 192 entrées et 32 Mio, réserve de 256 transitions. Producteur direct régulé, lecture TCP suspendue aux seuils, enregistrement validé après transaction. Comptage distinct des refus et des échecs. |
| D13 · Conservation manuelle | Quota initial de 4 Gio de pages utilisées par projet, marge nécessaire pour le WAL. Aucun effacement automatique. Une session interrompue garde une fin inconnue. |
| D14 · Partage local | La sauvegarde privée contient les données du projet. Les réglages JSON ne transportent que mode, port et quota. L’export Codex se limite aux statistiques et aux indications anonymisées. Les octets de session nécessitent un choix séparé. |
| D15 · Compatibilité | Le bureau historique et la CLI gardent leurs sorties. L’import explicite d’un ancien profil dans JavaFX reprend seulement le mode local et le port. Le lancement ne démarre aucune écoute. |


## Phase 00.3

| Choix | Justification |
| --- | --- |
| D15 · Lecture statique | Un lecteur de flux complète les lecteurs de structures bornés. Les modules sont enregistrés dans le code. Les utilitaires externes étudiés restent hors distribution. |
| D16 · SQLite 4 | Le contenu et la politique identifient un cache par projet. Le journal conserve chaque exécution, y compris les résultats réutilisés. Aucun offset fictif lors de la migration. |
| D17 · Décisions humaines | Des liens explicites associent analyses et sessions à une hypothèse. Les décisions et leurs justifications restent distinctes des observations. |
| D18 · Partage | Rapport V2 et ZIP Codex V2 à vocabulaire fermé. Chaînes locales uniquement sur choix explicite. Empreintes et tailles peuvent rester identifiantes. |
| D19 · Recherche | RE2/J 1.9 et motifs courts. Les signatures de rôle sont des littéraux, sans code exécutable. |
| D20 · Traçabilité 00.4 | Le schéma 5 conserve le lecteur et sa version. Le passage sur place exige une copie antérieure vérifiée. Aucune provenance rétroactive. |
| D21 · Bruit | Les fragments ambigus restent visibles avec leurs positions. Le rappel et les erreurs sont publiés séparément pour chaque référence connue. |
| D22 · Portée | La couverture compte les résultats de structure par élément. Les budgets restent actifs et donnent priorité aux champs typés, aux moteurs et aux adresses. |
| D23 · SDK | Un adaptateur AAPT2 à arguments fixes exige un accord ponctuel. Aucun installateur automatique ni ajout de bibliothèque Maven. Voir [le modèle de confiance](docs/EXTERNAL_ANALYZERS.md). |
| D24 · Partage | L’export Codex V3 enrichit les preuves sans publier les valeurs ni les chemins. Les lecteurs intégrés actuels et ceux attestés lors du scan restent distincts. |
| D25 · Stockage | Les dix comparaisons sont dispersées. Le moteur de capture et les garanties de synchronisation sont maintenus. |


## Phase 00.5

| Choix | Justification |
| --- | --- |
| D26 · Gestion des écoutes | Un service partagé par le bureau, la CLI et les tests. Projet et génération identifient chaque écoute active. Le port 0 et les espaces TCP et UDP distincts laissent le système arbitrer les conflits. |
| D27 · Observations | Un fragment TCP, un datagramme, un corps HTTP, une trame WS et un message WS ont des sens différents. Les formats proposés et les décisions humaines sont distincts. |
| D28 · TLS | JSSE et Netty déjà disponibles, identité PKCS#12 locale et validation du nom. Le serveur termine uniquement son propre trafic. Aucun changement de confiance global. |
| D29 · Stockage | Le schéma 6 conserve les BLOB et ajoute les détails en transaction. Une file équitable avant SQLite évite la concurrence directe entre écrivains du même projet. Les files de données restent bornées et les rejets visibles. |
| D30 · Affichage | Une fenêtre de 1 500 événements limite le travail JavaFX. Les lectures paginées reprennent en base. Une pause visuelle laisse la capture active. |
| D31 · Confidentialité | Les profils d’écoute et les réponses sont privés. Les huit compléments Codex V4 utilisent des alias, des compteurs et des codes limités. Aucun chemin, mot de passe, contenu brut ou clé. |
| D32 · Suite | La validation du scanner reste au programme qualité. La priorité suivante est la phase 00.6 sur la découverte et les captures explicitement autorisées. |

## 2026-12-27 · 00.9 · Reviewed local behavior

- Keep graph, forms, tests and standalone export on one immutable definition and step interpreter. Restrict execution to acyclic graphs, bounded templates and local events. When rules overlap, require distinct priorities.
- Pin profile snapshots. Reuse Protocol Lab framing, decoding and encoding. A profile copied into a new server starts with zero response actions.
- Use temporary listener slots on 127.0.0.1. Live instances hold their saved version even while the draft changes. Raw evidence and persistent simulation variables require separate opt-ins.
- Store revisions and reports in schema 10. Restore as a new revision. Distinguish private exports containing synthetic constants from the filtered [V8 archive](docs/CODEX_V8.md).
- Ship fixed Java launchers and reusable headless components. Keep test identities outside exported projects. Reuse the JDK 21 build and wrapper. No new runtime dependency.
