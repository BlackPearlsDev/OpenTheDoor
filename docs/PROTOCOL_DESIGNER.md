# Protocol Designer · 3.0.0-dev.8

[Guide de prise en main](PROTOCOL_LAB_USER_GUIDE_FR.md) · [Format JSON](PROTOCOL_DEFINITION_FORMAT.md) · [Découpage](FRAMING_ENGINE.md) · [Décodage](DECODER_ENGINE.md) · [Encodage](ENCODER_ENGINE.md)

## Du paquet au profil

Le bouton **Comprendre ce flux** de l’inspecteur reçoit la sélection HEX révélée. Sans sélection, il reprend la fenêtre chargée. La source enregistrée, le numéro d’événement ou le flux, le sens et l’intervalle restent attachés à l’échantillon. Le service vérifie la provenance avant la lecture. Une plage traversant un trou n’est pas complétée. Une source classée chiffrée ou contradictoire reste visible en HEX avec son état et sans interprétation de profil.

Une association peut proposer une version existante lors de l’ouverture. Un brouillon en cours conserve la priorité. Le changement de vue hors laboratoire retire la sélection active. Un profil de travail reste en mémoire dans le projet courant. **Enregistrer** crée une révision. La fermeture ou le changement de projet perd les changements de profil non enregistrés. Pour rattacher la sélection au profil, utiliser explicitement **Ajouter la sélection** dans les tests.

## Contrats de présentation

| Zone | Fonction réelle |
| --- | --- |
| Barre du haut | Profil actif et version en orange. L’astérisque signale un brouillon. Choix du profil puis ouverture explicite. Gestion du nom, auteur, description et transport, copie sous une nouvelle identité, archivage, restauration et suppression confirmée. |
| Échantillons | Le sélecteur propose les échantillons enregistrés. **Lire** change les données inspectées. **Masquer** retire la lecture active. **Source** vérifie de nouveau la référence avant de revenir à l’inspecteur. |
| Structure | Définitions et champs à gauche, résultats et HEX à droite. Les tableaux défilent. Le séparateur est réglable. Les zones se superposent verticalement en largeur réduite. Double-clic ou Entrée sur un champ pour le modifier. |
| Découpage | Règle commune aux types du profil. Les hypothèses portent sur les exemples sélectionnés dans cet onglet ou l’exemple en cours. Les nombres de lignes et de messages diffèrent pour des messages groupés. Les lignes en échec sont numérotées à partir de 1 dans la sélection. |
| Formats | Le profil applique les transformations dans l’ordre, après découpage de chaque corps. **Examiner la source** remplace la trace par des vérifications indépendantes sur tout l’échantillon. Une entrée ou sortie s’ouvre dans le lecteur HEX de l’inspecteur. |
| Générer | Création hors ligne d’un exemple synthétique à partir de valeurs saisies. Export explicite du binaire dans un nouveau fichier. Les transformations ne sont pas inversées. |
| Tests et historique | Groupe de développement, validation et exemples négatifs, rapports, différences, séquences, associations de versions et annotations de la source. |
| JSON | Le texte est régénéré depuis le brouillon. Après modification directe, appliquer la validation ou abandonner les changements avant de continuer. L’identité et le numéro de version sont gérés par le stockage. |

## Champs et positions

Les champs suivent l’ordre de la définition. Les flèches changent l’ordre parmi les enfants du même parent. Un champ **STRUCT** reçoit un enfant initial que l’on peut modifier ou retirer. Le bouton **+ Enfant** ajoute un champ dans la structure sélectionnée. La copie inclut les enfants et les contraintes. Vérifier les noms et références après une copie ou un changement d’ordre. Un nom ne corrige pas automatiquement les références qui le citent.

Trois repères sont distincts.

1. **Original** affiche l’échantillon sélectionné depuis son propre zéro. Son origine dans la capture peut être décalée.
2. **Corps** commence après l’en-tête du message sélectionné. L’éditeur indique sa position dans l’échantillon. En l’absence de transformation, la position originale d’un champ vaut début de la sélection + début du corps + position décodée.
3. **Position dérivée** compte à partir de la sortie de transformation. Les positions dérivées ne servent jamais à annoter directement la capture.

Une sélection de champ décodé montre les octets correspondants. **+ Champ HEX** utilise une sélection du corps au niveau racine. Le champ générique initial `data` de type `BYTES` est remplacé lors de la première sélection s’il est seul et intact. Sinon le champ est ajouté. Contrôler sa place et sa taille. Une position explicite dans une structure imbriquée est relative au début du parent, tandis que le tableau de valeurs indique la position dans le corps décodé. Les détails de reconnaissance, limites de types et conditions figurent dans le [contrat des profils](PROTOCOL_DEFINITION_FORMAT.md).

## Intégration et limites

- [LabPane](../src/openthedoor/desktop/LabPane.java) gère les révisions, la sélection et les travaux sur la file de l’espace. [LabDesigner](../src/openthedoor/desktop/LabDesigner.java) partage [InspectorHex](../src/openthedoor/desktop/InspectorHex.java) avec l’inspecteur. [LabTools](../src/openthedoor/desktop/LabTools.java) construit les règles et fixtures. [LabResults](../src/openthedoor/desktop/LabResults.java) gère preuves et versions. [LabUi](../src/openthedoor/desktop/LabUi.java) réunit les contrôles localisés.
- Annuler et rétablir concernent les changements appliqués au brouillon courant, jusqu’à 60 états. L’enregistrement et l’ouverture d’un autre profil réinitialisent cette pile. Les écritures en base, le retrait d’un exemple, les imports et les suppressions n’appartiennent pas à la pile.
- Les erreurs de saisie sont localisées avec le code technique lorsque le moteur le fournit. Les identifiants de types, codes, chemins et résultats privés restent techniques. Certains champs structurés demandent une convention de saisie pour les conditions, les listes de libellés et les chemins de tableaux.
- Les valeurs du tableau sont abrégées à 200 caractères. Les octets restent consultables en HEX. Les analyses de formats et de profils sont bornées et annulables. Les écritures ne proposent pas d’interruption en cours de transaction.
- [Parcours automatisé](../src/test/java/openthedoor/desktop/LabWorkflow.java) appelé par WorkspaceTest avec `-Dotd.ui=true`. [Banc JavaFX](../scripts/LabDesktopBench.java) sur dossier neuf avec le laboratoire ouvert. Il mesure le délai de la file JavaFX pendant le décodage de lots sur le travailleur de l’espace. Le temps de rendu de 250 000 lignes simultanées n’est pas mesuré.
