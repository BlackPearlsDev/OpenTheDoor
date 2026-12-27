# Export privé d’un serveur de laboratoire

Dans **Serveurs → Fichiers et historique**, choisissez le format. Sélectionnez les tests fictifs à joindre ou cliquez sur **Tout sélectionner** pour une suite complète. Confirmez puis choisissez un nouveau fichier. Les exportations contiennent les paramètres, valeurs initiales, constantes des profils et éventuels octets de test intégrés au graphe. Examinez-les avant partage. Pour un bilan filtré, utilisez [Exporter pour Codex](CODEX_V8.md).

| Choix | Contenu et usage |
| --- | --- |
| JSON | Définition complète avec les tests sélectionnés |
| Archive OpenTheDoor | ZIP de deux fichiers, définition et manifeste. Vérification du nom, de la taille, du CRC et de l’empreinte. Aucun membre extrait par l’importeur |
| Markdown | Inventaire, liens et JSON privé lisible |
| Projet autonome Java 21 | Code des deux points d’entrée, moteur réutilisable, bibliothèques nécessaires, JSON, manifeste, notices, README, scripts et wrapper Maven |
| Exporter les données | Fichier JSON séparé des collections de simulation. Privé, sans import automatique |

L’application accepte la définition JSON ou le ZIP OpenTheDoor. Elle attribue une nouvelle identité et ne lance aucune écoute à l’import. Pour reprendre le projet Java, sélectionnez son `server.json`. L’application n’importe jamais le code ni les bibliothèques d’une archive. Les exports utilisent des fichiers nouveaux dans des répertoires locaux, sans remplacement de fichiers existants. Les tests choisis sont synthétiques par convention. Le logiciel ne peut pas certifier l’origine des valeurs saisies à la main.

## Lancer le projet Java sous Windows

1. Extrayez dans un dossier privé. Vérifiez le contenu et utilisez un JDK 21 disponible dans le PATH.
2. Exécutez `build.cmd`. Le script compile le lanceur avec les bibliothèques locales et appelle `ServerTest`. Une suite vide rend `NOT TESTED` et un code de sortie non nul.
3. Après un résultat `PASS`, ouvrez `run.cmd` pour écouter cinq minutes sur 127.0.0.1. Relevez le port imprimé à l’écran. Arrêtez plus tôt avec Ctrl+C.
4. Pour une autre durée, utilisez `java -cp "build;lib/*" ServerMain --serve 60`. La plage est de 1 à 3 600 secondes. Chaque lancement crée un projet privé local dans `workspace`. Les données brutes et la reprise de variables persistantes sont désactivées dans ce lanceur.

La construction Maven facultative utilise `mvnw.cmd clean package` puis `java -cp "target/classes;lib/*" ServerTest`. Les tests sont une commande séparée. Le premier appel de Maven peut télécharger sa distribution et ses modules. La voie `build.cmd` utilise uniquement les fichiers fournis et le JDK. Aucun JavaFX ni pilote Npcap requis. Aucun certificat ni secret n’est fourni. Utilisez l’application de bureau pour choisir un certificat de test HTTPS ou WSS. Le lanceur autonome refuse ces écoutes sans identité utilisable.

Le composant réutilisable inclut le code Java de service compilé, les bibliothèques Netty, SQLite JDBC, Gson, RE2/J et JNA et les avis de licence associés. Les points d’entrée et scripts sont fixes. Les données du graphe ne produisent aucune instruction Java ou commande système. Pour le protocole fictif, voir [le guide](SERVER_BUILDER_USER_GUIDE_FR.md) et les [contrôles](SERVER_BENCHMARKS.md).
