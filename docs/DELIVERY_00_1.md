# Livraison 00.1 · OpenTheDoor 3.0.0-dev.1

**26 décembre 2026 · GO conditionnel pour essais locaux sous Windows x64.** L’interface, la CLI et la distribution ont été vérifiées sur le poste de développement. La capture exhaustive à haut débit et le déploiement public restent hors validation.

## Démarrer

Sur ce poste, ouvrez le dossier **out** du dépôt puis **OpenTheDoor**. Double-cliquez sur **OpenTheDoor.exe**. Cliquez sur **Français** puis **Essayer un exemple**. Aucune installation ni commande nécessaire. Pour transporter le logiciel, utilisez le ZIP entier et choisissez **Extraire tout**. Le programme a besoin de ses dossiers app et runtime.

| Livrable local | Chemin depuis la racine du dépôt |
| --- | --- |
| Bureau | `out/OpenTheDoor/OpenTheDoor.exe` |
| Ligne de commande | `out/OpenTheDoor/OpenTheDoor-cli.exe` |
| ZIP portable | `out/OpenTheDoor-3.0.0-dev.1-windows-x64.zip` |
| Empreinte | `out/OpenTheDoor-3.0.0-dev.1-windows-x64.zip.sha256` |
| Guide | [Guide Windows en français](USER_GUIDE_FR.md) |

ZIP de 49 869 806 octets. SHA-256 vérifié `3100db0729caf4b94e8c20f2999cd1862f16743b0e5181f9835c4d79aaa7420e`. Une nouvelle fabrication peut produire une empreinte différente.

## Ce qui a changé

- Interface JavaFX en français et anglais, préférences de langue et de thème, exemple hors ligne, recherche par adresse et chemin, export Markdown et diagnostic de port.
- Analyse par flux de conteneurs ZIP classiques, entrées imbriquées, SHA-256, HTTP(S), WS(S), domaines sans URL et première source de découverte.
- Écoute TCP ou HTTP sur le PC avec démarrage explicite et compteurs. Ancienne interface Swing accessible séparément pour les profils, les rapports et le proxy.
- Contrôles sur les chemins des réponses, données binaires HTTP préservées sur enregistrement autorisé, refus des routes inconnues, journalisation asynchrone bornée, indices de protocoles plus prudents.
- Maven Wrapper, Java 21 embarqué, scripts de contrôle, configuration GitHub Actions et huit profils Codex locaux. Aucune publication distante.

## Résultats

| Contrôle | Verdict | Preuve |
| --- | --- | --- |
| Compilation propre et tests | PASS | 57 cas JUnit, 0 échec, 0 erreur, 0 ignoré. Maven 12,638 s pour la vérification finale, hors fabrication de l’image. |
| Compatibilité | PASS | Les cinq modes CLI du scénario initial fonctionnent dans le ZIP extrait. Éditeur historique lancé et fermé. [Détails avant et après](AUDIT_00_1.md). |
| Fichiers et sécurité | PASS | 20 cas scanner, dont tailles, entrées imbriquées, corruption, chemins, annulation et secrets d’URL. Les cinq adresses de référence sont présentes, contre une au départ. |
| Configuration, persistance et export | PASS | Préférences rechargées, profil illisible préservé, garde sur fichiers d’origine, résumé Markdown et répertoires de session distincts. |
| Réseau | PASS | Fragments et écritures combinées, écho binaire du proxy, port occupé, réponse HTTP binaire, 404, HEAD, arrêt et réutilisation du port. |
| Protocoles | PASS | Cas synthétiques AMF, MQTT, TLS ClientHello, WebSocket Upgrade, GZIP et ZLIB. Ces cas portent uniquement sur les indices. |
| Bureau | PASS | Vraie fenêtre JavaFX, langues et thèmes, filtre, compteur TCP de 3 octets, requête HTTP et réponse de 60 octets, arrêt. Cinq captures de scène vérifiées. |
| Distribution | PASS | Nouvelle extraction dans un chemin avec espaces. JVM externe retirée du PATH et JAVA_HOME absent. Deux fenêtres réactives, aucun port en écoute au lancement et sortie propre. Test de version, diagnostic, export, rejet de configuration invalide. |
| Dépendances | PASS sur le périmètre défini | 29 coordonnées Maven interrogées auprès d’OSV, aucun avis retourné. Périmètre et licences dans [SECURITY.md](../SECURITY.md). |
| Sous forte charge | PASS pour le signalement, FAIL pour une exigence de conservation intégrale | La saturation forcée a produit des événements incomplets, tous comptabilisés. Détails ci-dessous. |
| Validation externe | NOT TESTED | CI distante, deuxième machine Windows, clients propriétaires, interaction réelle avec un émulateur, signature et publication. |
| Services futurs | NOT TESTED | HTTPS/WSS, capture passive, import PCAP, sessions indexées, conservation durable à grande échelle. Non implémentés. |

Les premiers essais d’intégration ont signalé une méthode d’affichage manquante puis un contrôle de fenêtre qui observait le lanceur parent. Les deux problèmes sont corrigés. Le contrôle final suit le processus JavaFX ou Swing créé par le lanceur. Surefire signale le chargement de JavaFX depuis le classpath pendant le test graphique. L’exécutable distribué utilise le chemin des modules JavaFX.

## Mesures et limites

Le test reproductible LoadCheck a lu 134 217 757 octets décompressés en 484 ms, avec une limite de tas Java de 48 Mio. Le fichier contient surtout des zéros et une URL finale. Ce chiffre ne prédit pas la durée d’analyse d’un véritable client.

En injectant 100 000 événements de 128 octets sans temporisation dans le journal en mémoire, 54 780 lignes ont été traitées et 45 220 événements signalés incomplets en 430 ms. La somme couvre bien les 100 000 envois. Il s’agit d’une saturation volontaire du journal, sans trafic réel ni mesure de pertes réseau. Pour une capture qui doit être complète, cette version ne donne pas de garantie. Une session avec compteur incomplet doit être répétée à charge réduite.

## Compatibilité et risques

- Le fichier config.properties local, les deux JAR historiques et les données de travail ont été conservés. Les empreintes des trois fichiers sont identiques avant et après. Les anciens profils peuvent encore autoriser d’autres appareils et enregistrer les contenus bruts. Le nouveau bureau ne les active pas.
- Les faux succès HTTP sont supprimés. Les tests qui dépendaient du fichier de secours implicite doivent fournir chaque route. Les erreurs de configuration sont bloquantes. Les rapports acceptent uniquement .md, .markdown et .txt.
- L’éditeur classique et le contenu du résumé Markdown sont en anglais. Le premier bureau JavaFX est bilingue. Le rapport reste une synthèse plafonnée. Une adresse ne confirme aucun échange.
- La distribution est non signée. Le scanner ne décompile pas les clients. Les protections contre les abus, l’expurgation des secrets et l’analyse des archives ne sont pas exhaustives. Aucune régression supplémentaire n’a été observée sur les scénarios vérifiés.

Les journaux locaux de fabrication et de contrôle sont sous out, notamment final-build.log, portable-verified.log, portable-replay.log, dependency-audit.log et load-test.log. Les rapports JUnit et captures de contrôle sont sous target et sont régénérés lors des tests. [Procédure de vérification](TEST_STRATEGY.md).

## Suite recommandée

Phase 00.2, créer et rouvrir deux projets indépendants sans recopier les clients. Conserver références et empreintes, signaler un fichier modifié, tester l’interruption d’écriture et exclure les données sensibles de l’export. Ajouter un essai d’enregistrement à débit contrôlé avant toute promesse de conservation complète. Pour Codex, utiliser le modèle configuré `gpt-6.3-astra`, effort élevé pour le stockage et la sécurité, moyen pour les tâches courantes.
