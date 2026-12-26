# Formats et profondeur de lecture · Phase 00.4

L’explorateur associe chaque fichier à une famille, à un niveau de prise en charge et, si possible, à une architecture. Les résultats d’un membre d’archive restent liés à son chemin virtuel. `@` désigne l’entrée principale. Par exemple, `base.apk!/assets/global-metadata.dat` désigne le fichier de métadonnées du seul APK de base.

| Niveau affiché | Interprétation |
| --- | --- |
| `STRUCTURE` | Le lecteur a parcouru les structures annoncées ci-dessous dans ses limites. Il ne valide ni le fichier entier ni son authenticité. |
| `PARTIAL` | Un sous-ensemble a été lu, une hypothèse de syntaxe a été retenue ou une limite a été atteinte. Vérifier les avertissements avant toute conclusion. |
| `RECOGNIZED` | La signature, la version ou le texte ont été reconnus. Une version hors périmètre et une analyse sans métadonnées peuvent produire ce niveau. |
| `UNSUPPORTED` | Aucun lecteur structurel applicable. L’inventaire et les éventuelles chaînes brutes restent consultables. |

L’analyse approfondie ci-dessous porte sur des **déclarations** et des tables de symboles. Le programme n’installe ni n’exécute les fichiers analysés. Aucune conclusion sur l’utilisation effective d’un service ne découle de la seule présence d’un symbole ou d’un littéral.

## Conteneurs et application Android

| Famille | Signature et structure exploitées | Métadonnées, profondeur et limites |
| --- | --- | --- |
| ZIP | En-têtes locaux ZIP, entrées lues en flux et contrôle du répertoire final classique | Arborescence, tailles disponibles, SHA-256, prévisualisations et contenus imbriqués. Le contrôle final porte sur les compteurs et les bornes. Pas de ZIP multivolume, de prise en charge générale de ZIP64, de déchiffrement ou de validation de signature. |
| APK | ZIP contenant `AndroidManifest.xml` à sa racine | Hypothèse de conteneur fondée sur le répertoire. Lecture séparée des manifestes, DEX et bibliothèques. Un répertoire plausible ne garantit pas une application installable. |
| XAPK, APKS, APKM | ZIP avec des noms d’APK et respectivement `manifest.json`, `toc.pb` ou le couple `info.json` et `base.apk` | Lecture récursive de chaque APK valide dans le budget. Les noms identifient les dispositions courantes. Pas de décodage de `toc.pb` ni de garantie sur les variantes de distributeurs. Une disposition ambiguë peut rester ZIP. |
| AAB | ZIP avec `BundleConfig.pb` et `base/manifest/AndroidManifest.xml` | Inventaire des modules. Les manifestes protobuf d’un [Android App Bundle](https://developer.android.com/guide/app-bundle/app-bundle-format) ne sont pas décodés. |
| OBB | [Pied de fichier AOSP v1](https://android.googlesource.com/platform/frameworks/base/+/refs/heads/main/libs/androidfw/ObbFile.cpp) si le fichier ordinaire entier est dans la fenêtre, ou ZIP imbriqué nommé `.obb` | Package et code de version si le pied est valide. Pour un ZIP nommé, simple indice `ZIP_OBB_HINT`. Un [fichier d’extension](https://developer.android.com/google/play/expansion-files) peut utiliser une autre disposition. À la racine, le lecteur reçoit `@` et peut conserver la famille ZIP. Les contenus propriétaires restent opaques. |
| [JAR](https://docs.oracle.com/en/java/javase/21/docs/specs/jar/jar.html) | ZIP avec `META-INF/MANIFEST.MF` et entrée `.class` | Inventaire et lecture individuelle des classes. Un JAR sans manifeste peut rester ZIP. Pas de vérification des signatures JAR. |
| [AIR](https://help.adobe.com/en_US/air/build/air_buildingapps.pdf) | ZIP avec `META-INF/AIR/application.xml` et entrée SWF ou HTML | Descripteur XML Adobe distingué comme `AIR_XML`. Aucun lancement ni décodage des scripts. |
| Android XML texte ou [AXML](https://android.googlesource.com/platform/frameworks/base/+/refs/heads/main/libs/androidfw/include/androidfw/ResourceTypes.h) | Racine du document, ou en-têtes de blocs, table de chaînes UTF-8 ou UTF-16LE et attributs typés | Package, split, versions, SDK, permissions, libellé, application, activités, services, fournisseurs, récepteurs, hôtes d’intentions et paramètres réseau déclarés. Lecture des domaines de `network-security-config`. Les références brutes restent visibles après résolution. |
| ARSC | Tables simples, chaînes et alias | [Résolution bornée et limites des variantes](ANDROID_RESOURCES.md). Les configurations ambiguës restent signalées. |
| [DEX](https://source.android.com/docs/core/runtime/dex-format) | Signature, version, taille, ordre des octets et tables d’identifiants. Versions 035, 037, 038, 039 et 040 en petit-boutiste | Lecture approfondie des classes définies, types, références de méthodes, familles de bibliothèques possibles et chaînes MUTF-8. Un identifiant de méthode peut désigner une méthode externe. Pas de lecture des instructions, de vérification du condensat ni de prise en charge des conteneurs 041. |

Les rapprochements de splits ont lieu pendant la détection des technologies. Ils nécessitent les métadonnées des manifestes. Le [guide des technologies](ENGINE_DETECTION.md) détaille les conditions de regroupement et les indices de confiance.

## Binaires et métadonnées de code

| Famille | Structure et métadonnées extraites | Limites |
| --- | --- | --- |
| [ELF et SO](https://gabi.xinuos.com/elf/02-eheader.html) | En-tête 32 ou 64 bits, ordre des octets, machine, type et noms `DT_NEEDED` obtenus depuis les [segments](https://gabi.xinuos.com/elf/07-pheader.html) et la [table dynamique](https://gabi.xinuos.com/elf/08-dynamic.html) | La catégorie SO regroupe les images `ET_DYN`, dont certains exécutables PIE. Une dépendance déclarée peut rester absente du paquet. Aucune résolution système ou lecture du code natif. |
| [PE, EXE, DLL](https://learn.microsoft.com/en-us/windows/win32/debug/pe-format) | MZ, position de PE, COFF, image PE32 ou PE32+, drapeaux, nombre de sections, architecture et répertoire CLR | MZ seul reste incomplet. Les sections servent à convertir les adresses CLR en positions de fichier. Aucun chargement de DLL, aucune analyse générale des imports PE. |
| [.NET CLI](https://ecma-international.org/publications-and-standards/standards/ecma-335/) | En-tête CLR, racine BSJB, flux optimisé `#~`, `#Strings`, `#US`. Assemblage, version, références, espaces de noms, types et propriétaires de méthodes, littéraux UTF-16LE | Lecture approfondie des tables utiles jusqu’à AssemblyRef. Pas de prise en charge de `#-`, de reconstitution des corps de méthode, de résolution des génériques ou de tous les attributs. Les métadonnées doivent tenir dans la fenêtre. |
| Unity IL2CPP | Signature `AF 1B B1 FA`, version et sections ordinaires des versions 24, 27, 29, 31 et d’une disposition 112 WebGL | Lecture approfondie ciblée des images, types, méthodes et littéraux. `UNSUPPORTED_IL2CPP_VERSION` pour les autres versions. Les variantes modifiées ou protégées restent hors périmètre. [Détails des dispositions](IL2CPP_COMPATIBILITY.md). |
| [Classe JVM](https://docs.oracle.com/javase/specs/jvms/se21/html/jvms-4.html) | CAFEBABE, version majeure 45 à 70, table de constantes, nom de classe, références de classes, méthodes déclarées et littéraux MUTF-8 | Les attributs sont sautés par leur longueur. Aucune interprétation du bytecode, des annotations ou des appels dynamiques. |
| [SWF](https://pronom.nationalarchives.gov.uk/fmt/765) | FWS, CWS ou ZWS, version déclarée, taille et mode de compression. Nombre d’images pour FWS accessible | Partiel. Aucune décompression Zlib ou LZMA propre à SWF, lecture des balises ou interprétation d’ActionScript. |
| [UnityFS](https://github.com/Perfare/AssetStudio/blob/master/AssetStudio/BundleFile.cs), [Godot PCK](https://github.com/godotengine/godot/blob/master/core/io/file_access_pack.h) | En-tête UnityFS et champs de révision, ou signature GDPC et version indiquée dans l’en-tête du pack | Partiel. Pas de décompression des ressources internes, de lecture des scènes ou de garantie sur la version du lecteur installé. |

## Configurations et texte

| Famille | Contrôle réel | Limite |
| --- | --- | --- |
| JSON | Objet ou tableau complet parcouru avec Gson en mode strict, profondeur limitée à 64 | Le fait structuré décrit la racine. Les valeurs sont recherchées séparément par le module de chaînes. Un scalaire isolé peut rester texte. |
| XML | Lecture en flux StAX, racine et attributs Android sélectionnés | Documents avec DTD refusés, entités externes et résolution externe désactivées. Aucune validation de schéma. |
| YAML, INI, Properties | Clés et séparateurs, marqueur YAML ou lignes concordantes, sections INI et affectations | Hypothèse partielle sur les 512 premières lignes. Pas d’expansion, de chargement des valeurs en propriétés système ou d’interpréteur YAML. |
| Texte, HTML | UTF-8, UTF-16LE ou UTF-16BE avec signature ou indices compatibles. Balise HTML de tête pour le marqueur HTML | Reconnaissance du texte, lecture partielle du HTML. Aucun moteur de rendu, JS ou téléchargement. Un flux binaire peut contenir des paragraphes exploitables sans être un texte complet. |

## Limites de travail et vérification

Le lecteur de métadonnées reçoit au plus les 16 premiers Mio d’un fichier ordinaire avec les métadonnées activées. Il lit le texte structurel sur au plus 1 Mio. Les archives sont parcourues séparément en flux. Les limites par défaut de `ScanLimits` sont de 512 Mio par entrée, 1 Gio cumulé, 20 000 entrées et deux niveaux imbriqués sous la racine. Les réglages de l’analyse et les quotas globaux peuvent réduire ces plafonds.

Chaque fichier fournit au plus 2 048 champs ordinaires. Les lecteurs plafonnent notamment les méthodes à 512, les types déclarés DEX, CLI et IL2CPP à 384 et les chaînes de ces tables à 256 par fichier. Les grands ensembles .NET plafonnent séparément six familles de lignes répétitives à 6 000 observations chacune. Les lecteurs de bibliothèques ELF et de références d’assemblages CLI gardent au plus 128 entrées chacun. Les champs longs ou sensibles peuvent être omis. Les avertissements `OUT_OF_FILE`, `OUT_OF_WINDOW`, `ROW_LIMIT`, `FIELD_OMITTED`, `TEXT_LIMIT` et `FACT_LIMIT` explicitent les pertes. Un résultat absent dans un fichier partiel reste inconnu.

Les positions sont exprimées en octets depuis le début du membre décompressé. Une position de symbole désigne sa ligne de table. Une position de littéral désigne son contenu encodé. La valeur `-1` signale une position indisponible, par exemple pour un attribut XML texte. L’extraction de chaînes en flux dispose de ses propres budgets.

[FormatsTest](../src/test/java/openthedoor/scan/formats/FormatsTest.java) vérifie ces lecteurs sur des enregistrements synthétiques, des préfixes tronqués, des mutations déterministes et des dispositions d’archives simulées. [SplitAnalysisTest](../src/test/java/openthedoor/scan/formats/SplitAnalysisTest.java) vérifie le parcours en flux d’un XAPK synthétique de deux APK, jusqu’à la classification d’une URL. Ces essais ne mesurent pas la couverture d’un catalogue de jeux commerciaux.
