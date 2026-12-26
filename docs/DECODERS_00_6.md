# Décodeurs de trames 00.6

`Decoder.decode(linkType, frame, originalLength)` examine une seule trame. Il ne modifie pas le tableau et ne conserve ni les octets ni leurs extraits dans le résultat. Il n'ouvre aucune connexion et ne résout aucun nom. Les adresses, noms et ports observés restent des données potentiellement sensibles.

## Lire un résultat

| État | Portée |
| --- | --- |
| `VALID` | L'enveloppe reconnue est complète dans les limites ci-dessous. L'application peut rester inconnue. |
| `PARTIAL` | Troncature, fragment ou message réparti sur plusieurs paquets ou enregistrements. |
| `INSUFFICIENT` | Données insuffisantes pour lire l'en-tête. |
| `INVALID` | Une contrainte de structure a échoué. |
| `UNSUPPORTED` | Format, champ ou volume hors du périmètre. |

Le champ `issue` fournit un code stable sans texte provenant de la trame. Un port absent vaut −1. Les champs déjà observés aux couches inférieures peuvent subsister quand le décodage s'arrête. Les contrôles portent sur la structure. Ils ne valident ni la somme de contrôle des captures ni l'authenticité du pair ni la conformité intégrale au protocole.

## Couverture

- Les [identifiants de liaison IANA](https://www.iana.org/assignments/pcap/pcap.xhtml) traités sont Ethernet 1, NULL 0 dans les deux ordres d'octets, LOOP 108 en ordre réseau, RAW 101, IPv4 228, IPv6 229 et Linux cooked 113 ou 276. Jusqu'à quatre balises VLAN sont lues. `Decoder.vlan` renvoie les identifiants Ethernet de l'extérieur vers l'intérieur.
- ARP Ethernet/IPv4 fournit les deux adresses de protocole. IPv4 et [IPv6](https://www.rfc-editor.org/rfc/rfc8200.html) fournissent les adresses et la couche de transport reconnue. IPv6 accepte huit extensions parmi Hop-by-Hop, routage, fragmentation, AH et options de destination. Les véritables fragments restent partiels. Un fragment atomique IPv6 est lisible. Pas de jumbogrammes, de lecture ESP ou de réassemblage.
- TCP fournit les ports et les huit bits de drapeaux de l'octet 13. UDP fournit les ports. ICMP et ICMPv6 sont identifiés à partir de l'en-tête commun. Les options, données de contrôle et charges non reconnues restent opaques.
- HTTP/1.x exige un premier bloc d'en-têtes complet dans 16 Kio. Le détecteur existant repère la demande de passage à WebSocket. Seul l'hôte d'une requête est retenu après validation, sans port ni identifiant. Aucune valeur de cookie, d'autorisation, de clé WebSocket, de chemin ou de corps n'est retournée.

## Résolution de noms

Le port 53 autorise l'analyse d'un message UDP ou d'un seul message TCP complet avec préfixe de longueur. Seules les questions Internet et les réponses Internet A, AAAA ou CNAME de la section Answer produisent des lignes. Le bit QR indique la direction du message. Une question recopiée dans une réponse conserve `response=true`, une valeur vide et un TTL de −1. Le code de réponse inclut son éventuelle extension EDNS. Un TTL dont le bit de poids fort vaut un est ramené à zéro conformément à la [RFC 2181](https://www.rfc-editor.org/rfc/rfc2181.html#section-8).

Les noms suivent un sous-ensemble ASCII en minuscules, avec tiret et soulignement. La limite est de 63 octets par composant, 255 par nom décompressé, 32 renvois par nom, 16 questions, 128 enregistrements et 2 048 passages de boucle par message. Les renvois ne ciblent que des débuts de composants déjà analysés. Les références à des données opaques peuvent donc être refusées. Ces limites découlent du [format DNS](https://www.rfc-editor.org/rfc/rfc1035.html#section-4.1.4) et des [risques liés aux pointeurs](https://www.rfc-editor.org/rfc/rfc9267.html), avec des plafonds propres à l'application.

## TLS visible

Le premier enregistrement TCP est examiné dans une limite de 18 432 octets. Un Hello doit tenir dans un enregistrement clair de 16 384 octets. Le décodeur limite le travail à 128 extensions et 32 protocoles ALPN. Les autres enregistrements reconnus donnent une enveloppe opaque ou un marqueur d'alerte visible.

Le ClientHello fournit les versions proposées et le ServerHello la version sélectionnée, sans attester la fin de la négociation. `supported_versions` prime sur la version historique. Un HelloRetryRequest ne renseigne aucune version négociée. Voir la [RFC 8446](https://www.rfc-editor.org/rfc/rfc8446.html#section-4.2.1). Seuls le [SNI](https://www.rfc-editor.org/rfc/rfc6066.html#section-3) visible et une liste restreinte de noms [ALPN](https://www.rfc-editor.org/rfc/rfc7301.html) sont conservés. Les protocoles inconnus donnent `OTHER`.

Le marqueur [ECH](https://www.rfc-editor.org/rfc/rfc9849.html) ne prouve aucune acceptation et peut correspondre à GREASE. Le nom extérieur ne révèle pas le nom intérieur. Les indices `POSSIBLE_DOT` et `POSSIBLE_DOH` reposent sur le port 853 ou ALPN dot, ou sur le préfixe dns./doh. associé à HTTP visible dans ALPN sans ECH. Ils peuvent se tromper. Aucun nom recherché dans un échange [DoT](https://www.rfc-editor.org/rfc/rfc7858.html) ou [DoH](https://www.rfc-editor.org/rfc/rfc8484.html) n'est extrait. Aucun déchiffrement ni accès aux secrets.

## Vérification

`DecoderTest` couvre les dix trames Ethernet synthétiques de `ExampleFrames.ethernet()` et vérifie leurs sommes de contrôle. Il teste les préfixes tronqués, 4 096 itérations de mutations déterministes, les limites, la compression DNS, les marqueurs privés et un ClientHello produit en mémoire par JSSE sans socket. Les tests ne requièrent ni pilote ni capture personnelle.
