# Livraison 00.2 · OpenTheDoor 3.0.0-dev.2

**26 décembre 2026 · GO pour les essais locaux de la phase 00.2 sous Windows x64.** Les deux références à 100 000 événements et les contrôles d’intégrité passent. Le débit dépend du poste. La distribution de développement reste non signée. Aucune publication GitHub.

## Ouvrir la version livrée

Double-cliquez sur **OpenTheDoor.exe** dans `E:\Logiciel_Dofus\java-2023-06\OpenTheDoor\out\OpenTheDoor`. Le titre doit indiquer **3.0.0-dev.2**. Une fenêtre de développement 3.0.0-dev.1 était encore ouverte pendant les essais. Elle a été laissée en place. Le logiciel démarre sans écoute, sans installation de Java et sans compte.

| Livrable depuis la racine du dépôt | Usage |
| --- | --- |
| `out/OpenTheDoor/OpenTheDoor.exe` | Bureau JavaFX |
| `out/OpenTheDoor/OpenTheDoor-cli.exe` | CLI compatible |
| `out/OpenTheDoor-3.0.0-dev.2-windows-x64.zip` | Distribution complète, à extraire avant lancement |
| `out/OpenTheDoor-3.0.0-dev.2-windows-x64.zip.sha256` | Empreinte de la distribution |
| `out/OpenTheDoor-3.0.0-dev.2-Codex-example.zip` | Exemple synthétique de partage avec six adresses et une session de 100 événements |
| `out/OpenTheDoor-previous-20261226-185136` | Image 00.1 conservée avec ses fichiers |
| [Guide français](USER_GUIDE_FR.md) et [guide anglais](USER_GUIDE_EN.md) | Utilisation sans terminal |

Le ZIP pèse **62 821 526 octets** contre 49 869 806 en 00.1. Le dossier installé totalise 138 315 824 octets de fichiers. Le SHA-256 vérifié du ZIP est `d6f9af8aeafec2ee2ec53ce4b0ba2ec20f3490aec57d2e9304a63b3eb24e8846`.

## Recette en cinq étapes

1. Si nécessaire, choisissez **Français** en bas à gauche. Ouvrez **Projets → Nouveau projet**. Saisissez un nom et une note puis enregistrez.
2. Revenez dans **Vue d’ensemble** et cliquez sur **Essayer un exemple**. Attendez la confirmation dans Activité. Dans **Adresses**, retrouvez trois URL et trois domaines. Annotez une ligne puis enregistrez.
3. Fermez et rouvrez l’application. Vérifiez le nom du projet, la note, l’annotation et le rapport dans **Projets → Fichiers et rapports**. L’exemple ne crée aucune référence permanente à un fichier client.
4. Si vous voulez vérifier l’écoute, testez 8080 dans **Diagnostic**, choisissez HTTP dans **Écoute locale** puis démarrez. Ouvrez [la réponse de test locale](http://127.0.0.1:8080/default.json). Adaptez le port si nécessaire. Arrêtez l’écoute et ouvrez **Sessions**. Les compteurs en attente, incomplets et rejetés doivent être à zéro après cet essai simple.
5. Cliquez sur **Exporter pour Codex** puis choisissez un nouveau nom de fichier ZIP. Les sept fichiers doivent être présents. Aucun envoi en ligne n’est effectué. Pour une sauvegarde privée complète, utilisez **Projets → Stockage et transferts → Exporter le projet**.

Aucune modification de configuration manuelle ni action administrative n’est requise. L’ancien profil reste distinct. Relisez toute configuration historique avant de l’utiliser dans l’éditeur classique.

## Fonctions livrées

- **Projets** gère création, ouverture, renommage, description, notes, hypothèses, duplication des réglages, archivage, réactivation et suppression confirmée. L’import complet crée un autre projet. L’import de réglages existe séparément.
- **Espace de travail** conserve le dernier projet par dossier, la langue et le thème. Le bureau propose un premier projet automatiquement. Le chemin par défaut est `%USERPROFILE%\.openthedoor\workspace`. Changer de dossier ouvre un autre espace en conservant le précédent. Les archives clientes restent à leur emplacement. Le rattachement exige la même empreinte SHA-256.
- **Stockage** utilise une base SQLite par projet, des migrations transactionnelles jusqu’à la version 3, WAL, des index, une sauvegarde vérifiée, une restauration sous nouvel UUID, un contrôle d’intégrité, une récupération après interruption et un compactage manuel. Le quota initial est de 4 Gio de pages utilisées. Les fichiers de travail et les sauvegardes nécessitent de l’espace supplémentaire. Aucune purge de session automatique. Voir [architecture du stockage](STORAGE_ARCHITECTURE.md).
- **Adresses** conserve les sources de chaque analyse, le domaine, l’URL disponible, le port explicite, le transport supposé, la justification, la date et la confiance. Le classement et les annotations manuelles survivent aux analyses suivantes.
- **Sessions** fournit la recherche, les filtres, le tri, la comparaison, la consultation par pages de 50, le renommage, l’export et la suppression confirmée. Une lecture TCP peut contenir plusieurs messages ou une partie de message. Le volume HTTP correspond aux corps.
- **Vue d’ensemble et écoute** affichent le projet, les analyses, le stockage, les compteurs d’activité, les alertes et les débits. L’écoute du bureau reste limitée à 127.0.0.1. Les données brutes nécessitent une sélection explicite qui se réinitialise à l’arrêt.
- **Export pour Codex** produit PROJECT_CONTEXT.md, ANALYSIS_REPORT.md, ENDPOINTS.json, SESSION_SUMMARY.json, DIAGNOSTICS.md, NOTES.md et SYSTEM_INFO.json. Les alias ne valent que pour l’archive. Les notes libres sont exclues et leur présence est indiquée. Aucun chemin, nom de fichier client, adresse réelle, identifiant de session ou corps brut n’est nécessaire à cette synthèse. Les octets enregistrés s’exportent séparément depuis une session sur choix explicite. Une sauvegarde de projet complète est privée et non chiffrée.

## Diagnostic et chiffres

En 00.1, une tâche par événement était soumise à un seul rédacteur sans attente sur une file de 256 places. Une file pleine provoquait un refus compté comme incomplet. Les 45 220 manques d’origine concernaient les lignes de métadonnées du flux de test en mémoire. Le test ne sollicitait ni sockets ni fichiers de capture. Le compteur d’entrée comptait toutes les soumissions.

En 00.2, la file est bornée en nombre et en octets, les écritures sont groupées et l’arrêt attend le vidage. Le producteur direct attend une place. Les lectures TCP ralentissent aux seuils haut et bas. Les données rejetées à l’entrée sont distinguées des écritures incomplètes. Le journal de session comptabilise les événements seulement après validation du lot. Les corps éventuels et leurs métadonnées partagent la transaction SQLite.

| Mesure | Résultat |
| --- | --- |
| Référence console 00.1 d’origine | 54 780 lignes, 45 220 incomplètes en 430 ms |
| Reproduction 00.1 avant modification | 58 891 lignes, 41 109 incomplètes en 230 ms |
| Référence console 00.2, test inchangé | 100 000 lignes, aucun manque en 108 ms |
| SQLite 00.2, blocs de 128 octets | 100 000 sur 100 000 en 7,863 s, 12 718 év/s, 11,4 Mio de tas observés au maximum |
| SQLite 00.2, un million | 1 000 000 sur 1 000 000 en 100,657 s, 9 935 év/s, 67,9 Mio de tas observés au maximum, 273 154 048 octets de stockage |
| Deuxième passage | 100 000 en 6,951 s et un million en 69,871 s. Même intégrité et mêmes empreintes. |
| TCP simultané | Huit flux et 10 240 000 octets vérifiés, huit fins de connexion retrouvées |
| Charge d’une minute | 300 000 événements, aucun incomplet ou refusé |
| Fermeture | 8 004 événements en attente lors de l’arrêt, 50 000 validés sur 50 000 à la fin |
| File volontairement réduite à 16 | 16 validés et 9 984 refusés explicitement sur 10 000 |
| Limite d’allocation SQLite | 2 049 validés et 7 951 incomplets explicitement signalés sur 10 000 |

Les essais de panne et de refus valident le signalement. Ils comportent des pertes provoquées. Le [rapport complet](CAPTURE_BENCHMARKS.md) détaille les durées, les pics, l’environnement et les empreintes. Le tas Java échantillonné exclut la mémoire native et les caches disque.

## Contrôles de livraison

| Contrôle | Verdict et preuve |
| --- | --- |
| Compilation avec JDK 21 et Maven Wrapper | **PASS**. Construction propre dans target/windows-release. Vérification finale dans target/integration. JAR identique dans les deux builds et dans le ZIP. |
| Non-régression | **PASS**. 82 tests réussis, aucun échec ni test ignoré. Les 57 tests précédents sont conservés, avec extension du parcours JavaFX pour attendre le stockage asynchrone. 25 nouveaux tests couvrent capture, persistance, reprise et partage. |
| Projets et migrations | **PASS**. Création, modification, duplication, changement d’espace, archivage, annulation et confirmation de suppression, verrou, mise à niveau, retour arrière, validation des sauvegardes et isolation. |
| Redémarrage et remplacement de distribution | **PASS**. Deux extractions à des emplacements distincts sur le même poste, même UUID, langue, thème et ancienne clé de préférence. Nouvelle JVM sur la base de 100 000 événements. Arrêt brutal d’un processus enfant pendant une transaction, récupération du bloc validé et état interrompu. |
| Intégrité et capture | **PASS**. Séquences, contenu de chaque bloc, empreintes SHA-256, compteurs, deux références sans manque, TCP simultané, HTTP binaire, quotas, pauses, reprise, saturation, erreurs SQL et SQLITE_FULL. |
| Bureau et performances | **PASS** sur les parcours vérifiés. Exemple réel, filtres, tri, comparaison, annotations, notes et changements de projet. Dernière page de la session d’un million disponible en 47,2 ms sur le premier essai JavaFX. |
| Langues et thèmes | **PASS**. 288 clés distinctes dans chaque langue, parité contrôlée, thèmes sombre et clair et préférences conservées. Les rapports Markdown historiques et l’éditeur classique restent en anglais. |
| Export | **PASS**. Les sept fichiers sont relus. Les marqueurs privés synthétiques sont absents. Export de session avec et sans octets et refus d’écrasement testés. |
| Distribution Windows | **PASS**. Somme du ZIP, lancement et fermeture JavaFX et Swing sans Java externe, absence d’écoute au démarrage, CLI, analyse synthétique, rapport et rejet d’un profil invalide. |
| Dépendances | **PASS** pour les 32 coordonnées Maven interrogées auprès d’OSV. Aucune correspondance retournée. Le périmètre est précisé dans [SECURITY](../SECURITY.md). |
| Hors validation | **NOT TESTED**. Redémarrage physique Windows, coupure électrique ou panne matérielle, autre machine, usage de plusieurs heures, CI distante et sélection automatisée d’une destination dans la fenêtre native de Windows. |

La fabrication portable avait exécuté 81 tests. Le dernier test d’arrêt brutal en processus séparés et les vérifications supplémentaires des dialogues ont ensuite été intégrés à la suite finale de 82 tests. Le SHA-256 du JAR livré est resté identique. Les contrôles de l’exécutable utilisent un profil temporaire distinct.

## Incidents corrigés et limites

- **FAIL initial**, nettoyage du répertoire de développement bloqué par une bibliothèque JavaFX ouverte en 00.1. La fabrication utilise désormais un dossier indépendant. Le lanceur source sélectionne cette fabrication quand elle existe. L’ancien JAR de développement est resté en place.
- **FAIL initial**, tri de table JavaFX avec sélection en cours. Le rechargement attend maintenant la fin du tri. Le parcours vérifie aussi les erreurs JavaFX asynchrones. Le chargement sur classpath durant Surefire émet un avertissement. L’application portable utilise les modules JavaFX.
- **FAIL initial**, code SQLITE_FULL masqué lors d’une seconde annulation. Le traitement conserve la cause, abandonne la connexion défectueuse et tente de sauvegarder le bilan. Si cette opération est impossible, le redémarrage signale la session interrompue.
- **FAIL initial**, le runtime réduit ne comportait pas java.sql.rowset requis par le pilote. Module ajouté, archive reconstruite et extraite de nouveau. Le contrôle PowerShell réinitialise également le code final après le test volontaire d’une configuration invalide.
- L’application ne garantit aucun débit illimité. Les compteurs commencent à la soumission au journal. Un arrêt brutal peut perdre des données encore en mémoire sans pouvoir en estimer la quantité. Une adresse extraite d’un fichier reste une hypothèse. La capture passive, UDP, l’inspection de protocoles et la création visuelle de serveurs ne font pas partie de cette livraison.
- Aucune régression observée sur les scénarios vérifiés. L’empreinte de config.properties et celle du ZIP 00.1 sont inchangées. Aucun profil historique n’a été exécuté. Les paramètres avancés, le proxy local et les sorties historiques restent accessibles via la CLI ou l’éditeur classique.

Traces locales principales dans `out/dev2-package2.log`, `out/dev2-verify-final.log`, `out/dev2-portable2.log`, `out/dev2-audit.log` et les dossiers de mesures décrits dans le rapport. Voir aussi la [stratégie de test](TEST_STRATEGY.md).

## Suite recommandée

Phase 00.3, comparer les analyses successives d’un client, mettre en évidence les changements de sources et expliquer les limites de chaque découverte. Compléter la recette sur un deuxième poste après redémarrage Windows et effectuer un essai d’endurance de plusieurs heures. Pour Codex, conserver le modèle configuré `gpt-6.3-astra`, effort élevé pour l’intégrité et les migrations, moyen pour les tâches courantes.
