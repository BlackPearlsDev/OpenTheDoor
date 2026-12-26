# Inspecter les échanges d’un jeu

OpenTheDoor 3.0.0-dev.7 • Guide de l’interface de bureau

## De l’EXE ou de l’APK aux premiers paquets

1. Dans **Vue d’ensemble**, cliquez sur **Analyser un EXE ou un APK** ou déposez un client de jeu autorisé. L’analyse lit le fichier localement sans l’exécuter.
2. Dans **Analyse du jeu**, lisez la proposition puis ouvrez **Observer ce client**. Vérifiez la cible, le transport et le port. Une adresse peut désigner les mises à jour ou les statistiques. Un port habituel reste une hypothèse tant qu’aucun échange ne l’a confirmé.
3. Choisissez la méthode adaptée dans le tableau ci-dessous. Pour le direct, vérifiez tout le périmètre avant d’autoriser l’enregistrement. Si vous avez besoin des données brutes et le droit de les conserver, cochez **Conserver les octets privés pour la vue HEX et le suivi du flux**. Une session enregistrée sans octets restera consultable par ses métadonnées.
4. Cliquez sur **Démarrer la capture**, **Lancer l’écoute** ou **Choisir un PCAP ou PCAPNG**. Pour un test en direct, attendez que l’outil soit prêt puis lancez vous-même le client de test. Faites une seule action identifiable, par exemple ouvrir un menu qui interroge le serveur.
5. Dans **Inspecteur de paquets**, vérifiez le nombre de lignes, l’heure, le sens et la taille. **Figer la vue** suspend l’actualisation de la liste. **Arrêter** termine l’enregistrement. Attendez la fin de la sauvegarde pour reconstruire un flux TCP.

| Situation | Méthode | Point à vérifier |
| --- | --- | --- |
| Le client contacte déjà un serveur | Capture ciblée | Choisissez la bonne connexion et le port. Ajoutez l’adresse IP connue pour limiter les autres échanges. La capture directe nécessite Npcap. |
| Le client de test est configuré pour joindre votre ordinateur | Écoute locale de test | Vérifiez l’adresse de boucle locale et le port dans la configuration de votre client de test. Ouvrir une écoute ne redirige aucune connexion. |
| Il s’agit d’un APK | Importer une capture autorisée | Utilisez un PCAP ou un PCAPNG de votre appareil de test. Le PC n’observe pas forcément le trafic de l’appareil ou de l’émulateur. |
| La cible est inconnue ou douteuse | Cible à vérifier | Examinez les preuves de l’analyse et la configuration de test. Vous pouvez aussi importer une capture existante ou pratiquer avec la démo. |

Une capture vide peut correspondre à une autre connexion, à un port différent ou à une période sans échanges. Vérifiez ces éléments avant d’élargir le périmètre. Pour HTTPS, TLS, WSS ou QUIC observés passivement, les données protégées restent chiffrées. L’outil ne déchiffre aucun secret de session.

## Essai guidé sans client et sans Npcap

Ouvrez **Inspecteur de paquets → Démo hors ligne**. Chaque clic crée un nouvel enregistrement synthétique de 18 trames dans le projet courant. La démo contient volontairement des données partielles. Les octets restent masqués jusque **Révéler les octets**.

1. Sélectionnez une ligne du flux **1**, cochez **Révéler les octets**, puis cliquez sur **Suivre le flux**. L’aller contient 250 octets et le retour 54. Une retransmission répète 38 octets. Vérifiez que le résumé du sens A → B indique un flux continu. Un fragment HTTP partiel dans une trame peut appartenir à un message complet dans le flux.
2. Dans **Structure**, repérez les deux requêtes HTTP. Cliquez sur la plage de la première, puis ouvrez **Comparer → Mémoriser A**. Cliquez sur la seconde et choisissez **Comparer → Comparer A et B**. La comparaison par position convient aux plages de même taille. L’option d’alignement aide à repérer les insertions et suppressions. Si la limite de calcul impose une comparaison par position, le résultat porte le code `POSITION_LIMIT`.
3. Dans **Chercher**, choisissez **Flux reconstruit**, le sens A → B et **Texte**. Cherchez `POST /move`. Sélectionnez un résultat puis **Voir les octets**. Une correspondance ne traverse jamais une lacune.
4. Dans **Annoter**, rattachez une note à une enquête. Décrivez ce que vous voyez et indiquez séparément ce que vous supposez. **Groupes** sert à réunir des exemples et à comparer leurs plages communes et variables. Une répétition suggère une piste sans établir le sens d’un champ.
5. Revenez aux paquets. Si la liste est filtrée, choisissez **Tous les flux**. Suivez le flux **13**. Dans **Expert**, essayez le découpage `U16_BE` sur l’aller puis la décompression GZIP sur le retour. Le flux **17** présente une lacune de cinq octets. Vérifiez la coupure dans **Résumé** et les zones dans **Structure**.
6. Dans **Exporter**, choisissez **Exporter pour Codex V6** pour préparer un partage du projet. Les octets bruts, les notes et les flux reconstruits en sont exclus. Relisez le contenu avant envoi. L’action **Enregistrer la sélection privée en BIN** écrit des octets potentiellement sensibles dans un fichier distinct.

La barre du flux positionne les octets disponibles en vert ou bleu, les trous en orange et les conflits en rose. Cliquez pour changer de position. Une zone grise après 4 096 plages indique la limite de la carte. La navigation par décalage et la lecture progressive restent disponibles. La couverture d’une direction peut atteindre 100 % même si son début manque.

Utilisez **Explorer** sur les octets sélectionnés pour consulter la proportion imprimable, l’entropie et les indices de découpage ou de compression. Une entropie élevée ne prouve aucun chiffrement. Dans une trame, sélectionnez **Données applicatives** pour écarter les en-têtes avant ce calcul.

## Lire une capture ou une écoute existante

Choisissez un enregistrement dans la liste du haut. Vous pouvez aussi ouvrir l’inspecteur depuis une ligne de **Découverte réseau**, un événement du **Moniteur réseau** ou une session. Le bouton **Ce flux seul** limite la vue à une communication. Utilisez les flèches de la liste pour parcourir les données par pages de 100 lignes. Le tri d’une colonne concerne la page chargée.

- **Résumé** rassemble les observations et les limites. Une couche réseau reconnue ne garantit pas la validité du message applicatif.
- **Structure** relie les champs reconnus aux plages d’octets correspondantes. Dans une trame, **Données applicatives** sélectionne la charge utile disponible. Dans un flux, les zones et les fragments sources sont répertoriés à partir de la fenêtre chargée, jusqu’à 128 références de chaque type. Ouvrez un fragment source pour examiner sa trame d’origine.
- **Valeurs** propose plusieurs lectures des octets sélectionnés, dont les entiers signés et non signés, les flottants, les ordres d’octets, le texte et les valeurs binaires. L’interprétation commence au premier octet choisi et porte sur 512 octets au maximum.
- **Expert** applique le décodeur, la décompression ou le découpage à la sélection. Sans sélection, la fenêtre chargée sert d’entrée. Pour du HTTP, sélectionnez les données applicatives ou le flux. Le décodeur affiche un aperçu du premier corps disponible. Le dernier profil de découpage est mémorisé par projet. Le résultat reste une hypothèse. Les aperçus textuels ont une limite de 1 024 octets et l’arbre de décodage de 256 éléments par opération.

Pour le suivi TCP, double-cliquez sur une ligne ou utilisez **Suivre le flux**. La chronologie mêle les deux sens dans l’ordre d’enregistrement. Les deux couleurs et les flèches distinguent les sens. En capture, A → B désigne le premier sens observé. Les rôles client et serveur peuvent rester inconnus. Les écoutes locales indiquent ces rôles quand ils sont connus. Les offsets sont indépendants pour chaque sens et commencent à zéro. Cliquez sur un segment pour retrouver sa plage reconstruite puis sur **Voir l’original** pour contrôler les données reçues. L’aperçu affiche jusqu’à 96 octets reconstruits par segment.

Le résumé distingue continuité, début ou fin inconnus, lacunes, recouvrements et conflits. En cas de conflit, la reconstruction montre le premier octet observé. Consultez les originaux avant d’en tirer une conclusion. La lecture s’arrête à la première lacune. La flèche de droite de la vue HEX permet de reprendre après une zone manquante. Les datagrammes UDP restent indépendants. Une écoute TCP enregistre des lectures applicatives, sans les numéros de séquence ni les retransmissions de la couche réseau.

## Sélection, affichage et confidentialité

- En **HEX**, cliquez sur un octet ou sur son caractère ASCII. Faites glisser, utilisez Maj + clic ou Maj + flèches pour étendre la sélection. **Fenêtre** sélectionne tous les octets chargés. Choisissez 8, 16 ou 32 octets par ligne. Le sélecteur HEX, ASCII ou UTF-8 change la représentation. Un point ou un caractère de remplacement peut signaler une valeur non imprimable ou une séquence de texte coupée.
- Dans **Offset**, entrez une position décimale ou hexadécimale comme `0x20`, une taille facultative après le signe +, puis **Aller**. La lecture usuelle porte sur 16 Kio. Une sélection explicite peut atteindre 1 Mio. Les flèches de la vue HEX changent de fenêtre.
- Choisissez HEX, HEX compact, Base64, texte UTF-8 valide, tableau d’octets ou JSON, puis **Copier**. Le presse-papiers du système peut être lu par d’autres applications. Les recherches, notes, comparaisons et exports privés demandent une action explicite.
- **Chercher** peut viser la source entière, les événements du flux ou un sens du flux reconstruit. Les dates avancées s’expriment en millisecondes Unix. La recherche HEX accepte `??` pour un octet inconnu. Le dialogue affiche au maximum 500 résultats.
- Le signe **+** en haut à droite du tableau choisit les colonnes. Faites glisser les limites d’en-tête pour les redimensionner. Les séparateurs règlent le tableau, les détails et le journal. **Masquer le journal** libère de la place sur un petit écran.
- L’application mémorise la disposition. L’autorisation **Révéler les octets** est réinitialisée en changeant d’enregistrement ou en quittant l’inspecteur. Un fichier importé par référence doit rester disponible et intact. Si le contrôle échoue, l’inspection des octets de cette référence est bloquée.

Voir également le [guide Windows](USER_GUIDE_FR.md) pour les modes de capture, la confidentialité et les protocoles disponibles.
