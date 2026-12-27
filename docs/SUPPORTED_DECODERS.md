# Décodeurs automatiques et Protocol Lab · 00.9.4

## Lecture automatique dans Mes messages

L’[analyse automatique](AUTOMATIC_PACKET_ANALYSIS.md) traite une plage contiguë dans un seul sens. Les étiquettes décrivent le niveau d’information disponible. Une valeur décodée techniquement ne prouve ni le rôle d’un champ ni le nom de l’application. Les corps privés ne sont jamais nécessaires pour afficher une statistique. L’[inspecteur](PACKET_INSPECTOR.md) conserve les positions des données observées.

| Famille | Conditions et résultat |
| --- | --- |
| TCP et UDP | Une lecture TCP peut encore être un fragment. Un datagramme fournit une frontière de transport. Les trous et conflits limitent l’interprétation du flux. |
| Préfixes de longueur | Le [découpage existant](../src/openthedoor/inspection/binary/FramingProbe.java) examine U16 et U32 dans les deux ordres, ainsi que l’entier variable LEB128. Il faut une seule partition compatible, de 2 à 128 corps structurés, validés sur toute la plage. La note `FRAMED` signale l’incertitude. La taille source comprend le préfixe. Une longueur seule ou une suite incomplète ne suffit pas. |
| [HTTP/1](https://www.rfc-editor.org/rfc/rfc9112.html) et [WebSocket](https://www.rfc-editor.org/rfc/rfc6455.html) | Le lecteur existant traite les corps délimités et les messages WebSocket accessibles après confirmation de l’évolution du protocole. Les requêtes HTTP montrent aussi le chemin, sans paramètres de requête par défaut, et une sélection d’en-têtes. Les en-têtes privés complets exigent le choix local. Le masquage du détail reste heuristique. |
| [HTTP/2](https://www.rfc-editor.org/rfc/rfc9113.html#section-3.4) en clair | Préface client et première trame SETTINGS valide. Pour le serveur, contexte client et première trame SETTINGS nécessaires. Lecture des types, numéros de flux et tailles, jusqu’à 128 trames. Pas de décodage HPACK ou de restitution des corps multiplexés. La préface seule reste insuffisante. |
| [TLS](https://www.rfc-editor.org/rfc/rfc8446.html) | Un ClientHello ou ServerHello structurellement valide au début d’une plage peut fournir un indice de flux. Un bloc présentant seulement l’enveloppe complète de données applicatives TLS est signalé comme possiblement protégé. Métadonnées visibles uniquement. Les déclarations HTTPS et WSS exigent leur propre contexte. |
| [QUIC v1](https://www.rfc-editor.org/rfc/rfc9000.html#section-17.2) et [v2](https://www.rfc-editor.org/rfc/rfc9369.html) | Sur UDP, lecture bornée des en-têtes longs avec version, identifiants, tailles et champs publics cohérents. Jusqu’à huit paquets regroupés. Retry et négociation de version exclus. Sans recoupement, `CANDIDATE` et contenu opaque. Pour l’en-tête court, comparaison d’un identifiant de 4 à 20 octets provenant du sens opposé du même flux. Aucun déchiffrement ou accès aux champs protégés. Le port 443 et QUIC seuls ne prouvent pas HTTP/3. |

### Documents binaires et valeurs

[BinaryDocuments](../src/openthedoor/inspection/auto/BinaryDocuments.java) accepte des sous-ensembles fermés, sans construction d’objet applicatif. La plage doit être entièrement consommée. Les conteneurs sont limités à 64 Kio en entrée, 1 024 valeurs, 16 niveaux imbriqués et 16 Kio par chaîne UTF-8 stricte. Les clés des objets sont textuelles, uniques et limitées à 128 caractères. Les nombres non finis, références et structures non prises en charge arrêtent la tentative. Les représentations sont mises en forme avec [Gson](https://github.com/google/gson) déjà intégré. Les valeurs sont masquées de la même façon que pour JSON.

- [MessagePack](https://github.com/msgpack/msgpack/blob/master/spec.md) et [CBOR](https://www.rfc-editor.org/rfc/rfc8949.html) acceptent des objets à clés textuelles, des tableaux de taille déterminée, des entiers, des flottants, des chaînes, des booléens et la valeur nulle. Hors indication explicite, l’objet principal doit être non vide. L’étiquette CBOR 55799 est reconnue. Pas d’extensions MessagePack, de chaînes binaires ou de collections indéfinies.
- [BSON](https://bsonspec.org/spec.html) contrôle les tailles de documents en petit-boutiste, les terminaisons et les indices consécutifs de tableaux. Le lecteur accepte les objets, tableaux, doubles, entiers 32 et 64 bits, chaînes, booléens et valeurs nulles. Il exclut notamment les ObjectId, les expressions régulières et le code.
- [AMF0](https://ossrs.net/lts/en-us/assets/files/amf0_spec_121207-ac97fd4db9408706cd816b681ca3918c.pdf) et [AMF3](https://ossrs.net/lts/en-us/assets/files/amf3_spec_121207-5ec039969edc9d9b7cd53607ec3253d9.pdf) acceptent des objets anonymes en ligne, tableaux stricts ou denses et valeurs primitives. Le lecteur AMF3 accepte les champs scellés ou dynamiques sans références ni classes externes. La lecture porte sur une valeur complète. Aucun désérialiseur d’objet distant.
- Sans type explicite ni étiquette CBOR reconnue, l’interprétation reste une **candidature structurelle** (`CANDIDATE`), même si les champs sont lisibles. Un marqueur seul, un octet terminal ou un simple tableau numérique ne suffit pas.
- [Protocol Buffers](https://protobuf.dev/programming-guides/encoding/) affiche les numéros de champs et les types filaires 0, 1, 2 et 5, avec les entiers bruts non signés et les longueurs. Le détail des chaînes UTF-8 possibles reste masqué sauf accord explicite. La note `PROTO_WIRE` indique une lecture sans schéma. Les noms, types déclarés, valeurs signées et messages imbriqués ne sont jamais déduits. Maximum de 64 Kio et 128 champs. Hors [type de contenu explicite](https://protobuf.dev/reference/protobuf/mime-types/), la sonde exige aussi une frontière connue, au moins trois champs croissants, une valeur variable et un champ de longueur contenant du texte plausible. Ce critère volontairement restrictif ne suffit pas à confirmer le protocole.

### Compression

En complément de GZIP, ZLIB et DEFLATE, le [lecteur de trames](../src/openthedoor/inspection/auto/FrameCompression.java) applique les limites globales d’expansion de la vue. La mention `UNSUPPORTED` signale une enveloppe ou une déclaration connue dont le contenu n’a pas été lu.

| Format | Portée réelle |
| --- | --- |
| [LZ4](https://github.com/lz4/lz4/blob/dev/doc/lz4_Frame_format.md) | Décompression d’une trame v1 à blocs indépendants bruts ou [compressés](https://github.com/lz4/lz4/blob/dev/doc/lz4_Block_format.md), sans dictionnaire ni contrôles facultatifs. Contrôle du descripteur par [XXH32](https://github.com/Cyan4973/xxHash/blob/dev/doc/xxhash_spec.md), des limites de blocs, des références arrière, de la taille annoncée et de la fin de trame. Plafond de 256 blocs. Les options non prises en charge ne donnent aucun contenu. |
| [Zstandard](https://www.rfc-editor.org/rfc/rfc8878.html) | Lecture des limites de l’enveloppe et des blocs d’une trame ordinaire. Aucune vérification du contenu compressé ou de sa somme facultative. Pas de décompression. |
| [Brotli](https://www.rfc-editor.org/rfc/rfc7932.html) | Signalé sur déclaration HTTP `Content-Encoding: br`. Pas de reconnaissance automatique du flux nu ou de décompression. |

### Mesure reproductible

Le [corpus de référence](../scripts/validation/DecoderCorpus.java) fournit exactement les mêmes 21 entrées générées aux deux versions d’AutoDecode. Les [tests V2](../src/test/java/openthedoor/inspection/auto/AutomaticV2Test.java) vérifient séparément les valeurs, limites, métadonnées, erreurs et règles de confidentialité. Ce corpus ciblé contient des plages applicatives, sans données personnelles et sans capture d’application réelle.

| Mesure | dev.9.3 | dev.9.4 |
| --- | ---: | ---: |
| Étiquettes de formats correspondant aux attentes | 6 | 21 |
| Entrées entièrement UNKNOWN | 14 | 0 |
| Déclaration Brotli classée HTTP → UNKNOWN | 1 | 0 |
| Lignes obtenues | 21 | 24 |
| Entrées protégées ou probablement protégées | 1 | 3 |
| Étiquettes attribuées aux 512 blocs de bruit déterministes | 0 | 0 |

Les 21 étiquettes incluent sept hypothèses explicites, dont deux en-têtes QUIC, deux compressions sans lecture, trois séries de documents avec longueurs possibles, un exemple Protobuf sans schéma, un Hello TLS, cinq lectures directes et deux décompressions. Elles ne constituent pas une mesure du taux de décodage général. Les 226 lignes inconnues du résumé transmis par le propriétaire ne contiennent pas les octets nécessaires à une seconde analyse.

Depuis la racine, avec JDK 21, le build de référence conservé sous `target/baseline94` et l’image dev.9.4 installée sous `out/OpenTheDoor`, utiliser un répertoire neuf.

```powershell
$probe = New-Item -ItemType Directory -Path "out/corpus-$([guid]::NewGuid())"
$before = "target/baseline94/OpenTheDoor.jar;target/baseline94/lib/*"
$after = "out/OpenTheDoor/app/OpenTheDoor.jar;out/OpenTheDoor/app/lib/*"
javac -encoding UTF-8 -cp $before -d $probe scripts/validation/DecoderCorpus.java
java -Xmx128m -cp "$probe;$before" DecoderCorpus --baseline
java -Xmx128m -cp "$probe;$after" DecoderCorpus --verify
```

## Décodeurs du Protocol Lab · Phase 00.8

Les lectures automatiques ci-dessus sont indépendantes des étapes disponibles pour les profils du laboratoire. Le langage des profils ne change pas.

### Choisir une transformation

Le profil sépare le [découpage](FRAMING_ENGINE.md), les transformations du corps et la [lecture des champs](DECODER_ENGINE.md). Une suite d’étapes est appelée *pipeline*. Le profil déclare son ordre. Dans la démonstration, choisissez l’échantillon synthétique « GZIP → JSON ». Pour le traiter comme un document indépendant, choisissez la règle `SINGLE` sur une copie de travail, ajoutez `GZIP` puis `JSON` et examinez les octets avant et après chaque étape. Un champ `BYTES` ou `UTF8` permet de conserver le document produit. Le profil de départ pour les messages binaires 01 et 02 ne décrit pas ce document.

[LabPipeline](../src/openthedoor/lab/LabPipeline.java) réutilise les décodeurs structurés et la décompression de [BinaryTools](../src/openthedoor/inspection/binary/BinaryTools.java). L’inspection automatique propose des indices à partir du début de la sélection. Un indice reste une hypothèse. Les autres [décodeurs de l’inspecteur](DECODER_CAPABILITIES.md) gardent leur portée propre. Le laboratoire ne déchiffre aucun flux et n’envoie aucune donnée à un service.

| Étape disponible | Résultat et limites vérifiés |
| --- | --- |
| `RANGE` | Extrait une plage du corps ou du résultat précédent. Début `offset` à partir de zéro, taille `size` positive ou −1 jusqu’à la fin. Une plage absente donne `INCOMPLETE` sans remplissage. |
| `HEX` | Convertit des paires de chiffres hexadécimaux en octets. Les espaces ASCII, tabulations et fins de ligne sont ignorés. |
| `BASE64` | Convertit vers les octets avec alphabet standard et représentation canonique, remplissage compris si nécessaire. Les variantes URL et MIME sont exclues. |
| `ASCII`, `UTF8` | Valident le jeu de caractères sans remplacement silencieux et conservent les octets. Une suite lisible ne suffit pas à identifier son rôle. |
| `UTF16LE`, `UTF16BE` | Décodent strictement dans l’ordre choisi puis produisent de l’UTF-8. La marque éventuelle d’ordre des octets est conservée comme caractère U+FEFF. L’inspection automatique demande cette marque pour suggérer l’ordre. |
| `JSON` | Valide un document UTF-8 avec Gson strict, refuse les clés dupliquées et fournit le nombre de jetons. Conserve les octets exacts. Plafonds de 256 Kio, 32 niveaux, 16 384 valeurs, 4 096 jetons restitués, 256 caractères par nombre et échelle décimale de −10 000 à 10 000. |
| `XML` | Valide la structure d’un document UTF-8 avec le lecteur SAX du JDK et compte ses éléments. Conserve les octets exacts. DTD interdite, accès externe désactivé, aucune inclusion XInclude traitée. Plafonds de 256 Kio, 32 niveaux, 8 192 éléments, 128 attributs par élément et 256 caractères de nom. Pas de validation XSD. |
| `GZIP` | Un membre avec contrôle de l’en-tête, des champs optionnels, du CRC32 et de la taille finale. |
| `ZLIB` | Flux enveloppé avec contrôle de l’en-tête et de la somme Adler-32 par le décompresseur Java. Les dictionnaires externes sont exclus. |
| `DEFLATE` | Flux brut, choix explicite obligatoire. Aucun marqueur général ni somme de contrôle intégrée. |
| Structure personnalisée | Après les étapes, le [moteur déclaratif](PROTOCOL_DEFINITION_FORMAT.md) reçoit les octets restants. Une structure déclarée peut échouer même quand la décompression et la syntaxe réussissent. |

### Preuves et limites

Chaque étape contient `kind`, `offset`, `size` et `parameter`. Hors de `RANGE`, les deux valeurs numériques sont 0 et −1. `parameter` reste vide pour cette version. Les autres formes, les types inconnus et les listes de plus de huit étapes sont rejetés.

La trace privée conserve l’entrée, les paramètres, la sortie, le statut, un diagnostic et la version `otd.pipeline/1` pour chaque étape exécutée. Le corps d’origine reste disponible depuis sa sélection. Les positions des champs décodés sont relatives à la dernière sortie. Une plage d’entrée et une plage décompressée peuvent avoir des tailles et des positions entièrement différentes. Chaque tableau est copié. L’échec d’une étape arrête la suite et laisse une sortie vide avec un diagnostic. Les résultats précédents restent consultables. Ces traces en mémoire ne sont pas un export des données brutes.

La taille maximale de chaque entrée et sortie acceptée est de 1 Mio. Deux décompressions au plus sont autorisées. Le rapport maximal de 128 est contrôlé pendant l’expansion de chaque flux, et sur la sortie du second par rapport à la première entrée compressée. Un volume ou rapport excessif, un dictionnaire externe, une fin suivie de données supplémentaires et les membres concaténés donnent `UNSUPPORTED`. La durée est contrôlée pendant l’expansion avec un budget d’une seconde et entre les étapes avec un budget total de cinq secondes. L’annulation est coopérative. La lecture d’un document structuré borné peut terminer avant que l’annulation soit constatée.

Dans l’inspection GZIP ou ZLIB, `SIGNATURE` indique un marqueur possible. `RECOGNIZED` avec `HEADER` indique un en-tête reconnu. Seul `SUCCESS` avec `INFLATED` rend les données décompressées. `INCOMPLETE` couvre notamment une fin de flux ou une bande de contrôle manquante. `INVALID` signale une incompatibilité détectée, par exemple un CRC32 erroné. Une erreur de syntaxe JSON ou XML et certaines limites du parseur partagent le même diagnostic de rejet. `UNKNOWN` signifie qu’aucun format pertinent n’a été identifié. Les octets correspondant à une amorce TLS sont signalés comme potentiellement opaques.

### Formats P1 et bibliothèques étudiées en 00.8

Aucune des bibliothèques ci-dessous n’est embarquée par cette phase. Le contrôle porte sur les dépôts, licences et indications de maintenance accessibles au moment de la revue. Les versions citées sont des repères de revue. Les essais de compatibilité de ces candidats dans l’image Windows Java 21 restent **NOT TESTED**. Une intégration exigerait un corpus indépendant, des limites de taille et de profondeur avant toute allocation, une revue des dépendances transitives et des avis de licence de la version retenue.

| Capacité du laboratoire en 00.8 | Candidat, licence et maintenance observée | Conséquence pour la distribution |
| --- | --- | --- |
| MessagePack · aucun décodage | [msgpack-core](https://github.com/msgpack/msgpack-java), Apache-2.0. [Version 0.9.12 publiée](https://github.com/msgpack/msgpack-java/releases). [Notes Java 17+](https://github.com/msgpack/msgpack-java/blob/develop/README.md). | Préférer un lecteur de jetons sur tableaux Java pour évaluer Java 21. Les extensions nécessitent un contexte applicatif. |
| CBOR · aucun décodage | [Jackson CBOR](https://github.com/FasterXML/jackson-dataformats-binary), Apache-2.0, [maintenance et branches](https://github.com/FasterXML/jackson-dataformats-binary/blob/3.x/README.md). | Un lecteur en flux ajouterait une seconde famille de parseurs. Contrôler les entrées de taille indéfinie et conserver les étiquettes inconnues. |
| BSON · aucun décodage | [Module BSON du pilote MongoDB](https://github.com/mongodb/mongo-java-driver), Apache-2.0. [Version 5.17.0 publiée](https://github.com/mongodb/mongo-java-driver/releases). [Construction avec Java 17+](https://github.com/mongodb/mongo-java-driver/blob/master/README.md). | Évaluer le lecteur de documents seul. Le laboratoire n’a besoin d’aucun pilote de connexion. Vérifier la longueur annoncée avant lecture. |
| Protocol Buffers · aucun décodeur générique du format filaire, aucun chargement de schéma | [protobuf-java](https://github.com/protocolbuffers/protobuf/tree/main/java), [BSD à trois clauses](https://github.com/protocolbuffers/protobuf/blob/main/LICENSE). [Cycle de prise en charge](https://protobuf.dev/support/version-support/). | Un numéro et un type filaire observables ne donnent pas un nom. Une plage préfixée peut contenir du texte, des octets ou un sous-message. Un descripteur vérifié peut fixer les types déclarés. La signification métier reste une hypothèse. Ne jamais compiler un schéma importé dans l’application. |
| AMF0 et AMF3 · [sonde historique limitée](../src/openthedoor/detect/BinaryFrames.java) d’enveloppe et de quelques marqueurs primitifs | [Apache BlazeDS](https://github.com/apache/flex-blazeds), [Apache-2.0](https://github.com/apache/flex-blazeds/blob/master/LICENSE). Le [POM examiné](https://github.com/apache/flex-blazeds/blob/master/pom.xml) indique 4.7.3 et une cible Java 6. Maintenance récente non établie. | Une reconstruction d’objets applicatifs serait inadaptée aux données non fiables. Il faudrait une lecture bornée des références, traits et chaînes sans instanciation de classes. |
| LZ4 · signature de trame seulement | [Continuation communautaire lz4-java](https://github.com/yawkat/lz4-java), Apache-2.0, [version 1.17.0 publiée](https://github.com/yawkat/lz4-java/releases). [Le projet distingue la version d’origine abandonnée et le port Java](https://github.com/yawkat/lz4-java/blob/master/README.md). | Évaluer l’implémentation Java pure sur Java 21. Distinguer blocs et trames, borner la sortie et vérifier les sommes prévues. |
| Zstandard · signature de trame seulement | [zstd-jni](https://github.com/luben/zstd-jni), [BSD à deux clauses](https://github.com/luben/zstd-jni/blob/master/LICENSE). [Branche de développement](https://github.com/luben/zstd-jni/blob/master/version) et [construction](https://github.com/luben/zstd-jni/blob/master/build.sbt) avec cible de base Java 8. | Bibliothèques natives spécifiques à l’architecture. Contrôler leur chargement dans l’image Windows, les licences des binaires et la taille de fenêtre avant activation. |
| Brotli · aucun décodage | [Google Brotli](https://github.com/google/brotli), MIT. [Version du projet 1.2.1](https://github.com/google/brotli/releases), [module Java du dépôt](https://github.com/google/brotli/blob/master/java/org/brotli/dec/pom.xml) avec source Java 8. | Vérifier séparément la publication et la maintenance du module Java. Le numéro de version global ne prouve pas la disponibilité du même artefact Java. À tester avec une limite de fenêtre et de sortie. |

Les [tests de pipeline](../src/test/java/openthedoor/lab/LabPipelineTest.java) couvrent les sorties exactes, la conservation de la source, les erreurs, les flux incomplets, les entrées malformées, les contrôles de taille et l’annulation. Le [banc de mesures](../scripts/LabBench.java) vérifie séparément GZIP et la chaîne plage, Base64, GZIP, UTF-8 et JSON.
