# OpenTheDoor 3.0.0-dev.3 · Livraison de la phase 00.3

**26 décembre 2026 · GO conditionnel pour les essais locaux Windows x64.** Le parcours graphique, la persistance, les tests de sécurité ciblés, les contrôles de capture et la distribution passent sur les données synthétiques. La condition pour élargir le verdict à des clients réels est de valider des versions autorisées représentatives et les variantes de formats correspondantes. Aucun jeu tiers n’a été exécuté. Aucune publication GitHub.

## Lancer la version livrée

| Élément | Emplacement |
| --- | --- |
| Exécutable | `E:\Logiciel_Dofus\java-2023-06\OpenTheDoor\out\OpenTheDoor\OpenTheDoor.exe` |
| ZIP portable | `E:\Logiciel_Dofus\java-2023-06\OpenTheDoor\out\OpenTheDoor-3.0.0-dev.3-windows-x64.zip` |
| Contrôle | `out/OpenTheDoor-3.0.0-dev.3-windows-x64.zip.sha256` |
| Taille | 63 168 397 octets pour le ZIP, soit 63,17 Mo. Image extraite de 138 680 635 octets. |
| SHA-256 du ZIP | `67ea9b0a0885b7fcaaa454929c9e0c546b62a2b83c0296cdc5430d257662b475` |

Ouvrir directement l’exécutable ou extraire le ZIP entier dans un nouveau dossier. Conserver les dossiers voisins du programme. Java est fourni. Le paquet est local et non signé. La précédente image dev.2 reste dans `out/OpenTheDoor-previous-20261226-193736`. Le projet et les préférences personnels n’ont pas servi aux essais. L’ouverture d’un projet existant migre son schéma en version 4. Conserver une sauvegarde de la dev.2 avant la première ouverture pour permettre un retour à l’ancienne version.

1. Choisir **Français** et **Essayer un exemple**. La synthèse contient trois URL et trois domaines. Rechercher `wss://` et sélectionner le résultat.
2. Cliquer sur **Voir les preuves** puis **Épingler**. Renommer l’hypothèse, écrire une note et enregistrer. Vérifier la chronologie.
3. Dans **Analyse du jeu**, choisir un fichier autorisé. Examiner **Fichiers**, **Technologies**, **Chaînes** et les éventuels avertissements. La sélection démarre automatiquement la lecture.
4. Analyser une seconde version dans le même projet. Dans **Comparer les versions**, sélectionner les deux lectures et examiner une différence. Rouvrir le logiciel puis retrouver l’enquête.
5. Pour partager un résumé, choisir **Exporter pour Codex** et relire le ZIP local. Aucun envoi automatique. Le [guide français](USER_GUIDE_FR.md) et le [guide anglais](USER_GUIDE_EN.md) accompagnent la distribution.

## Périmètre livré

- Le [scanner précédent](AUDIT_00_3.md) a été mesuré avant modification. Le [moteur hors ligne](ANALYZER_ARCHITECTURE.md) choisit ses lecteurs selon la signature et la structure. L’arborescence virtuelle conserve les tailles, les empreintes, les métadonnées et les aperçus limités.
- Les conteneurs ZIP classiques incluent les dispositions APK, XAPK, APKS, APKM, AAB, AIR et JAR. Les APK compatibles sont rapprochés par leurs déclarations. OBB bénéficie de quelques indices et du pied v1 lorsqu’il est accessible. Les lecteurs couvrent les déclarations XML/AXML, DEX 035 et 037 à 040, les classes Java, ELF/SO, PE/EXE/DLL, certaines tables CLI et IL2CPP, les en-têtes SWF, JSON, XML, INI, Properties, texte et des formes simples de YAML. La [matrice](SUPPORTED_FORMATS.md) détaille les niveaux réels.
- Les [règles de détection](ENGINE_DETECTION.md) distinguent Unity Mono, Unity IL2CPP, Android natif, Java, Flash, AIR, .NET et des indices conditionnels Unreal, Godot, Cocos2d, HTML5 ou Electron. Pas de version exacte de moteur inférée d’une chaîne isolée. Aucun moteur propriétaire identifié par défaut.
- Le lecteur Unicode fonctionne en flux. Les [indices d’adresse et de protocole](PROTOCOL_ENGINE.md) couvrent des URI, domaines, IPv4/IPv6, ports associés, routes et 19 familles de transport, de sérialisation ou de compression. Les statuts séparent la présence observée et le rôle supposé. Le mode expert partage le moteur et propose des limites et signatures personnalisables.
- Le [modèle de preuves](EVIDENCE_MODEL.md) conserve les hypothèses, modifications, éléments épinglés et liens vers plusieurs versions ou sessions. Le [comparateur](VERSION_COMPARATOR.md) utilise les inventaires du même projet. Les rapports V2 sont proposés en Markdown, JSON, HTML et CSV. Le ZIP Codex V2 contient 17 fichiers avec alias et manifeste. Les données privées restent locales par défaut.
- Les interfaces internes des sept familles de modules sont disponibles. Aucun chargeur de plugins tiers, aucune capture passive, aucun Visual Server Builder ou Protocol Lab complet. La CLI historique et l’éditeur classique conservent leurs usages.

## Contrôles de sortie

| Contrôle | Verdict | Preuve |
| --- | --- | --- |
| Référence et compilation finale | PASS | JDK 21, Maven Wrapper et JavaFX activé. 82 noms de tests précédents retrouvés. 152 tests réussis, zéro échec, zéro erreur, zéro ignoré. |
| Formats et moteurs | PASS | 34 tests sur structures, cas invalides, regroupement des splits, symboles et versions hors périmètre. |
| Encodages, adresses, rôles et protocoles | PASS | 21 tests du lecteur de signaux, dont les fragments de flux, Unicode, doubles occurrences et 256 Mio virtuels. |
| Preuves, comparaison, migration, cache, annulation et rapports | PASS | 15 tests ResearchTest, avec restauration, corrections humaines, quatre types de rapports, contrôles d’alias et confidentialité du ZIP V2. |
| Reprise de la dev.2 | PASS | Projet et sauvegarde générés dans un profil temporaire par le vrai JAR dev.2, puis ouverts et restaurés sous le schéma 4. Notes, rapport et six adresses retrouvés. Sauvegarde source inchangée. |
| Archives et sécurité | PASS | Tests historiques ZIP, plafonds, CRC, chemins et annulation. Revue indépendante sur sept rejets sans import partiel, XML avec DTD refusé et canaris absents des 17 fichiers. |
| Anomalies initiales | FAIL puis PASS | Correction d’une URL locale à hôte simple perdue dans l’index, d’un format inconnu affiché reconnu, d’un diagnostic d’en-tête masqué et de la promotion erronée d’un SWF tronqué après saturation des avertissements. |
| Bruit binaire | FAIL puis PASS pour la synthèse | 139 fragments accidentels conservés en confiance faible dans le test dédié. Zéro de ces fragments dans la synthèse initiale. La case de réaffichage et l’adresse tardive ont été vérifiées. |
| Interface et langues | PASS | Parcours JavaFX complet, deux thèmes, fenêtre réduite, captures de 25 états, 486 clés EN et FR appariées sans doublon. Le test ouvre les écrans, annule une analyse et reprend une investigation. |
| Non-régression | PASS | Projets, sessions, diagnostics, sauvegardes, CLI, HTTP et TCP locaux, proxy en boucle locale et arrêt propre. Données de référence du réseau ci-dessous. |
| Dépendances | PASS | 33 coordonnées Maven autorisées soumises à OSV, aucun résultat au moment de l’audit. Périmètre limité détaillé dans [SECURITY](../SECURITY.md). |
| Distribution | PASS | Exécution après extraction sans Java externe. Deux interfaces, deux extractions et même projet temporaire, conservation des préférences, scan CLI et rejet d’une configuration invalide. Les 214 fichiers de l’image correspondent aux empreintes dans le ZIP. |
| Clients réels, variantes protégées et trafic de services tiers | NOT TESTED | Fixtures locales uniquement. Aucun contournement de protection ou accès à un service découvert. |
| Autres postes, redémarrage Windows, longue endurance, sélecteurs natifs et signature | NOT TESTED | Le redémarrage du processus est testé. Les sélecteurs de fichiers Windows n’ont pas été pilotés. Pas de validation sur un autre système. |

## Mesures et réserves

Les [mesures de l’analyse](ANALYSIS_BENCHMARKS.md) distinguent les protocoles de test. Sur le même conteneur de référence de 10 Mio, la lecture hors base est passée de 57 à 117 ms avec les calculs supplémentaires. C’est un surcoût mesuré. Les captures n’empruntent pas ce chemin. Le test de 320 Mio très compressibles avec SQLite a pris 1,211 s, puis 58,04 ms avec cache. Le maximum de tas échantillonné était de 94,2 Mio. La comparaison de 61 lignes a pris 45,12 ms. L’annulation a laissé l’historique intact. Le test aléatoire distinct de 32 Mio a atteint la limite de chaînes et 145,3 Mio de tas aux points de lecture.

### Capture sur le JAR livré

Le banc [benchmark.ps1](../scripts/benchmark.ps1) a utilisé `target/windows-release` avec le JDK 21 et `-TestDesktop`. Le JAR analysé correspond à celui du ZIP. Les résultats des 10 scénarios et les empreintes sont dans [CAPTURE_RESULTS_00_3.csv](CAPTURE_RESULTS_00_3.csv). Les scénarios console, SQLite et réseau mesurent des opérations différentes.

| Scénario | Résultat observé |
| --- | --- |
| Référence console inchangée | 100 000 sur 100 000, zéro incomplet, 147 ms. Vérification du scanner historique sur 134 217 757 octets et URL finale en 406 ms. |
| SQLite 100 000 | 100 000 complets en 9,663 s. Aucun rejet. Le premier passage de la dev.2 avait pris 7,863 s. |
| SQLite 1 million | 1 000 000 complets en 83,844 s de traitement, 11 927 événements/s, zéro rejet ou incomplet, 67,6 Mio de tas observés et 273 211 392 octets de stockage. Relecture binaire et empreinte vérifiées séparément. |
| TCP sur boucle locale | 8 flux, 80 000 écritures, 168 fragments reçus et enregistrés, 10 240 000 octets vérifiés. Une lecture TCP ne représente pas nécessairement un message. |
| Soutenu et arrêt | 300 000 événements complets en 60,120 s. Vidage de 50 000 événements en scénario d’arrêt sans manque. |
| Incidents provoqués | Erreur de stockage et SQLITE_FULL signalées. La saturation a rejeté 9 984 événements sur 10 000. Dans les trois cas, reçus = enregistrés + incomplets + rejetés. |
| Reprise et interface | Lecture dans un nouveau processus, même empreinte sur les 100 000 blocs. Dernière page de 50 lignes jusqu’à la séquence 1 000 000 en 45,4 ms dans JavaFX. Médiane SQL séparée de 3,027 ms. |

Le [banc précédent](CAPTURE_BENCHMARKS.md) avait donné 100,657 puis 69,871 s au million. La variabilité du poste empêche d’attribuer un changement de débit à la nouvelle architecture sur un seul passage. Les sources de capture, les listeners, le proxy et les programmes historiques de charge n’ont pas été modifiés.

### Contrôle complémentaire du débit

Une deuxième comparaison locale a alterné les deux images Java avec le même programme CaptureBench, le scénario isolé de 100 000 événements, une base neuve par essai et un tas plafonné à 192 Mio. Ordre des passages et durées mesurées.

| Image | Durée | Intégrité |
| --- | ---: | --- |
| dev.2 | 7,041 s | PASS |
| dev.3 | 7,551 s | PASS |
| dev.3 | 8,709 s | PASS |
| dev.2 | 7,801 s | PASS |

Les quatre résultats partagent l’empreinte `af5bc87949a36d3a3277ce36ec46aebda5c40dffb1925e3f64f778920eb71850`. Aucun manque. Les deux temps dev.3 sont en moyenne plus élevés, 8,130 s contre 7,421 s. **Point de vigilance sur les performances**. Deux mesures par version ne suffisent pas à établir la cause ni à garantir une absence de ralentissement. Inclure une série de répétitions sur un poste au repos dans la phase 00.4.

## Limites et suite

Un indice statique ne démontre ni l’utilisation d’un protocole ni le rôle d’un serveur. Le cas `ABC.app` reste ambigu. UTF-16 sans marque d’ordre des octets, noms de domaines non recensés, variantes binaires, données compressées et ressources Android compilées peuvent échapper aux lecteurs. IL2CPP porte sur des dispositions ordinaires 27, 29 et 31. Le programme n’effectue ni décompilation complète ni lecture universelle des fichiers protégés. Les métadonnées profondes sont bornées aux premiers 16 Mio par feuille. Les captures et la base locale peuvent contenir des informations sensibles. Les rapports masqués conservent des empreintes identifiantes.

**Mission recommandée 00.4** — Constituer un corpus autorisé de paires de versions et mesurer le rappel, les faux positifs et le temps par lecteur. Prioriser les ressources Android, les variantes de métadonnées Unity et les espaces de travail volumineux. Refaire la recette sur un deuxième poste après redémarrage Windows. Conserver `gpt-6.3-astra` avec effort `xhigh` pour l’intégration, les contrôles d’intégrité et les lecteurs complexes, `medium` pour les tâches isolées courantes. Conserver les profils et le plafond de quatre agents de la session.

## Texte proposé pour GitHub

```text
feat: add offline client analysis and persistent investigations

Inspect nested artifacts, Android splits and selected Unity metadata layouts.
Track evidence, classify candidate endpoints and compare project runs.
Add private review exports, schema 4 migrations and Windows regression checks.
```
