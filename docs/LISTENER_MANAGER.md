# Moniteur réseau et gestion des écoutes

## Essayer un échange sur cet ordinateur

1. Dans **Vue d’ensemble**, choisissez **Essayer un exemple**. Lisez la demande d’enregistrement des données fictives.
2. OpenTheDoor crée une écoute TCP sur `127.0.0.1`, demande un port disponible au système et vérifie l’écho d’un exemple. Dans **Données**, sélectionnez une ligne pour voir les octets enregistrés. Comparez les deux sens.
3. Dans **Écoutes**, sélectionnez cette écoute. Choisissez **Client de test** pour transmettre un autre exemple sans secret ou **Arrêter** pour libérer le port. L’option d’enregistrement utilisée pour la démo appartient à cette session.
4. Dans **Historique**, ouvrez une session pour relire ses données. **Sessions** retrouve aussi les sessions anciennes, y compris si leur configuration a été supprimée.

La démonstration vérifie le fonctionnement local. Elle ne prouve aucune compatibilité avec un autre logiciel.

## Créer et gérer des écoutes

Dans **Moniteur réseau → Écoutes**, choisissez **Nouvelle écoute**. Donnez un nom explicite, choisissez le transport et laissez le port à **0** pour éviter de réserver un port fixe. Après le démarrage, relevez le port attribué dans le tableau. La valeur demandée reste celle des paramètres.

| Transport | Réglage initial conseillé | Point à vérifier |
| --- | --- | --- |
| TCP | Renvoi des données de test | Une lecture de flux peut regrouper ou découper des messages. |
| UDP | Renvoi des datagrammes | Un correspondant expire après une période d’inactivité. |
| HTTP | Route de test explicite, par exemple GET sur `/example` | Le code par défaut s’applique si aucune réponse ne correspond. |
| HTTPS | Route HTTP et fichier serveur PKCS#12 | Vérifier le nom et les dates du certificat. |
| WS | Chemin `/ws` identique des deux côtés | Vérifier la négociation WebSocket. |
| WSS | Chemin `/ws` et fichier serveur PKCS#12 | Vérifier la négociation TLS puis WebSocket. |

Les réglages avancés permettent d’indiquer une adresse IP locale, une description, le délai en secondes, le nombre maximal de connexions, la limite en octets et la version de TLS lorsque le transport l’utilise. Conservez `127.0.0.1` pour vos essais sur le PC. Une autre interface peut exposer le service à d’autres machines. Vérifiez le réseau autorisé avant de confirmer.

Pour HTTP, **Réponses HTTP** accepte jusqu’à 16 routes distinctes par couple méthode et chemin, avec 1 Mio au total. Indiquez le code, le type de contenu et le corps UTF-8 ou hexadécimal. Réservez le dossier statique à des fichiers publics fictifs. Les paramètres et corps de réponse configurés sont conservés localement. Évitez les secrets et les répertoires personnels. La procédure de génération, d’import et d’export public est décrite dans le [guide TLS](TLS_CONFIGURATION.md).

- Enregistrez puis démarrez l’écoute. Les paramètres sont propres au projet. Rouvrir le projet ne démarre aucun serveur.
- Utilisez Ctrl ou Maj pour une sélection multiple. Les boutons de démarrage et d’arrêt visent les lignes admissibles. Redémarrer requiert une sélection entièrement en cours. **Tout démarrer** et **Tout arrêter** s’appliquent aux écoutes gérées du projet.
- Un démarrage peut échouer indépendamment des autres. Consultez la ligne en échec et lancez **Diagnostic**. Si le port est occupé, choisissez 0 ou un autre port libre.
- Arrêtez une écoute avant de la modifier ou de la supprimer. Dupliquer crée un autre identifiant. Deux copies sur le même port TCP fixe peuvent entrer en conflit.
- Le changement de projet nécessite l’arrêt des écoutes. La fermeture de l’application demande l’arrêt de toutes les écoutes et la vidange du stockage.

L’onglet **Écoute rapide** conserve les réglages historiques TCP et HTTP. Il possède son propre bouton d’arrêt et ses propres compteurs. Le récapitulatif du moniteur couvre les écoutes gérées. Les sessions des deux parcours restent accessibles via **Sessions**.

## Examiner les échanges

**Connexions** permet de filtrer par écoute, adresse, état ou numéro, puis de trier les colonnes. Sélectionnez une ligne pour lire les deux adresses, les volumes, la durée et les informations TLS disponibles. **Données** limite la vue à ce correspondant. **Ouvrir la session** retrouve aussi les autres connexions. La déconnexion manuelle concerne les connexions actives orientées flux.

**Console** affiche les événements récents des écoutes gérées. La fenêtre est limitée à 1 500 entrées. Figer la vue garde la capture active. Les lignes sorties de cette fenêtre ne comptent pas comme des pertes du stockage. Vérifiez séparément le nombre de données en attente, incomplètes ou rejetées. La copie reprend la ligne affichée et peut contenir le nom de l’écoute. Le CSV reprend les lignes filtrées, avec des alias, des temps relatifs et aucun contenu brut.

L’enregistrement brut est désactivé par défaut. Activez-le avant le démarrage uniquement pour un essai autorisé sans secrets et vérifiez la confirmation. Sans enregistrement, les octets d’une session passée ne peuvent pas être reconstitués. Le format proposé par le détecteur reste une hypothèse.

## Relier une adresse à une observation

Dans **Adresses**, ouvrez une découverte. **Préparer un test local** propose un transport à vérifier et conserve la boucle locale. Il n’y a ni appel vers l’adresse détectée ni redirection. Sélectionnez une source, examinez la preuve, puis utilisez **Lier une session** pour épingler une hypothèse avec cette découverte et une des 100 dernières sessions. Une ancienne analyse dépourvue de preuves structurées peut nécessiter une nouvelle analyse locale.

Depuis **Investigation**, ouvrez la session liée. Dans **Données** ou **Sessions**, sélectionnez un événement enregistré et liez-le à l’hypothèse. Le numéro de l’événement reste associé à sa session. Confrontez les observations avant de modifier manuellement le statut. Aucune association ne confirme à elle seule une interprétation.
