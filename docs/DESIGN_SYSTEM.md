# Système visuel du bureau · 00.9.3

Dans [Mes messages](SIMPLE_WORKSPACE.md), conserver le projet et les essais dans l’en-tête. Une seule action principale s’adapte à la situation. Le dépôt, la cible et le consentement, la liste et la lecture restent sur la même page. Sur un petit écran, réserver la hauteur nécessaire à la confirmation avant de montrer la liste. Garder les filtres proches des lignes et le détail sélectionné sous la liste. Les découvertes se replient. La console simple affiche les événements utiles et conserve sa propre zone redimensionnable. Les journaux détaillés restent accessibles en mode expert. Contrôler les libellés de [messagesSimple](../resources/openthedoor/desktop/messagesSimple.properties) et de [sa traduction](../resources/openthedoor/desktop/messagesSimple_fr.properties).

## Outils partagés et tutoriel

Le [parcours guidé](GUIDED_INVESTIGATION.md) et les rubriques simples utilisent [GuideUi](../src/openthedoor/desktop/GuideUi.java). Les deux modes conservent le même projet, le logo, les icônes de [Controls](../src/openthedoor/desktop/Controls.java), le menu et la [feuille de style](../resources/openthedoor/desktop/workspace.css). Les ressources [anglaises](../resources/openthedoor/desktop/messagesEasy.properties) et [françaises](../resources/openthedoor/desktop/messagesEasy_fr.properties) partagent les mêmes clés.

## Construire un écran

1. Confier le nom de la rubrique, le projet actif et le changement de mode à `Workspace`. Utiliser une seule zone de défilement pour le contenu.
2. Commencer par une question ou le résultat de la dernière action, puis une phrase courte. Pour une page sans données, indiquer ce qui manque et proposer un bouton utilisable immédiatement.
3. Placer l’action recommandée avant les autres. Nommer son résultat, par exemple « Préparer un test local ». Un bouton de préparation ne lance aucune écoute.
4. Mettre les limites qui changent la décision avant la confirmation. Séparer explicitement un exemple fictif, une adresse trouvée dans un fichier et un événement enregistré. Ne jamais afficher de données privées brutes par défaut.
5. Placer les réglages détaillés dans un volet replié ou dans le mode expert de la même rubrique. Conserver les brouillons quand l’utilisateur change de mode.
6. Charger les informations du projet via `Workspace.async`. Capturer la référence au projet lors de la création de la vue. Ne pas modifier le projet ou l’écran affiché depuis un ancien rappel. Afficher l’échec et une action de reprise dans la vue.

## Composants communs

| Besoin | Composant | Règle |
| --- | --- | --- |
| Mise en page | `page`, `stack` | Défilement à la hauteur du contenu, centrage et largeur plafonnée à 1 100, 1 200 ou 1 320 px selon la hauteur utile. Espacement vertical de 18 à 24 px. |
| Priorités | `heading`, `section`, `intro`, `text`, `caption` | Segoe UI. Titre de dépôt de 27 à 34 px, titre de rubrique 24 px, question 22 px, section 17 px, texte 15 px, annotation 14 px. Renvoi à la ligne autorisé. |
| Données | `fact` | Libellé à gauche, valeur à droite. Valeurs longues sur plusieurs lignes. Conserver les unités et indiquer les inconnues. |
| Décision | `actions`, `primary`, `secondary`, `link`, `danger` | Retour à la ligne du groupe sans couper les boutons. Cible d’au moins 40 px de haut dans les actions guidées. Une action orange par décision, choix secondaire bordé et accès détaillé discret. |
| État vide | `empty` | Icône de la rubrique, cause ou objectif, explication et action. Éviter les tableaux vides et les filtres prématurés. |
| Détails | `details`, `card` | Volet fermé par défaut et accessible au clavier. Un panneau peut regrouper une tâche ou son résultat. Ne pas créer un panneau par chiffre. |
| Retour | `warning`, `.guide-error`, `.guide-status` | L’erreur, l’état en cours et les limites sont lisibles en toutes lettres. Une couleur seule ne confirme aucune réussite. |
| Progression | `.guide-steps`, `ProgressBar` | L’étape courante reste nommée. En largeur réduite, les autres gardent leur numéro, une infobulle et un nom accessible. Un traitement sans total connu utilise une barre indéterminée. |
| Choix | `ComboBox`, `TextField`, `CheckBox` | Nom accessible, consentement explicite et libellé visible. Les dialogues conservent le thème du bureau et les contrôles de validation existants. |
| Tableaux | `NetworkControls.column` | Trois ou quatre colonnes essentielles dans les rubriques simples. Les cellules ont une infobulle, les colonnes partagent la largeur disponible. Les données détaillées restent dans les outils experts. |

## Couleurs et saisie

| Rôle | Sombre | Clair |
| --- | --- | --- |
| Fond | #10151b | #f0f3f6 |
| Panneau | #19212a | #ffffff |
| Texte | #ebf1f6 | #172534 |
| Explication | #a5b4c3 | #4a6073 |
| Action | #ff9a37 avec texte #20170d | #ff9a37 avec texte #20170d |
| Focus guidé | #7fdfec | #065984 |
| Danger | #ffaba8 | #a82527 |

Les rapports de contraste calculés sur ces couleurs opaques sont de 14,27 pour le texte sur panneau sombre et 13,96 pour le texte sur fond clair. L’explication atteint respectivement 7,67 et 5,87. Le bouton orange atteint 8,35. Ces calculs ne couvrent pas les états désactivés ni tous les composants experts.

Le mode simple garde les touches natives JavaFX. Utiliser Tab et Maj + Tab pour parcourir les commandes, Espace pour activer un bouton et les flèches pour sélectionner une ligne. Entrée ouvre la sélection dans les tableaux des sessions et des premiers événements. Le bouton de sélection de fichier doit rester accessible sans glisser-déposer. Les actions portent un identifiant stable pour les essais de parcours. Les volets se déplient sans animation. Les infobulles complètent les textes visibles.

## Vérification avant livraison

Sur un profil temporaire, tester chaque menu vide puis avec des données synthétiques, dans les deux langues et les deux thèmes. Redimensionner la fenêtre, relever puis masquer le journal. Rechercher un bouton tronqué, une colonne masquée, un changement de langue incomplet et une perte du focus. Vérifier la lisibilité des notifications, les dialogues, la réouverture et la reprise de l’étape. Conserver des captures réellement examinées et distinguer la taille de fenêtre de la taille utile de la scène JavaFX. Voir la [recette](USABILITY_TESTS.md).
