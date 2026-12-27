# Lecture automatique des messages · 00.9.3

[Utilisation](SIMPLE_WORKSPACE.md) · [Formats et cas limites](PROTOCOL_ENGINE.md) · [Intégrité](STREAM_INTEGRITY.md) · [Inspecteur](PACKET_INSPECTOR.md)

## Isolation des preuves

Le collecteur conserve les données autorisées avant toute interprétation. La vue simple relit les événements déjà validés par SQLite sur un travailleur indépendant. Elle regroupe les demandes en attente et écarte les résultats d’une source remplacée. Les compteurs de perte du collecteur restent indépendants. Une erreur de lecture laisse les preuves intactes. La vue ne crée aucun paquet, n’exécute aucun fichier et n’envoie aucune donnée à un serveur.

`AutoWindow` ouvre un instantané en lecture pour le couple projet et source. Il lit au plus 512 événements récents, 2 Mio au total et 1 Mio par élément. Les sources externes passent par le lecteur vérifié de l’inspecteur. Les données manquantes ou les tailles dépassées sont signalées. Dans une fenêtre glissante, un début de message peut être sorti du champ. L’inspecteur reste nécessaire pour remonter plus loin.

`AutoMessages` utilise les identifiants de flux, les points d’observation et les directions existants. `Frames` délimite les données disponibles. `TcpAssembler` traite les séquences, retransmissions, chevauchements et trous dans les deux sens. Aucun assemblage ne traverse une zone absente. Des octets contradictoires bloquent l’interprétation du sens concerné. Sur une écoute locale, une lecture TCP reste un morceau de flux. Une perte signalée interdit de concaténer aveuglément les lectures. Un datagramme conserve sa limite.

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
| Binaire ou chiffré | HEX et ASCII bornés pour l’inconnu. Les données reconnues comme chiffrées restent opaques. Aucune tentative de déchiffrement |

La lecture conserve jusqu’à 512 lignes. Le détail est limité à environ 16 384 caractères ou 2 048 octets en hexadécimal. Les profils sont bornés à 16 définitions et 32 essais, avec une échéance coopérative de 50 ms par décodage. Une analyse sur une source active peut évoluer avec des arrivées tardives. Les résultats automatiques n’écrivent ni profil, ni décision de validation, ni annotation dans le projet. Un format inconnu peut nécessiter un travail manuel dans le laboratoire.
