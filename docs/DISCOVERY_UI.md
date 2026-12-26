# Découverte réseau dans le bureau

Version 3.0.0-dev.6. Le bouton **Assistant de découverte** de la vue d’ensemble ouvre le parcours guidé. Le menu **Découverte réseau** donne accès aux mêmes sources et aux vues détaillées. **Moniteur réseau** reste réservé aux écoutes et aux clients de test. Chaque projet conserve son propre historique.

## Essai local

1. Créez ou ouvrez un projet. Pour obtenir un rapprochement reproductible, analysez avec **Analyse du jeu** le [fichier JSON fourni](examples/discovery-client.json).
2. Dans **Découverte réseau**, choisissez **Démo locale** ou laissez la démonstration sélectionnée dans l’assistant. Elle produit dix paquets synthétiques, deux flux et un domaine réservé, sans ouvrir de connexion.
3. Examinez **Flux**, **DNS** puis **Carte réseau**. La carte porte sur la page courante. Ses commandes de zoom, déplacement et regroupement permettent d’ouvrir les paquets d’un flux.
4. Dans **Corrélations**, choisissez **Recalculer** si vous avez analysé le fichier après la capture. Sélectionnez une ligne puis **Preuve statique** pour voir les fichiers et les analyses concernés. **Voir le paquet** affiche le paquet témoin. **Paquets du flux** montre les autres paquets associés.
5. Avec **Lier à une enquête**, ajoutez une interprétation et une note. Seul le jugement humain change. L’indice, son origine et le niveau calculé restent consultables. Retrouvez la note dans **Investigation**.

Depuis **Adresses**, sélectionnez une adresse puis **Corrélations réseau** pour restreindre les résultats à son identifiant. Le changement de capture conserve cette restriction. **Effacer** retire les filtres.

## Importer

- **Importer un PCAP** est proposé dans la découverte, le projet actif et les sessions. Le dépôt d’un seul fichier dans la page de découverte ouvre la même demande d’autorisation. PCAP et PCAPNG sont vérifiés par leur contenu.
- Par défaut, le projet référence l’original et enregistre localement les observations. Conservez le fichier à son emplacement pour la reprise et l’export binaire. L’option de copie conserve les octets des trames, avec un coût de stockage supplémentaire. Elle exclut les blocs de secrets de déchiffrement.
- **Annuler l’import** interrompt la lecture et laisse les écritures acceptées se terminer. **Reprendre l’import** apparaît pour les fichiers éligibles. L’empreinte est vérifiée avant reprise.
- L’historique propose les 500 entrées les plus récentes. **Source, intégrité et compteurs détaillés** affiche la taille, la position, le SHA-256 disponible, le mode de stockage, la période, le nombre d’interfaces et les compteurs. Les heures sont locales. Les valeurs indisponibles restent signalées.
- Consultez **Protocoles**, **Interfaces**, **Erreurs**, **Noms**, **TLS** ou **Processus** selon la source. Une absence d’information ne prouve ni l’absence de trafic ni l’absence de pertes. Une négociation TLS ne révèle pas les messages chiffrés.

## Observer en direct

**Capture en direct** ouvre la liste des interfaces et l’état de Npcap. Aucun démarrage automatique. En l’absence du pilote, l’import et la démonstration restent disponibles. Le lien officiel [Npcap](https://npcap.com/) ouvre le navigateur uniquement sur demande.

1. Sélectionnez une interface disponible sur laquelle vous êtes autorisé à travailler.
2. Précisez le protocole et le port du service. Un même port peut servir plusieurs applications. Pour cibler davantage, activez les paramètres avancés et indiquez par exemple `udp and host 127.0.0.1 and port 23456` dans un laboratoire de bouclage. Seul le sous-ensemble numérique validé est accepté.
3. Limitez la durée et le volume. Les paramètres avancés comprennent la taille maximale des trames et la taille des segments. Le quota du projet reste applicable. La conservation des trames et les observations de processus Windows sont facultatives.
4. Confirmez le périmètre puis demandez le démarrage. **Figer la vue** suspend l’actualisation du tableau. Les compteurs et l’enregistrement continuent. **Arrêter la capture** interrompt la source.

Une capture directe et un import peuvent coexister. Chaque source dispose de son arrêt. Terminez les opérations avant de changer de projet. Lors d’un arrêt des écoutes, le bandeau **Sauvegarde en cours** indique le nombre d’événements en attente. La progression porte sur les écritures mesurables. La finalisation peut continuer après que ce nombre atteint zéro. Lors de la fermeture, une erreur laisse le message visible jusqu’à confirmation.

## Rechercher et partager

Les tableaux sont paginés par groupes de 100. La recherche porte sur les valeurs littérales enregistrées, avec 128 caractères au maximum. Les filtres avancés prennent des identifiants positifs, selon les colonnes disponibles. Le filtre de segment concerne notamment les paquets et les observations DNS ou TLS. Le changement de vue réinitialise ces filtres.

Les données privées du tableau sont masquées initialement hors démonstration. La carte possède son propre réglage. Le masquage et les filtres d’affichage ne retirent aucune donnée du stockage. Le détail de la source, les preuves et les enquêtes peuvent contenir des informations privées.

**Exporter** concerne la capture complète, y compris les lignes masquées ou filtrées. JSON, CSV et Markdown utilisent des alias. L’export brut requiert un accord supplémentaire et les octets nécessaires. PCAPNG est préférable pour plusieurs interfaces. Le fichier est recréé avec les métadonnées prises en charge. Des informations d’origine peuvent manquer, notamment les blocs inconnus. Choisissez un nouveau nom. **Supprimer** demande une confirmation et préserve le fichier d’origine.

Le bouton **Exporter pour Codex** produit l’archive de synthèse V5 du projet. Relisez tout export avant partage. L’interface ne transmet rien automatiquement.

## Contrôles reproductibles

Le test graphique `WorkspaceTest`, activé par `-Dotd.ui=true`, inclut `DiscoveryWorkflow` avec des entrées temporaires. Il exerce l’assistant, l’affichage bilingue, la carte, les filtres, le lien vers la preuve et l’enquête, la consultation pendant un import PCAPNG, la demande de consentement pour l’export brut, l’annulation d’un second import, la présence de l’option de reprise, la suppression avec préservation du fichier et la fermeture avec une écoute TCP de bouclage. Le journal `UI_DISCOVERY` mesure la latence de tâches JavaFX soumises depuis le thread de test, avec une pause de 25 ms entre sondes. Cette mesure ne représente ni la fréquence d’affichage ni les performances du pilote natif.

`DiscoveryTextTest` compare les quatre familles de traductions, sans repli de langue, et vérifie que chaque projection et colonne dispose d’un libellé. Les captures d’écran de recette restent dans `target/ui-checks` et sont exclues de la distribution.

La recette de développement sur copie isolée avec JDK 21 a validé trois tests sur trois via `./mvnw.cmd -o -B -ntp "-Dotd.ui=true" "-Dtest=WorkspaceTest,DiscoveryTextTest" test`. Le dernier essai a enregistré 100 000 trames synthétiques en 2 104 ms selon le compteur du moteur, sans rejet ni écriture incomplète. Les 94 sondes JavaFX ont donné un 95e centile de 0,69 ms et un maximum de 21,57 ms. Le test a constaté des lignes visibles pendant le traitement. La capture native et le glisser-déposer système ne font pas partie de cette recette.
