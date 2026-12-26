# Détection des technologies · Phase 00.4

Une ligne de technologie associe un nom à un rôle, à une forme de compilation, à une architecture et à un fichier. Son contexte indique la règle utilisée. Plusieurs lignes peuvent documenter la même hypothèse depuis des fichiers différents. Les emplacements précis des symboles et des en-têtes figurent parmi les faits de ces fichiers.

## Interpréter le résultat

- `PRIMARY?` désigne un candidat au rôle de moteur principal. Plusieurs candidats peuvent subsister.
- `RUNTIME` désigne un environnement d’exécution, `COMPONENT` un composant et `ASSET` une ressource. Une bibliothèque ou un SDK peut être inclus dans une application sans en constituer le moteur.
- `LIKELY` correspond à des indices concordants ou à une structure caractéristique. `POSSIBLE` signale un indice ambigu. `UNKNOWN` conserve l’absence de conclusion. Le niveau `CONFIRMED` d’un champ atteste la valeur lue à son emplacement. Il ne prouve aucune exécution.
- `AOT`, `CIL`, `JVM`, `DEX` et `NATIVE` distinguent compilation anticipée, langage intermédiaire CLI, classe de machine virtuelle Java, bytecode Android et binaire natif. `SWF` décrit le conteneur Flash. Une architecture inconnue reste `UNKNOWN`. `AnyCPU` est une indication issue des drapeaux CLI.

Exemple de lecture d’une ligne `Unity IL2CPP · PRIMARY? · AOT · ARM64` avec confiance `LIKELY` dans une application distribuée en plusieurs APK

1. Rechercher les deux chemins de preuve dans l’explorateur, par exemple `base.apk!/assets/global-metadata.dat` et `config.arm64.apk!/lib/arm64-v8a/libil2cpp.so`.
2. Vérifier `android.splitGroup` sur les deux APK, puis comparer leurs manifestes.
3. Vérifier la machine ELF et les déclarations IL2CPP. Un numéro `il2cpp.version = 29` désigne la disposition des métadonnées. La version exacte de l’éditeur Unity demeure inconnue.
4. Consulter les avertissements de fenêtre et de lignes avant de comparer deux distributions. Une différence peut provenir d’un échantillonnage incomplet.

## Règles utilisées

| Technologie | Preuves recherchées | Précaution |
| --- | --- | --- |
| [Unity IL2CPP](https://docs.unity3d.com/6000.0/Documentation/Manual/scripting-backends.html) | Image native structurée nommée `libil2cpp.so` ou `GameAssembly.dll`, associée à des images lisibles dans les métadonnées IL2CPP | Une seule de ces familles donne une piste possible. Ensemble, elles donnent une piste probable. Le CPU provient des images natives IL2CPP du groupe. |
| Unity Mono | Assemblage CLI `Assembly-CSharp`, fichier correspondant sous Managed ou référence à UnityEngine / UnityEngine.CoreModule. Bibliothèque Mono native pour renforcer l’hypothèse | Une référence Unity peut venir d’un composant auxiliaire. L’IL visible ne précise pas le mode de compilation final de chaque méthode. |
| Unity | Image native UnityPlayer ou libunity, ou en-tête UnityFS | L’asset seul reste un indice de ressource. Il ne détermine ni le lecteur du jeu ni le backend. |
| Android, Android natif | Structure DEX ou présence d’images ELF dynamiques sous `lib/` dans un APK ou un AAB | Les noms `android.nativeLibrary`, l’ABI du chemin `android.abi` et la machine ELF sont séparés. Une bibliothèque native peut provenir d’un SDK. |
| Java | Classe JVM avec en-tête et constantes interprétables | Un DEX seul n’identifie pas la langue source. Kotlin et d’autres langages peuvent produire du bytecode JVM. |
| Flash et Adobe AIR | En-tête SWF, structure de paquet AIR et descripteur XML du schéma Adobe | Un SWF embarqué peut être secondaire. La version du schéma et celle du SWF décrivent des formats. |
| .NET | PE contenant un répertoire CLR et une racine de métadonnées BSJB | Un fichier portant l’extension DLL ne suffit pas. La version de l’assemblage est stockée séparément de la version des métadonnées. |
| Unreal Engine | Image native structurée portant le nom `libUE4.so` ou `libUnreal.so` | Présomption uniquement. Un fichier PAK isolé ne permet aucune attribution fiable. |
| Godot | Image native libgodot ou en-tête GDPC. Espace de noms DEX org.godotengine ou pack associé pour renforcer le rapprochement avec l’image | La version déclarée dans un pack concerne cette ressource. |
| Cocos2d | Image native libCocos2d ou libCocos, éventuellement corroborée par le paquet DEX org.cocos2dx | Une distribution renommée peut passer inaperçue. |
| HTML5 | Racine HTML reconnaissable | Une page d’aide ou une publicité peut suffire à générer cet indice secondaire. |
| [Electron](https://www.electronjs.org/docs/latest/tutorial/application-distribution) | Combinaison `resources/app.asar`, `resources.pak` et image PE EXE ou ELF du groupe | Présomption. Pas d’ouverture des ASAR ou de validation du runtime Chromium. |
| Unknown | Aucun rapprochement exploitable sur l’ensemble de l’analyse | Peut inclure un moteur propriétaire, renommé, protégé ou hors périmètre. |

Les versions apparaissent dans les métadonnées structurées des fichiers concernés. L’analyse n’attribue aucune version exacte du moteur à partir d’une chaîne isolée. Les indices de réseau, de compression et de sérialisation des littéraux ou symboles sont étudiés par le [module de protocoles](PROTOCOL_ENGINE.md). Une API disponible dans une bibliothèque peut ne jamais être appelée.

## Regroupement des APK

Chaque archive forme un périmètre indépendant. Lorsque les métadonnées et la détection des moteurs sont actives, les APK d’un même conteneur peuvent partager un groupe si leurs manifestes indiquent le même package et le même code de version, y compris sa partie haute lorsqu’elle est présente. Le lecteur accepte au plus une base sans nom de split et demande des noms de splits distincts. Il conserve les chemins d’origine et ajoute un fait `android.splitGroup` à chaque APK associé. Les ressources et bibliothèques restent consultables sous chacun de ces chemins.

Des versions différentes, des manifestes manquants ou des bases concurrentes empêchent la fusion. L’absence de vérification des certificats et des conditions d’installation limite le statut du regroupement à `LIKELY`. Les fichiers provenant d’importations distinctes sont indépendants. Les noms d’un conteneur XAPK fournissent une structure d’inventaire et les manifestes des APK fournissent les critères du rapprochement.

## Lectures Unity vérifiables

Le lecteur Mono suit le répertoire CLR, les sections PE et les flux de métadonnées décrits par [ECMA-335, partie II, sections 22 et 24](https://ecma-international.org/publications-and-standards/standards/ecma-335/). Il tient compte de la largeur des index de tas et des index codés, extrait les références d’assemblages, puis relie les entrées MethodDef à leur type déclarant. Les littéraux `#US` gardent leur position dans le fichier. Les configurations XML, JSON et autres fichiers sont examinés séparément.

Pour IL2CPP, le lecteur vérifie le marqueur, le numéro de format, les positions et tailles des tables consultées, leur ordre et la cohérence des références lues. Il couvre un sous-ensemble des dispositions ordinaires décrites dans les [déclarations de métadonnées LibCpp2IL](https://github.com/SamboyCoding/Cpp2IL/tree/development/LibCpp2IL/Metadata).

| Version déclarée | Ligne de type | Ligne de méthode | Ligne d’image | Littéral |
| --- | --- | --- | --- | --- |
| 24 | 92 octets | 32 octets | 40 octets | deux variantes de table Assembly vérifiées |
| 27 et 29 | 88 octets | 32 octets | 40 octets | longueur et index sur 8 octets, puis données UTF-8 |
| 31 | 88 octets | 36 octets | 40 octets | même disposition |
| 112 | 57 octets | 20 octets | 66 octets | [profil WebGL vérifié et limites](IL2CPP_COMPATIBILITY.md) |
| Autres | aucune | aucune | aucune | signature et numéro conservés, avertissement explicite |

Les noms d’images documentent les assemblages représentés. Le lecteur relie les noms de méthodes aux types et espaces de noms accessibles. Si les tables tardives dépassent la fenêtre, certains littéraux précoces peuvent encore être récupérés. Les versions identiques peuvent avoir des variantes de disposition. Une table incohérente produit un résultat partiel. Aucun rapprochement d’adresses de fonctions, désassemblage, décodage de données protégées ou chargement du client n’est réalisé.

## Outils étudiés en 00.3

La [revue 00.4](IL2CPP_COMPATIBILITY.md) précise les versions et limites actuelles.

| Outil et licence amont consultée | Apport envisagé | Décision pour cette livraison |
| --- | --- | --- |
| [Cpp2IL et LibCpp2IL](https://github.com/SamboyCoding/Cpp2IL) · [MIT](https://github.com/SamboyCoding/Cpp2IL/blob/development/LICENSE) | Comparer des variantes de métadonnées Unity et, dans un autre périmètre, étudier des dispositions supplémentaires | Référence de structure uniquement. Aucune dépendance .NET externe ni invocation d’outil. |
| [Mono.Cecil](https://github.com/jbevain/cecil) · [MIT](https://github.com/jbevain/cecil/blob/master/LICENSE.txt) | Étendre les tables CLI et résoudre les signatures de types complexes | Une intégration exigerait un environnement .NET supplémentaire. Le produit lit les déclarations ciblées en Java. |
| [jadx](https://github.com/skylot/jadx) · [Apache 2.0](https://github.com/skylot/jadx/blob/master/LICENSE) | Couverture Android et comparaison des déclarations et ressources | Le décompilateur et ses dépendances dépassent les besoins du lecteur de tables. |
| [Androguard](https://github.com/androguard/androguard) · [Apache 2.0](https://github.com/androguard/androguard/blob/master/LICENCE) | Contre-vérifications AXML, ressources et versions DEX sur des données synthétiques | Environnement Python supplémentaire à qualifier. Aucun composant distribué. |

Aucun de ces outils n’est requis, intégré ou exécuté. Les lecteurs sont écrits dans le projet à partir des structures étudiées. Pour toute intégration ultérieure, il faudra figer la version, éprouver sa compatibilité sur chaque disposition, examiner ses dépendances transitives et conserver les mentions requises. La licence MIT demande notamment de conserver la notice de droit d’auteur et la permission dans les copies concernées. Les conditions de redistribution d’[Apache 2.0, section 4](https://www.apache.org/licenses/LICENSE-2.0) incluent la licence, la mention des changements et, le cas échéant, les attributions et mentions NOTICE applicables.

La [matrice des formats](SUPPORTED_FORMATS.md) précise les plafonds. Les [tests synthétiques](../src/test/java/openthedoor/scan/formats/FormatsTest.java) couvrent entre autres le double indice Unity, les versions hors périmètre et les splits incompatibles. Les installations commerciales et les distributions de ces outils externes n’ont pas été testées.
