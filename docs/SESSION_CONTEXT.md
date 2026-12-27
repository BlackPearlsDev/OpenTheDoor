# Contexte de session · 3.0.0-dev.9

Pour tester l’isolation, créez deux sessions du même serveur Orbite. Placez les deux dans l’état `ACTIVE`. Envoyez `INC` dans la première puis `GET` dans la seconde. La première retourne 1 et la seconde 0. Le compteur `count` est une variable `SESSION`.

## Portée

| Portée | Création et durée | Visibilité |
| --- | --- | --- |
| `MESSAGE` | Initialisée à chaque événement, y compris les événements de cycle de vie | Visible dans le résultat et la trace de simulation du traitement. La prochaine entrée repart de la valeur initiale |
| `SESSION` | À la création du contexte, puis jusqu’à la fin de la session | Un seul client |
| `GLOBAL` | À la compilation de l’instance serveur | Toutes les sessions de cette instance |
| `PERSISTENT` | Comme `GLOBAL`, avec sauvegarde et restauration explicites possibles | Toutes les sessions de cette instance. Le stockage est séparé par projet et serveur |

Chaque nom désigne exactement une variable. Déclarez-la avec une portée et une valeur initiale. Écrivez `${var.count}` pour la lire. `SET` convertit dans le type déclaré. `RESET` reprend la valeur initiale de la définition, même après restauration. Utilisez `ADD` avec une valeur négative pour soustraire.

## Types et bornes

| Type | Valeurs admises |
| --- | --- |
| `BOOLEAN` | `true` ou `false` en minuscules |
| `INTEGER` | Entier décimal signé sur 64 bits, 19 chiffres maximum et signe moins facultatif |
| `DECIMAL` | Signe moins facultatif, 1 à 32 chiffres entiers, jusqu’à 16 décimales après un point. Aucun exposant |
| `STRING` | Chaîne UTF-8 |
| `BYTES` | Hexadécimal, espaces admis. La lecture donne des minuscules sans espaces |
| `LIST` | Tableau JSON, par exemple `[1,2]` |
| `STRUCT` | Objet JSON, par exemple `{"mode":"local"}` |

Les listes et structures sont des valeurs entières soumises au validateur JSON borné du Lab. Elles n’exposent aucune instruction de parcours ou de modification d’un élément. Les nombres décimaux sont normalisés sans zéros finaux inutiles. `EQ` compare des chaînes. Pour une égalité numérique avec des représentations différentes, combinez `GE` puis `LE`.

Une valeur est limitée à 16 384 octets UTF-8 dans sa représentation textuelle. Une portée entière est limitée à 65 536 octets. Un dépassement de capacité numérique, une erreur de conversion ou une limite atteinte annule le traitement en cours.

## Partage et conservation

Les définitions et résultats sont immuables. `Session.values()` expose un instantané des valeurs durables de la session et des variables partagées. `Output.values()` inclut aussi les temporaires du dernier événement traité. L’identifiant de connexion, l’écoute, les compteurs d’activité et le diagnostic de transport relèvent du service réseau.

L’interpréteur traite les événements d’une même session en série. Sans variables partagées, les clients peuvent progresser indépendamment. Avec `GLOBAL` ou `PERSISTENT`, le moteur sérialise chaque événement de l’instance pour préserver les incréments concurrents. L’ordre d’arrivée entre clients peut varier.

Les exécutions en pause ne verrouillent pas les autres clients. Si le contexte de la session ou ses valeurs partagées ont changé entre-temps, la tentative de validation renvoie `STALE`. Recommencez sur un contexte à jour. Une annulation ou un `FAIL` annule l’état, les variables et les réponses préparées. Les traces restent consultables localement pour le diagnostic.

`session(état, valeurs)` accepte des valeurs initiales hors portée `MESSAGE`. Fournir une valeur globale ou persistante affecte donc toute l’instance. Les cas de test automatisés utilisent chacun une instance fraîche. `persistent()` retourne uniquement les variables persistantes. `restore` valide les noms et types avant de remplacer cet ensemble. Les noms absents reprennent leurs valeurs initiales. Le moteur lui-même ne contacte aucune base de données.

Les valeurs et les notes `LOG` peuvent contenir des données privées fournies au scénario. Employez des exemples synthétiques. Évitez les secrets dans les en-têtes de test, les paramètres de requête, les corps de message et les valeurs persistantes.
