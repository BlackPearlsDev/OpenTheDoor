# Mes messages · 00.9.5

**Déposer → Analyser et observer → Lire les messages.** La [prise en main](QUICK_START_FR.md) décrit le premier essai. Restez dans Vue d’ensemble. Le menu latéral, les deux thèmes et les outils avancés restent disponibles.

## Un espace par projet

- En haut, vérifiez le projet courant. Un premier projet local est créé si nécessaire. Déposez un seul client ou dossier. En présence de plusieurs clients possibles, choisissez le fichier du jeu. Le dépôt seul n’ouvre aucune écoute.
- **Analyser et observer** lit les données du client, recherche les technologies et les adresses, choisit une méthode et vérifie ses prérequis. Une autorisation présente la cible exacte et les options de conservation. Si l’identité, l’interface ou la méthode manque, l’outil indique la prochaine action possible.
- Pendant le direct, les messages apparaissent au centre et la sélection est détaillée juste en dessous. Faites glisser la séparation pour modifier la hauteur de chaque zone. Les flèches sélectionnent une ligne. Tab et Maj + Tab passent d’une commande à l’autre. La console du bas s’agrandit et se réduit indépendamment.
- **Découvertes** rapproche les adresses du fichier, les destinations observées et les formats reconnus. Une adresse commune peut être partagée avec d’autres programmes. Les rôles restent des hypothèses.
- **Mode expert** laisse l’enregistrement actif. **Paquets bruts** ouvre tous les événements de la source. **Approfondir** vise la première contribution du bloc retenu. L’inspecteur, le suivi de flux, le laboratoire, le serveur et les preuves restent disponibles. **Parcours guidé** propose les [anciennes étapes](USER_JOURNEY.md) à titre facultatif.

## Comprendre une ligne

Le filtre porte sur la page de 512 lignes au maximum. **Figer la vue** laisse l’enregistrement actif. **Avant** et **Après** permettent de remonter dans l’historique puis de revenir. **Revenir au direct** affiche les nouvelles arrivées. Le moteur cherche le contexte TCP de chaque côté de la page. **Diagnostic** indique ses limites, les rejets avant stockage et le nombre de lignes masquées par le filtre. Un aperçu limité ne signale pas une perte réseau. L’inspecteur permet de retrouver les éléments d’origine. Une ligne peut représenter un document, un fragment, un bloc ou les seules informations de connexion. Une trame peut fournir plusieurs lignes et plusieurs trames peuvent constituer une seule ligne. L’heure est celle de l’événement qui contribue au premier octet. La taille décrit les octets source du bloc, y compris son enveloppe lorsque le contenu est décompressé. Le compteur d’enregistrement mesure les événements d’origine.

[Application](APPLICATION_IDENTITY.md) indique le propriétaire local. Utilisez **Détails** pour vérifier sa provenance. Les filtres d’application, de sens et de format se combinent avec la recherche dans la page. Le compteur des applications non vérifiées est cliquable. Pour un bloc inconnu, **Voir les données brutes** reste facultatif. **Envoyés** et **Reçus** se rapportent à l’appareil identifié ou à l’écoute locale. **A → B** et **B → A** décrivent les côtés d’un flux observé. A ou B peut désigner indifféremment un client ou un serveur. Le filtre **Inconnus** peut inclure des blocs **Binaires**. Les acquittements TCP sans contenu sont masqués quand les en-têtes sont disponibles. En mode connexion, la vue regroupe les renseignements TCP par flux et par sens lorsque les octets manquent.

[Lecture automatique](AUTOMATIC_PACKET_ANALYSIS.md) · [Confidentialité](CAPTURE_PRIVACY.md) · [Compatibilité des émulateurs](EMULATOR_COMPATIBILITY.md)

## Essais et confidentialité

L’application conserve dans le projet l’analyse, la source et les données autorisées. La liste montre jusqu’à 1 000 observations référencées dans cet espace. Le nombre de messages correspond à la dernière fenêtre analysée. Les observations antérieures restent accessibles par l’inspecteur. L’identifiant technique est disponible dans les découvertes. Les résultats dérivés sont recalculés à partir des données sauvegardées. Une capture externe conservée par référence exige toujours son original intact.

L’accord de répétition reste en mémoire. Un clic sur **Nouvel essai** relance la préparation. Une nouvelle confirmation est demandée si la cible, le filtre, l’interface, le jeu ou la version changent. La liaison Android et les autorisations du système restent obligatoires. Lors d’un nouveau dépôt du même chemin, l’empreinte doit aussi concorder. Changer de projet, rouvrir l’application ou consulter une autre session ne vaut jamais autorisation de démarrer.

Les aperçus et les résumés à partager sont filtrés. Les valeurs suspectes sont masquées dans le détail, avec une détection forcément imparfaite. **Données sensibles** demande un accord local pour montrer davantage de valeurs de cette observation. **Copier** place le texte affiché dans le presse-papiers du système. Les anciens octets écartés restent indisponibles.

**Exporter pour Codex** produit un ZIP local `openthedoor.simple/2` pour l’analyse et la page entière, lignes filtrées comprises. Les statistiques par application et destination utilisent des alias. L’archive indique la confiance, les origines, les étapes de reconstruction, les formats, les limites et les données protégées. Sélectionnez une ou plusieurs lignes avec Ctrl + clic pour ajouter leurs résumés filtrés. Le contenu lisible exige un choix supplémentaire et une confirmation. Vérifiez le [risque de divulgation](CAPTURE_PRIVACY.md) avant tout partage. Le format V8 reste disponible en mode expert.
