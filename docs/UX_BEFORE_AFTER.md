# Avant et après · OpenTheDoor 00.9.3

[Comparer les écrans de 00.9.2 et 00.9.3 hors ligne](ux/00.9.3/index.html). Les deux premières vues montrent le même scénario Android simulé. Le direct présente maintenant quatre messages à partir des dix trames enregistrées. Une sélection suffit pour lire le contenu disponible sous la liste. Les vues Windows et le message du terminal Nox utilisent des données de laboratoire. [Mesures et limites](DELIVERY_00_9_3.md).

## Référence historique 00.9.1

[Ouvrir la comparaison interactive hors ligne](ux/00.9.1/index.html) pour passer d’une version à l’autre au même emplacement. Les liens suivants ouvrent les captures originales. Toutes les images par rubrique utilisent la même langue, le même thème, la même taille de fenêtre et un projet synthétique vide.

| Rubrique | 00.9 | 00.9.1 |
| --- | --- | --- |
| Vue d’ensemble | [Avant](ux/00.9.1/before/overview.png) | [Après](ux/00.9.1/after/overview.png) |
| Projets | [Avant](ux/00.9.1/before/projects.png) | [Après](ux/00.9.1/after/projects.png) |
| Analyse du jeu | [Avant](ux/00.9.1/before/analysis.png) | [Après](ux/00.9.1/after/analysis.png) |
| Adresses | [Avant](ux/00.9.1/before/endpoints.png) | [Après](ux/00.9.1/after/endpoints.png) |
| Investigation | [Avant](ux/00.9.1/before/investigation.png) | [Après](ux/00.9.1/after/investigation.png) |
| Comparer les versions | [Avant](ux/00.9.1/before/comparison.png) | [Après](ux/00.9.1/after/comparison.png) |
| Moniteur réseau | [Avant](ux/00.9.1/before/listener.png) | [Après](ux/00.9.1/after/listener.png) |
| Découverte réseau | [Avant](ux/00.9.1/before/discovery.png) | [Après](ux/00.9.1/after/discovery.png) |
| Inspecteur de paquets | [Avant](ux/00.9.1/before/inspector.png) | [Après](ux/00.9.1/after/inspector.png) |
| Protocol Lab | [Avant](ux/00.9.1/before/lab.png) | [Après](ux/00.9.1/after/lab.png) |
| Serveurs | [Avant](ux/00.9.1/before/servers.png) | [Après](ux/00.9.1/after/servers.png) |
| Sessions | [Avant](ux/00.9.1/before/sessions.png) | [Après](ux/00.9.1/after/sessions.png) |
| Diagnostic | [Avant](ux/00.9.1/before/doctor.png) | [Après](ux/00.9.1/after/doctor.png) |

## Parcours en images

[Visite guidée](ux/00.9.1/journey/tour.png) → [Synthèse](ux/00.9.1/journey/summary.png) → [Suivi de Nova](ux/00.9.1/journey/live.png) → [Événement précis](ux/00.9.1/journey/detail.png) → [Explication](ux/00.9.1/journey/more.png) → [Décodage](ux/00.9.1/journey/message.png) → [Brouillon de serveur](ux/00.9.1/journey/scenario.png). Le [bilan](ux/00.9.1/journey/review.png) et la [reprise](ux/00.9.1/journey/resume.png) restent accessibles.

[EXE de test](ux/00.9.1/journey/A-findings.png) → [écoute recommandée](ux/00.9.1/journey/A-plan.png) → [premier message](ux/00.9.1/journey/A-first.png). [Plan Android](ux/00.9.1/journey/B-plan.png) → [PCAP importé](ux/00.9.1/journey/B-imported.png). [Aucun message](ux/00.9.1/journey/D-waiting.png) → [diagnostic](ux/00.9.1/journey/D-diagnostic.png).

[Choix dans un dossier](ux/00.9.1/journey/Folder-ready.png) · [Plan pour une adresse distante sur interface simulée](ux/00.9.1/journey/Passive-plan.png).

## Recette visuelle

| Fenêtre Windows | Scène JavaFX | Langue et thème | Contrôle |
| --- | --- | --- | --- |
| 1 280 × 720 | 1 264 × 681 | Français sombre | PASS |
| 1 366 × 768 | 1 350 × 729 | Anglais clair | PASS |
| 1 920 × 1 080 | 1 904 × 1 041 | Français clair | PASS |
| 2 560 × 1 440 | 2 544 × 1 401 | Anglais sombre | PASS |
| 1 280 × 720 à 125 % | 1 268 × 689 | Français clair | PASS |
| 1 280 × 720 à 150 % | 1 270 × 694 | Anglais sombre | PASS |

Les tailles sont logiques et les barres de titre sont exclues des scènes. Les deux dernières valeurs ont été demandées au moteur graphique JavaFX Windows et confirmées avec `Stage.getOutputScaleX()`. Les paramètres du système sont restés intacts. Le passage entre écrans physiques de densités différentes est **NOT TESTED**.

Le contrôle a combiné les vues JavaFX, l’examen des captures et les mesures de position des commandes identifiées. Les treize pages simples et le parcours de démonstration s’affichent aux quatre résolutions. Les contrôles d’analyse, de démarrage et d’inspection restent accessibles sans défilement sur le cas mesuré à 720 lignes. Le redimensionnement à chaud a aussi été vérifié jusqu’à 920 × 640. À faible largeur, les étapes non actives se réduisent à leur numéro, avec infobulle et nom accessible.

Le premier essai a révélé une fermeture prématurée du client de démonstration avec écho, puis une incompatibilité de format dans les compteurs. Après correction, la démonstration enregistre une seule réception de dix octets. Les termes techniques des types connus sont traduits. Le bouton principal, les champs actifs et les lignes sélectionnées utilisent les couleurs décrites dans le [système graphique](DESIGN_SYSTEM.md). Tab, Espace, flèches et Entrée ont été vérifiés. Les tableaux détaillés du mode expert peuvent nécessiter un défilement. La compatibilité avec tous les lecteurs d’écran est **NOT TESTED**.

## Reproduire

Depuis la racine, avec le JDK 21 et une session graphique, utiliser [ReviewDesktop.ps1](../scripts/validation/ReviewDesktop.ps1). Le dossier de sortie est neuf à chaque lancement. L’option `-Demo` utilise un message TCP synthétique sur cet ordinateur.

```powershell
.\scripts\validation\ReviewDesktop.ps1 -Build target/baseline91 -Before
.\scripts\validation\ReviewDesktop.ps1 -Build target/windows-release -Demo
.\scripts\validation\ReviewDesktop.ps1 -Demo -Width 1366 -Height 768 -Language en -Theme light
.\scripts\validation\ReviewDesktop.ps1 -Demo -Width 1920 -Height 1080 -Theme light
.\scripts\validation\ReviewDesktop.ps1 -Demo -Width 2560 -Height 1440 -Language en
.\scripts\validation\ReviewDesktop.ps1 -Demo -Scale 1.25 -Theme light
.\scripts\validation\ReviewDesktop.ps1 -Demo -Scale 1.5 -Language en
```

Le dossier `target/baseline91` contient le build de référence. Une extraction de l’ancienne distribution peut aussi fournir le dossier `app` avec son JAR et ses bibliothèques. [Audit initial](UX_AUDIT.md) · [Parcours fonctionnels](USABILITY_TESTS.md)
