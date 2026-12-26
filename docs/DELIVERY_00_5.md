# OpenTheDoor 3.0.0-dev.5 · Livraison 00.5

26 décembre 2026 · Windows x64 · **GO conditionnel** pour les essais de communication locale autorisés.

Le [Moniteur réseau](LISTENER_MANAGER.md) permet de créer, démarrer, tester et observer plusieurs services depuis un même projet. Les six transports prévus fonctionnent sur la boucle locale. Le principal point de vigilance est le délai de vidage des écritures sur un disque occupé. Une erreur de concurrence observée pendant la phase a conduit à une reconstruction du paquet et à de nouvelles mesures. La version retenue répond aux contrôles locaux. Les appareils externes, les campagnes prolongées et la signature Windows restent hors validation.

## Fichiers livrés

| Élément | Emplacement ou valeur |
| --- | --- |
| Exécutable | `E:\Logiciel_Dofus\java-2023-06\OpenTheDoor\out\OpenTheDoor\OpenTheDoor.exe` |
| Archive | `out/OpenTheDoor-3.0.0-dev.5-windows-x64.zip` |
| Taille | 63 497 114 octets, soit 63,50 Mo ou 60,56 Mio |
| Somme | `out/OpenTheDoor-3.0.0-dev.5-windows-x64.zip.sha256` |
| SHA-256 | `7baf902ae1e0a8757d24722fa4cef610a720a99ac0a104ae223c9e91dd5ac0a4` |

Utilisez l’image courante ou extrayez le ZIP complet. Les archives antérieures restent dans out. L’ancienne installation dev.4 a été conservée dans `out/OpenTheDoor-previous-20261226-212136`. Le dossier `out/OpenTheDoor-previous-20261226-212615` est un **candidat dev.5 écarté** après l’échec en répétition. Utilisez l’empreinte ci-dessus. Aucun envoi, commit ou publication GitHub. Le profil de service existant est inchangé et n’a pas été lancé.

## Recette graphique

1. Lancez OpenTheDoor.exe. Si le projet vient d’une version antérieure, laissez assez d’espace pour la sauvegarde de migration. Gardez cette sauvegarde privée.
2. Choisissez **Vue d’ensemble → Essayer un exemple**. Confirmez l’enregistrement de l’exemple synthétique. Dans **Données**, sélectionnez la réception puis la réponse et comparez le JSON en UTF-8.
3. Dans **Moniteur réseau → Écoutes**, ajoutez une écoute UDP sur 127.0.0.1, port 0. Enregistrez puis démarrez. Les deux écoutes doivent être en cours. Sélectionnez UDP et ouvrez **Client de test**. Connectez le client local et envoyez `00 2a ff` en HEX. Avec écho activé, la réponse reprend ces trois octets. L’écran des connexions représente un correspondant temporaire.
4. Testez le **Diagnostic**. Pour HTTP, définissez la réponse de la méthode et de la route souhaitées. Un chemin absent renvoie 404 par défaut. Pour HTTPS ou WSS, suivez le [guide des certificats](TLS_CONFIGURATION.md).
5. Figez l’affichage puis reprenez-le. Vérifiez les compteurs. Cliquez sur **Tout arrêter**, attendez la fin de l’écriture puis consultez **Historique** ou **Sessions**. Conservez les corps uniquement pour les essais autorisés.
6. Depuis **Adresses**, préparez un test local ou reliez une session à une hypothèse. Dans **Données**, reliez une observation à cette enquête. Décidez du statut selon les preuves. **Exporter pour Codex** produit un ZIP local filtré. Relisez-le avant partage.

## Ce qui a changé

- [Moteur V2 et audit](NETWORK_ENGINE.md). Les configurations du projet ont chacune leur cycle de vie, leurs canaux, leurs pairs et leur session. Le client intégré et la [CLI](CLI_REFERENCE.md) réutilisent les services du bureau. Le démarrage reste explicite.
- [Transports](SUPPORTED_PROTOCOLS.md). TCP par fragments, UDP par datagrammes, HTTP/1.1 et HTTPS avec routes locales et réponses configurables, WS et WSS avec messages texte et binaires, fragments et contrôles. Les [adaptateurs](TRANSPORT_ADAPTERS.md) précisent les limites.
- [Détection](PROTOCOL_ENGINE.md). Validation structurelle bornée, niveau de confiance, raison et alternatives. Le formatage ne remplace jamais les octets de référence. Vue en direct, historique paginé, console et client d’essai disponibles en français et en anglais.
- [Diagnostic](CONNECTION_DOCTOR.md). Disponibilité, port, interface, échange local, certificat, HTTP, WebSocket, TLS, stockage et détection limitée d’ADB. Les contrôles expliquent les résultats incertains.
- [Schéma 6](NETWORK_MIGRATION.md). Paramètres par projet, liens vers les observations, diagnostics, détails des pairs et des événements. Les huit compléments Codex V4 portent l’archive à 29 fichiers. Les clés, certificats, chemins d’écoute, noms privés et corps ne sont pas inclus.

## Contrôles de livraison

| Domaine | Résultat |
| --- | --- |
| Compilation | **PASS** sous Temurin 21.0.13.1+2. 266 tests réussis, aucun échec, aucune erreur et aucun ignoré. Les 227 identifiants historiques sont présents. 39 tests supplémentaires. |
| Gestion des services | **PASS**. Six écoutes démarrées, TCP et UDP sur le même port, conflit d’une septième isolé, arrêt groupé, dix redémarrages et arrêt avec client actif. La réouverture ne démarre aucun service. |
| Charge et pairs | **PASS**. 16 connexions TCP simultanées, 4 correspondants UDP et 8 clients par série HTTP, HTTPS, WS ou WSS. Dans la série mixte, deux clients sur chaque transport sont actifs en même temps, soit 10 connexions et 2 correspondants. |
| HTTP et WS | **PASS**. Sept méthodes, corps binaires, persistance, types de contenu, statuts, pipelining, limites et refus de chemins non sûrs. WS et WSS testés séparément avec fragmentation, ping intercalé, pong, fermeture et erreurs. |
| TLS | **PASS**. Négociation 1.2 et 1.3, suite, certificat approuvé, refus de certificat inconnu, nom incompatible, dates invalides, interruption, délai et inversion HTTP/HTTPS. JSSE indépendant et Python/OpenSSL sur identités RSA générée et EC importée. Aucun changement de magasin système. |
| Stockage | **PASS après correction**. Une répétition avant correction a signalé 80 observations HTTP incomplètes. Le nouveau mécanisme de tour équitable est testé en bloquant volontairement les écritures. Les essais suivants vérifient les corps et le solde de chaque session. Détails et échecs initiaux dans les [mesures](NETWORK_BENCHMARKS.md). |
| Migration | **PASS** avec le JAR final. Deux projets dev.4, deux copies automatiques et trois restaurations. Préférences, annotation, investigation, 23 observations, 6 adresses, 135 458 octets exacts et 4 contenus volontairement absents. Une copie incohérente reste au schéma 5. |
| Interface et langues | **PASS**. Démonstration, client, console figée sous UDP, TCP sous charge, diagnostics, gestion de groupe, liens d’enquête, deux thèmes, fenêtre compacte. 33 images de contrôle. 727 clés générales et 133 clés réseau par langue, uniques dans leurs bundles et identiques en FR et EN. |
| Partage | **PASS**. 29 entrées V4, JSON analysé, marqueurs privés absents, alias de session et d’hypothèse cohérents, compteurs vérifiés. Les sauvegardes privées gardent les données sensibles. |
| Non-régression | **PASS**. Ancienne écoute TCP/HTTP, proxy de laboratoire, sessions, CLI, thèmes, analyseurs, preuves, comparaisons, exports antérieurs et gestion de projets. Le [corpus](CLIENT_VALIDATION_CORPUS.md) retrouve 11 formats sur 11, 2 variantes Unity, 4 libellés APK et 16 marqueurs sur 16 avec positions et encodages. Les 2 faux positifs du bruit de 32 Mio subsistent. La lecture de 320 Mio prend 915,48 ms puis 24,99 ms avec cache. |
| Windows autonome | **PASS**. 214 fichiers identiques entre image et ZIP. JavaFX et éditeur classique démarrés puis arrêtés proprement, deuxième extraction avec le même projet et les mêmes préférences. CLI sans Java externe, scan Markdown et rejet d’une configuration invalide. Des clients Python ont testé TCP, UDP et HTTP ensemble sur la CLI livrée, huit observations sans corps persisté. |

## Chiffres à retenir

Le journal de compatibilité a traité 100 000 événements en 98 ms avec un plafond de 48 Mio. Le JAR final a enregistré un million d’événements SQLite de 128 octets en **69,152 s en essai isolé** et en **120,509 s sous charge disque concurrente**. Les deux relectures donnent le même SHA-256, sans événement incomplet ni rejet. Les 7 743 événements en attente au début du vidage ont été conservés. Le pic de tas échantillonné du banc isolé atteint 72 589 136 octets, environ 69,23 Mio. Les tests de disque plein simulé, d’erreur d’écriture et de saturation vérifient séparément les pertes imposées.

Le banc de six transports atteint un pic de 49 855 880 octets de tas, environ 47,55 Mio. Il vérifie 1 992 échanges par séries, puis 240 échanges répartis entre 12 clients actifs en même temps sur six transports. Les séries emploient 512 octets par direction et par échange. L’arrêt groupé a pris 13,101 s sous charge disque. Le contrôle distinct sur le runtime embarqué confirme les six transports. Les 64 sondes JavaFX pendant 4 096 échanges TCP de 128 octets ont mesuré un délai maximal de 7,50 ms. Les résultats détaillés, les fichiers de mesures et les conditions figurent dans les [benchmarks](NETWORK_BENCHMARKS.md).

## Limites et suite

- **NOT TESTED** pour un deuxième ordinateur, un appareil Android réel, un trajet depuis un émulateur, les réseaux privés externes, les chaînes de certificats d’entreprise, la révocation en ligne et les sélecteurs natifs de fichiers dans toutes les configurations. Le certificat intégré couvre la boucle locale. Le produit est non signé.
- **NOT TESTED** pour les pertes UDP avant réception, les longues campagnes, les plafonds maximaux avec de vrais clients et les pannes physiques pendant migration. Le comptage commence à l’entrée du logiciel. Une interruption brutale peut faire perdre des événements encore en mémoire.
- Les métadonnées HTTP sont filtrées. Le stockage de corps décodés ne permet pas de reconstituer le flux HTTP ou TLS sur le fil. HTTP/2, reconstruction TCP, décodeurs métier, capture passive, PCAP, serveur MCP et extensions tierces restent hors périmètre. Les raccourcis d’association proposent les 100 dernières sessions. La vue rapide conserve des compteurs distincts.
- Le [backlog qualité](../ROADMAP.md) maintient les variantes Unity, IL2CPP natif, Flash et AIR, les ressources Android complexes, la mesure du rappel, les faux négatifs et la variabilité SQLite. Le corpus ne démontre pas une couverture générale.
- Prochaine mission recommandée, **Phase 00.6 — Network Discovery, Passive Capture & PCAP**. Définir les sources autorisées et les limites de confidentialité, puis valider les imports sur des captures de laboratoire.
- Configuration Codex recommandée, `gpt-6.3-astra` avec `xhigh` pour la direction, les transports, la sécurité et l’intégrité, `medium` pour les lots isolés. Conserver les profils Network, Protocol, Desktop et Security & QA, avec quatre sous-agents maximum selon les places disponibles.

## Proposition de commit en anglais

```text
Add project-scoped network monitoring and six local test transports

Manage concurrent TCP, UDP, HTTP, HTTPS, WS and WSS listeners.
Add local TLS identities, connection diagnostics and a built-in test client.
Persist typed observations and investigation links with fair SQLite writes.
Ship filtered Codex V4 reports and cover upgrades, load and binary integrity.
```
