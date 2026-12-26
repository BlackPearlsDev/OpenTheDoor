# Adaptateurs de transport · Phase 00.5

## Mise en service et arrêt

[NettyTransport](../src/openthedoor/network/NettyTransport.java) possède un socket d’écoute, un groupe NIO par service et un groupe de canaux enfants. Un thread traite le canal UDP. Deux threads se partagent les canaux des autres transports. Le service libère également ses ressources lors d’un échec de bind. L’arrêt ferme le canal d’écoute puis les enfants, annule les tâches de fichiers restantes et termine les boucles. Le service appelant conserve la responsabilité du vidage du journal jusqu’à la dernière observation.

Le contrat [TransportEvents](../src/openthedoor/network/TransportEvents.java) distingue les ouvertures, fermetures, négociations TLS, erreurs, rejets et données. L’envoi n’est compté qu’après le succès de l’écriture locale. Cette confirmation n’atteste pas la livraison au destinataire. Une nouvelle instance n’est lancée que sur demande.

Les connexions sont plafonnées avant l’initialisation des codecs. La saturation du stockage et le manque de capacité en écriture suspendent les nouvelles lectures du flux. Une vérification toutes les 10 ms permet leur reprise. Les délais de lecture et d’écriture sont configurables. Les préfaces HTTP et TLS manifestement incompatibles sont refusées. TLS est activé uniquement pour HTTPS et WSS. Le serveur emploie le moteur JSSE avec TLS 1.2 et/ou 1.3, un délai de négociation borné et un contexte explicitement fourni.

## Contrat des observations

| Transport | Éléments observés | Limites et comportement |
| --- | --- | --- |
| TCP | TCP_FRAGMENT dans chaque direction. Instantanés binaires des lectures et des envois locaux. | Écho facultatif. Taille des lectures bornée par le minimum de 16 Kio et du plafond configuré. Une lecture peut réunir plusieurs écritures du pair ou n’en contenir qu’une partie. Aucun découpage métier. |
| UDP | UDP_DATAGRAM associé à l’adresse et au port d’un correspondant temporaire. | Tampon de réception de 65 535 octets. Vérification du plafond après réception pour éviter une troncature silencieuse. Les dépassements et les refus d’admission sont signalés. L’expiration est réévaluée chaque seconde. Le canal reste en lecture pendant une saturation pour que les refus visibles soient comptés. Les pertes antérieures à la lecture par Netty restent inconnues. |
| HTTP et HTTPS | HTTP_REQUEST et HTTP_RESPONSE contiennent le corps après décodage HTTP. Méthode, statut, alias de route, nombre de paramètres, noms autorisés de paramètres ou d’en-têtes et types connus. | Les champs privés sont masqués. Les valeurs de paramètres et les données d’authentification des en-têtes sont omises. Les corps peuvent rester sensibles si la conservation est activée. Aucune reconstruction des octets HTTP d’origine ni des enregistrements TLS. |
| WS et WSS | Négociation HTTP puis WS_FRAME avec type, taille et drapeau final. WS_BINARY et WS_TEXT contiennent le message réassemblé. Les contrôles WS_PING, WS_PONG et WS_CLOSE sont séparés. | Version 13, masque client obligatoire, aucune extension de compression. Validation UTF-8 et réponse aux pings. Jusqu’à 1 024 fragments par message sous le plafond de taille. Le contenu d’un message complet n’est stocké qu’au niveau message. Les limites de fragments restent consultables. Un assemblage interrompu est signalé, sans prétendre restituer un message complet. |

Le [budget d’assemblage](../src/openthedoor/network/AssemblyBudget.java) partage un plafond de 64 Mio entre les services pour les corps HTTP en cours d’agrégation, les trames WS entrantes et les réponses HTTP et WS en cours d’écriture. Le traitement signale OVERLOAD en cas de dépassement. Ce plafond ne représente pas la consommation totale de la JVM. Le journal de chaque service, les allocations temporaires, TLS et les buffers du système ont leurs propres coûts.

## Routes HTTP

[HttpTransport](../src/openthedoor/network/HttpTransport.java) accepte GET, POST, PUT, PATCH, DELETE, HEAD et OPTIONS en HTTP/1.1. La méthode et le chemin décodé déterminent le mock configuré. HEAD peut reprendre un GET, sans écrire son corps. La recherche éventuelle d’un fichier suit les routes explicites. Le statut de repli est 404 par défaut. Les paramètres de requête ne sélectionnent pas de fichier. La limite des en-têtes est de 8 Kio, la ligne initiale de 4 Kio et la profondeur de pipeline de 16 requêtes. Le traitement sérialise les requêtes d’une même connexion lorsqu’une lecture de fichier est en attente. Deux tâches au maximum lisent les fichiers par listener avec une file de 16 tâches supplémentaires. HTTP/2 est hors périmètre.

[MockFiles](../src/openthedoor/net/http/MockFiles.java) est partagé avec le serveur historique. Seuls les fichiers ordinaires d’un répertoire dédié, local et maîtrisé doivent être servis. Les chemins réseau UNC, les liens symboliques, les points de jonction signalés par le système, les traversées, les séparateurs encodés, les doubles encodages, les flux alternatifs, les noms de périphériques Windows et les principales extensions privées sont refusés. Ces contrôles ne protègent pas contre un auteur local hostile disposant simultanément des droits de modification du dossier, de ses liens physiques ou de ses parents. Le dossier doit exclusivement contenir des réponses publiques de test. L’accès aux fichiers est plafonné au minimum de 10 Mio et du réglage par listener.

## Validation

Les tests [NettyTransportTest](../src/test/java/openthedoor/network/NettyTransportTest.java) utilisent des clients indépendants de Netty. La copie isolée emploie le JDK Temurin 21, Netty 4.1.142.Final, des ports alloués par le système sur 127.0.0.1 et un PKCS#12 de test unique en dossier temporaire. Le contrôle ciblé a réussi 16 exécutions sur 16, sans aucun test ignoré. Les six contrôles historiques [ListenersTest](../src/test/java/openthedoor/net/ListenersTest.java) couvrent notamment le proxy, les mocks et la compatibilité des journaux.

- **PASS** pour l’écoute simultanée TCP et UDP sur le même port, le conflit d’un deuxième service TCP, la fermeture indépendante, la réutilisation, la pression, la limite de connexions et le délai d’inactivité.
- **PASS** pour la fidélité des 60 000 octets TCP reconstitués par le client de test et d’un datagramme de 60 000 octets, le refus d’un datagramme trop grand et l’expiration du correspondant.
- **PASS** pour les sept méthodes sur une connexion persistante, les corps binaires, les métadonnées filtrées, les chemins dangereux, les extensions privées et l’ordre des réponses à deux requêtes successives en pipeline et le statut 413 pour un dépassement de corps.
- **PASS** pour WS et WSS avec un client indépendant sur sockets Java. Handshake, fragmentation binaire et UTF-8, ping intercalé, pong et close. Le client WebSocket du JDK 21 a également échangé un message binaire de 100 000 octets en WS. Les limites et les erreurs d’upgrade sont exercées séparément.
- **NOT TESTED** pour les pertes UDP avant réception, les liens sur toutes les variantes de systèmes de fichiers et la saturation globale des 64 Mio par des clients réels.

Voir aussi les [mesures de charge](NETWORK_BENCHMARKS.md), les [essais TLS](TLS_CONFIGURATION.md) et le [cycle de vie](NETWORK_ENGINE.md).
