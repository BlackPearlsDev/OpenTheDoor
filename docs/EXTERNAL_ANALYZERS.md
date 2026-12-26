# Analyseurs complémentaires · 00.4

Le logiciel fonctionne avec Java embarqué, Formats 2.0 et Signals 4. **AAPT2 est le seul adaptateur externe livré.** Il sert à recouper l’identité d’un APK Android de confiance. Il ne consulte aucun domaine découvert. Aucun SDK, outil Unity ou APK d’essai n’est livré avec l’application.

## Utilisation

1. Dans Analyse du jeu, ouvrir **Analyseurs**. La détection se fait en tâche de fond et ne lance aucun programme.
2. En l’absence du SDK, suivre le volet d’installation. Dans Android Studio, choisir Tools → SDK Manager → SDK Tools, afficher les détails, sélectionner Android SDK Build-Tools 36.0.0, examiner la licence puis confirmer dans Android Studio si elle convient. Voir le [gestionnaire officiel](https://developer.android.com/studio/intro/update#sdk-manager) et les [conditions du SDK](https://developer.android.com/studio/terms). Aucune acceptation automatique.
3. Rouvrir le dialogue. Vérifier la révision, le chemin et la provenance du SDK. La valeur SHA-256 est l’empreinte locale du binaire. Elle détecte un changement après accord et ne certifie pas son origine. N’autoriser qu’un SDK de confiance. Pour renoncer, décocher l’option puis appliquer.
4. Activer le contrôle pour la prochaine analyse et choisir un APK de confiance. L’accord est consommé à l’analyse suivante, y compris si le format ne s’y prête pas. Il expire au changement de projet. Le programme peut réutiliser un contrôle réussi du même fichier avec la même politique et la même empreinte.
5. Chercher `aapt2` dans les preuves du projet. Les valeurs sont conservées séparément des résultats internes. Une divergence entraîne un avertissement. Une absence de valeur ne vaut pas contradiction. Les tailles, positions et noms de ressources restent du ressort des lecteurs intégrés.

## Contrat et isolation

Le registre fermé [ExternalAnalyzers](../src/openthedoor/scan/ExternalAnalyzers.java) connaît une commande fixe, [AAPT2 dump badging](https://developer.android.com/tools/aapt2). L’application examine les installations stables 30 à 36 sous `ANDROID_HOME`, `ANDROID_SDK_ROOT` ou `LOCALAPPDATA/Android/Sdk`. Elle vérifie la cohérence du dossier et de `source.properties`. La version affichée est celle du paquet Build Tools. Seule la révision 36.0.0 a été essayée avec un SDK réel. Les révisions 30 à 35 sont **NOT TESTED**. Une nouvelle révision hors plage est incompatible par précaution.

Le gestionnaire distingue disponible, absent, incompatible, désactivé et erreur. L’état de mise à jour est réservé à une version vérifiée. Aucune consultation en ligne ne vérifie de nouvelle version dans cette livraison. Un échec pendant l’analyse crée une preuve AAPT2_ERROR, préserve la lecture locale et permet un nouvel essai. Les erreurs de processus sont journalisées par classe, sans chemin ni sortie brute. Un refus ferme le dialogue sans modifier le choix précédent.

- Arguments constants, exécutable local absolu, sans shell. Nouvelle vérification du condensat avant démarrage. Aucun programme fourni par le client n’est lancé.
- L’archive est relue avec les mêmes budgets et contrôles de chemins. Son empreinte doit concorder. Le répertoire temporaire contient uniquement `input.apk`, un ZIP reconstruit avec AndroidManifest.xml et éventuellement resources.arsc, 16 Mio maximum par entrée. Le paquet réduit peut manquer de références à des fichiers. Le résultat ne décrit pas l’installabilité, les signatures ou les ABI de l’APK complet.
- Variables temporaires isolées, sortie et erreurs réunies limitées à 512 Kio. Attente du processus limitée à 15 secondes, lecture finale bornée, annulation par interruption et destruction des processus encore visibles. Suppression du fichier et du dossier en fin d’essai. Un refus du système de fichiers peut empêcher le nettoyage et produire une erreur.
- **Limite de confiance**. Aucune sandbox système ni limite stricte de mémoire native. Le processus utilise les droits du compte. Le contrôle porte sur l’exécutable, sans authentification de ses DLL. Un SDK hostile ou remplacé au dernier instant dépasse le modèle de confiance. Le programme ne télécharge aucun outil. Pour les sources non fiables, laisser le contrôle externe désactivé.

## Essais et choix

**PASS** pour quatre comparaisons de paquets, versions et libellés, cache identique et vérification des octets sources intégrés. L’adaptateur a employé Android Build Tools 36.0.0, AAPT2 2.20-13193326, empreinte locale `babf3122e515ddb954c5ac4669e085ce990536c035e3072de30127bddd6e3608`. Les [temps](ANALYZER_ACCURACY.md) comprennent l’analyse intégrée. Les tests d’erreur utilisent un programme de test Java contrôlé. L’activation interactive d’une vraie commande via sélecteur Windows est **NOT TESTED**. Le contrôle fonctionnel réel utilise le même service [CheckAdapter](../scripts/validation/CheckAdapter.java).

Les solutions spécialisées ont fait l’objet de deux études, [Android](ANDROID_RESOURCES.md) et [Unity et .NET](IL2CPP_COMPATIBILITY.md). Elles documentent l’activité, les dépendances, les conditions de distribution et les compatibilités connues. Aucune performance externe n’est attribuée sans exécution. Le code Java de cette livraison ne comporte aucune nouvelle bibliothèque distribuée.
