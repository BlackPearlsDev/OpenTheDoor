# Moteur de capture · 3.0.0-dev.6

## Audit et frontières

| Mode | Entrée | Composants et unité persistée |
| --- | --- | --- |
| Écoute et proxy local | Un service démarré par le propriétaire reçoit des échanges | NetworkService gère les écoutes, pairs et clients. Les adaptateurs Netty, SessionLogger, NetworkData et Sessions conservent les événements locaux et leurs détails. Une lecture TCP peut réunir plusieurs écritures. |
| Observation passive | Une interface Npcap, une règle ciblée et un consentement explicite | CaptureService démarre un CaptureJob. Le fournisseur envoie au consommateur Wire une copie de la trame observée et les compteurs fournis. |
| Direct Android | Flux PCAP sur liaison ADB locale contrôlée | AndroidLive et AndroidPcap alimentent CaptureJob. Le décodage incrémental réutilise Wire, la file bornée du direct et les transactions de CaptureBatch. [Périmètre](ANDROID_LIVE_CAPTURE.md). |
| Import | PCAP ou PCAPNG local, ou exemple en mémoire | PcapReader alimente le même consommateur sur le fil de lecture. Le disque règle la cadence sans rejets pour pression de file. L’exemple ne charge aucun pilote. |

Le gestionnaire d’écoutes, les pairs, le bus d’événements et l’explorateur de sessions restent dans le [moteur 00.5](NETWORK_ENGINE.md). Les réutiliser pour compter des trames aurait confondu des unités différentes. Les quatre parcours partagent ProjectStore, SQLite WAL, l’admission équitable aux écritures ProjectWrite, les dossiers d’investigation et les exports locaux. Le décodeur de trames réutilise la reconnaissance HTTP et WebSocket. La chaîne passive ne crée aucun serveur. Le [bureau](DISCOVERY_UI.md) et la [CLI](CLI_REFERENCE.md) pilotent le même service.

## Collecte, horloges et capacité

Un projet ouvert dispose d’une acquisition et d’une analyse hors ligne simultanées par service. Un changement de projet passe par la fin des travaux. La sélection seule n’active rien. Le direct utilise une carte et un filtre numérique validé avant ouverture, puis compilé sur le type de liaison réel. Les pilotes peuvent refuser l’accès. Voir [choix et capacités](NPCAP_INTEGRATION.md).

Le réglage direct initial limite à 60 secondes, 256 Mio de trames transmises au service, 65 535 octets par paquet et des segments de 32 Mio. Le plafond de durée est 24 heures. Les plafonds de capture et le quota de projet sont distincts. La rotation incrémente un numéro de segment avant le paquet qui dépasserait la cible, sans découper de trame ni effacer les anciennes. Le filtre de segment permet de relire une portion. Il s’agit de rotation logique dans la même base. Un paquet isolé peut excéder la taille du segment. Le quota du projet mesure les pages utilisées, hors fichiers de travail et sauvegardes.

Le producteur direct utilise une file de 4 096 éléments et au plus 8 Mio de données en attente. Un refus incrémente la pression et les rejets. Il ne suspend pas le correspondant. Un travailleur décode puis écrit par lots bornés à 2 048 trames, avec seuils de 4 Mio, 4 096 opérations ou environ 250 ms en direct. Des métadonnées additionnelles peuvent faire franchir un seuil avant vidage. Les lots, objets Java, tampons natifs et pages SQLite occupent aussi de la mémoire. L’arrêt interrompt la lecture, conserve le dernier relevé disponible et attend les écritures. Les cumuls persistés et les paquets d’un lot sont validés ensemble. Les horloges brutes sont conservées séparément des millisecondes d’affichage.

## Comptabilité

| Indicateur | Interprétation |
| --- | --- |
| Observés, perdus fournisseur | Relevés fournis par Npcap, potentiellement d’une autre portée que la file applicative. Nuls en base si absents. Pour un fichier, consulter les statistiques d’interface PCAPNG disponibles. Elles ne sont pas additionnées entre interfaces. |
| Transmis | Trames remises par le fournisseur après filtrage ou validées par le lecteur. Un dernier enregistrement illisible ne compte pas comme un paquet complet. |
| Acceptés | Admis dans la file ou remis au traitement hors ligne. |
| Rejetés | Refus avant admission, dont saturation ou dépassement du plafond de volume. |
| Enregistrés | Transactions terminées. Le volume additionne les longueurs capturées, en-têtes compris. |
| Tronqués | Sous-ensemble enregistré dont la longueur originale excède la longueur disponible. Une troncature du fichier entier est signalée séparément. |
| Incomplets | Acceptés dont l’écriture a échoué. Les compteurs de file peuvent fluctuer pendant les lectures concurrentes. |

Après arrêt contrôlé, transmis = acceptés + rejetés et acceptés = enregistrés + incomplets. La pression fait partie des rejets. Les pertes du pilote restent séparées. La somme des statistiques de plusieurs points d’observation ne mesure pas les pertes de bout en bout. Une panne brutale peut supprimer les dernières données volatiles et leurs compteurs. Au redémarrage, la base conserve le préfixe validé et marque la collecte interrompue. La quantité non validée reste inconnue. Une erreur de finalisation est signalée si la base ne peut plus recevoir l’état final.

## Fichiers et reprise

Le fichier local est ouvert en lecture seule. La politique de référence garde la longueur, le chemin privé, les positions et le SHA-256. La politique de copie ajoute les octets capturés des trames. Les blocs de déchiffrement restent exclus. Une empreinte complète est calculée avant lecture puis vérifiée après une lecture normale. L’export depuis une référence vérifie l’empreinte avant et après lecture et publie le résultat temporaire seulement en cas de succès.

Pour reprendre après une annulation, une interruption ou une erreur récupérable, l’original et l’empreinte initiale sont nécessaires, même en mode copie. Le suivi des flux et du DNS est reconstruit en relisant le préfixe validé. Seule la suite de paquets est ajoutée. Cette stratégie coûte une relecture. Le logiciel refuse une source modifiée et ne reprend jamais le direct automatiquement. Une erreur structurelle laisse un résultat partiel lorsqu’un préfixe a pu être conservé. Un dépassement de quota reste une erreur, avec les compteurs incomplets. Vérifier la capacité avant une nouvelle tentative.

Les lectures de l’historique sont limitées aux 500 captures récentes et les pages techniques à 500 lignes. La CLI accepte aussi un identifiant connu. Les tableaux ne chargent aucun corps de paquet. Les cumuls de domaines et de destinations en cours sont bornés à 65 536 valeurs distinctes chacun et recalculés à la fin. Les [formats](PCAP_COMPATIBILITY.md), [décodeurs](DECODERS_00_6.md), [règles de rapprochement](CORRELATION_ENGINE.md), [contrôles de migration](DISCOVERY_MIGRATION.md) et [mesures](CAPTURE_BENCHMARKS_00_6.md) précisent les limites.
