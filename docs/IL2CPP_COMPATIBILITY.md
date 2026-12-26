# Unity IL2CPP et Mono · Compatibilité 00.4

**Le numéro dans global-metadata.dat décrit un format de métadonnées.** Il ne suffit pas pour déterminer la version de Unity. La seule version d’éditeur vérifiée ici sur une compilation du laboratoire est **6000.7.0f1**. Le lecteur Java fonctionne hors ligne. Il ne lance aucun client, ne charge aucune DLL et ne recherche aucune adresse de fonction.

## Dispositions IL2CPP

Tailles en octets. L’ordre des colonnes permet de vérifier rapidement une variante.

| Version du fichier | En-tête | Type | Méthode | Image | Assemblage | Validation |
| --- | ---: | ---: | ---: | ---: | ---: | --- |
| 24, disposition compatible 24.2–24.3 | 264 | 92 | 32 | 40 | 68 | Cas synthétiques |
| 24, disposition compatible 24.4–24.5 | 264 | 92 | 32 | 40 | 64 | Cas synthétiques |
| 27 et 29 | 256 | 88 | 32 | 40 | 64 | Cas synthétiques |
| 31 | 256 | 88 | 36 | 40 | 64 | Cas synthétiques |
| 112, profil restreint | 548 | 57 | 20 | 66 | 68 | Cas synthétiques et WebGL compilé |
| Autres | — | — | — | — | — | Version conservée, aucun symbole déduit |

- Les sous-versions indiquées pour 24 décrivent des dispositions compatibles. La taille des assemblages doit être cohérente avec le nombre d’images et la première section doit commencer à 264. En cas d’ambiguïté, le lecteur renonce à choisir. Pour 27, 29 et 31, le lecteur accepte aussi les sous-ensembles sans table d’assemblages, en conservant uniquement les informations effectivement présentes.
- Les formats à couples position et taille utilisent des littéraux de huit octets, avec longueur et position relative aux données UTF-8. Le lecteur contrôle les limites du fichier, les recouvrements entre sections, la divisibilité des tables interprétées et les références lues. Il conserve les premiers littéraux même si les tables suivantes dépassent la fenêtre.
- La version 112 utilise ici 45 triplets position, taille et cardinalité. Les indices d’événements font un octet. Ceux des types, méthodes, paramètres, champs, propriétés, conteneurs génériques, types imbriqués et décalages d’interfaces en font deux. La largeur des indices de types du runtime est contrôlée par la table des décalages d’interfaces. Le lecteur exige un tableau de positions de littéraux muni d’une borne finale. D’autres tailles de lignes sont hors périmètre, même pour la même version.
- `RECOGNIZED` et `UNSUPPORTED_IL2CPP_VERSION` signalent une version ou un ancien en-tête hors périmètre. `PARTIAL` accompagné de `IL2CPP_LAYOUT` signale une disposition incompatible avec le profil attendu. `INVALID_STRUCTURE` signale notamment un recouvrement ou un indice invalide. Les limites de fenêtre, de lignes et de confidentialité peuvent aussi produire `PARTIAL`. `STRUCTURE` concerne uniquement les tables prises en charge.

Les [déclarations amont de LibCpp2IL](https://github.com/SamboyCoding/Cpp2IL/tree/5dceb929917288f7a956618968da4a9a95e9978f/LibCpp2IL/Metadata) et les [règles de largeur des indices](https://github.com/SamboyCoding/Cpp2IL/blob/5dceb929917288f7a956618968da4a9a95e9978f/LibCpp2IL/Metadata/Il2CppMetadata.cs) ont servi à vérifier les structures. Le lecteur interne est une implémentation ciblée. Le code se trouve dans [Il2CppMetadata](../src/openthedoor/scan/formats/Il2CppMetadata.java) et [Il2Cpp112](../src/openthedoor/scan/formats/Il2Cpp112.java).

## Comment lire les preuves

Les noms de types, images, assemblages et méthodes pointent vers leur ligne de déclaration. Les noms peuvent provenir d’un tas de chaînes distinct. Les positions des littéraux pointent directement vers leurs octets UTF-8. Les références d’assemblages pointent vers l’index de quatre octets dans la table de références. Une bibliothèque référencée peut rester inutilisée.

`il2cpp.signature` garde les indices de types du runtime sous la forme `T[n]`. Ces indices appartiennent à une table différente de celle des définitions de types. Les versions 24 à 31 indiquent la ligne de méthode qui renvoie aux paramètres. Le profil 112 indique le bloc de signature séparé. Seules les signatures de 16 paramètres au plus sont affichées. Les corps de méthodes, l’exécution des appels, les flux réseau et le typage natif des paramètres restent inconnus.

Les [règles de détection](../src/openthedoor/scan/formats/Engines.java) rapprochent une image IL2CPP vérifiée et une bibliothèque ELF partagée `libil2cpp.so` ou PE DLL `GameAssembly.dll` dans le même groupe d’importation. Chaque image native garde son chemin et son processeur. La ligne des métadonnées regroupe les processeurs observés. La présence des deux familles donne `LIKELY`. Un seul indice conserve `POSSIBLE`. Un WebGL sans ces bibliothèques reste donc possible. Cette association ne prouve ni l’identité d’une compilation ni la compatibilité des fonctions natives. L’extraction du conteneur WebGL et la lecture du WASM sont hors périmètre de ce lecteur.

Par fichier, les plafonds du lecteur IL2CPP sont de 128 images, 128 assemblages, 128 références, 384 types, 512 méthodes et 128 signatures. Les formats anciens lisent les 256 premiers littéraux. Le profil 112 conserve les 128 premiers et jusqu’à 128 littéraux supplémentaires contenant `://` parmi les 32 768 premières entrées. Les déclarations de `Assembly-CSharp` sont prioritaires dans ce profil. Les règles communes de confidentialité, le plafond de faits et la fenêtre de lecture s’appliquent en plus. Un résultat absent peut provenir de ces limites. Le signalement d’un fragment par la recherche générique de chaînes ne valide aucune table IL2CPP.

## Mono et assemblies CLI

[Managed](../src/openthedoor/scan/formats/Managed.java) suit les sections PE, le répertoire CLR, la signature BSJB et les flux de métadonnées optimisées `#~`. Le lecteur contrôle leurs bornes et recouvrements, les largeurs des indices, les références codées et les longueurs compressées décrites par [ECMA-335, partie II, sections 22 à 24](https://ecma-international.org/publications-and-standards/standards/ecma-335/).

| Champ | Signification et position |
| --- | --- |
| `cli.assembly`, `cli.assemblyVersion` et `cli.assemblyRef` | Déclaration d’assemblage, version et dépendances déclarées. La version CLI du fichier est séparée. |
| `cli.typeReference` et `cli.memberRef` | Lignes TypeRef et MemberRef. Une référence à System.Net.Http décrit une dépendance statique. |
| `cli.type`, `cli.namespace` et `cli.method` | Lignes TypeDef et MethodDef, avec rattachement au propriétaire. |
| `cli.signature` | Charge utile de la signature dans `#Blob`, hors préfixe de longueur. Types simples, références à des types, tableaux simples, pointeurs et formes génériques bornées. |
| `cli.attribute` | Ligne CustomAttribute, cible et constructeur. Le lecteur contrôle le prologue. Les valeurs des arguments restent privées. |
| `CLI_LITERAL` | Octets UTF-16LE de `#US`, hors longueur et octet terminal. |

Les signatures inhabituelles, les arguments d’attributs, les flux non optimisés et la résolution de toutes les références imbriquées restent hors périmètre. `CLI_SIGNATURE` et `CLI_ATTRIBUTE` signalent les omissions locales. Les plafonds sont de 128 dépendances, 192 références de type, 128 références de membre, 128 attributs, 384 types, 512 méthodes, 128 signatures et 256 littéraux. Les configurations XML ou JSON sont des fichiers séparés. Une référence à Unity ou un assemblage de jeu associé à une bibliothèque Mono reconnue renforce l’hypothèse Unity Mono. Un nom commençant par `libmono` ne constitue pas un critère suffisant.

## Épreuves et mesures locales

Le 26 décembre 2026, [ManagedMetadataTest](../src/test/java/openthedoor/scan/formats/ManagedMetadataTest.java), [FormatsTest](../src/test/java/openthedoor/scan/formats/FormatsTest.java) et [SplitAnalysisTest](../src/test/java/openthedoor/scan/formats/SplitAnalysisTest.java) ont donné **PASS, 76 tests**, dont 42 cas dédiés. Commande dans une copie isolée avec JDK 21.

```powershell
.\mvnw.cmd -o -B -ntp '-Dtest=FormatsTest,SplitAnalysisTest,*Managed*Test' clean test
```

Les contrôles négatifs couvrent les cardinalités incompatibles, les sections qui se chevauchent, la borne finale des littéraux, les propriétaires impossibles, les flux CLI en conflit, les chaînes UTF-16 invalides, les signatures et les attributs tronqués. Les tests de corrélation couvrent deux architectures, des APK compatibles ou incompatibles et de faux noms de runtime.

| Fichier compilé du laboratoire | Résultat observé | Position + longueur en octets |
| --- | --- | --- |
| Orchid.dll et Orchid.exe, .NET Framework | `STRUCTURE`, 47 faits chacun. Attribut Obsolete sur Demo.Orchid::Address et signature `Address(int32) -> string` | Attribut 1008 + 6, signature 1559 + 4, URL UTF-16LE 1434 + 82 |
| Assembly-CSharp.dll, Windows Mono | `STRUCTURE`, 98 faits. `OrchidMarker::Route(int32) -> string` et deux URL | Signature 2857 + 4, littéraux 2390 + 60 et 2452 + 74 |
| global-metadata.dat, WebGL du même projet | `PARTIAL`, 1 254 faits, `ROW_LIMIT` et `FIELD_OMITTED`. `OrchidMarker::Route(T[3608]) -> T[4702]` | Méthode 657912 + 20, signature 380938 + 5, littéraux UTF-8 88243 + 37 et 92696 + 30 |

Les deux littéraux WebGL se situent aux indices 2444 et 2934. Le fichier de 1 377 656 octets indique 3 150 littéraux, 2 471 types, 12 401 méthodes, 15 530 paramètres et 17 images avec 17 assemblages. Ces nombres proviennent de l’en-tête. Les listes affichées sont échantillonnées. Les autres versions réelles de Unity restent **NOT TESTED**.

Mesure indicative du seul appel `Formats.inspect` sur des tableaux d’octets en mémoire, avec collecte des faits dans une liste. Après dix passages de chauffe par fichier, 30 mesures au moyen de `System.nanoTime` dans une JVM JDK 21 ont donné les valeurs suivantes. Le 95e centile est la 29e mesure triée. Cette sonde locale exclut les entrées-sorties, la recherche générique, la base, l’interface et le démarrage de la JVM.

| Échantillon | Médiane | 95e centile |
| --- | ---: | ---: |
| global-metadata.dat WebGL | 4,785 ms | 7,797 ms |
| Assembly-CSharp.dll Mono | 0,575 ms | 0,813 ms |
| Orchid.dll | 0,227 ms | 0,328 ms |

## Étude des lecteurs externes

État consulté le 26 décembre 2026. Les observations de maintenance reposent sur les publications, les dépôts et les registres de paquets. Une date d’activité ne garantit aucune correction future. Aucune dépendance du tableau n’est requise pour le lecteur interne. Les possibilités d’intégration décrites ici restent des pistes à qualifier avec les [adaptateurs externes](EXTERNAL_ANALYZERS.md).

| Projet et maintenance observée | Compatibilité, dépendances et choix hors ligne |
| --- | --- |
| [Cpp2IL](https://github.com/SamboyCoding/Cpp2IL/releases), [MIT](https://github.com/SamboyCoding/Cpp2IL/blob/development/LICENSE) | Stable 2022.0.7 de septembre 2022, préversion 2022.1.0-pre-release.21 de février 2026 et activité du dépôt en décembre 2026. CLI .NET pour couples natif et métadonnées. Les formats du dépôt de développement peuvent dépasser ceux du binaire publié. Un processus local exigerait une sortie strictement limitée et contrôlée. |
| [LibCpp2IL](https://www.nuget.org/packages/Samboy063.LibCpp2IL/2022.1.0-pre-release.21), [MIT](https://github.com/SamboyCoding/Cpp2IL/blob/development/LICENSE) | Même dépôt. Paquet stable 2022.0.7.2 et préversion .21. Le [projet de développement](https://github.com/SamboyCoding/Cpp2IL/blob/development/LibCpp2IL/LibCpp2IL.csproj) cible .NET Standard 2.0 et .NET 6 à 10 avec AssetRipper.Primitives. Les dispositions 24 à 112 étudiées proviennent du dépôt. Candidat pour une contre-lecture de métadonnées avec un hôte .NET local et une révision figée. |
| [Il2CppInspector](https://github.com/djkaty/Il2CppInspector#version-support), [AGPL-3.0](https://github.com/djkaty/Il2CppInspector/blob/master/LICENSE) | Version 2021.1, développement annoncé suspendu. Matrice depuis Unity 5.3, prise en charge partielle annoncée pour 2021.1 et 27.2. Bibliothèque .NET Core 3.1. Référence historique, compatibilité 112 non établie. |
| [Il2CppDumper](https://github.com/Perfare/Il2CppDumper), [MIT](https://github.com/Perfare/Il2CppDumper/blob/master/LICENSE) | [6.7.46](https://github.com/Perfare/Il2CppDumper/releases/tag/v6.7.46) de juillet 2024. Plage annoncée de Unity 5.3 à 2022.2. [Projet .NET 6 et 8 avec Mono.Cecil](https://github.com/Perfare/Il2CppDumper/blob/master/Il2CppDumper/Il2CppDumper.csproj). Sorties étendues sur disque et couverture récente incertaine. Écarté pour cette livraison. |
| [AssetRipper](https://github.com/AssetRipper/AssetRipper), [GPL-3.0](https://github.com/AssetRipper/AssetRipper/blob/master/LICENSE.md) | [2.0.0](https://github.com/AssetRipper/AssetRipper/releases) d’août 2026, activité en décembre. Application .NET centrée sur les ressources Unity. Plage annoncée de 3.5.0 à 6000.4.x, qualité variable. L’éditeur 6000.7 du test dépasse cette plage. L’export de projets et ses coûts de stockage sortent du besoin. |
| [UnityPy](https://pypi.org/project/UnityPy/1.25.4/), [MIT](https://github.com/K0lb3/UnityPy/blob/master/LICENSE) | Version 1.25.4, activité en décembre 2026. Python 3.8 ou supérieur, dépendances dont LZ4, Brotli, Pillow et des décodeurs natifs. Cible les assets et bundles. Couverture des métadonnées IL2CPP non établie. Une installation hors ligne demanderait des paquets adaptés à chaque plateforme. |
| [System.Reflection.Metadata](https://www.nuget.org/packages/System.Reflection.Metadata/11.0.1), [MIT](https://github.com/dotnet/runtime/blob/main/LICENSE.TXT) | 11.0.1, dépôt .NET actif. Cibles incluant .NET Standard 2.0 et .NET Framework 4.6.2. [MetadataReader](https://learn.microsoft.com/en-us/dotnet/api/system.reflection.metadata.metadatareader) est un candidat de contrôle pour les signatures CLI. Un hôte .NET distinct et borné serait requis. |
| [Mono.Cecil](https://www.nuget.org/packages/Mono.Cecil/0.11.6), [MIT](https://github.com/jbevain/cecil/blob/master/LICENSE.txt) | 0.11.6, .NET Standard 2.0 et Framework 4.0. [Archivage annoncé en décembre 2026](https://github.com/jbevain/cecil/blob/master/ARCHIVED.md). Modèle complet de métadonnées et d’IL. Maintenance incertaine pour une nouvelle dépendance. |

**Performances des huit candidats et compatibilité locale de leurs binaires externes — NOT TESTED.** Aucun de ces outils n’a été lancé au cours de cette étude. Un essai comparable devrait mesurer le démarrage, la durée de lecture, la mémoire maximale et les volumes de sortie sur les mêmes fichiers autorisés, avec des plafonds de temps et d’espace. Aucun classement de débit n’est déduit des descriptions amont.

**Redistribution.** Aucun binaire ni code amont de cette sélection n’est ajouté au produit. En cas d’intégration, vérifier chaque version et ses dépendances transitives. La [licence MIT](https://opensource.org/license/mit) demande la conservation de la notice de droit d’auteur et des permissions dans les copies concernées. Les conditions de la [GPLv3](https://github.com/AssetRipper/AssetRipper/blob/master/LICENSE.md) et de l’[AGPLv3](https://github.com/djkaty/Il2CppInspector/blob/master/LICENSE) portent notamment sur la licence, les modifications et la mise à disposition du code source correspondant lors d’une distribution couverte. L’AGPLv3 comporte aussi des conditions pour les versions modifiées accessibles par réseau. Une révision des modalités d’intégration et de distribution s’impose avant tout ajout.
