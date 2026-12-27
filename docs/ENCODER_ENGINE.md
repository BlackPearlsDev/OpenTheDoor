# Génération de messages synthétiques · 00.8

L’[encodeur](../src/openthedoor/lab/LabCodec.java) produit un corps en mémoire. Le [service](../src/openthedoor/lab/LabService.java) lui ajoute une enveloppe quand les règles de découpage le permettent. Cette opération n’envoie rien. Les transformations du pipeline ne sont pas inversées. Une demande de génération enveloppée avec un pipeline actif est refusée.

## Exemple

Le profil de démonstration **Orbite**, message **Beacon**, possède un identifiant constant de 1. Saisissez `level` égal à `17` et `name` égal à `Nova`. Laissez `nameLength` au calcul automatique. Les octets attendus sont `00 08 01 11 00 04 4e 6f 76 61`.

| Position sur le message complet | Octets | Lecture |
| --- | --- | --- |
| 0 | `00 08` | Préfixe de deux octets indiquant un corps de huit octets, poids fort en premier |
| 2 | `01` | Identifiant imposé par une constante |
| 3 | `11 00` | Entier de 16 bits, poids faible en premier |
| 5 | `04` | Taille UTF-8 calculée |
| 6 | `4e 6f 76 61` | Texte Nova |

## Contrat

- Choisir une seule définition nommée. La table de valeurs associe chaque chemin de feuille à une chaîne. Les tableaux commencent à zéro, par exemple `players[0].score`. Une structure ne reçoit aucune valeur globale.
- Indiquer explicitement les effectifs dynamiques. Un champ entier absent peut être calculé quand un frère scalaire inconditionnel de texte ou d’octets désigne ce champ dans `lengthFrom`. La longueur utilise les octets réellement encodés. Les autres dépendances restent explicites. Les préfixes de longueur intrinsèques et les séparateurs déclarés sont générés automatiquement.
- Une constante déclarée suffit si la valeur a été omise. Les champs conditionnels désactivés ne doivent recevoir aucune valeur. Les clés inconnues, inutilisées, les tailles incompatibles et les dépassements sont refusés.
- Entrées numériques décimales, booléens `true` ou `false`, codes et masques décimaux, octets contigus en hexadécimal. Les flottants sont arrondis à la précision du type. Un nombre non nul qui deviendrait zéro, les infinis et NaN sont refusés. Le texte utilise strictement l’encodage indiqué. Aucun remplissage ni troncature pour atteindre une taille déclarée.
- Un décalage doit rejoindre exactement la position d’écriture courante. Utilisez un champ `RESERVED` explicite pour une zone réservée et fournissez ses octets ou une constante.

## Réversibilité

Le moteur relit chaque corps produit avec la définition demandée et compare toutes les valeurs canoniques. Une collision de délimiteur, y compris un chevauchement avec la fin de la valeur, interdit la génération si la relecture change la structure. Le succès de cette vérification reste limité au type choisi. Deux définitions compatibles peuvent être ambiguës en sélection automatique.

Dans l’autre sens, `LabCodec.values` accepte uniquement un résultat complet, unique, sans reste. La vérification binaire compare le corps encodé aux octets du corps initial. Une transformation ou des octets d’en-tête non décrits empêchent d’étendre cette garantie au message sur le fil. Les originaux restent séparés de tout objet synthétique.

Les [tests](../src/test/java/openthedoor/lab/LabCodecTest.java) couvrent les deux sens, notamment les limites des entiers, les tableaux imbriqués, les textes multioctets avec marque d’ordre, les flottants subnormaux, les longueurs liées, les constantes, champs absents, lacunes et limites de taille. Les bornes du [décodeur](DECODER_ENGINE.md) et du [schéma](PROTOCOL_DEFINITION_FORMAT.md) s’appliquent.
