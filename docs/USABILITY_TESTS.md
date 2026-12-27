# Recette de Mes messages · 3.0.0-dev.9.3

Mesurer les actions après le dépôt. Avec le jeu de contrôle Windows, attendre **Analyser et observer**, choisir le contenu ou garder les informations de connexion, autoriser la cible précise puis sélectionner une ligne. Pour lire le premier JSON, compter quatre clics dont deux pour le choix et la confirmation. Pour un nouvel essai identique encore autorisé, en compter deux, sélection comprise. Aucune navigation obligatoire. Vérifier la [recette détaillée et les captures](DELIVERY_00_9_3.md).

- Ouvrir un profil neuf. Vérifier le dépôt sans démarrage, l’attente sans ligne fictive, les deux fragments du premier JSON, le masquage, les blocs inconnus, GZIP, la vue chiffrée, les filtres et le retour du mode expert pendant la réception.
- Comparer les essais réouverts sans écoute, redéposer le même fichier, puis sa version modifiée. Le mode de conservation revient aux informations de connexion après modification. Un changement de version Android bloque une reprise sans confirmation.
- Vérifier les autorisations dans Android séparément. Distinguer une source simulée, un échange réseau de laboratoire provenant de Nox et une capture réellement filtrée par application. Le premier et le deuxième ne permettent pas de conclure sur la troisième.
- Conserver les contrôles historiques ci-dessous dans le tutoriel facultatif.

## Référence historique 00.9.2

La recette utilisateur du direct Android en dev.9.1 a échoué. En dev.9.2, le parcours B mesure uniquement le repli hors ligne. L’ouverture du volet ajoute une action, soit 5 jusqu’à l’import et 7 jusqu’aux octets. Le [contrôle Android distinct](ANDROID_CAPTURE_VALIDATION.md) mesure les deux clics dans OpenTheDoor avec un fournisseur simulé. Le consentement réel et le filtrage sur Nox restent à valider.

## Référence historique 00.9.1

## Résultat prioritaire

**PASS — Deux clics après la synthèse pour l’écoute TCP locale.** Le premier ouvre « Observer ce client ». Le second, « Démarrer l’observation », autorise l’écoute affichée. Le fichier de test indique explicitement une adresse locale, le transport et un port libre. Dans ce cas, aucune saisie, aucun défilement et aucun changement de menu ne sont nécessaires.

Le dépôt prépare automatiquement le client et les analyseurs. L’utilisateur lance le traitement par « Analyser mon jeu ». Le test ne lance jamais le fichier déposé. Un client TCP indépendant créé par la sonde envoie le message de laboratoire. L’écoute locale reçoit uniquement ce qui lui est adressé.

## Comptage des actions

Une action correspond à un dépôt, à l’activation d’une commande, à la sélection d’un onglet ou à un défilement nécessaire. Le journal conserve la suite des contrôles utilisés. Les préparatifs de laboratoire, les attentes, le trafic du client et la fermeture des fenêtres sont exclus. Les nombres sont identiques en scène JavaFX de 1 220 × 845 et en fenêtre Windows de 1 280 × 720, avec 1 264 × 681 de surface utile.

| Parcours | Verdict | Actions | Résultat observé |
| --- | --- | ---: | --- |
| A · Windows | PASS | 6 | Dépôt de l’EXE, analyse, plan, démarrage, arrêt, inspection. L’inspecteur retrouve les métadonnées TCP sauvegardées. Les octets privés restent indisponibles par défaut. |
| B · Android | PASS | 4 puis 6 | Dépôt de l’APK, analyse, plan Android, dépôt du PCAP. Deux commandes supplémentaires ouvrent l’inspecteur et révèlent les octets. Les dix trames correspondent à l’original. |
| C · Serveur local | PASS | 7 | Moniteur réseau, test local, autorisation d’enregistrer le contenu, démarrage, arrêt, inspection, révélation. Les 26 octets reçus correspondent au message envoyé, octet nul compris. |
| D · Aucun paquet | PASS | 4 puis 5 | Le diagnostic indique le port actif, l’attente et les vérifications possibles. Le compteur reste à zéro. La cinquième action arrête l’écoute. |
| E · Protocole inconnu | PASS | 3 | Dépôt, analyse, plan. Le guide indique que les indices sont insuffisants. Aucune écoute ne démarre. |
| F · Npcap absent | PASS | 3 | Dépôt, analyse, plan. Un inventaire de test sans fournisseur conduit à proposer un PCAP hors ligne. |
| G · Reprise | PASS | 1 puis 2 | Après fermeture de la fenêtre, arrêt des services et réouverture du même projet, « Reprendre le projet » retrouve l’événement. Une deuxième action ouvre le même enregistrement sans relancer le réseau. |
| H · Fonctions avancées | PASS | 3 puis 17 | La touche Espace active le mode expert. Deux commandes ouvrent successivement Protocol Lab et Serveurs. Le contrôle complet ajoute les 13 autres onglets et le retour au mode simple. |

**Contrôle complémentaire de la démonstration Nova — PASS** en fenêtre de 1 280 × 720. Quatre actions suffisent pour recevoir le message d’exemple. La vérification complète compte 11 actions, avec arrêt puis deuxième essai autorisant l’enregistrement des octets. L’écoute est réutilisée et chaque essai garde sa propre session. La première conserve les métadonnées. Le contenu de la seconde correspond à l’exemple Nova. Le guide indique que les données sont fictives et le titre de la session porte la mention DEMO.

**Autres contrôles — PASS** en fenêtre de 1 280 × 720. Un EXE de test destiné à l’adresse d’exemple 192.0.2.10 sur le port TCP 43210 produit un [plan passif](ux/00.9.1/journey/Passive-plan.png) limité à cette adresse, ce port et ce transport. L’interface de test est présélectionnée, les octets sont désactivés et le démarrage est accessible sans défilement. Ce contrôle s’arrête avant l’ouverture de la source. Il ne contacte aucune adresse distante.

Un fichier vide provoque une explication. Le dépôt d’un dossier contenant deux fichiers propose les deux candidats. Après sélection, le [fichier retenu](ux/00.9.1/journey/Folder-ready.png) est mémorisé à l’étape 2 avant toute analyse.

## Reproduire sur Windows

Utiliser un JDK 21, une session graphique et un projet déjà compilé par Maven. Depuis la racine, après `./mvnw.cmd clean verify '-Dotd.ui=true'`, lancer les deux commandes suivantes.

```powershell
./scripts/validation/RunGuidedJourneys.ps1
./scripts/validation/RunGuidedJourneys.ps1 -SmallWindow
```

Le paramètre `-BuildDirectory` permet d’utiliser un autre dossier de compilation Maven contenant `classes` et `lib`. Le script crée un dossier neuf dans `out/qa91`, isole `OPENTHEDOOR_HOME` et restaure sa valeur initiale. Il affiche le chemin du dossier `evidence`. On y trouve les projets de test, deux exports Codex locaux, 20 captures PNG des parcours A à H et deux de la démonstration. Le fichier voisin `journeys.log` donne le nombre et l’ordre des actions. Les captures utiles pour vérifier le démarrage sont `A-findings.png`, `A-plan.png` et `A-first.png`.

La [sonde JavaFX](../scripts/validation/GuidedJourneys.java) utilise les [entrées synthétiques](../scripts/validation/JourneyInputs.java) et les services du logiciel. Elle injecte les événements JavaFX de survol puis de dépôt avec un presse-papiers de test en mémoire. Les deux exports de modules internes JavaFX servent uniquement à créer ce support de test. L’application distribuée n’en dépend pas. La sonde vérifie le refus d’un texte seul et d’un dépôt multiple, l’accès au clavier à la commande de mode, la présence et l’activation des commandes et les onglets accessibles. Elle ne pilote ni la souris ni le presse-papiers Windows.

## Confidentialité et limites

- **PASS** pour l’intégrité des fichiers analysés, le masquage initial dans l’inspecteur, l’absence du jeton fictif dans les libellés, les préférences et les exports Codex B et C. Les projets privés conservent les données autorisées.
- **PASS** pour les deux [tests de sécurité du guide](../src/test/java/openthedoor/desktop/GuidedSafetyTest.java). Une tentative d’écriture au-delà du quota conserve l’état précédent. Une analyse ne peut pas être associée à un fichier différent. Un chemin relatif ou non normalisé est refusé dans le marque-page.
- **PASS** pour le dépôt au niveau JavaFX et l’observation d’un véritable échange TCP sur `127.0.0.1`. Les parcours A à H injectent un inventaire de test sans interface, fournisseur ni émulateur. Le contrôle passif séparé simule une interface disponible. Les fichiers EXE et APK sont des structures de démonstration sans programme à exécuter. Le PCAP de référence est indépendant du fichier Android.
- **NOT TESTED** dans cette sonde pour le geste physique depuis l’Explorateur, une capture native, un jeu commercial, un appareil Android, la désinstallation réelle de Npcap et une étude avec des utilisateurs débutants. La reprise G recrée la fenêtre, les préférences et les services dans la même JVM. Une seconde JVM ouvre aussi le profil de test, retrouve le même identifiant de projet et la même session en deux actions, puis vérifie la taille de l’événement et l’absence de toute écoute. Les essais de distribution et l’examen visuel général sont documentés séparément dans le [rapport de livraison](DELIVERY_00_9_1.md).
