# Audit de l’interface 00.9

La référence est l’application Windows 3.0.0-dev.9 livrée. Une fenêtre JavaFX de 1 280 × 720, avec 1 264 × 681 de surface utile, a été ouverte en français sombre sur un profil vierge. Le passage par les treize rubriques, les onglets et la démonstration a produit **46 captures** avant les changements. L’examen porte sur les écrans réellement affichés et les choix qu’ils présentent. Les captures n’incluent ni le bureau Windows ni une installation de jeu.

Le bouton orange de l’accueil ne suffit pas à guider une personne qui ne sait pas encore si son jeu utilise ce PC, un serveur distant ou un appareil Android. Sur l’exemple analysé, le bouton d’observation existait déjà. L’ouverture du dialogue exposait encore le choix du transport, de la méthode, de l’adresse, du port et de l’autorisation. Même avec des paramètres prêts, l’ouverture du dialogue, la case d’autorisation puis le démarrage étaient trois actions distinctes. Cette lecture des commandes de la version initiale est distincte du [comptage automatisé de la nouvelle version](USABILITY_TESTS.md).

## Observations par rubrique

| Écran de départ | Difficulté observée | Décision |
| --- | --- | --- |
| [Vue d’ensemble](ux/00.9.1/before/overview.png) | Les deux invitations à essayer un exemple, les compteurs à zéro et le journal se disputent l’attention. | Le dépôt devient l’action principale. Le choix de fichier, la démonstration et la reprise ont des rôles distincts. |
| [Projets](ux/00.9.1/before/projects.png) | La suppression, la duplication, les notes et l’import sont voisins du choix du projet. | Le projet actif et la reprise sont au premier plan. La création simple demande un nom. Maintenance et suppression passent par la gestion avancée. |
| [Analyse du jeu](ux/00.9.1/before/analysis.png) | L’accueil est répété avec les réglages et analyseurs externes. Le dépôt lance la lecture immédiatement. | Le choix précède l’analyse. Une synthèse présente les indices, la couverture et le bouton pour observer. |
| [Adresses](ux/00.9.1/before/endpoints.png) | Six colonnes vides et des actions désactivées ne décrivent aucune suite. | L’écran vide ramène au fichier. Après analyse, cinq adresses sont affichées avec leur rôle possible et leur port. La liste complète reste accessible. |
| [Investigation](ux/00.9.1/before/investigation.png) | La rédaction d’une hypothèse et l’association de preuves arrivent avant les faits. | Le bilan relie indices, dernier échange, correspondances et historique des essais. Un projet vide propose l’analyse. |
| [Comparer les versions](ux/00.9.1/before/comparison.png) | Le message exige deux analyses et le retour à l’analyse ajoute une étape. | Le choix du client est direct. Deux résultats disponibles donnent accès aux sélecteurs puis à la comparaison. |
| [Moniteur réseau](ux/00.9.1/before/listener.png) | Six onglets, des compteurs nuls et une série de commandes précèdent le choix de méthode. | Un test sur ce PC explique qui doit envoyer les messages. Le plan du jeu et les réglages restent accessibles. |
| [Découverte réseau](ux/00.9.1/before/discovery.png) | Le choix entre plusieurs sources et les filtres vides supposent une connaissance des interfaces. | Le premier choix ouvre un enregistrement autorisé. Une observation en direct part des indices du jeu. |
| [Inspecteur de paquets](ux/00.9.1/before/inspector.png) | Les commandes d’analyse, les filtres et deux panneaux d’octets sont proposés sans source. | Le débutant choisit une source ou un client. Les premières lignes ouvrent un événement précis, avec octets masqués. |
| [Protocol Lab](ux/00.9.1/before/lab.png) | Les versions, le format JSON et les réglages de structure apparaissent avant le premier décodage. | Une lecture réelle donne Nova et le niveau 17. Le laboratoire détaillé reste à un clic. |
| [Serveurs](ux/00.9.1/before/servers.png) | Le graphe, les variables, les transports et les tests sont visibles avant le premier échange. | Une simulation PING et PONG explique le rôle du serveur. L’éditeur et les écoutes restent séparés. |
| [Sessions](ux/00.9.1/before/sessions.png) | La liste vide, ses colonnes de suivi et ses actions de gestion n’indiquent pas comment créer une session. | Le guide propose un essai local ou la consultation des enregistrements. Une session existante conduit à l’inspecteur. |
| [Diagnostic](ux/00.9.1/before/doctor.png) | Un port prédéfini et une adresse d’émulateur sont affichés même sans jeu. | Le logiciel distingue la présence des outils, l’état de la source, les causes possibles et les contrôles à faire. |

## Détails des sous-écrans

- **Projets et investigation.** Les contrôles de fichiers, du stockage et de la chronologie vide ont de grandes surfaces sans résultat. Les éléments désactivés sont difficiles à distinguer du fond. Les états vides doivent nommer le prérequis.
- **Résultats de l’exemple.** Synthèse, fichiers, technologies, chaînes et preuves proposent des points de vue différents. Les preuves individuelles restent indispensables pour confirmer une adresse. Elles deviennent le second niveau de lecture.
- **Réseau.** Connexions, console, données, client de test et écoute rapide demandent de connaître la différence entre recevoir et observer. Les commandes basses imposent du défilement quand le journal est ouvert.
- **Inspecteur.** Résumé, structure, valeurs et export laissent peu de place aux données sur écran court. Le simple choix de la première ligne doit suffire pour accéder à sa source.
- **Laboratoire.** La structure, le découpage, les formats, la génération, les tests et le JSON réunissent de nombreux petits contrôles. Un exemple avec une valeur attendue permet une première lecture.
- **Serveurs.** Le graphe, les liaisons, les états, la simulation, les tests, le direct et les fichiers répondent à des besoins différents. Le scénario de départ doit pouvoir être testé sans configuration réseau.

Les priorités de livraison sont le chemin jusqu’au premier échange, un diagnostic pour le silence et une reprise sans démarrage automatique. Le menu latéral, les thèmes, le logo et les outils complets restent disponibles. Cette revue par l’équipe ne mesure pas le ressenti de personnes débutantes. [Comparaison visuelle](UX_BEFORE_AFTER.md)
