# Machines à états · 3.0.0-dev.9

Chaque session démarre dans l’état initial défini sur le serveur. Dans une simulation, vous pouvez choisir un autre état déclaré pour tester directement une étape. Les états sont partagés comme vocabulaire par les écoutes du serveur. L’état courant appartient à une seule session.

## Exemple Orbite

Les messages ci-dessous sont synthétiques. Le préfixe de deux octets indique la longueur du corps en ordre réseau. Les valeurs sont en hexadécimal. Les flèches représentent des transitions observables dans le modèle `DEMO`.

```mermaid
stateDiagram-v2
    [*] --> CONNECTED
    CONNECTED --> READY : READY
    READY --> ACTIVE : PING
    ACTIVE --> ACTIVE : PING, INC, GET
    CONNECTED --> CLOSED : BYE, TIMEOUT
    READY --> CLOSED : BYE, TIMEOUT
    ACTIVE --> CLOSED : BYE, TIMEOUT
    CLOSED --> [*]
```

| État de départ | Entrée | Réponse | État obtenu |
| --- | --- | --- | --- |
| CONNECTED | `00 01 02` PING | Aucune, la branche du test aboutit à STOP | CONNECTED |
| CONNECTED | `00 01 01` READY | `00 01 81` WELCOME | READY |
| READY | `00 01 02` PING | `00 01 82` PONG | ACTIVE |
| ACTIVE avec compteur à zéro | `00 01 03` INC | `00 05 83 00 00 00 01` COUNT | ACTIVE |
| ACTIVE | `00 01 05` BYE | `00 01 84` END et demande de fermeture | CLOSED |
| READY | Événement TIMEOUT | Aucune, demande de fermeture | CLOSED |

## Construire une transition

1. Déclarez le nom de l’état cible avant de l’utiliser.
2. Sur un déclencheur, utilisez `state` pour restreindre le départ. Une valeur vide accepte tous les états compatibles.
3. Ajoutez si besoin un `IF` avec `${state}`, une variable ou un champ. Reliez ses deux sorties.
4. Ajoutez `STATE` avec le nom cible. Les blocs suivants voient immédiatement le nouvel état. Ajoutez par exemple `SEND`, puis `STOP` ou `CLOSE`.
5. Dans le simulateur, avancez bloc par bloc. La trace d’un bloc `STATE` contient l’ancien état dans la note et le nouvel état dans la colonne d’état. Seule la fin réussie valide le changement.

Une transition vers un état terminal permet de finir le traitement courant. Les prochains messages de données renvoient `UNKNOWN`. Une nouvelle transition sortant d’un état terminal est interdite. Les événements de cycle de vie peuvent encore être observés. Ajoutez `CLOSE` pour demander la fermeture physique et respectez ce signal dans un enchaînement de tests. `STOP` termine seulement le traitement de l’événement.

## Horloge et délais

Le délai d’inactivité est configuré en secondes sur l’écoute. Il peut déclencher une règle `TIMEOUT` filtrée par état. Le simulateur permet de fournir cet événement explicitement. Il ne génère pas d’expiration par simple changement de date.

Les temps du débogueur sont en millisecondes. `WAIT` avance une horloge relative initialisée à zéro à chaque événement. Deux attentes successives de 20 et 30 ms placent les réponses émises juste après chacune à +20 et +50 ms. Les lignes de trace utilisent la date de départ plus l’attente cumulée avant le bloc. L’attente ne bloque pas le moteur. Le service réseau applique ces dates lors de la livraison réelle. Le délai d’inactivité reste indépendant.

Le modèle ne crée aucun minuteur autonome par état. Les cycles entre états passent par des événements successifs. Les cycles entre blocs d’un même événement sont interdits.
