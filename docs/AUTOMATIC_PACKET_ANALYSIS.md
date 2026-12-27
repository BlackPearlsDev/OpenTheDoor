# Lecture automatique des messages · 00.9.5

[Utilisation](SIMPLE_WORKSPACE.md) · [Formats et cas limites](PROTOCOL_ENGINE.md) · [Intégrité](STREAM_INTEGRITY.md) · [Inspecteur](PACKET_INSPECTOR.md)

## Isolation des preuves

Le collecteur conserve les données autorisées avant toute interprétation. La vue simple relit les événements déjà validés par SQLite sur un travailleur indépendant. Elle regroupe les demandes en attente et écarte les résultats d’une source remplacée. Les compteurs de perte du collecteur restent indépendants. Une erreur de lecture laisse les preuves intactes. La vue ne crée aucun paquet, n’exécute aucun fichier et n’envoie aucune donnée à un serveur.

`AutoWindow` ouvre un instantané en lecture pour le couple projet et source. La page conserve au plus 512 événements, 2 Mio au total et 1 Mio par élément. Le contexte TCP consulte en plus chaque côté de la page dans la limite de 4 096 événements et 4 Mio par côté. Le fichier externe reste soumis à la vérification de l’inspecteur. Un bloc contigu présenté au décodeur est borné à 1 Mio. Les budgets atteints sont signalés. **Avant** remonte par numéro d’événement strictement inférieur. Une ligne appartient à la page qui a reçu le dernier élément nécessaire. Sa référence reste le premier octet source. Une suite de plus de 512 résultats peut dépasser la vue. L’inspecteur conserve l’accès aux trames.

`AutoOrigins` suit les octets effectivement retenus dans chaque sens, sans compter deux fois une retransmission. Les rejets d’une autre application ne constituent aucune preuve d’un trou TCP. Une perte réelle ou des séquences contradictoires restent visibles. **Diagnostic** distingue trames reçues et enregistrées, nombre de flux, limites de contexte, interprétation des lignes de la page et résultat des filtres. Un aperçu raccourci est une limite d’affichage.

`AutoMessages` utilise les identifiants de flux, les points d’observation et les directions existants. `Frames` délimite les données disponibles. `TcpAssembler` traite les séquences, retransmissions, chevauchements et trous dans les deux sens. Aucun assemblage ne traverse une zone absente. Des octets contradictoires bloquent l’interprétation du sens concerné. Sur une écoute locale, une lecture TCP reste un morceau de flux. Une perte signalée interdit de concaténer aveuglément les lectures. Un datagramme conserve sa limite.

## Connexion interrompue avant les données

Pour une capture avec octets, un SYN éventuellement répété avec la même séquence, suivi uniquement d’un RST avec ACK attendu en sens inverse, donne une ligne TCP de diagnostic. Le flux doit être disponible depuis son premier événement, sans données, anomalie ni troncature. Le diagnostic reste lié aux trames de début et de fin. Il indique zéro octet applicatif, sans déduire quel système a répondu. L’écoute locale au niveau des messages ne fournit pas ces drapeaux TCP.

## Limites de blocs proposées

En complément des documents validés indépendamment, les sondes existantes de longueur (16 ou 32 bits dans les deux ordres, ou entier variable) peuvent découper un flux TCP binaire. Les deux sens doivent présenter séparément le même découpage unique, 4 à 128 corps par sens de deux octets au moins, sans octet résiduel, coupure, conflit ni limite de contexte signalée. Chaque sens doit tenir dans 1 Mio. Les tailles incluent le préfixe. L’interprétation du corps conserve la mention de limites à confirmer. Un binaire reste inconnu même si sa taille est cohérente. Aucun nom de champ ou de type applicatif n’est ajouté. [Mesures sur les sessions réelles](REAL_WORLD_CAPTURE_INVESTIGATION.md).

## Décodage

`AutoDecode` et `AutoView` réutilisent les détecteurs existants, les outils binaires, le lecteur HTTP, la vérification des structures et les limites de décompression. Les preuves restent liées à un événement et au flux source. Les positions dans une vue décompressée, démasquée ou mise en forme décrivent la représentation dérivée. Elles ne remplacent pas les positions dans une trame originale.

| Famille | Condition de lecture |
| --- | --- |
| ASCII, UTF-8 et UTF-16 | Texte valide. Sans marque d’ordre des octets ni indice explicite, une alternance régulière peut suggérer UTF-16. Un texte lisible sans frontière reste un fragment |
| JSON et XML | Structure validée. Conteneurs JSON successifs et séries JSON ou XML délimitées par des octets nuls sous conditions. Une simple accolade ne suffit pas |
| HTTP et WebSocket | Lecture des enveloppes HTTP reconnues et corps disponibles. WebSocket accessible après indices d’évolution HTTP suffisants ou transport géré. Les fragments incomplets restent signalés |
| DNS | Validation contextuelle des questions ou réponses, y compris les longueurs DNS sur TCP |
| GZIP, ZLIB et DEFLATE | Décompression bornée en mémoire. DEFLATE brut exige un indice explicite. Deux couches au maximum, budget de 1 Mio et rapport maximal 128 pour 1 |
| Profil du laboratoire | Révision associée à la source ou au projet, décision `VALIDATED_ON_CORPUS` et résultats intégralement consommés sans erreur. Priorité au flux, puis session, écoute et projet. Une hypothèse de longueur seule ne suffit pas |
| Structures supplémentaires | [Conditions et limites des décodeurs](SUPPORTED_DECODERS.md) pour les préfixes de longueur, HTTP/2, LZ4, Zstandard, Brotli, MessagePack, CBOR, BSON, AMF0, AMF3 et Protobuf. Les candidats et les champs sans schéma sont signalés |
| Binaire ou chiffré | Explication par défaut, HEX et ASCII bornés sur demande pour l’inconnu. Les données reconnues comme chiffrées restent opaques. Aucune tentative de déchiffrement |

La lecture conserve jusqu’à 512 lignes. Le détail est limité à environ 16 384 caractères ou 2 048 octets en hexadécimal. Les profils sont bornés à 16 définitions et 32 essais, avec une échéance coopérative de 50 ms par décodage. Une analyse sur une source active peut évoluer avec des arrivées tardives. Les résultats automatiques n’écrivent ni profil, ni décision de validation, ni annotation dans le projet. Un format inconnu peut nécessiter un travail manuel dans le laboratoire. La coloration laisse place au texte sélectionnable au-delà de 12 288 caractères ou de 384 segments colorés.

## Contexte et limites

L’[identité locale et le correspondant](APPLICATION_IDENTITY.md) restent indépendants. Une association TCP contradictoire empêche d’afficher un propriétaire unique. La vue recherche un début TLS ou HTTP/2 validé sur des octets contigus. Un identifiant QUIC du sens opposé peut étayer la reconnaissance d’un en-tête court. Les ports ne constituent aucune preuve. Le contenu TLS, HTTPS, WSS ou QUIC protégé reste inaccessible à partir de la seule capture. HTTP/3 ne se déduit pas de QUIC.

L’export distingue transport, lecture possible, fragment, troncature, conflit, absence d’octets, compression non ouverte et protection. Les 226 lignes UNKNOWN du relevé dev.9.3 se répartissaient entre 224 binaires et 2 tronquées. Les seules statistiques ne conservent ni les suites TCP ni les octets nécessaires à une nouvelle classification. La fenêtre de 256 lignes peut aussi manquer le début des échanges. Utilisez le corpus généré des [décodeurs](SUPPORTED_DECODERS.md) pour comparer les versions.

## Journal volontaire d’un client de test

Dans **Détails**, choisissez **Comparer au journal du client de test**. Le fichier local UTF-8 `.jsonl` doit comporter un objet par ligne, par exemple `{"seq":12,"format":"JSON","content":"{}"}`. Le numéro désigne le premier événement du message. Le format technique et le texte affiché, espaces et masquage compris, doivent correspondre exactement. Une seule entrée par couple recherché est permise. Les champs supplémentaires, doublons, liens, lignes trop longues et fichiers dépassant 1 Mio ou 4 096 entrées sont refusés. Le résultat ne valide pas le sens des champs. Il ne modifie aucune preuve et ne permet aucune lecture d’un contenu chiffré.
