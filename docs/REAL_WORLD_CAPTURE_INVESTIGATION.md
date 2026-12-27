# Deux observations réelles sous Nox · 00.9.5

Le propriétaire a signalé deux essais de dev.9.4. Nous avons relu les deux observations désignées, sélectionnées par package et nombre de trames, avec la base fermée, en lecture seule et sans migration. Les résultats décrivent les données disponibles le 27 décembre 2026. Aucune nouvelle session de jeu, aucun compte ni aucun changement de configuration n’ont été nécessaires. Aucun contenu privé n’est reproduit ici.

**L’identité manque déjà dans les trames transmises et conservées.** La lecture indépendante retrouve les 260 extensions PCAPdroid intactes. Chacune contient un UID de −1. Ni le libellé générique du fournisseur, ni le nom du package demandé, ni le serveur distant ne prouvent le propriétaire. L’exclusivité réelle du VPN reste à contrôler.

## Chaîne de collecte

| Mesure | Avatar Fight Reborn | Transit King Tycoon |
| --- | ---: | ---: |
| Package demandé par OpenTheDoor | `com.gamejoy.arenahd` | `fi.bongames.transitking` |
| Durée enregistrée, en secondes | 66,335 | 73,262 |
| Trames livrées par le lecteur PCAP | 32 | 611 |
| Rejetées avant mise en file | 6 | 377 |
| Acceptées | 26 | 234 |
| Enregistrées | 26 | 234 |
| Octets des trames, extensions comprises | 4 428 | 277 728 |
| Extensions valides avec UID −1 | 26 | 234 |
| UID identiques à ceux du projet | 26 | 234 |
| Saturations, écritures incomplètes, troncatures déclarées | 0 | 0 |
| Flux observés, puis flux TCP avec contenu | 2 puis 1 | 5 puis 3 |
| Trames sans données applicatives | 15 | 125 |
| Trames avec données TCP | 11 | 109 |
| Octets utiles TCP | 2 086 | 256 970 |
| Trous et recouvrements de données dans les séquences conservées | 0 | 0 |
| Lignes en dev.9.4 | 2 | 8 |
| Blocs de données produits par dev.9.5 | 2 | 62 |
| Échecs d’ouverture TCP, zéro octet utile | 1 | 2 |
| Lignes produites par dev.9.5 avant filtres | 3 | 64 |
| Lignes attribuables individuellement au jeu | 0 | 0 |
| Pertes chez le fournisseur ou avant le lecteur | Inconnues | Inconnues |

1. **Application et VPN.** Les deux jeux sont installés avec une version disponible sur l’instance active. Les UID contrôlés par ADB et les informations de lancement Android concordent. Les noms installés sont référencés par ressource. La réponse ciblée ne fournit pas de libellé littéral pour ces jeux. La version installée aujourd’hui ne prouve pas l’état de l’appareil au moment de la capture. Aucun relevé historique des applications autorisées par le VPN, de son démarrage exact ou des événements avant son activation.
2. **PCAPdroid et ADB.** `AndroidLive` demande un seul package, le VPN local sans root, une redirection temporaire, l’export TCP classique, les extensions et aucun déchiffrement. Le flux réellement reçu est du PCAP Ethernet avec une limite de 32 768 octets et des extensions vérifiées. Ces observations sont cohérentes avec le VPN de PCAPdroid. Les options non inscrites dans le fichier, dont le filtre effectivement appliqué, ne sont pas prouvées. Le [tableau des paramètres et l’expérience sur le code 2.0.5](PCAPDROID_METADATA.md) distinguent journal interne et export. Aucune preuve que `full_payload=false` a supprimé les données recherchées. Les durées et volumes observés sont très inférieurs aux limites de 10 minutes et 64 Mio. Aucun arrêt sur limite enregistré. Le moment de l’arrêt par rapport à la connexion reste inconnu.
3. **Lecture et périmètre.** `AndroidPcap` et `PcapReader` remettent les enregistrements PCAP complets à `CaptureJob`. Les deux états historiques sont `PARTIAL` avec l’indicateur `ANDROID_OUT_OF_SCOPE`. En dev.9.4 les seuls rejets possibles sur cette voie sont un dépassement de volume, un autre UID reconnu ou une saturation. Aucun dépassement ni saturation ici. Par élimination, les 6 et 377 rejets correspondent à un UID différent de celui de la cible contrôlée. La version précédente conservait un indicateur unique, sans le détail par trame. Impossible d’identifier ces applications, d’examiner leur contenu ou d’affirmer que le fournisseur avait raison sur leur UID.
4. **Attribution et stockage.** `Pcapdroid` vérifie les en-têtes, la longueur IP, l’alignement, le marqueur, le champ de nom et le CRC32. `AndroidResolver` demande une identité corroborée sur l’instance. Les 260 enregistrements complets ont un nom non vide mais générique et l’UID inconnu dès l’extension. `CaptureBatch` a conservé exactement ces UID. Aucun nom de jeu établi n’a été perdu dans la base. `PcapdroidMappings` concerne le PCAPNG fourni en import et n’intervient pas dans ces sessions classiques.
5. **Reconstruction et écran.** `AutoWindow` charge la page et du contexte TCP dans les deux sens. `AutoMessages` et `AutoOrigins` conservent les provenances des octets contigus. `AutoDecode` interprète les blocs accessibles. `SimpleWorkspace` et `SimpleMessages` affichent les lignes selon les filtres choisis. Le diagnostic sépare les totaux de session et les compteurs de la page. Les filtres historiques de l’écran ne sont pas reconstitués. Aucune des deux séances n’atteint 512 événements ou 2 Mio. Aucun dépassement du contexte, conflit, retransmission utile ou ligne différée lors de la relecture.

## Avatar Fight Reborn

### La tentative attendue est visible et s’interrompt avant HTTP

Le propriétaire a autorisé l’examen de son projet de référence `AvatarFightServer`. Dans `src/afserver/net/NettyServerInitializer.java`, Netty agrège les requêtes HTTP jusqu’à 1 Mio. `HttpRequestHandler.java` enregistre `POST /login`, lit les paramètres de formulaire et appelle le contrôleur du jeu. Les réponses ordinaires sont en HTTP/1.1 avec une longueur explicite et du JSON UTF-8. `/heart` est une route séparée. Le guide du serveur indique le port de jeu 8080. Ces faits servent uniquement à la comparaison, sans branche spécifique dans le produit.

L’analyse hors ligne de `custom_client/AvatarFightReborn.apk` par le moteur générique retrouve le package, le nom lisible **Avatar Fight Reborn**, le code de version et deux indices HTTP sur 8080. L’analyse indique une couverture limitée. La version installée dans Nox a un autre code de version. On ne peut donc pas lui attribuer automatiquement le nom du fichier analysé. Une comparaison indépendante en mémoire retrouve dans l’APK une URL HTTP avec l’adresse privée et le port exacts du flux observé. Cette adresse appartient au PC au moment du contrôle. L’indice est fort pour la destination attendue. Il ne prouve pas l’identité de l’application qui a émis la trame.

| Temps depuis la première demande | Observation sur le flux vers 8080 | Contenu applicatif |
| --- | --- | --- |
| 0 ms | SYN sortant | 0 octet |
| 994 ms | Nouvelle tentative SYN, même numéro de séquence | 0 octet |
| 2 001 ms | RST + ACK en retour, accusé correspondant au SYN initial | 0 octet |

**La connexion TCP observée a été réinitialisée avant l’envoi de la requête HTTP.** Les trois trames sont conservées. Les versions antérieures omettaient les conversations sans contenu dans la vue simple. La nouvelle ligne TCP d’échec indique la destination et la cause observable. Elle ne compte pas comme un message de jeu. Aucun processus n’écoutait sur TCP 8080 sur ce PC lors de la vérification ultérieure. Cette constatation est compatible avec un serveur arrêté ou indisponible. Elle ne prouve ni son état au moment de la capture ni l’auteur de la réinitialisation. Un intermédiaire ou le fournisseur VPN peut également signaler un refus.

L’autre conversation explique les deux lignes TLS. Ses six segments utiles émis totalisent 1 663 octets et les cinq reçus 423. Une indication visible du client TLS contient `api-new.bignox.com`. Il s’agit d’un autre flux sur 443. La présence de ce nom dans le flux conservé exclut son invention par l’affichage. Ni l’attribution à Nox ou à l’un des jeux, ni une délégation système, ni l’application effective de la liste VPN ne peuvent être établies par ce nom. Aucune conclusion sur le contenu des rejets.

### Journaux du serveur et comparaison restante

Les cinq fichiers `debug-*.log` historiques contiennent 498 marques de requêtes `POST /login` et 5 321 de `POST /heart`. Les journaux parallèles ne sont pas cumulés. Aucune donnée de compte ni aucun corps de message n’est extrait. Les fichiers les plus récents s’arrêtent le 11 octobre 2026. La capture du 27 décembre 2026 à 22 h 28 n’a donc pas de journal contemporain disponible dans ce dossier. Le nombre de requêtes reçues par le serveur pendant cet essai est **inconnu**.

Le propriétaire a confirmé qu’aucune session de laboratoire n’est disponible. Aucun serveur lancé, aucun fichier de configuration personnelle ou de base de comptes utilisé. Lors d’un essai consenti, contrôler au préalable la version du client, l’adresse, le port et l’état du serveur de test. Comparer les traces HTTP des deux côtés avec un compte dédié et des journaux expurgés. Tenir compte du décalage d’horloge, environ 52 secondes lors du contrôle de Nox. Un journal de test fourni volontairement peut être comparé localement depuis **Détails** selon le [contrat des journaux](APPLICATION_IDENTITY.md). Ne jamais y fournir de secrets.

## Transit King Tycoon

La version précédente propageait l’état partiel de la capture à tous les flux TCP, même si les rejets visaient d’autres UID. Ce marquage pouvait afficher des octets manquants sans trou de séquence. La seconde confusion venait de la limite de l’aperçu hexadécimal à 2 048 octets. La relecture distingue ces limites des données réellement manquantes. Les longueurs IP et TCP utiles tiennent dans chaque trame. Cette vérification ne démontre rien sur des conversations entièrement absentes.

Deux lignes HTTP décrivent le passage à WebSocket. Deux trames de fermeture WebSocket complètes ont été constatées, sans échange de jeu identifié par ces seules fermetures. Deux blocs TLS restent protégés. Sur la troisième conversation, 2 962 octets à l’aller et 246 513 au retour étaient présentés comme deux blocs binaires. Une sonde de longueur déjà disponible, entier non signé de 32 bits en ordre réseau hors préfixe, explique exactement 35 blocs et 21 blocs respectivement. Les deux sens concordent sans résidu. La nouvelle lecture conserve les préfixes dans la taille source.

**Les 56 limites proposées restent hypothétiques.** Un corps est un document JSON syntaxiquement valide consultable dans la vue simple. Les 55 autres restent binaires, dont un aperçu limité. Aucun champ inventé, aucune identité déduite de ce contenu. Les 62 blocs ne correspondent donc pas à 62 messages de jeu décodés. Les deux autres flux montrent chacun un SYN suivi du RST avec l’accusé attendu, sans donnée applicative. La vue présente ces deux diagnostics séparément, soit 64 lignes au total. Cette vérification utilise les mêmes conditions génériques pour chaque jeu.

## Reproduire les contrôles

Dans le dépôt, `scripts/validation/AuditTrailers.py` utilise Python 3.12 et les structures binaires officielles, indépendamment du lecteur Java. Il vérifie l’égalité des longueurs, le CRC, les UID, les séquences des deux sens et les octets utiles pour ces sessions Ethernet TCP courtes. L’outil n’émet que des agrégats. `scripts/validation/ReadOnly95.java` utilise le moteur de la distribution avec un répertoire temporaire neuf et une source fermée. Il refuse un projet avec des profils associés. Il relit la page et son contexte. Les deux observations tiennent chacune dans une page. Ces outils ne réouvrent aucun appareil.

La [recette Android](ANDROID_CAPTURE_VALIDATION.md) décrit le contrôle de terrain à deux applications nécessaire pour départager fournisseur et filtre. Aucune migration d’émulateur n’est justifiée. Une seule instance active était disponible et le relevé ciblé de l’UID a fonctionné sur Android 7.1.2. L’efficacité sur des connexions de jeu réelles demeure à mesurer.
