# Fiabilité de la capture · OpenTheDoor 3.0.0-dev.2

See the [00.4 storage study](SQLITE_PERFORMANCE_INVESTIGATION.md) for ten paired trials, the later million-event runs, individual failure scenarios and the measured limits of the comparison.

**26 décembre 2026 · PASS pour les deux références à 100 000 événements.** Le test historique produit 100 000 lignes. Le test SQLite conserve les 100 000 blocs de 128 octets. La relecture après redémarrage retrouve le même contenu.

Les [mesures CSV](CAPTURE_RESULTS_00_2.csv) incluent les nombres exacts d’octets, les durées, les débits, la file, les erreurs et les empreintes des dix scénarios d’écriture. La [procédure](../scripts/benchmark.ps1) crée des données synthétiques dans un dossier horodaté sous `out`. Aucune configuration utilisateur n’est lancée.

## Diagnostic de la phase 00.1

Avant correction, la commande `java -Xmx48m -cp target/OpenTheDoor.jar scripts/LoadCheck.java` a été rejouée avec le JAR 00.1 et le fichier de test inchangé. Le SHA-256 du JAR 00.1 était `195334cf465e96f2588268105dc464b4907838b431650046b27daf1472eac9f5`. Celui du [test](../scripts/LoadCheck.java) reste `2680339ee9e1690ea8b99b74290bff524b588363fa53189645ef9a7c0f08b2e6`.

| Essai console | Produits | Reçus | Lignes écrites | Incomplets signalés | Durée | Lignes/s environ |
| --- | ---: | ---: | ---: | ---: | ---: | ---: |
| 00.1, [livraison précédente](DELIVERY_00_1.md) | 100 000 | 100 000 | 54 780 | 45 220 | 430 ms | 127 395 |
| 00.1, reproduction avant modification | 100 000 | 100 000 | 58 891 | 41 109 | 230 ms | 256 048 |
| 00.2, même source et même limite de tas | 100 000 | 100 000 | 100 000 | 0 | 108 ms | 925 926 |

Le producteur soumettait sans temporisation une tâche par événement. Un seul thread traitait ces tâches avec une file de 256 places. Le refus de soumission levait `RejectedExecutionException`. Le code incrémentait alors un compteur commun « incomplet ». Les traces de la reproduction signalent `queue full or closed`. La fermeture n’intervient qu’après la dernière soumission et attend le traitement de la file. Le sémaphore de 32 Mio n’a émis aucune alerte. Cette combinaison identifie la file pleine comme cause. La vitesse relative des threads explique la variation du nombre de refus.

- La perte mesurée concerne les lignes de métadonnées textuelles. Le flux de sortie du test compte les sauts de ligne en mémoire. Les anciens compteurs reçus et volume comptent les 100 000 soumissions et les 12 800 000 octets, même en cas de refus. Les refus étaient confondus avec les échecs d’écriture.
- Aucun stockage de corps, disque de capture, socket, événement d’ouverture ou de fermeture de connexion n’était exercé dans cette partie. Le test ne permet aucune conclusion sur des paquets perdus sur le réseau. Un refus aurait également empêché toute écriture brute associée si cette option avait été activée.
- Le verdict historique PASS exigeait seulement que lignes et événements incomplets totalisent 100 000. Sur le critère de conservation, les deux essais 00.1 sont **FAIL**. Le nouveau script vérifie aussi le nombre de lignes. Pic de débit, pic de mémoire et ventilation historique des refus par code **NOT TESTED** dans le test original. La limite de tas de 48 Mio n’est pas une mesure de la mémoire consommée.
- L’étape de lecture de l’archive synthétique de 134 217 757 octets et de son URL finale a pris 373 ms avant modification et 360 ms sur la version livrée. Elle précède le chronométrage du journal.

Traces locales conservées dans `out/load-test.log`, `out/dev1-reproduction.log` et `out/capture-20261226-185046/console.log`.

## Conditions des essais SQLite

Windows 10 x64 build 19045, Ryzen 5 3600, six cœurs et douze processeurs logiques, 17 086 861 312 octets de mémoire physique, volume E sur disque SATA ST1000DM010-2EP102. Temurin 21.0.13.1+2, SQLite JDBC 3.55.0.0, tas limité à 192 Mio. Le poste était partagé avec les travaux de compilation et de validation. Les caches disque et la planification des threads ne sont pas contrôlés.

Le [banc Java](../scripts/CaptureBench.java) crée un projet neuf par scénario, schéma 3, journal WAL, synchronisation FULL, quota de 4 Gio, conservation brute activée. La base du test d’erreur SQL contient en plus un déclencheur de panne réservé au test. Le SHA-256 du JAR mesuré est `df186c90ee59e43f89599cae911517979198c2f36dedf1f5e30f186538c0fc80`, identique à celui de la distribution. Les mesures de référence viennent de `out/capture-20261226-185046`.

Le chronomètre part après l’ouverture de la session et inclut production, attente éventuelle et fermeture avec vidage. La vérification binaire se déroule ensuite. Le débit moyen porte sur les événements validés, le maximum sur les différences de compteurs échantillonnées toutes les 100 ms avec une dernière fenêtre éventuellement plus courte. Un pic de validation par lots peut dépasser le rythme de production. Le maximum de mémoire est le tas Java utilisé observé au même rythme, y compris au début et à la fin. Il exclut mémoire native, caches système et éventuels pics entre deux mesures. La taille est celle de la base et des éventuels fichiers WAL et SHM à la fermeture, avant relecture. Le pic d’occupation disque temporaire est **NOT TESTED**.

## Mesures de référence

| Scénario | Produits | Reçus | Persistés | Incomplets | Rejetés | Durée s | Moy. év/s | Pic év/s | Tas max. Mio | Stockage octets |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| 1 000 | 1 000 | 1 000 | 1 000 | 0 | 0 | 0,200 | 5 008 | 5 416 | 5,0 | 364 544 |
| 10 000 | 10 000 | 10 000 | 10 000 | 0 | 0 | 0,889 | 11 249 | 20 454 | 7,2 | 2 826 240 |
| 100 000 | 100 000 | 100 000 | 100 000 | 0 | 0 | 7,863 | 12 718 | 20 846 | 11,4 | 27 402 240 |
| 1 million | 1 000 000 | 1 000 000 | 1 000 000 | 0 | 0 | 100,657 | 9 935 | 20 880 | 67,9 | 273 154 048 |
| 8 clients TCP | 80 000 blocs | 168 lectures | 168 | 0 | 0 | 0,829 | 203 | 375 | 26,5 | 10 444 800 |
| Charge régulée | 300 000 | 300 000 | 300 000 | 0 | 0 | 60,100 | 4 992 | 20 072 | 66,7 | 82 014 208 |
| Arrêt avec file | 50 000 | 50 000 | 50 000 | 0 | 0 | 4,579 | 10 919 | 25 461 | 20,4 | 13 742 080 |
| Erreur SQL injectée | 10 000 | 10 000 | 1 544 | 8 192 | 264 | 0,568 | 2 720 | 5 191 | 10,5 | 516 096 |
| File forcée à 16 | 10 000 | 10 000 | 16 | 0 | 9 984 | 0,134 | 119 | 158 | 6,5 | 94 208 |
| Espace SQLite limité | 10 000 | 10 000 | 2 049 | 7 951 | 0 | 0,330 | 6 204 | 15 350 | 11,5 | 651 264 |
| Redémarrage, relecture | 0 nouveau | 0 nouveau | 100 000 conservés | 0 | 0 | 0,221 | 452 489 lus/s | s.o. | 12,1 | 27 402 240 |

Le redémarrage lance une **nouvelle JVM**, rouvre le projet de 100 000 événements et vérifie la base. Les 221 ms mesurent le contrôle et la relecture après ouverture. Aucun événement n’est écrit. Pic de lecture **NOT TESTED**. Le débit de relecture est approximatif, calculé sur la durée arrondie en millisecondes.

## Deuxième passage complet

La [répétition au format CSV](CAPTURE_REPEAT_00_2.csv) a utilisé le même JAR et le même disque dans `out/capture-20261226-185514`. Le test historique a écrit 100 000 lignes en 107 ms. SQLite a conservé 100 000 blocs en 6,951 s et un million en 69,871 s, soit respectivement 14 387 et 14 312 événements/s. Les empreintes et tailles des bases des séries complètes concordent. Les mêmes contrôles de panne et de saturation ont réussi. Les différences de durée et de tas observé dépendent entre autres de la charge du poste et du ramasse-miettes.

Le nouveau processus de vérification a relu 100 000 événements en 216 ms. Le tas observé pendant la relecture a culminé à 12 643 952 octets. L’ouverture du bureau et du projet a pris 1 448,8 ms. La dernière page est apparue dans le modèle de la table en 113,8 ms. La médiane des 101 requêtes seules est de 2,389 ms, le maximum de 5,073 ms.

## Contrôles d’intégrité et d’arrêt

1. Chaque bloc synthétique contient un numéro de 64 bits suivi d’octets déterministes. Le lecteur vérifie l’ordre, la taille et chaque octet recalculé. Sur les essais complets, séquence, numéro et rang doivent être égaux. Sur les essais dégradés, les blocs restants doivent être ordonnés et valides. Une empreinte SHA-256 est calculée sur la concaténation. Chaque essai vérifie également `PRAGMA integrity_check`, l’état final et les compteurs persistés.
2. Les 100 000 blocs donnent `af5bc87949a36d3a3277ce36ec46aebda5c40dffb1925e3f64f778920eb71850`, y compris après redémarrage. Le million donne `89a73969f1f2a52a2c00b55b3c3700ec5e99a5d718bc9509a7d028a9781d48c9`. Les essais unitaires comparent aussi directement les empreintes attendues et lues.
3. Chaque client TCP envoie 10 000 blocs de 128 octets vers une écoute éphémère sur 127.0.0.1. Les huit flux totalisent 10 240 000 octets. Les 168 lectures reflètent le découpage du transport. Les huit empreintes reconstituées par connexion correspondent aux huit flux produits. Les huit fins de connexion figurent dans SQLite. Le mélange chronologique peut varier d’un essai à l’autre.
4. Le test régulé émet 500 événements toutes les 100 ms pendant une minute. L’arrêt avec charge laisse 8 004 événements en attente au moment de fermer le journal et zéro après fermeture. Les tests réseau vérifient séparément les sockets et la libération du port. Une fermeture ne peut récupérer les octets qui n’ont pas encore été lus.
5. Le test de panne SQL force l’échec d’une insertion à partir du numéro 2 049. Tout le lot en cours est annulé. Le journal signale STORAGE et compte les nouvelles soumissions refusées. Le test de saturation utilise une file de 16 entrées et un producteur sans attente. Les 9 984 refus sont visibles, la session est incomplète. Les nombres exacts dépendent de la concurrence.
6. Une limite de 160 pages sur la connexion du banc déclenche le vrai code SQLITE_FULL sans remplir le disque du poste. Le premier essai masquait cette erreur par une nouvelle annulation après l’annulation automatique de SQLite. La correction conserve le code de panne, écarte la connexion devenue inutilisable et tente une seule écriture finale du bilan sur une nouvelle connexion vérifiée. Le nouvel essai retrouve les 7 951 événements incomplets et les 2 049 blocs validés. Si le support reste inaccessible, le bilan peut lui aussi échouer. Une session restée active est marquée interrompue au prochain démarrage.
7. Le test RecoveryTest coupe brutalement une JVM de test après une transaction validée et pendant une seconde transaction de 4 Mio. La JVM suivante retrouve le BLOB validé de cinq octets, aucune ligne de la seconde transaction et l’état INTERRUPTED. La taille du WAL observée dans la reproduction isolée est de 2 463 792 octets.

## Consultation et limites

Sur le million de lignes, 101 requêtes de 50 éléments via Sessions.events ont pris 2,681 ms en médiane et 6,193 ms au maximum. L’accès initial à la dernière page a pris 2,942 ms. Ces durées excluent JavaFX. Le [contrôle graphique séparé](../scripts/WorkspaceReplay.java) a ouvert le bureau et le projet en 1 508 ms, puis retrouvé la page 999 951 à 1 000 000 en 47,2 ms après activation du bouton. Cette dernière mesure s’arrête quand les lignes sont présentes dans la table. Il ne s’agit pas d’une mesure de cadence de rendu.

La file limite le travail admis à 8 192 entrées ordinaires et 32 Mio de données en attente, avec une réserve de 256 transitions de connexion. Un lot traite au plus 512 entrées et cesse de prendre des éléments après avoir atteint 2 Mio. Un dernier élément peut franchir ce seuil. Le producteur direct attend si nécessaire. Sur TCP, le lecteur automatique suspend les lectures à 75 % de l’un des budgets et reprend à 50 % ou moins des deux. Le proxy régule ses lectures manuelles. Des lectures déjà engagées, les corps HTTP agrégés et les écritures concurrentes peuvent encore saturer la file.

Les événements reçus sont les appels au journal. À l’instant du relevé, reçus = validés + en attente + incomplets + rejetés. Une transition de connexion est distincte d’un événement de données. Le journal technique indique l’activité et les erreurs. Une lecture TCP n’établit aucune frontière de message applicatif.

Le débit n’est pas garanti. Après une coupure, les événements encore en mémoire peuvent rester inconnus. La capture passive et UDP ne sont pas fournis dans cette phase. Les datagrammes et les paquets observés passivement peuvent disparaître en amont du journal, notamment dans les tampons du système ou du pilote. La régulation du lecteur TCP ne s’y applique pas. Essais de plusieurs heures, panne matérielle, coupure électrique et redémarrage physique Windows **NOT TESTED**.

## Reproduire sur le poste de développement

Après fabrication avec JDK 21, exécuter `./scripts/benchmark.ps1 -TestDesktop` avec JAVA_HOME désignant ce JDK. Le script accepte également `-Jdk` et `-Build`. La sortie locale contient les projets synthétiques, les journaux, les fichiers de mesures, les sommes de contrôle et, avec l’option graphique, la capture de la dernière page. Les tests utilisent uniquement des entrées générées. Prévoir de la place pour les bases et les fichiers temporaires. Aucun essai ne modifie les projets du profil personnel.
