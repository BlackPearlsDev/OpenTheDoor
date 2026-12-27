# Protocol Lab · 3.0.0-dev.8

Le laboratoire aide à répondre à trois questions. Où finit un message ? Quelle règle lit correctement les champs ? Sur quels exemples cette règle échoue-t-elle ? Commencez par le [parcours de démonstration](PROTOCOL_LAB_USER_GUIDE_FR.md). Les noms et les rôles proposés par l’utilisateur restent des hypothèses.

## Ce qui a été réutilisé

| Entrée et composant | Décision |
| --- | --- |
| InspectionService, InspectionBook et flux TCP | La sélection désigne une source de projet, une direction, une position et une taille. La preuve SHA-256 est vérifiée à la relecture. Le suivi existant contrôle la provenance et les trous. Un conflit rend le flux impropre au décodage. Une plage contiguë d’un flux partiel reste partielle. |
| BinaryTools, détection et comparateur | Les lecteurs de texte, JSON, XML et les décompresseurs bornés sont partagés. Le détecteur donne des indices. Une signature seule ne valide rien. Le comparateur binaire reste disponible dans l’inspecteur. Un test d’aller-retour utilise l’égalité exacte des octets. |
| Découpage de l’inspecteur | La vue simple existante reste compatible. Le [moteur configurable](FRAMING_ENGINE.md) ajoute des paramètres de préfixe et d’en-tête, une lecture progressive et une comparaison sur plusieurs exemples. Les anciennes règles simples restent dans leur propre espace. |
| Enquêtes, profils, stockage | Une annotation directe d’un champ d’origine est également une enquête. L’appréciation de chaque essai reste privée et attachée à la révision. Aucun succès de lecture ne donne de sens métier au champ. Voir [validation](PROTOCOL_VALIDATION.md). |
| Écoutes, clients locaux, export | Les services continuent à enregistrer les événements avant toute analyse. Le client de test peut analyser sa réponse locale après réception. Une erreur de décodage ne déclenche ni nouvel envoi ni changement de la capture. L’export [Codex V7](CODEX_V7.md) reprend les protections de partage existantes. |

## Services et contrats

Le paquet `openthedoor.lab` ne dépend pas de JavaFX. Les enregistrements immuables de `Protocol` partagent le même modèle entre l’interface et les [commandes](CLI_REFERENCE.md). `ProfileJson` valide le [format de profil](PROTOCOL_DEFINITION_FORMAT.md). `LabService` applique le découpage à un seul sens du flux, puis `LabPipeline` transforme le corps complet. `LabCodec` [lit](DECODER_ENGINE.md) les champs et [génère](ENCODER_ENGINE.md) des corps synthétiques. `LabFraming.wrap` ajoute une enveloppe quand les paramètres le permettent. `LabWorkbench` mesure et compare. `LabStore` conserve le rapport en une transaction. Il n’existe aucun cache persistant de décodage à invalider.

Le [guide Kaitai Struct](https://doc.kaitai.io/user_guide.html) décrit notamment séquences ordonnées, sous-structures, conditions, répétitions et validation des attributs. Ces idées ont été étudiées pour le modèle. Le format local repose sur JSON, des références à des champs antérieurs et une égalité simple. Il ne compile aucun profil, ne charge aucune extension et ne lit pas les fichiers KSY. Aucun composant Kaitai n’est distribué.

Une sélection commence à zéro dans le laboratoire. `Readout.offset` désigne le début du message dans cette sélection. `bodyOffset` désigne le début du corps dans la même sélection. Chaque `Value.offset` est relatif au début du corps décodé ou à la dernière sortie d’une transformation. Pour une lecture directe, la position originale vaut `sélection.offset + bodyOffset + valeur.offset`. Dans Nova, le nom commence en position 4 du corps, 6 du message. Toute transformation désactive l’annotation directe de la source. La vue HEX garde les deux représentations et la trace permet de relire chaque entrée et sortie intermédiaire.

## Réutilisation

Dans **Tests et historique → Associations**, sélectionnez une ligne issue de l’inspecteur pour disposer du flux et de la session. Une association enregistre une révision précise. À la prochaine ouverture, le flux est prioritaire sur la session, l’écoute puis le projet. Un brouillon en cours reste éditable. Le client local est une cible explicite distincte par écoute. Un client de jeu importé ne reçoit jamais les messages du laboratoire. Le choix du transport est descriptif. Le laboratoire ne devine ni le protocole ni l’identité du serveur à partir du port.

Les [définitions](PROTOCOL_DESIGNER.md) enregistrées appartiennent à leur projet. **Import / Export** permet de conserver un profil dans le dossier local `protocols` de l’espace de travail. Réimportez sa copie dans un autre projet. L’identité est régénérée, la version locale repart à 1 et les anciennes validations ne sont pas transférées.

| Fichier privé | Usage |
| --- | --- |
| JSON | Profil réimportable, version et constantes comprises. |
| Markdown et CSV | Description lisible ou table des champs. Les cellules textuelles susceptibles d’être prises pour des formules reçoivent une apostrophe. |
| ZIP | `profile.json`, zéro à 256 fichiers `synthetic/N.bin` sélectionnés et `manifest.json`. Le manifeste vérifie format, version, minimum compatible, capacités, limites et empreintes. L’import lit une liste fermée en mémoire, vérifie taille, CRC, structure et manifeste, sans extraire. Maximum 18 Mio d’archive et 16 Mio de fixtures. Les exemples importés sont classés en développement, intégrité inconnue. |
| Exporter pour Codex | Partage filtré séparé, sans corps, fixture ou nom privé. La chronologie exportée utilise des alias. |

Les fichiers privés peuvent contenir des valeurs sensibles choisies par l’auteur. Vérifiez-les avant de les partager. Le laboratoire ne déchiffre aucun trafic. L’identification d’un chiffrement repose sur les observations disponibles. Un contenu inconnu n’est jamais une preuve d’absence de chiffrement.

## Préparation des scénarios

Le futur constructeur de serveur peut appeler les fonctions de lecture et de génération avec un profil et des valeurs explicitement choisis. L’ordre observé, les intervalles et les noms restent des données de travail. Il n’existe ici aucune déduction automatique de réponse, machine à états, publication, commande externe ou communication de rejeu.
