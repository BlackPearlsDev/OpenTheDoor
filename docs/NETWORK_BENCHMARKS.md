# Mesures réseau · Phase 00.5

## Conditions

Windows 10 x64 build 19045, Ryzen 5 3600, 16 Gio de RAM, disque SATA ST1000DM010, Temurin 21.0.13.1+2, Netty 4.1.142.Final et SQLite JDBC 3.55.0.0. Tous les sockets des bancs sont locaux et les données déterministes. Les durées et les pics échantillonnés de tas Java sont propres à ce poste. Ils excluent la mémoire native, le cache du système et les pics entre sondes. Le support Windows complet est mesuré sans désactiver WAL, synchronous=FULL, les contraintes ou les contrôles de relecture.

## Six transports

[NetworkBench.java](../scripts/NetworkBench.java) exécute le service de production et le client intégré dans une même JVM de 64 à 256 Mio de tas. Six écoutes démarrent ensemble, TCP et UDP sur le même numéro. Une septième écoute TCP tente volontairement le port occupé. Elle échoue et laisse les six autres disponibles. Les séries se suivent par transport et l’écoute mesurée est arrêtée après sa série. Une barrière maintient les pairs actifs pendant le comptage. Le banc redémarre ensuite les six pour la charge mixte.

Chaque échange transmet 512 octets binaires dans chaque sens, avec une seule opération en cours par client. TCP, UDP, WS et WSS utilisent l’écho. POST /bench attend la réponse binaire configurée. UDP temporise de 2 ms entre échanges. La création des clients précède le chronomètre. Le premier envoi HTTP peut inclure la connexion et TLS. La durée de série inclut les synchronisations. Le temps aller-retour moyen est calculé par requête. Le temps d’arrêt inclut les écritures restantes. Les contrôles et les détails de trames font varier les compteurs WS. Les lignes ne forment pas un classement des transports.

### JAR de livraison avec activité disque concurrente

Le banc historique de stockage tournait sur le même volume pour solliciter les écritures concurrentes. Journal local `out/dev5-fair-final.log`. Les résultats incluent la relecture des BLOB par session, pair et direction. Les séries à un transport ont conservé exactement 2 039 808 octets utiles dans les deux sens réunis, avant contrôles WS.

| Série | Pairs actifs | Échanges | Série en ms | Aller-retour moyen en µs | Arrêt en ms | Événements validés |
| --- | ---: | ---: | ---: | ---: | ---: | ---: |
| TCP | 16 | 1 024 | 105,89 | 1 617 | 14 575,32 | 2 048 |
| UDP | 4 | 200 | 773,71 | 435 | 3 299,76 | 400 |
| HTTP | 8 | 192 | 161,73 | 6 627 | 3 354,34 | 384 |
| HTTPS | 8 | 192 | 260,53 | 10 792 | 3 047,51 | 384 |
| WS | 8 | 192 | 19,24 | 782 | 5 398,03 | 800 |
| WSS | 8 | 192 | 25,27 | 1 014 | 845,26 | 792 |

**PASS** pour les six séries et la charge mixte de six écoutes × deux pairs × 20 échanges. Les 12 pairs sont simultanément actifs, dont deux correspondants UDP. Les 240 échanges ont pris 56,96 ms, puis l’arrêt groupé 13 100,88 ms. Les contenus applicatifs relus représentent 245 760 octets. Les dix cycles de redémarrage, la fermeture sur connexion ouverte et le contrôle final de la base réussissent. Pic de tas observé de 49 855 880 octets. Les sessions de trafic contrôlé ne présentent aucun événement incomplet ou rejeté. Le conflit volontaire produit une session ERROR sans trafic.

### Échecs et corrections pendant la mission

- **FAIL initial** sur le banc à threads virtuels. Des délais d’attente ont interrompu la barrière avec une méthode d’envoi synchronisée. Un verrou réentrant sérialise désormais les requêtes de chaque client sans maintenir un moniteur pendant les appels bloquants. Les séries ont ensuite réussi.
- **FAIL en répétition avant livraison**. Sur un essai à six écrivains, la session HTTP a compté 80 observations incomplètes sur 80, avec un état STORAGE. Le code initial ne permettait pas d’identifier le code SQLite précis. Les autres sessions ont terminé. Un autre profilage isolé a mesuré environ 1,17 à 1,42 s par commit de 512 événements sur le disque, pour quelques millisecondes d’insertion. Le délai SQLite d’un écrivain pouvait être consommé pendant les validations des autres.
- **Correction et PASS**. Les écrivains du projet prennent un tour équitable avant d’entamer la transaction. Un verrou SQLite externe garde son délai et une erreur d’occupation a désormais un code distinct. Le test de régression retient volontairement le droit d’écrire, vérifie les échos TCP et UDP et le compteur en attente, puis libère la file et exige les quatre observations. Une première répétition après correction a mesuré 71,22 ms en charge mixte puis 3 670,91 ms d’arrêt. La répétition du tableau a réussi sous charge disque plus forte. Le temps d’attente avant écriture reste variable. Un manque d’espace ou une surcharge prolongée peut encore provoquer des rejets.
- **PASS sur le budget partagé**. Un test réserve les 64 Mio de crédits sans allouer un corps équivalent, refuse le dépassement puis vérifie la restitution sur succès et erreur. Une saturation réelle de cette enveloppe par des clients réseau reste **NOT TESTED**.

## JavaFX

Le contrôle de livraison utilise un projet isolé. **PASS** pour 240 échanges UDP avec console figée, puis 4 096 allers-retours TCP de 128 octets avec la console active, pause de 45 ms tous les 64 échanges. Temps total de 3 106 ms. Sur 64 sondes JavaFX, le 95e centile du délai de traitement vaut 0,17 ms et le maximum 7,50 ms. Ces sondes mesurent le délai d’une tâche, sans prétendre mesurer les images par seconde. La session cumulée avec la démo, le client et le diagnostic contient 8 198 événements et 1 048 644 octets, sans rejet ni événement incomplet. Le parcours vérifie aussi la lecture UTF-8 et le lien entre une observation et une hypothèse.

## Référence de stockage de la phase 00.2

[CaptureBench.java](../scripts/CaptureBench.java) injecte des blocs déterministes numérotés de 128 octets directement dans le journal historique de projet avec un plafond de 192 Mio. Le chronomètre inclut le vidage, puis le programme vérifie séparément les séquences, tailles, octets et empreintes. Cette mesure isole le stockage, sans débit de sockets ni détection V2. Le test TCP réel distinct compte les lectures du système.

La première compilation intégrée a produit le [CSV de référence](CAPTURE_RESULTS_00_5.csv). **PASS** pour 100 000 événements de compatibilité en 90 ms sous 48 Mio. SQLite a enregistré 100 000 événements en 7,237 s, puis 1 000 000 en 87,701 s, soit 11 402 événements par seconde. Le pic de tas échantillonné du million vaut 15 783 112 octets. La base et ses fichiers de travail mesuraient 273 260 544 octets. Au déclenchement de l’arrêt, 7 743 événements restaient en attente. Après vidage, les compteurs en attente, incomplets et rejetés sont nuls. La relecture confirme le SHA-256 `89a73969f1f2a52a2c00b55b3c3700ec5e99a5d718bc9509a7d028a9781d48c9`. La vue JavaFX atteint la séquence 1 000 000 sur sa dernière page.

| Scénario de référence | Résultat et interprétation |
| --- | --- |
| Flux TCP local | PASS, 80 000 écritures de données, 168 lectures regroupées et contenu vérifié. |
| Charge soutenue | PASS, 300 000 événements en 61,230 s. |
| Arrêt | PASS, 7 982 en attente sur 50 000 au déclenchement, 50 000 validés. |
| Erreur injectée | PASS pour le signalement. 1 553 validés, 8 192 incomplets, 255 refusés. |
| File volontairement limitée | PASS pour le signalement. 16 validés et 9 984 refusés. |
| Disque plein simulé par limite SQLite | PASS pour le signalement SQLITE_FULL. 1 544 validés, 8 192 incomplets et 264 refusés. Aucun volume physique rempli. |

## Répétitions sur la version livrée

**PASS** pour les dix scénarios du [CSV de livraison](CAPTURE_RELEASE_00_5.csv). Le test de compatibilité inscrit 100 000 événements en 98 ms sous 48 Mio. Le banc SQLite a tourné avec d’autres opérations sur le disque, dont les échanges des six services. Le même JAR et la même classe de mesure ont ensuite été utilisés pour une mesure isolée sur un nouvel espace, avec le seul argument de scénario `1000000`. Journal local `out/dev5-isolated-million.log`.

| JAR final, un million d’événements | Durée | Événements par seconde | Pic de tas mesuré | Incomplets | Rejetés |
| --- | ---: | ---: | ---: | ---: | ---: |
| Écritures concurrentes sur le disque | 120,509 s | 8 298 | 70 091 280 octets | 0 | 0 |
| Essai isolé | 69,152 s | 14 461 | 72 589 136 octets | 0 | 0 |

Les deux lectures donnent la même empreinte que la référence ci-dessus. Dans les deux cas, 7 743 événements restaient en attente au début de la vidange. La consultation paginée de 101 pages de 50 lignes donne une médiane de 2,424 ms sous charge et 2,063 ms en essai isolé. Dans le contrôle complet, la dernière page du bureau était disponible en 97,5 ms et affichait la séquence 1 000 000. La réouverture séparée de la base de 100 000 événements a retrouvé son empreinte en 203 ms.

Le flux soutenu final atteint 300 000 événements en 60,112 s. L’arrêt avec 8 005 événements en attente conserve les 50 000 lignes attendues. Pour les trois erreurs imposées, le nombre reçu reste égal à la somme des enregistrements, incomplets et rejets. Dans l’ordre de ces trois compteurs, l’erreur injectée donne 1 551, 8 192 et 257. La file saturée donne 16, 0 et 9 984. La limite de pages SQLite donne 1 537, 8 192 et 271. Ces épreuves provoquent des pertes volontaires pour vérifier leur signalement.

**PASS** également sur le runtime Java embarqué. Dans une extraction de contrôle distincte, le lanceur appelle le banc compilé séparément, sans Java système, en conservant le JAR applicatif et ses bibliothèques. La répétition mêlant les six transports prend 84,54 ms puis 8 500,83 ms de vidage, avec 57 467 184 octets de tas échantillonnés au maximum sur le processus. Les six séries et les redémarrages passent. Un essai complémentaire du lanceur CLI de production inchangé avec trois clients Python indépendants confirme huit observations TCP, UDP et HTTP sans contenu brut, avec vérification de l’écho, du statut 200 et du défaut 404. Les journaux sont `out/dev5-runtime.log` et `out/dev5-cli-final.log`.

Ces séries ne constituent pas une étude comparative contrôlée avec dev.4. La variabilité du disque, les compilations, les autres écritures et le moment de l’échantillonnage du tas influencent les résultats. Voir également l’[étude antérieure](SQLITE_PERFORMANCE_INVESTIGATION.md).

## Reproduire sur des données de test

Après la compilation de livraison, utiliser PowerShell depuis la racine du dépôt. Le banc crée un espace et une identité temporaire. Garder les sorties hors de Git. Pour mesurer la concurrence disque, lancer les deux essais dans deux consoles différentes. Pour la référence, les exécuter séparément.

```powershell
$jdk = (Resolve-Path 'out/tools/jdk-21.0.13.1+2').Path
$build = 'target/windows-release'
$run = (New-Item -ItemType Directory -Path "out/network-$(New-Guid)").FullName
$cp = "$build/OpenTheDoor.jar;$build/lib/*;$run"
& "$jdk/bin/javac.exe" -encoding UTF-8 -cp $cp -d $run scripts/NetworkBench.java
& "$jdk/bin/java.exe" -Xms64m -Xmx256m -cp $cp NetworkBench "$run/work"
.\scripts\benchmark.ps1 -Jdk $jdk -Build $build -TestDesktop
```

Les [contrôles de transport](TRANSPORT_ADAPTERS.md) et les [essais TLS indépendants](TLS_CONFIGURATION.md) complètent le banc intégré. Les pertes UDP avant réception, les limites absolues à 16 serveurs, les longues campagnes et les performances d’un deuxième poste sont **NOT TESTED**.
