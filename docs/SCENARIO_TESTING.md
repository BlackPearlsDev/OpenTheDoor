# Tests et simulation d’un scénario

Dans **Serveurs → Démarrer → Démo Orbite**, choisissez **Enregistrer** puis **Tests → Lancer les tests**. Les neuf cas couvrent READY, PING, INC et GET, lecture à zéro, BYE, expiration, type inconnu, erreur volontaire et trame incomplète. Les [octets attendus](SERVER_BUILDER_USER_GUIDE_FR.md) sont indépendants du calcul du moteur. Modifiez une réponse pour vérifier que le test signale la différence.

Dans **Simulateur**, choisissez un exemple ou fournissez une trame. Le mode HEX inclut tous les octets. En mode texte, le modèle TCP applique le découpage. L’horloge est en millisecondes et peut être réglée avant chaque événement. Choisissez l’état initial et les variables avant de commencer. Relancez un événement pour continuer la même session, ou arrêtez et réinitialisez pour repartir de zéro. **Pas à pas** exécute un bloc, **Pause** suspend la progression automatique. Double-cliquez sur une transition pour atteindre le bloc dans l’éditeur. Les aperçus montrent jusqu’à 1 024 octets par réponse. Aucun socket n’est nécessaire.

## Construire un test

Ajoutez un cas, un nom unique, un état, des variables facultatives sous forme `nom=valeur` et une attente maximale en millisecondes. Ajoutez les événements dans l’ordre et au moins un contrôle. Les boutons de liste permettent de modifier, déplacer vers le haut et retirer une ligne. Pour chaque entrée, précisez l’écoute, l’événement, le message et l’horloge. Les champs HTTP comprennent la méthode, le chemin, les paramètres et les en-têtes de test. Évitez les secrets. Enregistrez le serveur pour conserver la suite et les résultats des exécutions suivantes.

Un `Fixture` contient `name`, `state`, `initial`, `events`, `checks` et `maxMillis`. Un `Input` contient `listener`, `event`, `body`, `method`, `path`, `query`, `headers`, `binary` et `now`. Les horloges sont croissantes ou égales. Chaque cas démarre une nouvelle instance isolée et utilise une session pour ses événements. Les événements de connexion et de déconnexion doivent être demandés explicitement. Les attentes virtuelles cumulées doivent respecter `maxMillis`. Le temps de calcul mesuré en microsecondes inclut la compilation du cas et ne décide pas de son succès.

Chaque contrôle précise `kind`, `key` et `value`. Pour les contrôles sans clé, laissez `key` vide.

| Contrôle | Critère |
| --- | --- |
| TEXT, HEX | Égalité complète avec la dernière réponse du dernier événement, découpage compris. Dans le formulaire texte, saisir `\r\n` pour CRLF |
| JSON | Structure et valeurs de la dernière réponse, ordre des listes conservé. Nombres comparés en décimal |
| HTTP | Statut explicite de la dernière réponse HTTP |
| MESSAGE | Nom du message entrant décodé par le profil |
| STATE, STATUS, ERROR | État, verdict `OK`, `UNKNOWN` ou `ERROR` et code d’erreur final |
| VAR, NUMBER | Texte exact ou égalité numérique de la variable `key` |
| PRESENT, ABSENT | Existence de la variable ou du chemin JSON `/objet/liste/0` dans la dernière réponse. Une clé JSON nulle existe |
| REPLIES | Nombre de réponses produites sur tous les événements du cas |

Une erreur finale doit être attendue explicitement. Une erreur ou fermeture suivie d’une autre entrée du même cas échoue. Une suite vide, invalide ou interrompue n’est jamais validée automatiquement. Les comparaisons utilisent les octets complets. Le rapport privé conserve des aperçus limités à 360 caractères. Au plus 128 cas, 128 événements par cas, 1 024 événements au total et 32 contrôles par cas. Les simulations ne modifient ni les compteurs persistants du serveur ni ses captures.

Le simulateur vérifie les réponses prévues par le graphe. L’adaptateur réseau ajoute le comportement de transport, notamment 404 quand aucune réponse HTTP n’est prévue, les délais réels, la gestion TLS, le découpage des lectures TCP et les erreurs de livraison. Les tests réseau avec clients indépendants complètent donc la suite hors ligne.
