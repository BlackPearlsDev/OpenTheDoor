# Transports et formats · 3.0.0-dev.6

Pour la découverte passive ou hors ligne, voir les [liaisons et protocoles](DECODERS_00_6.md), les [conteneurs PCAP et PCAPNG](PCAP_COMPATIBILITY.md) et les [limites de Npcap](NPCAP_INTEGRATION.md).

## Écoutes

Un transport est connu par l’écoute qui reçoit les données. Un format trouvé dans le contenu reste une hypothèse. La colonne « reconnu » précise la source de l’information. La persistance des corps exige un accord pour la session. Sans accord, le logiciel garde des métadonnées et des compteurs. Les mesures portent sur des échanges synthétiques autorisés en boucle locale.

| Transport ou format | Reconnu | Écoute | Client intégré | Décodage disponible | Persistance | Limite principale | Maturité et validation |
| --- | --- | --- | --- | --- | --- | --- | --- |
| TCP | Canal établi | Oui | Oui | Fragments, écho optionnel | Lectures et écritures | Frontières métier inconnues | Laboratoire, PASS sur 16 clients simultanés et relecture binaire |
| UDP | Datagramme | Oui | Oui | Unité du datagramme et pair | Datagrammes des deux sens | Pertes avant réception inconnues | Laboratoire, PASS sur 4 pairs et 60 000 octets en un datagramme |
| HTTP/1.1 | Codec et indice d’en-tête | Oui | Oui | Méthode, route locale, noms de champs autorisés, corps, statut | Corps décodés et métadonnées filtrées | Aucun flux brut HTTP reconstitué | Laboratoire, PASS sur 7 méthodes, keep-alive, pipeline, 404, 413 et données binaires |
| TLS 1.2 et 1.3 | Négociation ou indice Hello | Dans HTTPS et WSS | Dans HTTPS et WSS | Version et suite négociées | Détails du pair à sa fermeture | Aucun déchiffrement de trafic tiers | Laboratoire, PASS avec JSSE et OpenSSL, refus de certificats invalides |
| HTTPS | TLS puis HTTP | Oui | Oui | HTTP/1.1 après terminaison locale | Comme HTTP avec détails TLS | HTTP/2 absent | Laboratoire, PASS sur RSA et EC, 8 clients simultanés |
| WS | Passage HTTP et trames | Oui | Oui | Texte, binaire, fragments, ping, pong, close | Frontières de trames, messages, contrôles | Version 13, sans compression | Laboratoire, PASS dont fragmentation et message de 100 000 octets |
| WSS | TLS puis WS | Oui | Oui | Même traitement après TLS local | Comme WS avec détails TLS | Même limite et confiance locale nécessaire | Laboratoire, PASS distinct en TLS, fragmentation et 8 clients |
| JSON | Structure | Via les six transports | Texte et validation | Objet ou tableau, formatage | Indice et contenu autorisé | Valeur scalaire non classée comme document | Partiel, PASS sur fixtures valides et invalides |
| XML, XMLSocket | Structure et éventuel NUL | Transport sous-jacent | Texte ou octets | XML formaté, indice de terminaison | Idem | DTD et ressources externes interdites | Partiel, PASS sur documents, troncatures et refus de DTD |
| MQTT | CONNECT borné | Non dédié | Octets seulement | Enveloppe partielle | Indice | Aucun broker | Expérimental, PASS sur fixtures |
| AMF | Enveloppe 0 ou 3 | Non dédié | Octets seulement | Tailles et marqueurs sélectionnés | Indice | Aucun graphe d’objets | Expérimental, PASS sur fixtures |
| GZIP et ZLIB | Structure et contrôle de fin | Non dédié | Octets seulement | Inflation limitée pour vérification | Indice et original autorisé | Expansion limitée à 32 Kio, pas d’analyse imbriquée | Partiel, PASS sur sommes, troncatures et expansion excessive |
| Texte, texte terminé, longueur | UTF-8 ou préfixe cohérent | Transport sous-jacent | Texte, HEX, fichier | UTF-8, ASCII, HEX | Idem | Un préfixe ne définit pas un protocole | Heuristique, PASS sur cas ambigus |
| Binaire inconnu, vide | Repli explicite | Transport sous-jacent | HEX, fichier | HEX paginé | Idem | Aucune sémantique présumée | PASS sur bruit et données insuffisantes |
| Proxy TCP historique | Configuration explicite | Via profil classique | Non dédié | Transmission bidirectionnelle | Journal historique selon choix | Pas de terminaison TLS | Maintenu, PASS sur serveur de laboratoire |
| HTTP/2, HTTP/3, QUIC, PCAP | Aucun moteur dédié dans cette version | Non | Non | Non | Non | Hors périmètre | NOT TESTED |

Le serveur HTTP et son client traitent GET, POST, PUT, PATCH, DELETE, HEAD et OPTIONS. Le détecteur peut suggérer une ligne HTTP/1.0, mais le serveur géré exige HTTP/1.1. Le client intégré émet du texte, des objets ou tableaux JSON, des valeurs HEX ou un fichier choisi. Il ne fonctionne pas comme client métier d’un jeu.

Les [règles de détection](PROTOCOL_ENGINE.md) limitent la classification à 16 Kio par événement. Le formatage sur demande accepte jusqu’à 64 Kio. Les [essais de transports](TRANSPORT_ADAPTERS.md), les [mesures](NETWORK_BENCHMARKS.md) et la [validation TLS](TLS_CONFIGURATION.md) précisent les clients et les limites. Aucun résultat n’établit une interopérabilité universelle.
