# Ressources Android compilées — 3.0.0-dev.4

## Lire les preuves

L’analyse standard fonctionne hors ligne avec le module `openthedoor.formats` 2.0. Elle n’installe aucun APK. Dans l’inspecteur, partir de `android.label` pour voir l’attribut du manifeste. Lorsque sa valeur est une référence, rechercher `android.label.resolved`. Le chemin et la position de ce second fait désignent la valeur finale. Son contexte conserve l’origine de la référence et les identifiants suivis. Chercher ces identifiants dans les faits `android.resource` pour retrouver les intermédiaires.

Les positions commencent à zéro dans le membre décompressé. Le lecteur AXML indique l’attribut complet pour les champs typés. Les textes ARSC et les domaines compilés indiquent les octets de la chaîne, sans préfixe de taille ni terminateur. Les domaines sont affichés après suppression des espaces extérieurs. Le XML source lu par StAX conserve la position inconnue `-1`. Une déclaration de domaine, une bibliothèque référencée ou une permission ne démontre aucun trafic.

La déclaration `android.networkSecurityConfig` peut mener à un fichier via `android.networkSecurityConfig.resolved`. Le fait `android.networkSecurityXml` exige aussi un membre inspecté du même APK que la valeur finale et une racine `network-security-config`. Un autre XML réseau reste une observation indépendante. Le lecteur relève notamment les domaines, les sous-domaines, les attributs de trafic en clair, la source des certificats et l’expiration déclarée d’un ensemble de pins. Il ne calcule pas la politique effective de l’appareil. Voir la [documentation Android](https://developer.android.com/privacy-and-security/security-config).

## Portée et limites

- Le lecteur suit les [structures Android](https://android.googlesource.com/platform/frameworks/base/+/refs/heads/main/libs/androidfw/include/androidfw/ResourceTypes.h) de la table, des paquets, des types et des chaînes. Il traite les index denses sur 32 ou 16 bits, les index clairsemés et les entrées compactes. Il cible les scalaires `string`, `xml`, `integer`, `bool` et `raw`. Les styles, valeurs complexes, identifiants dynamiques et autres structures hors périmètre peuvent donner `ARSC_UNSUPPORTED`. Le format Protobuf des ressources AAB reste hors périmètre.
- La résolution utilise la configuration par défaut, le nom de paquet du manifeste et celui de la table. Les autres variantes gardent leur provenance. `lang-es@476` signifie que les deux octets de langue valent « es » dans le bloc situé à 476. Ce repère n’identifie pas la totalité des critères de sélection d’Android.
- Les APK frères doivent partager un conteneur, un paquet et une version numérique, avec une seule base et des noms de splits distincts. Un lien entre APK reste `LIKELY`. Aucun contrôle des signatures de distribution n’est réalisé. Un conflit de valeurs par défaut donne `RESOURCE_AMBIGUOUS`, une boucle donne `RESOURCE_CYCLE`. Une cible absente, exclue ou hors de la limite de 16 références donne `RESOURCE_UNRESOLVED`.
- Les tables doivent tenir dans le préfixe de 16 Mio. Les limites locales sont de 32 paquets, 32 768 blocs, deux millions de positions, 65 536 lectures, 1 500 entrées retenues et 256 chaînes complémentaires. Les valeurs sont bornées à 512 unités UTF-16. Les limites globales du [moteur](ANALYZER_ARCHITECTURE.md) s’appliquent également. `ROW_LIMIT` et `FIELD_OMITTED` signalent une lecture partielle. Des lignes validées peuvent rester consultables. L’absence de texte ne démontre pas son absence du client.
- DEX 035 et 037 à 040 conservent les échantillons de classes, méthodes et chaînes. La recherche d’indices de bibliothèques va jusqu’à 65 536 types. Après les 256 premières chaînes, la recherche d’URL à schéma alphabétique examine au maximum 131 072 identifiants au total et ajoute au plus 128 chaînes. Le conteneur DEX 041 reste reconnu sans interprétation. L’inventaire des bibliothèques natives et des architectures relève des lecteurs ELF et APK existants.

## Vérification locale

Les tests ont utilisé une copie isolée avec JDK 21 et `mvnw.cmd -o -B -ntp "-Dtest=FormatsTest,SplitAnalysisTest,AndroidResourcesTest" clean test`. Le contrôle du [corpus](CLIENT_VALIDATION_CORPUS.md) a exécuté le lecteur puis la résolution sur l’inventaire statique. Les APK publics ont aussi été examinés avec `aapt2 dump badging` des Build Tools 36.0.0. Aucun client n’a été lancé.

| Contrôle | Résultat et observations |
| --- | --- |
| Tests JUnit | PASS, 48 sur 48 dont 14 cas Android supplémentaires. Index, compactage, encodages, offsets, alias, conflits, cycles, annulation et références DEX tardives. |
| Orchid APK compilé | PASS, code 42, version 4.2.0 à 66, alias vers Orchid Sample à 91, hôte CDN à 107, URL à 132 et chemin XML à 176 dans la table. Domaine auth.orchid.example.org à 66 dans le XML réseau. |
| Orchid XAPK | PASS, le nom par défaut reste Orchid Sample. Orquídea se trouve à 46 sur 9 octets UTF-8 dans la table du split espagnol. |
| Fossify Calculator | PASS pour le libellé Calculator à 162 560, via `string/app_launcher_name`. |
| Privacy Friendly 2048 | PASS pour le libellé 2048 à 54 946. |
| SGT Puzzles | PASS pour le libellé Puzzles à 150 501. |
| Exhaustivité de toutes les traductions et comportement sur appareil | NOT TESTED. Les trois tables publiques ont une couverture partielle. |

Ces comparaisons portent seulement sur les champs énumérés. Elles ne mesurent pas la précision générale sur le parc Android.

## Outils examinés

| Candidat et licence | Usage envisagé et décision |
| --- | --- |
| [Apktool 3.0.3](https://github.com/iBotPeaches/Apktool/releases/tag/v3.0.3), [Apache-2.0](https://github.com/iBotPeaches/Apktool/blob/main/LICENSE.md) | Décodage approfondi d’APK et de ressources. La génération de fichiers et le recours éventuel aux frameworks d’un appareil demandent une isolation supplémentaire. |
| [JADX 1.5.7](https://github.com/skylot/jadx/releases/tag/v1.5.7), [Apache-2.0](https://github.com/skylot/jadx/blob/master/LICENSE) | Examen des ressources et du code DEX. Le texte Java reconstruit nécessite une vérification indépendante des positions dans les données originales. |
| [ARSCLib 1.4.0](https://github.com/REAndroid/ARSCLib/releases/tag/V1.4.0), [Apache-2.0](https://github.com/REAndroid/ARSCLib/blob/main/LICENSE) | Bibliothèque Java spécialisée APK, ARSC et XML binaire. Candidat pour les structures complexes après validation de ses limites mémoire et de la provenance des octets. |
| [AAPT2](https://developer.android.com/tools/aapt2) | Outil du SDK Android utilisé localement pour compiler les échantillons maîtrisés et vérifier les libellés. L’analyse standard ne demande aucun SDK. |

Apktool, JADX et ARSCLib ont fait l’objet d’une étude documentaire. Leur exécution et leurs performances restent NOT TESTED dans ce contrôle. Le lecteur intégré n’embarque aucun de ces outils. Une redistribution future devra respecter la [licence Apache 2.0, section 4](https://www.apache.org/licenses/LICENSE-2.0) pour les composants concernés, conserver les mentions requises, signaler les modifications et examiner séparément les licences des dépendances. Les règles du SDK restent distinctes.
