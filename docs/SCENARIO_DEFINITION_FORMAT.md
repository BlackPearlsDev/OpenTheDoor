# Format des serveurs · otd.scenario/1

Un serveur est un document JSON UTF-8. Ouvrez [Orbite](examples/orbite-server.json) pour voir une définition complète avec neuf tests, ou consultez le [schéma JSON](examples/scenario.schema.json). Le schéma décrit les objets. `ServerJson` vérifie en plus les contraintes de lecture et `ScenarioEngine.compile` vérifie les relations et le comportement avant toute exécution. Le schéma seul ne valide pas un serveur.

## Racine

Tous les champs sont obligatoires. Utilisez `""` pour une chaîne facultative et `[]` ou `{}` pour une collection vide. Les valeurs nulles, les champs inconnus, les clés en double, les nombres sous forme de texte pour un champ entier et les chaînes UTF-16 mal formées sont refusés.

| Clé | Signification |
| --- | --- |
| `format` | Constante `otd.scenario/1` |
| `id`, `version` | UUID canonique en minuscules et révision entière à partir de 1. L’import crée une nouvelle identité en version 1 |
| `name`, `description`, `author` | Métadonnées privées. La date de sauvegarde est dans la base du projet |
| `listeners` | Écoutes définies ci-dessous. L’adresse est toujours 127.0.0.1 |
| `profiles` | Copies complètes au [format du labo](PROTOCOL_DEFINITION_FORMAT.md). Aucun téléchargement |
| `flows` | Scénarios exécutables. Le dessin et les liens appartiennent aux mêmes données |
| `states`, `initial`, `terminal` | États autorisés, état initial et liste des états terminaux |
| `variables` | Nom unique, portée, type, valeur initiale sous forme de texte. Voir [contexte](SESSION_CONTEXT.md) |
| `limits` | `steps`, `replies`, `bytes`, `delay` en ms et `sessions`. Voir [bornes](SCENARIO_ENGINE.md) |
| `tests` | Cas synthétiques privés. Voir [assertions](SCENARIO_TESTING.md) |

Une écoute contient `id`, `name`, `transport` parmi TCP, UDP, HTTP, HTTPS, WS et WSS, `port` entre 0 et 65535, `path` pour WebSocket, `timeout` en secondes, `profile`, `revision` et `framing`. Le port 0 demande une attribution locale. Sans profil, utilisez la chaîne vide et la révision 0. Avec profil, l’identité, la version, le transport et le découpage doivent être compatibles. Le certificat se choisit séparément dans l’application. Aucun chemin exécutable ni mot de passe n’appartient à la définition.

Un scénario a un `id`, un `name`, une référence `listener`, une `priority`, des `nodes` et des `edges`. Un bloc porte un `id` local au scénario, un `kind`, un `title`, deux coordonnées entières `x` et `y`, et une table `params` de chaînes. Un lien comporte `from`, `port` et `to`. La [référence des blocs](SCENARIO_NODE_REFERENCE.md) définit les paramètres, les conditions, les sorties et les erreurs. Une modification de coordonnées ne change pas le routage. La priorité la plus élevée gagne. Une ambiguïté au même rang bloque le lancement.

## Bornes et échange

Le document et sa sérialisation canonique de lecture sont limités à 2 Mio. La lecture borne la profondeur à 32, le nombre de valeurs à 100 000, les listes à 1 024, les objets à 512 clés, chaque chaîne ordinaire à 131 072 unités UTF-16 et les corps de test à 1 Mio chacun. Les entrées `body` utilisent du Base64 standard avec remplissage. Les octets de découpage sont inclus. Un texte ou une capture ne devient jamais automatiquement une réponse.

La sauvegarde locale admet des travaux en cours. L’import, le démarrage et l’export privé vérifient le graphe. Les révisions déjà enregistrées restent inchangées. Le [ZIP privé](SERVER_EXPORTER.md) contient `server.json` et `manifest.json` avec format `otd.server.bundle/1` et empreinte SHA-256. L’empreinte détecte une différence de contenu. Elle ne prouve pas l’identité de l’auteur.
