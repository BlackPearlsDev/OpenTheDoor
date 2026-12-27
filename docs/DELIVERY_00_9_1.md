# Livraison 00.9.1 · OpenTheDoor 3.0.0-dev.9.1

27 décembre 2026 · Windows x64 · **GO pour la recette utilisateur**. La validation du propriétaire reste attendue avant la phase 00.10. La recette prouve la prise en main sur données contrôlées. La facilité d’utilisation par un débutant sur son propre jeu reste à confirmer.

## Essayer en une minute

Ouvrez `E:\Logiciel_Dofus\java-2023-06\OpenTheDoor\out\OpenTheDoor\OpenTheDoor.exe`. Si nécessaire, choisissez **Français** dans le menu.

- Sans jeu, cliquez sur **Essayer une démonstration → Analyser mon jeu → Observer ce client → Démarrer l’observation**. Le premier message fictif de dix octets doit apparaître. Arrêtez puis ouvrez la ligne pour la retrouver dans l’inspecteur. Les octets restent masqués par défaut.
- Avec votre jeu, déposez l’EXE ou l’APK à la place de la démonstration. Après l’analyse, vérifiez la proposition et le périmètre. Lancez le jeu vous-même quand l’observation est prête. Si un fichier Android est demandé, importez le PCAP autorisé du test de l’appareil. Si rien n’arrive, cliquez sur **Faire un diagnostic**.

[Démarrage FR](QUICK_START_FR.md) · [Quick start EN](QUICK_START_EN.md) · [Comparaison interactive](ux/00.9.1/index.html) · [Toutes les captures par menu](UX_BEFORE_AFTER.md)

## Décisions et changements

L’[audit](UX_AUDIT.md) a montré des appels à l’action concurrents, des tableaux sans données, une console encombrante et des réglages proposés avant le choix de méthode. La barre latérale, le logo, les thèmes et l’orange restent en place. Le mode simple est initialement actif. La console se déplie et se redimensionne. Le bouton du haut rend les options expertes accessibles. Les vues avancées restent denses.

| Périmètre | Fichiers et comportement |
| --- | --- |
| Bureau | `Workspace`, `GuideUi`, `EasyPages`, `GuidedPane`, `GuideMonitor` et `workspace.css`. Treize entrées guidées et [sept étapes](USER_JOURNEY.md) sur les services existants. |
| Import et reprise | `AnalyzerPane`, `ProjectsPane`, `ClientPreview`, `GuidedInvestigation`, `Inquiries`. Analyse déclenchée par le bouton, sans exécuter le client. Signet et 24 essais privés par projet. [Stockage](GUIDED_INVESTIGATION.md). |
| Observation | `InvestigationPlanner`, `ObservationStatus`, `CaptureJob`, `DiscoveryPane`, `DiscoveryTools`, `ListenerConfig` et `NetworkData`. Recommandation, confirmation, suivi sur les écritures réelles, marquage durable de la démo. [Règles de choix](INVESTIGATION_PLANNER.md). |
| Laboratoire et serveur | `LabPane` et vues simples. L’exemple Nova alimente un exercice de décodage et la création d’un brouillon de serveur. L’envoi et l’analyse utilisent le même exemple connu. |
| Qualité | `messagesGuide` et `messagesEasy`, vérifications bilingues, nouveaux tests de service et [sonde de parcours](USABILITY_TESTS.md). Les tests historiques ouvrent explicitement les outils complets. Le schéma 10, la CLI et le format Codex V8 sont conservés. |
| Livraison | `pom.xml`, `Workbench`, scripts de recette et de distribution, guides, décisions et `AGENTS.md`. Les prochaines fonctionnalités doivent s’insérer dans le parcours. |

## Contrôles de livraison

| Porte | Verdict | Preuve |
| --- | --- | --- |
| Compilation et non-régression | PASS | JDK 21, Maven `clean verify` avec JavaFX. **492 tests**, dont les **468 noms historiques** vérifiés et 24 nouveaux. Aucun échec, aucune exclusion sur la dernière exécution. |
| Dépôt et lecture | PASS | Événements de glisser-déposer JavaFX avec fichiers synthétiques. Texte sans fichier et dépôt multiple rejetés. EXE, APK, contrôle des originaux, synthèse et choix motivés. Dossier limité à 12 propositions de premier niveau. |
| A · Windows | PASS | 6 actions du dépôt à l’inspecteur, dont **2 clics** de la synthèse au démarrage TCP local. Premier message d’un client indépendant. |
| B · Android | PASS | 4 actions jusqu’à l’import, 6 jusqu’à la révélation. Dix trames de référence identiques. Le PCAP est indépendant de l’APK de test. |
| Plan distant | PASS | [Périmètre exact](ux/00.9.1/journey/Passive-plan.png) pour une IP et un port TCP, carte simulée, pas de capture lancée. Le test natif distinct utilise uniquement la boucle locale. |
| C et D · Écoute et silence | PASS | 7 actions avec les deux autorisations d’octets. 26 octets reçus à l’identique. Diagnostic en 4 actions, 5 avec arrêt, sans trafic généré par le diagnostic. |
| E et F · Information ou outil manquant | PASS | 3 actions dans chaque cas. Pas de démarrage arbitraire. Npcap absent simulé. |
| G · Reprise | PASS | 1 action pour retrouver l’observation, 2 pour le même événement. Le test ferme la fenêtre et les services, puis une seconde JVM vérifie le projet, la session, la taille et l’absence de redémarrage réseau. |
| H · Mode expert | PASS | 3 actions pour atteindre les deux outils. 17 avec les 15 onglets et le retour en mode simple. |
| Démonstration | PASS | 4 actions jusqu’au premier exemple. 11 avec nouvel essai, réutilisation, sessions distinctes et comparaison du contenu enregistré. Le client intégré envoie 10 octets sans écho. |
| Ergonomie, langue et thèmes | PASS | 46 captures de référence. Treize rubriques revues à 1 280 × 720, 1 366 × 768, 1 920 × 1 080 et 2 560 × 1 440. Moteur JavaFX Windows à 100 %, 125 % et 150 %. Clavier, redimensionnement, défilement et journal. [Détails](UX_BEFORE_AFTER.md). 2 537 clés appariées par langue, dont 306 nouvelles. |
| Réseau et intégrité | PASS | Npcap réel sur un port UDP de boucle locale détenu par le test avancé. Une trame de 68 octets, 36 octets utiles identiques. Tests des six transports, du chiffrement avec certificats de laboratoire, du suivi TCP et de l’inspecteur. |
| Charge et annulation | PASS | Lot de 1 000 000 événements enregistré sans perte sur le build de travail, dernière page de 50 disponible en 84,4 ms. Les essais de saturation et d’espace épuisé produisent les rejets ou écritures incomplètes attendus. 300 tours de concurrence et 40 redémarrages JavaFX. |
| Persistance | PASS | Migration depuis dev.8, conservation des 50 tables, cinq tables ajoutées, deux restaurations et trois preuves vérifiées. Base incohérente refusée, conflit annulé, récupération WAL et écriture suivante réussies. |
| Confidentialité | PASS | Configuration personnelle et `LoadCheck.java` inchangés. Corps désactivés et masqués initialement. Exports B et C contrôlés. Aucun avis retourné par OSV pour les 34 coordonnées publiques examinées. La vérification ne couvre pas toutes les vulnérabilités possibles. |
| Distribution et export autonome | PASS | Les 253 fichiers installés correspondent à l’archive de 66 827 546 octets. Les 22 bibliothèques d’exécution sont identiques à la version initiale. Deux extractions, l’éditeur classique, SQLite et les préférences ont été vérifiés. Projet Java autonome généré puis compilé, 9 tests réussis, deux clients indépendants et 12 trames complètes. |
| Limites des essais | NOT TESTED | Dépôt physique depuis l’Explorateur, jeu commercial, carte réseau physique en trafic réel, téléphone et émulateur réels, autre PC, lecteurs d’écran et recette humaine. Les profils de test ont été isolés. |

### Incidents rencontrés

- **FAIL intermédiaire** sur la démo. La fermeture du client alors que l’écho répondait produisait une erreur de lecture. Le modèle Nova dédié désactive cet écho. La validation vérifie la réception unique et l’absence d’erreur.
- **FAIL intermédiaire** sur la présentation des compteurs. Le nouveau format de texte et l’ordre des valeurs divergeaient. Les deux langues ont été corrigées et les formats sont testés.
- **FAIL intermédiaire** dans la première création de la distribution. Le test de carte de découverte a dépassé son attente JavaFX de dix secondes. Une vérification précédente était passée. La cause exacte est indéterminée. La suite intégrale a été rejouée sans allonger ce délai.
- Le premier lancement de la sonde de migration avait préparé deux fois le dossier d’interruption. La sonde de vérification crée elle-même ce processus. Une exécution en dossier neuf a réussi. Le premier appel de changement d’échelle a été corrigé pour transmettre l’argument Java entier sous PowerShell.

## Limites d’usage

Une adresse dans le client peut correspondre à un service annexe. Un filtre limité au port peut inclure d’autres applications. Une correspondance d’adresse et de port ne prouve pas l’identité du processus. Le choix du bouton de démarrage vaut confirmation du périmètre affiché. Une connexion différente, un certificat nécessaire, un fichier Android externe ou le choix de garder les octets demandent des actions supplémentaires. Le logiciel n’installe aucun certificat et ne change ni jeu, ni DNS, ni pare-feu.

Le tableau affiche jusqu’à 25 événements persistés récents. Les entrées d’une écoute locale sont des lectures ou messages applicatifs, qui peuvent différer du nombre de paquets IP. Les données chiffrées peuvent rester opaques. La reprise conserve la source enregistrée, sans relancer l’écoute. Le guide de démonstration utilise un échange TCP isolé des adresses de l’archive synthétique.

## Reproduction et distribution

Référence `a2f4919`. Depuis la racine du dépôt, avec JDK 21, lancer les vérifications dans des dossiers neufs. Le script de distribution réexécute les tests graphiques. [Recette visuelle](UX_BEFORE_AFTER.md) et [parcours](USABILITY_TESTS.md) décrivent les autres options.

```powershell
.\mvnw.cmd -o -B -ntp "-Dotd.buildDirectory=target/verify91" "-Dotd.ui=true" clean verify
.\mvnw.cmd -o -B -ntp "-Dotd.buildDirectory=target/restart91" "-Dtest=ScannerRestartTest" "-Dotd.ui=true" "-Dotd.restartRounds=40" "-Dotd.scannerRaceRounds=300" clean test
.\scripts\benchmark.ps1 -Jdk out/tools/jdk-21.0.13.1+2 -Build target/candidate91 -TestDesktop
.\scripts\package-windows.ps1 -Jdk out/tools/jdk-21.0.13.1+2 -TestDesktop
.\scripts\test-portable.ps1
.\scripts\validation\RunGuidedJourneys.ps1 -BuildDirectory target/windows-release -SmallWindow
.\scripts\validation\TestServerExport.ps1 -Jdk out/tools/jdk-21.0.13.1+2
```

Les preuves locales de cette livraison sont dans `out/dev91-package-confirm.log`, `out/dev91-portable.log`, `out/dev91-journey-windows-release.log`, `out/dev91-migrate-windows-release.log` et `out/dev91-loopback-windows-release.log`. Les résultats du banc de charge sont dans `out/capture-20261227-163419`. La galerie compare les scènes de la distribution précédente et de la nouvelle image Windows, relues à partir de `out/OpenTheDoor/app`.

La sonde native `scripts/ObserveLoopback.java` s’exécute avec `--loopback` et un dossier neuf. `scripts/validation/ServerUpgrade.java` utilise `create` avec dev.8 puis `verify` avec dev.9.1, sur le même jeu temporaire.

- Exécutable `out/OpenTheDoor/OpenTheDoor.exe`
- Archive `out/OpenTheDoor-3.0.0-dev.9.1-windows-x64.zip`
- Empreinte `out/OpenTheDoor-3.0.0-dev.9.1-windows-x64.zip.sha256`
- SHA-256 `3d41faf90847a6bfce4dc44c3b601b4a32bacb303e4dd4da816a890451c41be3`
- L’ancienne image reste dans `out/OpenTheDoor-previous-20261227-165024`. Les neuf archives précédentes sont conservées.

Aucun commit ni envoi distant. **Commit proposé** — `Guide game analysis and targeted observation through a bilingual seven-step desktop workflow`

**Prochaine tâche** — Recette par le propriétaire sur un client de son choix. Garder les plugins en pause jusqu’à validation humaine. Configuration recommandée pour la suite, `gpt-6.3-astra` avec raisonnement `high` pour l’intégration et la sécurité, `medium` pour les retouches d’interface indépendantes.
