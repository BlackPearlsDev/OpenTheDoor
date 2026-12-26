# Corpus de validation · 00.4

**Onze fichiers compilés** ont été lus sans lancer les clients. Trois distributions Android publiques et huit artefacts de laboratoire représentent des origines distinctes. Les deux sorties Unity viennent du même projet. Les APK et XAPK Orchid partagent leur base. Les EXE et DLL C# partagent leur source. Ces onze entrées ne représentent donc pas onze jeux indépendants.

Les manifestes [dev.3](CLIENT_RESULTS_DEV3.csv) et [dev.4](CLIENT_RESULTS_DEV4.csv) contiennent **pour chaque entrée** le nom, l’empreinte SHA-256 complète, la taille exacte en octets, les formats, les moteurs signalés, les valeurs d’identité, les avertissements, les plafonds et les durées. Ils permettent de vérifier que les deux lecteurs ont reçu les mêmes fichiers. Les chemins locaux, clients et bases restent privés dans `out`. Aucun de ces binaires n’est inclus dans Git ou la distribution.

## Distributions Android publiques

Utilisation locale de la publication GitHub épinglée. Le [script facultatif](../scripts/validation/PublicSamples.ps1) vérifie avant renommage les empreintes des fichiers de publication. Les pages des projets et leurs licences ont été consultées. Ces APK contiennent des dépendances avec leurs propres mentions. Aucune redistribution par OpenTheDoor.

| Origine, licence et version | Octets | Référence indépendante | Observation dev.4 et limite |
| --- | ---: | --- | --- |
| [Fossify Calculator 1.4.0](https://github.com/FossifyOrg/Calculator/releases/tag/1.4.0), [GPL-3.0](https://github.com/FossifyOrg/Calculator) | 7 047 681 | org.fossify.math, code 10, Calculator, cible 36, quatre ABI | PASS. Android, DEX, SO, libellé et version exacts. L’indice HTML5 correspond à des fichiers embarqués. Le moteur principal ne peut pas en être déduit. |
| [SECUSO 2048 1.4.2](https://github.com/SecUSo/privacy-friendly-2048/releases/tag/v1.4.2), [GPL-3.0](https://github.com/SecUSo/privacy-friendly-2048) | 9 301 874 | org.secuso.privacyfriendly2048, code 100, 2048, cible 34 | PASS. Android, DEX, identité exacte. Aucune ABI indiquée par badging. Les références Java ne prouvent pas le langage source. |
| [Simon Tatham’s Puzzles 2025-09-12-1919-23762278](https://github.com/chrisboyle/sgtpuzzles/releases/tag/2025-09-12-1919-23762278), [licence permissive de type MIT](https://github.com/chrisboyle/sgtpuzzles/blob/main/LICENCE) | 10 811 960 | name.boyle.chris.sgtpuzzles, code 149, Puzzles, cible 36, quatre ABI | PASS. Android, DEX, SO, libellé et version exacts. Avertissement de XML hors prise en charge. |

Les identités ont été comparées à la sortie indépendante de [AAPT2](https://developer.android.com/tools/aapt2) sur les originaux. Les trois tables ARSC restent partielles. Les plafonds de chaînes et de champs ont joué. Les nombres de candidats réseau observés ne mesurent ni la précision ni l’usage réel. Le comportement réseau de ces logiciels et la complétude des domaines sont **NOT TESTED**. Voir [Android](ANDROID_RESOURCES.md).

## Compilations locales

Les sources de test créées pour le projet suivent la licence [MIT du dépôt](../LICENSE). Les composants du SDK et du moteur restent soumis à leurs [conditions Android](https://developer.android.com/studio/terms) et [conditions Unity](https://unity.com/legal/terms-of-service/software). Les versions du laboratoire sont des identifiants de campagne lorsque le fichier ne déclare pas de version. Les numéros entre parenthèses correspondent aux marqueurs ci-dessous.

| Échantillon et version | Octets | Attendu | Résultat et réserve |
| --- | ---: | --- | --- |
| orchid.apk 4.2.0, code 42 | 3 459 | Android, manifeste AXML, DEX, ARSC et XML réseau (1, 2, 7, 8) | PASS. Orchid Sample et version résolue, quatre marqueurs. Paquet de test sans signature de distribution. |
| orchid.xapk 4.2.0 | 3 707 | base.apk et config.es.apk plus manifeste JSON (1, 2, 7, 8) | PASS. Deux modules, alias dans la base, variante Orquídea distincte. Un jeu de splits contrôlé. |
| orchid.jar campagne 00.4, Java 21 | 1 031 | archive JVM, classe JavaSample (3) | PASS. URL exacte dans le pool de constantes. Aucun test de l’exécution JVM du client. |
| Orchid.dll 4.2.0.0 | 3 584 | .NET AnyCPU, System.Net.Http, attribut et signature (1) | PASS. Référence et littéral UTF-16LE. Aucune exécution CLR. |
| Orchid.exe 4.2.0.0 | 4 096 | même compilation C# en EXE (1) | PASS. Métadonnées .NET et littéral. Le rôle du code reste inconnu. |
| Native.dll campagne 00.4 | 2 560 | PE x64 natif (4) | PASS. DLL et URL ASCII. Aucun appel de fonction. |
| OrchidMono.zip 4.2.0 | 47 675 550 | dossier complet de build Windows Unity 6000.7.0f1 Mono (5, 6) | PASS. 166 éléments racine comprise, Unity Mono, deux littéraux dans Assembly-CSharp.dll. Certains champs CLI et tables restent partiels. |
| global-metadata.dat 112 | 1 377 656 | métadonnées intermédiaires produites par la compilation Unity WebGL IL2CPP du même projet (5, 6) | PASS. Profil 112 testé, deux littéraux, OrchidMarker et Route. Lecture partielle, indices de types, sans appariement natif Windows. |

| Marqueur | Valeur statique attendue |
| ---: | --- |
| 1 | `https://api.orchid.example.org/v1/profile` |
| 2 | `wss://chat.orchid.example.org/lobby` |
| 3 | `https://login.example.net/session` |
| 4 | `https://native.example.net/api` |
| 5 | `https://orchid.example.org/api/config` |
| 6 | `wss://orchid.example.org/lobby` |
| 7 | `cdn.orchid.example.net` |
| 8 | `auth.orchid.example.org`, domaine de configuration. Le contrôle indépendant l’ajoute aux sept marqueurs du CSV. |

## Reproduire sans exécuter les clients

- [BuildFixtures.ps1](../scripts/validation/BuildFixtures.ps1) utilise les outils déjà installés. Temurin 21, plateforme Android 37.0, Build Tools 36.0.0, D8, CSC .NET Framework 4 et MSVC 14.16.27023. Nouveau dossier de sortie requis. Une seconde compilation complète a été vérifiée. Certains conteneurs et compilateurs incorporent des horodatages ou identifiants variables.
- [BuildUnityFixture.ps1](../scripts/validation/BuildUnityFixture.ps1) écrit un projet minimal dédié puis invoque les cibles Mono et WebGL séparément avec l’éditeur 6000.7.0f1 et Unity CLI 1.4.0 portable. Les journaux de lot ont confirmé les deux builds, 95 942 110 et 17 372 609 octets signalés. Aucun client lancé, aucun passage en mode Play. La console du pont interactif était indisponible sur ce projet temporaire fermé. Les guides Unity consultés couvrent CLI, commandes de compilation, projets, éditeurs et installation. La CLI globale n'a pas été remplacée.
- Compresser le contenu de BuildMono sans son dossier parent via ZipFile.CreateFromDirectory, niveau Fastest. Copier le fichier de métadonnées de `Library/Bee/artifacts/WebGL/il2cppOutput/data/Metadata` à côté des six fichiers produits par BuildFixtures. Le test WebGL porte sur cette sortie du compilateur. L’ouverture du site ou la lecture du lecteur WebGL complet est **NOT TESTED**.
- [Measure.ps1](../scripts/validation/Measure.ps1) attend une racine de build contenant OpenTheDoor.jar et lib. Deux exécutions distinctes, mêmes entrées, cache neuf. [CheckStudy.py](../scripts/validation/CheckStudy.py) relit les ZIP et les enregistrements SQLite et compare les octets sources. Voir le [protocole chiffré](ANALYZER_ACCURACY.md).

## Synthétiques et exclusions

Les tests de bruit, champs adverses, encodages, ZIP de 320 Mio et maquettes de métadonnées sont séparés dans le [rapport de précision](ANALYZER_ACCURACY.md). Les essais SWF et AIR existants sont synthétiques. **NOT TESTED** pour des clients Flash et AIR redistribuables compilés, aucun compilateur mxmlc ou adt trouvé dans le PATH et aucun binaire de provenance vérifiée retenu. **NOT TESTED** également pour un second éditeur Unity, une compilation IL2CPP native Windows ou Android, les installations sur appareil, une population indépendante de clients commerciaux et le comportement réseau de tous les programmes. Les modules Unity locaux ont permis Windows Mono et WebGL. Aucun contournement de protection.
