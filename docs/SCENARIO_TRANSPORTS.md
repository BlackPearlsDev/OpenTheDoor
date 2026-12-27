# Transports des scénarios locaux — 00.9

Les modèles de ce guide et les tests utilisent des clients et des données synthétiques. Le serveur ne lance aucun client importé. Il attend des clients de test configurés pour le joindre sur `127.0.0.1`. Le port 0 demande un port disponible au système. Relever le port effectif dans le moniteur réseau après le démarrage.

## Cycle de vie

Chaque démarrage crée une instance du moteur et une écoute temporaire par point d’entrée. Chaque écoute a un UUID, une session de capture V2 et un registre de connexions distincts. Un nouvel essai emploie de nouveaux UUID. Les configurations temporaires ne sont ni sauvegardées dans les écoutes ordinaires ni relancées au prochain démarrage. Elles se modifient dans le modèle serveur. Les observations restent dans le projet selon les réglages de conservation et le quota de capture.

Le moteur reçoit `START` une fois par écoute avant l’ouverture des ports. En cas d’échec de démarrage, l’instance libère les ports déjà ouverts. Un conflit de port laisse les autres instances actives. Un client admis déclenche `CONNECT` avant son premier message. Les connexions TLS attendent une négociation réussie. En WebSocket, le déclencheur attend la mise à niveau. Un délai de lecture dépassé entraîne `TIMEOUT` puis `DISCONNECT`. Les échecs de traitement ou de transport d’une session peuvent déclencher `ERROR`. Une rupture avant l’admission reste visible dans les diagnostics réseau.

Les variables de session sont propres à chaque connexion. Les variables globales sont partagées entre les écoutes d’une même instance. Pour éviter tout partage entre instances, créer un moteur compilé par lancement. Une attente bloque uniquement le traitement séquentiel du client concerné. Le moteur calcule les délais virtuels, puis le serveur programme les réponses selon ces délais cumulés avec une horloge monotone. Une déconnexion ou un arrêt interrompt les attentes. Un délai supérieur au délai d’inactivité peut donc empêcher la livraison. Le temps d’un `WAIT` sans réponse dans un événement de fin reste virtuel.

## Frontières des messages

| Transport | Événement | Traitement |
| --- | --- | --- |
| TCP | `MESSAGE` | Le curseur du Protocol Lab lit des fragments contigus et livre chaque trame complète avec son préfixe et son délimiteur éventuels. |
| UDP | `UDP` | Un datagramme par entrée. Une session par couple adresse et port source, sur une écoute donnée. |
| HTTP et HTTPS | `HTTP` | Une requête HTTP/1.1 complète. Une réponse finale au maximum par requête. |
| WS et WSS | `WS` | Un message texte ou binaire complet après réassemblage des fragments. Le transport gère Ping, Pong et Close. |

Le journal V2 conserve les frontières d’origine décrites dans [le guide réseau](NETWORK_ENGINE.md). Les clients TCP doivent convenir d’un cadrage explicite. Les règles acceptées sont FIXED, LENGTH, VARINT, DELIMITER, CRLF, NUL et JSON. La règle SINGLE est refusée pour TCP. Une longueur invalide interrompt la session sans tentative de retrouver une autre trame dans le flux. Un reliquat en fin de connexion est signalé comme incomplet. Les octets de la capture initiale restent inchangés.

En JSON sur TCP, le dernier crochet ou la dernière accolade de l’objet ou du tableau déclenche la validation immédiate de la valeur. Les espaces suivants appartiennent au début de la valeur suivante, quelle que soit la fragmentation TCP. Des espaces isolés en fin de connexion restent donc un reliquat. Choisir CRLF pour délimiter des lignes JSON si le client attend aussi le retour à la ligne dans l’écho.

UDP peut perdre, dupliquer ou réordonner des messages. Le serveur limite les réponses à 65 507 octets. L’expiration des pairs est vérifiée toutes les secondes. Une réponse différée d’un ancien pair ne peut pas cibler une nouvelle session de même adresse.

Un message inconnu ne déclenche aucun écho implicite. En HTTP, une requête sans réponse explicite donne 404. Une erreur d’exécution donne 500. Un chemin invalide ou ambigu donne 400 avant l’appel du moteur. Le serveur utilise la validation de chemin existante et ne consulte aucun fichier de réponse. HEAD conserve la longueur annoncée sans transmettre de corps. Les statuts 204, 205 et 304 interdisent un corps.

## Valeurs HTTP et données privées

Les routes utilisent le chemin décodé une fois. Les paramètres de requête gardent leur casse. Les noms d’en-têtes accessibles au scénario sont en minuscules. La liste autorisée comprend `accept`, `accept-language`, `content-type`, `content-length`, `user-agent` et les en-têtes de test `x-test` suivis d’au plus 48 lettres ASCII minuscules, chiffres ou traits d’union. Les identifiants d’autorisation et les cookies sont exclus. Les doublons accessibles, plus de 64 paramètres ou en-têtes accessibles, ou un en-tête accessible dépassant 512 caractères donnent 400. La ligne initiale reste limitée à 4 096 octets, les en-têtes à 8 192 octets.

Le moniteur réseau conserve des métadonnées filtrées. Un scénario peut toutefois recopier une valeur de requête dans une variable, une réponse ou un enregistrement de simulation. Utiliser uniquement des valeurs synthétiques. Activer explicitement les charges brutes pour vérifier les octets enregistrés. Pour HTTPS et WSS, fournir une identité PKCS#12 de laboratoire et configurer le client de test pour lui faire confiance. Les essais utilisent un contexte TLS privé sans installation de certificat sur la machine.

## Bornes et compteurs

Une instance partage son plafond de sessions entre toutes ses écoutes. Le service réseau accepte jusqu’à seize écoutes actives, écoutes ordinaires comprises. Chaque session a un consommateur virtuel, une file de 32 entrées et une seule écriture applicative en attente. Les flux suspendent leurs lectures à partir de huit entrées ou lorsque le journal de capture est saturé. Un budget de 32 Mio par instance limite les entrées en attente et les tampons TCP. Ce chiffre exclut les autres allocations du moteur, de la JVM, de Netty et du journal. Un excès entraîne un refus explicite et peut interrompre le client concerné.

- `received` compte les messages complets pris en charge, y compris les requêtes HTTP rejetées à la validation. Le moniteur réseau compte séparément les fragments et les événements de transport.
- `sent` compte les réponses applicatives dont l’écriture locale a réussi, y compris les réponses HTTP de repli. La réception distante ne peut être confirmée que par un client.
- `rejected` additionne les refus d’admission, les entrées de file abandonnées et les trames déjà assemblées abandonnées à l’arrêt. Cette mesure mélange plusieurs unités. Elle ne permet pas de déduire une perte sur le réseau.
- `incomplete` signale un reliquat TCP non assemblé. Les compteurs de persistance V2 sont indépendants.
- `nanos` additionne le temps des appels au moteur, événements de cycle de vie compris. L’attente avant écriture et la vidange du journal sont mesurées séparément.
- L’historique en mémoire conserve les 512 derniers événements de l’instance avec leur écoute et numéro de connexion, sans charge brute. Les valeurs de session sont privées et temporaires.

## Vérifications mesurées

PASS sous Windows et JDK 21.0.13.1. Le lancement isolé avec JUnit a exécuté 49 tests, dont huit tests de scénario réseau, les 32 tests V2 des transports et neuf tests du cadrage Lab. Les clients indépendants de `LiveServerTest` utilisent `Socket`, `DatagramSocket`, `HttpClient` et `WebSocket` du JDK. Les deux transports sécurisés utilisent une identité de test éphémère. Le contrôle comprend un démarrage simultané des six transports, des échanges binaires et texte, des requêtes HTTP en pipeline, les refus 400 et 404, le réassemblage, l’expiration, les délais, la capacité inter-écoutes, un démarrage partiel en conflit de port et la fermeture sous charge.

Après une construction fournissant les classes de l’application et ses dépendances dans `target/lib`, reproduire le banc avec PowerShell dans la racine du dépôt. Adapter les deux chemins du classpath si les classes et les dépendances se trouvent ailleurs.

```powershell
$work = Join-Path ([IO.Path]::GetTempPath()) ([guid]::NewGuid().ToString())
New-Item -ItemType Directory -Path $work | Out-Null
$cp = "$work;target/classes;target/lib/*"
javac -encoding UTF-8 -cp $cp -d $work scripts/LiveServerBench.java
java -Xmx512m -cp $cp LiveServerBench (Join-Path $work "synthetic")
```

Le banc utilise deux instances Orbite, quatre clients TCP par instance et des échanges successifs par client. Les messages READY, PING, INC et BYE sollicitent les états, un compteur de session et le profil binaire. Les clients construisent les trames sans appeler l’encodeur du serveur, puis vérifient chaque réponse. Après fermeture, le banc reconstruit les deux directions de chaque connexion depuis les charges SQLite et vérifie leur contenu intégral. La durée court du départ simultané des clients déjà connectés jusqu’à la fin des échanges. La fermeture avec vidange du journal est chronométrée séparément. La mémoire indique le maximum échantillonné du tas utilisé par le processus, clients inclus.

| Événements | Réponses | Durée | Débit | Latences p50 / p95 / p99 | Mémoire | Fermeture |
| ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| 1 000 | 1 000 | 263,59 ms | 3 793,8/s | 1,066 / 3,283 / 11,027 ms | 33,98 Mio | 1 586,3 ms |
| 10 000 | 10 000 | 10 890,50 ms | 918,2/s | 0,339 / 1,411 / 4,168 ms | 157,03 Mio | 4 253,2 ms |

PASS sur les deux tailles avec zéro erreur, refus ou reliquat et intégrité des flux en mémoire et en base. Les appels au moteur cumulent respectivement 642,7 et 1 197,5 ms sur les consommateurs concurrents. Le débit baisse sur la série longue avec capture brute activée. Le banc inclut les ralentissements de la chaîne de capture sans isoler leur cause. Les centiles de latence masquent les pauses les plus longues.

PASS en saturation volontaire. Quatre clients ont proposé ensemble 4 096 trames avec un délai de réponse de cinq secondes. Le moteur a traité quatre messages. La fermeture a abandonné 4 092 trames assemblées et un cinquième client a été refusé, soit 4 093 rejets au total sur cet essai. Aucun envoi tardif observé. Arrêt en 342,6 ms. Un essai distinct avec FAIL a produit une erreur attendue et aucune réponse.

Ces mesures concernent un essai synthétique local avec stockage, limité à 10 000 échanges par série. Elles ne mesurent ni un client de jeu réel, ni un réseau distant, ni les performances du moteur isolé, ni la réactivité de JavaFX.
