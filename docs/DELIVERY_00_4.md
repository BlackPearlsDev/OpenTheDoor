# OpenTheDoor 3.0.0-dev.4 · Livraison 00.4

26 décembre 2026 · Windows x64 · **GO conditionnel** pour l’analyse statique locale de clients autorisés.

La version retrouve les 16 marqueurs connus des fichiers compilés, dont quatre omis auparavant dans Unity. Le tri du bruit est plus sélectif. Il laisse un domaine court légitime dans les fragments lors d’une épreuve difficile. Le corpus comprend trois applications publiques et un seul éditeur Unity. Cette portée et l’absence de signature Windows justifient le verdict conditionnel.

## Lancer la version livrée

- Exécutable `E:\Logiciel_Dofus\java-2023-06\OpenTheDoor\out\OpenTheDoor\OpenTheDoor.exe`
- Archive `E:\Logiciel_Dofus\java-2023-06\OpenTheDoor\out\OpenTheDoor-3.0.0-dev.4-windows-x64.zip`
- Empreinte `E:\Logiciel_Dofus\java-2023-06\OpenTheDoor\out\OpenTheDoor-3.0.0-dev.4-windows-x64.zip.sha256`
- Taille **63 256 314 octets**, environ 63,26 Mo. SHA-256 `083ac41ec692db70820137668460a5f8e170fab2cde63049156ef34ad38d685a`.
- **FAIL connu** pour la signature Authenticode. L’exécutable est non signé. L’empreinte permet de contrôler le fichier local sans certifier son éditeur.

Fermer l’ancienne version. Ouvrir directement l’exécutable ou extraire entièrement le ZIP dans un nouveau dossier. Java est fourni. Le logiciel crée un instantané privé dans `backups` avant la migration sur place des schémas 1 à 4 vers le schéma 5. Conserver assez d’espace disque pour cette copie et préserver son accès privé. L’ancienne version nécessite une sauvegarde antérieure. La distribution dev.3 est conservée sous `out/OpenTheDoor-previous-20261226-203334` avec son ZIP d’origine dans `out`. Une autre image de contrôle dev.4 a été conservée au reconditionnement.

### Recette simple

1. Choisir le français puis essayer l’exemple intégré dans un projet de test. Vérifier la synthèse, la couverture et **Guide et limites**.
2. Sélectionner une adresse et ouvrir **Voir les preuves**. Vérifier le lecteur, la position, la date et l’empreinte. Rejoindre le fichier source. Un rôle probable ne prouve aucune connexion.
3. Analyser à nouveau le même fichier pour vérifier l’indication de cache, puis ouvrir **Comparer les versions**. Les modifications de rôle et les étiquettes humaines restent locales.
4. Si nécessaire, ouvrir **Analyseurs** pour un contrôle sur un APK de confiance. L’option exige une autorisation ponctuelle. L’usage standard reste hors ligne et autonome.
5. Avec **Exporter pour Codex**, enregistrer le ZIP local. Examiner ses 21 documents avant tout partage. La sauvegarde privée SQLite reste séparée.

[Guide français](USER_GUIDE_FR.md) · [English guide](USER_GUIDE_EN.md) · [CLI](CLI_REFERENCE.md)

## Changements réalisés

- **Android**. AXML, ressources simples ARSC, alias, configurations réseau XML, manifestes de modules et splits compatibles. Les preuves conservent le champ original et la valeur résolue. Lecture des identifiants DEX 035, 037, 038, 039 et 040, bibliothèques et ABI. Les ressources complexes, ambiguïtés et plafonds sont documentés dans [Android](ANDROID_RESOURCES.md).
- **Unity et .NET**. Assemblages, dépendances, noms de types, méthodes, signatures et attributs ciblés. Mono Windows et WebGL IL2CPP compilés avec Unity 6000.7.0f1. Sous-ensembles 24, 27, 29 et 31 testés sur structures synthétiques. Profil restreint 112 vérifié sur les métadonnées réelles. Des indices de types restent non résolus. Voir les [dispositions exactes](IL2CPP_COMPATIBILITY.md).
- **Qualité des adresses**. Nouveaux rôles Unity, SDK Android, services système et crash. Croisement avec la structure, les occurrences, le contexte et les références. Les fragments binaires ou symboles douteux restent inspectables. Les confirmations humaines sont préservées.
- **Bureau bilingue**. Synthèse guidée, couverture par fichier, priorités et raccourcis. Les preuves affichent le lecteur et sa version, le contexte, la source et la date. La fin de la tâche ne garantit pas que tout le client a été compris.
- **Traçabilité**. Le schéma 5 conserve la provenance des nouvelles preuves. Le cache antérieur reste consultable. Les versions manquantes ne sont pas inventées. L’export Codex V3 ajoute les fichiers de couverture, capacités, validation et priorités. Les limites et recommandations sont adaptées. Les [protections de partage](EVIDENCE_MODEL.md) écartent le texte libre, les adresses, les chemins et les contenus bruts. Les empreintes restent potentiellement identifiantes.
- **Dépendances**. Aucune nouvelle bibliothèque Maven distribuée. OpenTheDoor est sous MIT. Les [notices et dépendances](../SECURITY.md) couvrent Java 21, JavaFX, Netty, SQLite JDBC, Gson et RE2/J. AAPT2, composant du SDK Android fourni séparément, est le seul [adaptateur facultatif](EXTERNAL_ANALYZERS.md). Il exige une installation de confiance. Les autres candidats Android, Unity et .NET ont été étudiés sans redistribution. Le fonctionnement de base reste inchangé.

## Contrôles de livraison

| Domaine | Verdict et preuve |
| --- | --- |
| Référence et compilation | **PASS**. JDK Temurin 21.0.13.1+2, Maven Wrapper. Dev.3 152/152. Build final 227/227, aucun ignoré, 152 tests historiques retrouvés individuellement et 75 contrôles supplémentaires. |
| Applications compilées | **PASS**. [Onze artefacts](CLIENT_VALIDATION_CORPUS.md), dont Fossify Calculator, SECUSO 2048 et Simon Tatham’s Puzzles. Répétition avec le JAR final. Aucun programme étudié lancé. |
| Lecture du contenu | **PASS**. 11/11 formats racines dans chaque version. Variantes Unity attendues 1/2 puis 2/2. Quatre libellés APK retrouvés sur quatre contre zéro. Les tables des applications publiques restent partielles. |
| Marqueurs et positions | **PASS**. 12/16 puis 16/16, longueurs et encodages compatibles sur les 16 marqueurs retrouvés. Contrôle distinct des trois encodages sur texte Unicode. |
| Rôles d’adresse | **PASS**. 7/13 puis 13/13 sur le jeu étiqueté. Ces exemples servent à la régression, sans garantie d’exactitude universelle. |
| Bruit | **PASS** pour la baisse de 139 à 2 faux positifs sur le même bruit de 32 Mio avec conservation du suffixe. **FAIL résiduel** pour deux fragments précédant un NUL et pour ABC.app sur le banc historique. |
| Cas difficiles | **FAIL** pour le rappel parfait. VP/FP/FN de 19/16/0 à 18/0/1. Précision de 54,29 % à 100 %, rappel de 100 % à 94,74 %. Le seul perdu, x.ua isolé au milieu d’octets malformés, reste consultable dans les fragments. |
| Adaptateur | **PASS**. Build Tools 36.0.0, contrôles réels sur quatre APK, gestion de l’abandon, du délai, des volumes et du changement de SDK. Le processus externe n’est pas isolé par une sandbox système. |
| Confidentialité et persistance | **PASS**. Tests de valeurs sentinelles V3, modification humaine, intégrité des sauvegardes et refus de migration si la copie échoue. Projet créé avec dev.3 et ouvert avec dev.4 directement, depuis une sauvegarde utilisateur et depuis la copie automatique. 23 observations et six adresses conservées à chaque fois. |
| Interface | **PASS**. Tests JavaFX, deux langues, deux thèmes, fenêtre de 904 × 601, défilement, guide, navigation, gestionnaire, 27 captures de contrôle. 568 clés uniques par langue. **NOT TESTED** pour toutes les variantes de sélecteurs natifs Windows. |
| Réseau | **PASS**. Deux lectures d’un million d’événements avec empreinte binaire identique. Boucle locale, durée soutenue, arrêt, réouverture, saturation et erreurs imposées. Les pertes attendues des tests de panne sont toutes comptées. |
| Distribution | **PASS**. ZIP vérifié, 214 fichiers identiques à l’image locale. Démarrage et arrêt propres avec Java embarqué, réextraction, projet SQLite et préférences, CLI, export Markdown et rejet d’une configuration invalide. Configuration locale de l’utilisateur inchangée. |
| Couverture restante | **NOT TESTED**. Deuxième version de Unity, autres variantes 112, IL2CPP natif réel Windows ou Android, clients réels AIR et Flash, activité réelle des services, redémarrage Windows et autre poste. |

## Temps et ressources

Le [rapport de précision](ANALYZER_ACCURACY.md) distingue les lectures rapides, approfondies, externes et en cache. Sur le ZIP répétitif de 320 Mio, dev.3 prend 1 177 ms et dev.4 954 ms, puis 55 et 26 ms en cache. Pic de tas échantillonné du banc de 94,2 à 96,5 Mio. Sur Mono, la lecture approfondie passe de 3,627 à 4,397 s. Elle restitue davantage de données typées. Le cache dev.4 ramène la lecture à 449 ms. Les résultats ponctuels ne définissent pas une vitesse garantie.

Les [dix paires SQLite](SQLITE_PERFORMANCE_INVESTIGATION.md) donnent un écart relatif médian de +1,15 % et moyen de +15,91 % pour dev.3 par rapport à dev.2. La dispersion atteint 28,68 points. Le stockage augmente de 57 344 octets. Aucune cause stable n’est démontrée. Les politiques d’écriture et d’intégrité sont conservées.

Le second [banc réseau](CAPTURE_RESULTS_00_4.csv) obtient 1 000 000 événements en 77,131 s, 12 965 événements/s, zéro incomplet et zéro rejet, contre 91,493 s au premier essai. Les 204 fichiers de classes Java du paquet livré sont identiques à ceux utilisés pour le second banc. Le dernier reconditionnement supprime une clé de traduction dupliquée. Les essais du million alimentent le journal avec des blocs synthétiques. Le scénario TCP utilise la boucle locale séparément.

## Méthode et traces locales

Director responsable de l’intégration, des mesures et de la distribution. Les profils Client Analysis, Protocol, Desktop & UX et Security & QA ont travaillé sur des périmètres séparés. Les contrôles ont relevé puis corrigé la vérification des sauvegardes antérieures aux tables de sessions, une requête incompatible avec le schéma 3, la saturation des chaînes avant la lecture des DLL et des libellés tronqués en petite fenêtre.

- `mvnw.cmd -o -B -ntp "-Dotd.buildDirectory=target/rc4" "-Dotd.ui=true" clean verify`, puis `scripts/package-windows.ps1 -Jdk out/tools/jdk-21.0.13.1+2 -TestDesktop` et `scripts/test-portable.ps1`.
- `scripts/benchmark.ps1 -Jdk out/tools/jdk-21.0.13.1+2 -Build target/windows-release -TestDesktop`, `scripts/CompareStorage.ps1` et [campagne de validation](ANALYZER_ACCURACY.md).
- Journaux privés sous `out`, notamment dev4-baseline.log, dev4-package-final.log, dev4-portable-final.log, dev4-confirm, dev4-sdk4-final.log et capture-20261226-203416. Aucune publication GitHub, modification réseau globale ou exécution de la configuration personnelle.

## Suite proposée

**Phase 00.5**. Tester des paires de versions indépendantes, une deuxième version d’éditeur Unity et des variantes natives autorisées. Améliorer le rappel des domaines courts avec des preuves supplémentaires. Répéter SQLite sur un poste au repos et après redémarrage. Vérifier un second PC et organiser la signature Windows avant une diffusion élargie.

Conserver `gpt-6.3-astra` avec effort `xhigh` pour le Director, la sécurité, l’intégrité et les formats complexes, `medium` pour les tâches isolées. Garder les profils existants et quatre sous-agents au maximum selon les places disponibles.

### Proposition de commit en anglais

```text
Improve offline client analysis and validate detection accuracy

Resolve Android resources and selected Unity metadata layouts.
Track analyzer provenance, surface coverage and retain uncertain fragments.
Add an optional AAPT2 check, Codex V3 exports and verified upgrade backups.
Measure accuracy, paired SQLite performance and capture integrity.
```
