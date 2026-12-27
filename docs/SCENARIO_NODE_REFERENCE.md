# Nœuds de scénario · 3.0.0-dev.9

Chaque ligne de l’éditeur correspond à un bloc du graphe exécuté. Un événement est une racine sans entrée. Les autres blocs acceptent une ou plusieurs entrées, sauf `COMMENT`. Une sortie doit avoir exactement une destination. Reliez les sorties par leur nom. Plusieurs chemins peuvent rejoindre une même action.

## Déclencheurs

Tous ces blocs ont une sortie `NEXT`. Le paramètre facultatif `state` filtre l’état de la session **avant** l’événement. Les autres filtres se combinent avec ET. Une valeur vide laisse passer toutes les valeurs du critère concerné.

| Bloc | Événement | Autres paramètres facultatifs |
| --- | --- | --- |
| `START` | Démarrage de l’écoute dans son propre contexte | Aucun |
| `CONNECT` | Début d’une session | Aucun |
| `DISCONNECT` | Fin d’une session | Aucun |
| `TIMEOUT` | Expiration du délai d’inactivité | Aucun |
| `ERROR` | Erreur signalée par le transport ou le traitement | Aucun |
| `MESSAGE` | Message de données complet du transport choisi | `message`, plus `method` et `path` en HTTP |
| `HTTP` | Requête HTTP ou HTTPS | `method`, `path`, `message` |
| `UDP` | Un datagramme | `message` |
| `WS` | Un message WebSocket ou WSS complet | `message` |

`message` nécessite un profil embarqué. Il désigne le nom exact d’une définition de direction `A` ou `BOTH`. Le moteur décode avant de choisir la racine. En HTTP, utilisez une méthode parmi `GET POST PUT PATCH DELETE HEAD OPTIONS` et une route exacte comme `/status`. La requête et les paramètres sont séparés. Une route vide crée une règle générale. Évitez-la si vous souhaitez répondre seulement à une route précise.

## Traitements et actions

| Bloc | Paramètres | Sorties et comportement |
| --- | --- | --- |
| `IF` | `left`, `op`, `right` sauf présence ou absence | `YES` et `NO` obligatoires |
| `SET` | `name`, `value` | `NEXT`, conversion vers le type de la variable |
| `ADD` | `name`, `value` | `NEXT`, addition entière ou décimale. Une valeur négative décrémente |
| `RESET` | `name` | `NEXT`, valeur initiale déclarée |
| `STATE` | `name` | `NEXT`, changement d’état de la session |
| `WAIT` | `ms` entier de 0 à 60 000 | `NEXT`, avance le temps logique dans le budget de l’événement |
| `LOG` | `value` non vide | `NEXT`, note privée dans la trace de simulation, 512 caractères au maximum |
| `SEND` | Voir les formats ci-dessous | `NEXT`, prépare une réponse à la date logique atteinte |
| `POINT` | Aucun | `NEXT`, point de passage pour organiser le graphe |
| `COMMENT` | Utiliser le titre | Bloc libre, sans lien et sans effet |
| `STOP` | Aucun | Aucune sortie. Termine le traitement de l’événement |
| `CLOSE` | Aucun | Aucune sortie. Demande aussi la fermeture de la connexion |
| `FAIL` | `code` facultatif ou `value`, 1 à 48 lettres ASCII, chiffres ou traits de soulignement | Aucune sortie. Annule les modifications et réponses, code par défaut `FAIL` |

Les opérations de décodage, d’extraction, de conversion et d’encodage sont intégrées aux déclencheurs, modèles et actions. Pour exprimer A ET B, reliez la sortie `YES` de A au test B. Pour A OU B, reliez `NO` de A à B et les deux sorties `YES` à l’action commune. Les cycles sont interdits.

| Opérateurs | Sémantique |
| --- | --- |
| `EQ NE` | Égalité ou différence exacte du texte, casse comprise |
| `GT GE LT LE` | Comparaison décimale, point comme séparateur, sans exposant |
| `PRESENT ABSENT` | Existence de l’opérande gauche. Une chaîne vide existe |
| `STARTS ENDS CONTAINS` | Préfixe, suffixe, sous-chaîne littérale |

Un opérande absent donne `NO` pour les comparaisons, y compris `NE`. Utilisez `ABSENT` pour le traiter explicitement. Les actions qui exigent une référence absente échouent avec `MISSING`.

## Modèles de valeurs

Saisissez par exemple `Bonjour ${var.pseudo}` dans une réponse texte. Les substitutions sont littérales et faites en une seule passe. Elles ne sont ni réinterprétées ni échappées automatiquement pour JSON ou XML. Employez des données synthétiques contrôlées. Le moteur valide le résultat avant l’envoi.

| Référence | Valeur |
| --- | --- |
| `${text}` | Corps sans enveloppe, UTF-8 strict. Absent si le décodage échoue |
| `${hex}` | Même corps en hexadécimal minuscule sans séparateurs |
| `${size}` | Longueur du corps en octets |
| `${state}`, `${var.count}` | État courant, valeur de la variable déclarée `count` |
| `${message}`, `${field.kind}` | Nom reconnu et valeur du champ. Les chemins imbriqués du Lab sont admis, par exemple `${field.items[0].id}` |
| `${binary}`, `${direction}` | Indicateur binaire du transport, notamment pour WebSocket, et direction entrante `A` |
| `${format}` | Indice heuristique du [détecteur](PROTOCOL_ENGINE.md) sur le corps, sans garantie de reconnaissance |
| `${method}`, `${path}`, `${query.name}` | Méthode, chemin, paramètre HTTP avec sa casse exacte |
| `${header.x-test}` | En-tête HTTP en minuscules. Noms permis `accept`, `accept-language`, `content-type`, `content-length`, `user-agent` et `x-test` avec suffixe alphanumérique ou tirets |

Chaque modèle admet au plus 64 substitutions. Le résultat est limité à 2 097 152 unités UTF-16 par modèle et 4 194 304 par événement. Les limites des variables et des réponses s’appliquent en plus.

## Formats de réponse

Le paramètre `format` est obligatoire. Pour `TEXT`, `JSON`, `XML` et `HEX`, indiquez `value`. Le Lab vérifie les documents structurés. L’hexadécimal accepte des espaces entre les octets. `ECHO` renvoie les octets d’entrée complets et préserve le type WebSocket. `PROFILE` exige un nom `message` de direction `B` ou `BOTH` et les valeurs `field.nom` attendues par l’encodeur. Les constantes et longueurs calculables restent au Lab. Un profil avec pipeline de transformation ne permet pas l’encodage `PROFILE`.

Les réponses simples passent par le cadrage de l’écoute. `ECHO` et `PROFILE` ont déjà leur enveloppe. `HEX` et `PROFILE` produisent un message WebSocket binaire. Les réponses HTTP peuvent préciser `status` de 200 à 599 et `contentType` en ASCII imprimable sur 160 caractères maximum. Une action `SEND` HTTP explicite utilise 200 par défaut. Les statuts 204, 205 et 304 exigent un corps vide. Une requête donne au plus une réponse.

N’utilisez pas `SEND` sur `START`, `DISCONNECT`, `TIMEOUT` ou `ERROR`. HTTP exige une requête. En UDP, le maximum par datagramme IPv4 est de 65 507 octets, sous réserve d’une limite locale plus basse. Vérifiez les valeurs dynamiques dans le simulateur. L’aperçu statique montre les octets d’une action isolée.
