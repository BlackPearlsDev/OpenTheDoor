# Définition d’un protocole · otd.protocol/1

Un profil décrit comment lire des octets. L’application locale choisit les données et le moment du test. Le profil ne sélectionne aucun fichier, service, script ou plugin. Il ne contient ni adresse de destination ni commande d’émission.

## Exemple importable

Ce profil reconnaît un corps de deux octets. `34 12` représente `4660` avec l’octet faible en premier. La délimitation `SINGLE` suppose une sélection déjà isolée. Avec une lecture TCP arbitraire, commencez par le [découpage](FRAMING_ENGINE.md).

```json
{
  "format": "otd.protocol/1",
  "id": "155a9639-3360-46fe-997f-823f28f92343",
  "name": "Compteur",
  "description": "Vecteur synthétique",
  "author": "Local",
  "version": 1,
  "transport": "ANY",
  "framing": {
    "kind": "SINGLE", "size": 0, "offset": 0, "width": 2, "order": "BE",
    "header": 0, "inclusive": false, "min": 1, "max": 1048576, "delimiter": ""
  },
  "messages": [
    {
      "name": "Lecture",
      "id": "",
      "direction": "BOTH",
      "fields": [
        {
          "name": "nombre", "type": "UINT16", "offset": 0, "size": 2, "order": "LE",
          "lengthFrom": "", "countFrom": "", "count": 1, "condition": "",
          "constant": "", "min": "0", "max": "65535", "delimiter": "", "prefix": 0,
          "labels": {}, "description": "Nombre observé", "children": []
        }
      ]
    }
  ],
  "pipeline": []
}
```

## Schéma fermé

Les noms et les types de toutes les propriétés de l’exemple sont obligatoires, y compris les chaînes et collections vides. Les objets inconnus, clés en double même après décodage des échappements, champs manquants, valeurs nulles, types coercibles, nombres JSON non entiers et contenu supplémentaire sont refusés. Les paramètres numériques du modèle sont des entiers signés de 32 bits. Les **valeurs** et les bornes des champs sont des chaînes pour conserver toute la plage d’un entier de 64 bits. Le [contrat des objets](../src/openthedoor/lab/Protocol.java) et le [validateur](../src/openthedoor/lab/ProfileJson.java) font foi.

| Objet | Contraintes |
| --- | --- |
| Profil | `format` fixe. `id` UUID canonique en minuscules. `version` positive. `name` et `transport` non blancs, au plus 128 unités UTF-16. Le transport qualifie le contexte prévu. `author` au plus 128, `description` au plus 8 192. |
| `framing` | Une règle commune à tous les messages. Les options et bornes dépendent de `kind`. Voir [Framing Engine](FRAMING_ENGINE.md). Une variante qui exige un autre découpage nécessite son propre profil. |
| `messages` | De 1 à 64 objets. `name` unique non blanc, `id` facultatif sous forme de chaîne. Les deux ont au plus 128 unités UTF-16. `direction` vaut `A`, `B` ou `BOTH`. L’identifiant est documentaire. Pour reconnaître un code, décrire le champ et sa constante. |
| `pipeline` | De 0 à 8 objets ordonnés. Exemple de validation structurée `{"kind":"JSON","offset":0,"size":-1,"parameter":""}`. Seule la sélection `RANGE` modifie la position et la taille. [Décodeurs autorisés](SUPPORTED_DECODERS.md). |
| `fields` | Liste non vide ordonnée. Au plus 512 définitions par profil, structures incluses. Profondeur maximale de huit niveaux, racine comprise. |
| `name` du champ | Unique parmi ses frères. Au plus 64 unités UTF-16. Commence par une lettre Unicode ou `_`, puis lettres, nombres Unicode, marques combinatoires ou `_`. Les noms sont sensibles à la casse et aux formes Unicode. |
| `type` | `INT8`, `UINT8`, `INT16`, `UINT16`, `INT32`, `UINT32`, `INT64`, `UINT64`, `FLOAT32`, `FLOAT64`, `BOOLEAN`, `ENUM`, `FLAGS`, `VARINT`, `BYTES`, `RESERVED`, `ASCII`, `UTF8`, `UTF16LE`, `UTF16BE`, `STRUCT`. |
| `offset` | `-1` suit le champ précédent. Une valeur de 0 à 1 048 576 fixe une position en octets depuis le début du corps ou de la structure englobante. Les recouvrements prouvés et étendues obligatoires impossibles sont refusés. Les autres sont contrôlés à la lecture. |
| `size` et `order` | `-1` pour la largeur naturelle ou le reste en l’absence de règle de longueur. Taille explicite en octets jusqu’à 1 Mio. Ordre `BE` ou `LE` pour les nombres de largeur fixe et les préfixes. Le nom UTF-16 fixe l’ordre du texte. |
| `lengthFrom`, `delimiter`, `prefix` | Texte, octets et réserves acceptent un seul choix entre une taille explicite, un entier précédent, un délimiteur hexadécimal contigu de 1 à 32 octets et un préfixe non signé de 1, 2 ou 4 octets. `prefix` vaut 0 sans préfixe. Texte UTF-16 aligné par unité de deux octets. |
| `count` et `countFrom` | `1` pour un scalaire, 2 à 4 096 pour un tableau. `countFrom` exige `count=1` et nomme l’entier qui donne l’effectif réel, éventuellement nul. L’index commence à zéro, même pour un tableau dynamique d’un élément. |
| `children` | Pour `STRUCT` uniquement, liste non vide de champs du même schéma. La structure se répète selon les mêmes règles que les scalaires. |
| `condition` | Au plus 256 unités UTF-16. `flag=true` sélectionne ce champ si le frère précédent `flag` a la valeur canonique `true`. Si le test échoue, aucun décalage n’est appliqué. |
| `constant`, `min`, `max` | Chaîne vide pour désactiver la contrainte. Constante littérale de 8 192 unités UTF-16 au plus. Bornes numériques inclusives de 64 au plus. Pas de constante d’objet ni de constante vide imposable. |
| `labels` | Pour `ENUM` et `FLAGS`, de 1 à 256 clés décimales non signées canoniques avec libellés de 1 à 128 unités UTF-16. Pour `FLAGS` chaque clé représente un seul bit. Au plus 4 096 entrées cumulées. Ailleurs, objet vide. |
| `description` | Documentation libre, 8 192 unités UTF-16 au plus. |

Les références ciblent exclusivement un scalaire inconditionnel déclaré plus tôt au même niveau. Un entier signé ou non signé, y compris `VARINT`, peut donner une longueur ou un effectif. La première égalité sépare le nom et le littéral dans une condition. Aucun calcul, appel, accès externe ou évaluation de code. Les déclarations circulaires nécessiteraient au moins une référence en avant ou vers soi-même et sont rejetées.

Le document importé en UTF-8 et sa réécriture lisible doivent chacun tenir dans 1 Mio. Le cumul de descriptions et de constantes de champs est limité à 524 288 unités UTF-16. La désérialisation contrôle d’abord les jetons JSON et la profondeur, puis les contraintes du profil. `draft` sert seulement à l’affichage d’une édition locale inachevée. `parse` et `write` appliquent la validation complète.

Les hypothèses, sources, résultats et versions antérieures sont conservés par projet. Le JSON d’une définition peut contenir des libellés, constantes et commentaires confidentiels. Vérifiez-le avant partage. Voir [lecture](DECODER_ENGINE.md) et [génération](ENCODER_ENGINE.md).
