# Audit préalable du scanner 3.0.0-dev.2

L’audit part du dépôt propre `011446b`. Avant modification, la construction isolée sous `target/dev3-baseline`, avec le bureau JavaFX, a réussi les 82 tests sans omission. Le JAR de la précédente image Windows avait pour empreinte `df186c90ee59e43f89599cae911517979198c2f36dedf1f5e30f186538c0fc80`. La configuration personnelle n’a pas été utilisée.

## Fonctionnement vérifié

| Domaine | Comportement dev.2 | Conséquence |
| --- | --- | --- |
| Formats | `ApkScanner` exige un ZIP classique. APK, XAPK, APKS, APKM, AAB, AIR ou JAR sont parcourus si leur structure le permet. | Aucun décodage du manifeste, des splits, des tables DEX, .NET ou Unity. Pas d’entrée racine texte ou ELF autonome. |
| Archives imbriquées | `ArchiveReader` lit les en-têtes locaux ZIP, stockés ou DEFLATE, et vérifie les noms, limites, CRC lus, compteurs et bornes du répertoire final. Les chemins utilisent `!/`. | Les octets imbriqués comptent à chaque niveau. Pas de ZIP chiffré, multivolume ou ZIP64 général. Un échec structurel interrompt le scan. |
| Taille | 1 Gio pour le fichier, 512 Mio par entrée, 1 Gio décompressé au total, 20 000 entrées, deux niveaux sous la racine, plafond de 20 000 origines et chemins. | Les contrôles continuent pendant la consommation des entrées. Le scanner ne propose pas de réglage graphique des plafonds. |
| Texte | Blocs de 32 Kio. Caractères ASCII affichables dans un flux étroit ou alternant avec des zéros. Séries de 4 096 caractères avec une moitié de recouvrement. | Les adresses ASCII traversent les blocs. Les textes Unicode complets et le sens des chaînes structurées se perdent. Un texte imprimable très long sans `://` peut être écarté. |
| Découverte | Expressions pour HTTP(S), WS(S), chemins de fichiers sélectionnés et domaines d’une liste restreinte. URL bornées à 2 048 caractères. Paramètres, identifiants URL et fragments écartés. | Faux négatifs pour plusieurs adresses nues, hôtes locaux et ports. Des chemins ou noms de fichiers ressemblent parfois à une adresse. |
| Interprétation | Heuristiques sur les domaines et chemins, mots-clés dans les noms ou le contenu. Un suffixe SWF ou AIR suggère la technologie. | Pas de vérification du moteur ou de preuve d’utilisation. Risque de confondre documentation, composant auxiliaire et service réel. |
| Conservation | SHA-256 de la racine, taille développée, premier chemin par valeur dans le résumé. SQLite conserve les rapports, les adresses et les origines distinctes par exécution, source et type. | Pas d’inventaire par membre, de position, d’encodage, d’historique des justifications ou de cache de lecture. Les occurrences identiques dans un fichier sont fusionnées. |
| Restitution | Markdown limité aux 40 URL, 25 domaines et 30 chemins principaux. | Le résumé ne peut pas servir d’inventaire intégral. Les noms et les chemins peuvent rester privés. |

## Expérience de référence

Le générateur [AnalyzerReference.java](../scripts/AnalyzerReference.java) crée un fichier texte puis une archive synthétique dont le nom finit en XAPK, sans manifeste de distributeur. Elle contient une archive imbriquée, un faux fichier SWF et une chaîne tardive traversant un bloc. Les données sont temporaires. Le condensat de l’archive de référence locale est `b6c095dafaf14932f827d2e07c218293e60f9804ab7aa839bbdebe93cf6f5cc5`.

Avec la dev.2, le fichier autonome a produit `ZipException`. L’archive a livré 4 entrées et 10 519 035 octets développés en 57 ms. Le scanner a trouvé l’URL API, son domaine, le domaine de discussion sans son port et l’URL WebSocket tardive avec son domaine. Il a manqué IPv4, IPv6, localhost et un domaine en .museum. `ABC.app` est un faux positif. Le texte nommé .swf a déclenché l’indice Flash. Le temps est celui d’un passage sur cet exemple, sans SQLite et sans interface.

Pour reproduire sur une copie de la dev.2, appeler `java -Xmx96m -cp "app/OpenTheDoor.jar;app/lib/*" scripts/AnalyzerReference.java` depuis un dossier contenant les bibliothèques et le générateur. Comparer les origines et l’empreinte sur le même poste. Voir les [résultats dev.3](ANALYSIS_BENCHMARKS.md).
