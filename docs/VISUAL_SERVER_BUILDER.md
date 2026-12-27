# Éditeur visuel de serveurs · 3.0.0-dev.9

Pour un premier essai, suivez le [guide utilisateur](SERVER_BUILDER_USER_GUIDE_FR.md). Le module **Serveurs** manipule un brouillon privé du projet actif. L’assistant, les modèles et les formulaires construisent des objets `Scenario.Server`. Le simulateur, les tests et la compilation avant démarrage utilisent la même définition. Une écoute déjà ouverte reste attachée à la version lancée.

## Construire un scénario

1. Dans **Serveur**, configurez une écoute, son transport, son port et son délai d’inactivité. L’adresse est limitée à `127.0.0.1`. Utilisez `0` pour faire choisir un port libre. Le champ Chemin sert notamment à WebSocket. En HTTP, configurez le chemin de chaque requête dans son bloc événement.
2. Dans **Éditeur visuel**, cliquez sur **+ Scénario**. Choisissez un identifiant unique, un nom, l’écoute et la priorité. Pour un événement donné, la priorité la plus élevée l’emporte. Le validateur refuse les déclencheurs ambigus de même priorité.
3. Cliquez sur **+ Bloc → Événements → Message reçu**. Laissez les filtres vides pour accepter les messages admissibles de cette écoute. Ajoutez un bloc **Condition** avec `${text}`, **Égal à**, `PING`. Pour un profil, vous pouvez filtrer par définition de message et utiliser une valeur décodée comme `${field.kind}`.
4. Ajoutez un bloc **Répondre** en texte avec la valeur `PONG`, puis **Terminer le scénario**. Chaque bloc peut être déplacé par glisser-déposer. Les coordonnées sont modifiables dans le formulaire.
5. Sélectionnez l’événement et cliquez sur **Relier**. Pour la sortie **Suite**, choisissez la condition et appliquez. Répétez pour relier **Oui** à la réponse, **Non** à la fin et la réponse à la fin. Vous pouvez aussi appliquer le mode de sélection dans le graphe puis cliquer sur la cible.
6. Cliquez sur **Valider**, puis utilisez le simulateur et les tests. Un message différent doit rester sans réponse sur ce chemin. Si vous avez ajouté ce scénario à un modèle qui répond déjà, vérifiez les déclencheurs concurrents.

Chaque sortie accepte une cible. Une nouvelle liaison remplace la précédente. Le choix **Supprimer la liaison** libère la sortie. Les événements servent de racines, les commentaires sont indépendants. Une connexion créant un cycle est refusée dès sa saisie. Les autres incohérences, notamment les blocs inaccessibles ou les sorties manquantes, apparaissent dans le sélecteur de diagnostics. Cliquez sur **Localiser** pour revenir au bloc ou au panneau concerné. Le brouillon peut être enregistré en cours de travail. Une erreur de compilation empêche l’exécution.

## Naviguer dans le graphe

Les raccourcis ci-dessous s’appliquent quand la zone graphique a le focus. Pour atteindre un bloc au clavier, saisissez son identifiant ou son contenu dans le champ de recherche et appuyez sur Entrée. Passez ensuite au canevas avec Tab. Les boutons restent utilisables au clavier.

| Geste | Effet |
| --- | --- |
| Glisser le fond | Parcourir un graphe plus large que la fenêtre |
| Ctrl + molette, boutons − et + | Zoom de 25 à 200 %. Le pourcentage rétablit 100 % |
| Clic, Maj + clic ou Ctrl + clic | Sélection simple ou multiple |
| Ctrl + A | Sélectionner le scénario affiché en entier |
| Flèches, avec Maj pour un déplacement plus grand | Déplacer la sélection |
| Entrée ou double-clic | Modifier le bloc |
| Ctrl + L | Choisir la sortie et la cible d’un bloc |
| Échap | Annuler le choix de cible ou vider la sélection |
| Ctrl + C, Ctrl + V, Ctrl + D | Copier dans l’éditeur, coller ou dupliquer, avec les liens internes |
| Suppr | Retirer les blocs sélectionnés et leurs liens |
| Ctrl + Z, Ctrl + Y | Annuler ou rétablir les modifications du brouillon |
| Ctrl + F | Accéder à la recherche |

Dans **Plus**, l’alignement vertical regroupe les blocs sélectionnés sur une colonne. **Réorganiser** répartit les blocs par profondeur. Un brouillon incomplet peut demander un repositionnement manuel. La grille aimante les déplacements par pas de 12 unités. Zoom et grille suivent les préférences locales. **Enregistrer** conserve les coordonnées dans la définition versionnée. La copie de blocs est interne à l’éditeur et se vide au changement de serveur ou à la reconstruction de la page.

## Réponses, profils et données

- Sans profil, le formulaire d’écoute propose les règles de découpage du labo. TCP nécessite une règle de délimitation. Les autres transports sans profil utilisent `SINGLE`.
- Une écoute avec profil emporte un instantané de la révision choisie, y compris le découpage. L’évolution ultérieure du profil ne modifie pas le serveur. Changez explicitement la version, vérifiez le sens des messages et rejouez les tests. Le transfert depuis le labo prépare un chemin sans réponse.
- Le bloc **Répondre** propose texte, JSON, XML, HEX, écho et profil. Le formulaire de profil liste les champs simples obligatoires. Pour les structures complexes, utilisez la [définition déclarative](SCENARIO_DEFINITION_FORMAT.md) et contrôlez le résultat dans le simulateur. L’aperçu statique indique la taille et jusqu’à 96 octets en HEX. L’écho et les références dynamiques nécessitent une entrée de simulation.
- **Charger un fichier de test** lit au maximum 64 Kio de données synthétiques sélectionnées explicitement et les incorpore en HEX. Aucun chemin n’est chargé au moment de la réponse. Les octets font partie de la définition exportable.
- **États et variables** montre les transitions possibles depuis un événement ou le changement d’état précédent. `*` indique un état de départ non filtré. Les conditions peuvent rendre certaines transitions impossibles. Cliquez sur la ligne d’un bloc pour examiner son chemin exact.
- Les variables de message et de session ont des durées distinctes. Les variables globales sont partagées dans une instance. L’option **Relire et enregistrer les variables persistantes** pilote la reprise des valeurs persistantes. Gardez cette option désactivée pour repartir des valeurs initiales.

La [référence des blocs](SCENARIO_NODE_REFERENCE.md) détaille les paramètres, les types, les opérateurs et les limites. Il n’existe pas de nœud de commande système. La déduction de règles métier à partir de captures, la génération automatique de réponses observées et l’exécution de clients importés sont exclues.

## Vérification de l’interface

Le parcours `ServerWorkflow`, appelé par `WorkspaceTest` avec `-Dotd.ui=true`, utilise un projet temporaire. Il couvre notamment l’assistant, la création d’un second scénario, les liaisons, l’édition de réponses, la validation, les versions, les deux thèmes, le simulateur, la suite Orbite et le transfert depuis le labo. Le contrôle réseau ouvre explicitement un port éphémère local, envoie READY et PING dans la même écriture, vérifie les deux réponses puis arrête l’instance. Les captures de l’interface sont produites dans `target/ui-checks`.
