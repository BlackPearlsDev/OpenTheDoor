# Protocol Lab · Comprendre les premiers messages

OpenTheDoor 3.0.0-dev.8 · Guide de prise en main

## Essayer en cinq minutes

Aucun jeu, serveur ou pilote de capture n’est nécessaire pour la démonstration.

1. Ouvrez **Protocol Lab** dans la barre de gauche, puis **Explorer la démo**. Chaque clic crée un nouveau profil **Orbite** dans le projet actif, avec deux versions et neuf exemples synthétiques.
2. Dans **Structure**, le premier exemple, **Nova**, contient un message **Beacon**. Cliquez sur la ligne **name** du tableau de droite. Le lecteur met en évidence quatre octets qui donnent le texte Nova. Cochez **Original** pour retrouver les dix octets de départ, préfixe compris.
3. Dans **Découpage**, cliquez sur **Tout sélectionner** puis **Comparer les hypothèses**. Plusieurs règles peuvent fonctionner. La démo utilise un préfixe de deux octets, en commençant par l’octet fort. Les exemples incomplets et les contre-exemples sont volontaires. Il n’est pas nécessaire de modifier cette règle.
4. Revenez dans **Structure**. Double-cliquez sur **level** dans la liste de gauche, renommez-le **rang**, puis cliquez sur **Appliquer**. Vérifiez la valeur 17. Cliquez sur **Annuler** pour retrouver le nom d’origine. **Rétablir** restaure le changement.
5. Avec les noms d’origine, ouvrez **Générer** puis cliquez sur **Générer et vérifier**. Les dix octets attendus sont `00 08 01 11 00 04 4e 6f 76 61`. Choisissez **Ouvrir cet exemple** pour le relire ou **Enregistrer .bin** pour conserver le fichier. Aucune connexion n’est ouverte.
6. Dans **Tests et historique**, laissez les lignes sans sélection et cliquez sur **Tester**, puis **Comparer** avec v1. Cliquez sur la ligne **Orbit 42**. La version 2 sait lire ce deuxième type de message. Consultez **Différences** puis **Séquences** pour examiner les deux versions.
7. Si vous modifiez le profil, cliquez sur **Enregistrer** pour créer une nouvelle version. Le bouton **Exporter pour Codex** de la fenêtre permet de préparer une synthèse du projet. Les options **Import / Export** du laboratoire sont destinées aux copies privées de profils.

### Comment lire Nova

| Position dans l’original | Octets | Sens défini pour cette démo |
| --- | --- | --- |
| 0 et 1 | `00 08` | Huit octets suivent le préfixe. |
| 2 | `01` | La constante 1 reconnaît Beacon. |
| 3 et 4 | `11 00` | Le premier octet est le moins fort, ce qui donne 17. |
| 5 | `04` | Le texte mesure quatre octets. |
| 6 à 9 | `4e 6f 76 61` | Le texte UTF-8 donne Nova. |

Le tableau de droite commence au **corps** du message, après les deux octets de préfixe. Nova commence donc à la position 4 dans ce tableau et 6 dans l’original. Si vous changez le nom dans **Générer**, appliquez la valeur et laissez la case de longueur vide pour la faire calculer.

## Partir d’un EXE ou d’un APK

1. Dans l’analyse du jeu, choisissez le fichier que vous êtes autorisé à étudier. Consultez la méthode d’observation suggérée. Une adresse trouvée dans le fichier ne confirme pas une communication.
2. Choisissez une observation autorisée. Un serveur local ne reçoit que les données des clients configurés pour le joindre. Pour un téléphone Android, importez une capture autorisée de l’appareil si le PC ne voit pas le trafic. Le laboratoire reste utilisable avec les enregistrements existants et sans Npcap.
3. Dans **Inspecteur de paquets**, choisissez l’événement. Pour TCP, terminez d’abord l’enregistrement puis utilisez **Suivre le flux** et choisissez son sens. Cliquez sur **Révéler les octets**. Si les octets n’ont pas été conservés, une liste de métadonnées seule ne permet pas de retrouver le contenu.
4. Dans une trame complète, sélectionnez **Données applicatives** dans **Structure** pour écarter les en-têtes réseau si la couche est reconnue. Vous pouvez aussi sélectionner les octets à la souris ou avec Maj et les flèches. Sans sélection, la fenêtre chargée est utilisée.
5. Cliquez sur **Comprendre ce flux**. Les formats compatibles s’affichent dans l’accueil du laboratoire. Pour un profil existant, choisissez-le dans la liste, puis cliquez sur **Ouvrir**. Sinon, cliquez sur **Nouveau profil**. Le bouton **Source** permet de vérifier la référence et de revenir dans l’inspecteur.

## Créer votre propre structure

- Un **message** est une unité d’échange. Plusieurs messages peuvent voyager ensemble. Un seul peut arriver en plusieurs morceaux. Dans **Découpage → Configurer**, utilisez **Message unique** si vous avez déjà isolé exactement un message. Pour un préfixe de longueur, indiquez sa position, sa largeur et l’ordre des octets. Cochez la case appropriée si la longueur comprend aussi l’en-tête.
- Un **champ** est une partie du message. Dans **Structure**, décochez **Original**, sélectionnez une plage dans le lecteur HEX puis cliquez sur **+ Champ HEX**. Cela remplace le champ initial générique **data** s’il est seul et intact. Ensuite, les nouveaux champs s’ajoutent à la fin. Les flèches déplacent une ligne.
- Le **type** indique comment lire les octets. Essayez **UINT8** pour un nombre de 0 à 255, **UTF8** pour du texte, **BYTES** pour conserver des octets sans supposer de sens. **BE** signifie que les octets les plus forts viennent en premier, **LE** que les plus faibles viennent en premier.
- La **position** commence à zéro. Utilisez −1 pour continuer après le champ précédent. La **taille** compte les octets. Avec −1, un nombre prend sa largeur normale. Un texte ou une suite d’octets sans autre règle prend tout le reste.
- Pour une taille variable, ouvrez les réglages facultatifs du champ de texte. Dans **Taille selon le champ**, entrez le nom d’un entier déjà lu. Laissez la taille à −1 et le préfixe à 0. Un tableau accepte un nombre fixe ou le nom du champ donnant le nombre d’éléments.
- **STRUCT** regroupe des champs. Modifiez le premier enfant proposé et choisissez **+ Enfant** sur la ligne du parent pour en ajouter. Les positions explicites des enfants partent du début de leur parent.
- Avec **+ Type**, créez une autre définition. Donnez une constante à un champ si sa valeur permet de reconnaître le type. Le nom et la référence seuls ne suffisent pas. Laissez **Ce type seul** décoché pour vérifier les ambiguïtés entre définitions.
- **Décoder** relit l’exemple avec le profil. Le sélecteur au-dessus des valeurs choisit le message si l’exemple en contient plusieurs. Vérifiez les octets non découpés et les octets restants de chaque message. **Annoter** rattache une note à un champ provenant directement d’une sélection de l’inspecteur.

## Vérifier une hypothèse

Cliquez sur **Gérer** pour nommer le profil, puis **Enregistrer**. Dans **Tests et historique**, cliquez sur **Ajouter la sélection**. Donnez un nom à l’exemple, choisissez le groupe puis validez. Répétez avec d’autres plages ou utilisez **Groupe de l’inspecteur**.

| Groupe | Que choisir |
| --- | --- |
| Développement | Les exemples ayant servi à construire la structure. |
| Validation | Des exemples indépendants, encore jamais utilisés pour la construction. |
| Incompatible | Une entrée que la structure doit rejeter, par exemple un message tronqué. |
| Contre-exemple | Une observation permettant de remettre l’hypothèse en question. |

Sélectionnez plusieurs lignes avec Ctrl ou Maj. Sans sélection, le test porte sur tout le tableau. Notez votre hypothèse et ses limites, puis cliquez sur **Tester**. Le statut **Validé sur ce corpus** exige notamment deux exemples de validation distincts des exemples de développement. Un résultat positif ne prouve pas la signification d’un nombre dans le jeu. Une succession dans **Séquences** ne prouve pas qu’un message répond à un autre.

**Historique** permet de revoir un rapport et de rejouer ses exemples. **Associations** lie une version précise au projet, à une écoute ou à un client local. Les liens de session et de flux dépendent de la sélection d’origine. Le profil pourra aider à la lecture des événements conservés. Une erreur de lecture laisse les originaux intacts.

## Examiner une compression

Dans la démo, choisissez **GZIP → JSON** puis **Lire**. Dans **Formats**, cliquez sur **Examiner la source**. Une signature seule reste un indice. Sélectionnez la ligne GZIP réussie puis **Sortie** pour examiner les octets décompressés.

Pour essayer toute la chaîne, réglez **Découpage** sur **Message unique**, puis ajoutez **GZIP** et **JSON**, dans cet ordre, dans **Formats**. Chaque étape doit réussir. La sortie JSON contient `{"level":17}`. Le profil binaire Orbite peut toujours signaler **Invalide**, car cette sortie ne correspond ni à Beacon ni à Orbit. Les positions dérivées sont propres à la sortie. Utilisez **Annuler** trois fois pour revenir à la configuration initiale avant de continuer la démo.

## Conserver et partager

L’astérisque près du nom indique des modifications non enregistrées. Enregistrez avant de changer de projet ou de fermer la fenêtre. **Gérer** permet aussi de dupliquer le profil, de l’archiver ou de le supprimer. Pour restaurer un profil, cochez **Voir les archives**, ouvrez le profil, puis utilisez **Gérer → Restaurer**.

Dans **Import / Export**, la bibliothèque commune sert à réutiliser une copie dans un autre projet. Les imports JSON et ZIP créent un nouveau profil. Les exports privés JSON, Markdown, CSV et ZIP peuvent contenir vos noms, constantes et descriptions. Vérifiez-les avant de les transmettre. Pour un ZIP, sélectionnez explicitement les exemples synthétiques souhaités. Les captures originales restent exclues.

En cas d’erreur, vérifiez l’ordre des champs, les tailles, les constantes, les références précédentes et la disponibilité des octets. Le laboratoire ne déchiffre pas les communications. Une lacune, une contradiction ou une limite atteinte demande une autre sélection ou une nouvelle observation autorisée.
