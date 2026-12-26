# Décodeurs de données applicatives · 00.7

L’inspection complète les [décodeurs de trames](DECODERS_00_6.md). Sélectionnez une zone contiguë, dans un seul sens. [BinaryTools.decode](../src/openthedoor/inspection/binary/BinaryTools.java) examine jusqu’à 1 Mio. Il ne modifie aucun octet et n’ouvre aucune connexion. La validité ne porte que sur la structure prise en charge dans la sélection. Elle ne confirme ni la complétude du flux initial, ni l’identité du service.

| État | Interprétation |
| --- | --- |
| `RECOGNIZED` | Signature ou contexte reconnu. Le contenu reste à vérifier ou demeure opaque. |
| `VALID` | Contrôles de structure réussis dans les limites du décodeur. |
| `PARTIAL` | Partie manquante, contexte nécessaire ou restitution partielle. Vérifier `issue`. |
| `INSUFFICIENT` | Sélection vide ou trop courte pour l’en-tête nécessaire. |
| `INVALID` | Entrée incompatible avec le décodeur ou une limite du parseur. |
| `UNSUPPORTED` | Fonction, variante ou budget hors périmètre. |
| `UNKNOWN` | Format inconnu. |

Les positions des champs et messages sont exprimées en octets depuis le début de la sélection, y compris les champs imbriqués. Le code `issue` indique le motif sans reproduire une entrée reçue. Les corps décodés et les données décompressées sont privés. Les listes sont immuables et la lecture d’un tableau dérivé fournit une copie.

## Premier essai

`AUTO` cherche un début d’enregistrement compatible avec TLS, une ligne HTTP courante, une signature de compression, une marque UTF-16, un objet ou tableau JSON, un document XML puis du texte. Un résultat automatique peut être fortuit. Il faut souvent sélectionner le corps exact et préciser le format. DNS et WebSocket demandent un contexte explicite.

Avec `TLS`, `HTTPS` ou `WSS`, les octets capturés restent opaques. Le préfixe TLS testé en mode automatique est indicatif, même en cas de faux positif. Les métadonnées visibles d’un Hello relèvent du décodeur de trames. Seules les données applicatives déjà disponibles dans un cadre autorisé peuvent être examinées en clair. N’appliquez pas un décodeur de trames WebSocket à un message déjà extrait par un listener.

## Texte et structures

| Format | Lecture | Limites |
| --- | --- | --- |
| ASCII, UTF-8 | Validation stricte du jeu de caractères. Le mode automatique écarte les contrôles sauf tabulation, CR et LF. | Une suite UTF-8 valide purement ASCII est classée ASCII. |
| UTF-16 | Reconnaissance automatique de la marque d’ordre des octets. L’ordre peut être fixé par `UTF_16LE` ou `UTF_16BE`. | Sans marque ni ordre précisé, `UTF16` utilise BE. |
| JSON UTF-8 | Document unique validé par Gson strict. Les plages des clés, chaînes, nombres, booléens, valeurs nulles et ponctuations structurantes sont relues sur les octets. | 256 Kio, profondeur 32, 16 384 valeurs, 4 096 champs restitués. Clés répétées refusées. Nombres de 256 caractères au plus et échelle décimale entre −10 000 et 10 000. |
| XML UTF-8 | Analyse SAX du JDK. Un champ global et le nombre d’éléments. | 256 Kio, profondeur 32, 8 192 éléments, 128 attributs par élément, limite JAXP de 256 pour les noms. Aucun schéma validé. |
| DNS | Un message UDP ou un message `DNS_TCP` avec préfixe de longueur. La [grammaire existante](../src/openthedoor/discovery/decode/DomainNames.java) contrôle l’enveloppe. Les plages couvrent les compteurs, noms, types, TTL et données des réponses. | 16 questions, 128 enregistrements, 32 renvois par nom. Ni nom ni adresse dans les libellés de l’inspecteur. Aucun accès au résolveur. |

Le [décodeur de structures](../src/openthedoor/inspection/binary/Payloads.java) refuse les DTD et les entités externes, désactive XInclude et interdit les accès aux DTD et schémas distants selon les [contrôles de sécurité JAXP](https://docs.oracle.com/en/java/javase/21/security/java-api-xml-processing-jaxp-security-guide.html). XML mal formé, tronqué ou dépassant les plafonds SAX peut donner le même code `XML_OR_LIMIT`. Le code `JSON_OR_LIMIT` peut aussi regrouper une erreur de syntaxe et un dépassement de plafond.

## HTTP en clair

[HttpMessages](../src/openthedoor/inspection/binary/HttpMessages.java) traite un sous-ensemble des [règles de longueur HTTP/1.1](https://www.rfc-editor.org/rfc/rfc9112.html#section-6.3). Commencez à la ligne de requête ou de statut. Dans un même sens, plusieurs messages consécutifs peuvent être délimités, y compris avec une connexion persistante.

- Les lignes se terminent par CRLF. Les positions des en-têtes sont disponibles. La méthode courante, le code d’état et les longueurs sont lisibles. Les chemins, les valeurs privées d’en-tête et les noms personnalisés sont omis des libellés.
- Les corps complets de longueur indiquée sont copiés. Avec `chunked`, seuls les octets des morceaux sont assemblés. Chaque champ `HTTP_CHUNK` localise sa partie dans l’entrée. Les en-têtes finaux sont délimités séparément. Le décodage de contenu compressé reste une opération explicite.
- L’analyse s’arrête à la première ambiguïté. Deux longueurs, une longueur accompagnée de `Transfer-Encoding`, un corps annoncé sur 1xx ou 204, ou un champ mal formé sont refusés. Les corps incomplets restent vides dans le résultat et l’état indique la troncature. Les messages complets précédents subsistent.
- Une réponse dont la fin dépend de la fermeture ou de la requête correspondante reste partielle si le décodeur ne peut pas la délimiter. Le moteur ne rapproche pas les requêtes des réponses. Vérifiez manuellement les réponses à HEAD et les tunnels CONNECT. Une capture commencée en cours de corps peut être indéchiffrable. Après un changement de protocole 101, sélectionnez séparément les octets suivants.
- Limites par sélection de 256 messages et 4 096 champs. Jusqu’à 128 en-têtes, seuil de 64 Kio pour leur lecture, 8 192 octets par ligne, 1 024 pour une taille de morceau et 32 en-têtes finaux. Les extensions de morceaux, les autres codages de transfert et HTTP/2 ou HTTP/3 restent hors périmètre.

## WebSocket en clair

[WebSockets](../src/openthedoor/inspection/binary/WebSockets.java) distingue chaque trame `WS_FRAME_*` du message complet `WS_MESSAGE_TEXT` ou `WS_MESSAGE_BINARY` selon les [règles de fragmentation WebSocket](https://www.rfc-editor.org/rfc/rfc6455.html#section-5.4). Il vérifie l’opcode, FIN, les longueurs étendues, la cohérence du masquage, les continuations, les contrôles Ping, Pong, Close et l’UTF-8 du texte assemblé. Une continuation seule ou une fin manquante reste partielle.

`WEBSOCKET` adopte le masquage de la première trame. `WEBSOCKET_CLIENT` exige des trames masquées et `WEBSOCKET_SERVER` des trames sans masque. Les extensions utilisant les bits réservés, dont la compression négociée, restent hors périmètre. Le décodeur attend une première trame à la position zéro. Il ne vérifie pas la négociation HTTP.

La plage d’un message va de sa première à sa dernière trame, contrôles intercalés compris. Les champs du message listent uniquement ses morceaux de données. Le corps dérivé retire le masquage de trame et exclut les contrôles. Les plages d’origine permettent de revenir aux octets reçus.

## Compression

`AUTO` reconnaît les signatures possibles GZIP, ZLIB, LZ4 et Zstandard. `SIGNATURE_ONLY` exige un contrôle supplémentaire. La [décompression](../src/openthedoor/inspection/binary/Compression.java) est déclenchée séparément et n’est jamais récursive automatiquement.

| Format | Vérification |
| --- | --- |
| GZIP | Un seul membre. Contrôle de l’en-tête, des champs optionnels, du CRC d’en-tête si présent, du CRC32 final et de la taille selon le [format GZIP](https://www.rfc-editor.org/rfc/rfc1952.html#section-2.3.1). |
| ZLIB | Un flux, y compris la somme Adler-32 vérifiée par le JDK. Dictionnaire externe non pris en charge. |
| DEFLATE brut | Seulement sur demande explicite. Aucun en-tête fiable ni somme intégrée à ce format. |
| LZ4, Zstandard, Brotli | Pas de décompression. Brotli n’a pas de détection automatique ici. |

La sortie n’est fournie qu’en cas de succès complet. Les octets excédentaires, y compris un second membre GZIP, donnent `TRAILING_DATA`. Entrée et sortie sont bornées séparément à 1 Mio. Le ratio maximal est de 128 octets produits par octet consommé, contrôlé en cours de lecture. Un flux légitime très compressible peut aussi être refusé. L’interruption du traitement et un délai d’une seconde sont contrôlés par blocs de 8 Kio. Les profondeurs acceptées sont 0 et 1. L’appelant conserve le lien avec la sélection source. Une position dans la sortie décompressée n’a pas de correspondance directe avec un seul octet comprimé.

## Vérification

Sur copie isolée avec JDK 21, `BinaryToolsTest`, `ProtocolDetectorTest` et `DecoderTest` ont réussi ensemble. **PASS pour 35 tests**, dont 17 [tests du moteur binaire](../src/test/java/openthedoor/inspection/binary/BinaryToolsTest.java). Le premier passage a identifié une différence de libellé ASCII, corrigée avant la vérification. Le corpus comprend 4 096 entrées pseudo-aléatoires, 512 paires à aligner, des flux synthétiques HTTP et WebSocket, du DNS issu des exemples locaux, des DTD interdites, des archives tronquées et des dépassements des plafonds de taille et de ratio. Les [mesures de recherche, comparaison et décompression](BINARY_ANALYSIS.md) sont indépendantes des performances du stockage et de l’affichage.
