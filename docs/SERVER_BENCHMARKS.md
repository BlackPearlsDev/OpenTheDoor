# Mesures de la phase 00.9 · Windows x64

Mesures locales du 27 décembre 2026, JDK 21.0.13.1+2, données générées. Ces résultats décrivent des passages distincts. Un échantillon de tas utilisé n’inclut pas toute la mémoire native ou graphique. Les centiles et la moyenne ne prédisent pas les plus longs arrêts du stockage.

## Moteur sans réseau

`ScenarioBench` sur la construction intégrée `verify9`, tas de 64 à 192 Mio. Chronométrage après 20 000 événements de chauffe. **PASS** pour l’intégrité sur chaque ligne. Les événements PING incluent la sélection et la construction de PONG. Les délais de cet essai sont logiques.

| Cas | Clients / moteurs | Événements | Durée | Événements/s | p95 µs | Tas Mio | Réponses |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| PING | 1 / 1 | 1 000 | 0,005 s | 189 710 | 5,7 | 14,1 | 1 000 |
| PING | 1 / 1 | 10 000 | 0,047 s | 214 211 | 4,7 | 39,9 | 10 000 |
| PING | 1 / 1 | 100 000 | 0,197 s | 507 919 | 2,8 | 41,2 | 100 000 |
| PING | 1 / 1 | 1 000 000 | 1,301 s | 768 698 | 1,5 | 49,2 | 1 000 000 |
| PING | 8 / 2 | 100 000 | 0,040 s | 2 489 655 | 4,4 | 49,2 | 100 000 |
| Profil Orbite, état et compteur | 4 / 2 | 10 000 | 0,342 s | 29 214 | 284,6 | 48,3 | 10 000 |
| Attente | 1 / 1 | 10 000 | 0,040 s | 251 336 | 5,1 | 48,5 | 10 000 |
| Erreurs demandées | 1 / 1 | 10 000 | 0,022 s | 448 019 | 2,5 | 48,4 | 0 |
| Trames incomplètes | 1 / 1 | 10 000 | 0,046 s | 219 138 | 5,5 | 48,2 | 0 |
| Budget dépassé | 4 / 1 | 1 000 | 0,008 s | 131 817 | 33,8 | 14,4 | 0 |

Les trois dernières lignes produisent respectivement 10 000, 10 000 et 1 000 erreurs attendues. Aucune erreur ni trame incomplète dans les séries valides. Annulation observée en 93,8 µs après 1 002 événements. Un [second passage du moteur](SCENARIO_ENGINE.md) a mesuré 1,799 s pour un million de PING.

## Réseau, interface et export

- **PASS** pour les [mesures réseau](SCENARIO_TRANSPORTS.md) avec huit clients TCP indépendants et deux instances Orbite, capture brute et reconstruction de chaque flux en base. 10 000 messages, 10 000 réponses, aucun refus, aucune trame incomplète. Débit de 918,2/s, p95 de 1,411 ms et pic échantillonné de 157,03 Mio avec clients. La fermeture avec vidange prend 4,253 s. L’arrêt avec quatre attentes et un client excédentaire prend 343 ms. Les trames abandonnées sont comptabilisées.
- **PASS** pour `ServerDesktopBench` avec l’éditeur visible, 100 000 PING Orbite en 1,981 s, 50 475/s et 61 820 768 octets de tas échantillonné. Sur 330 sondes de la file JavaFX, p95 de 0,207 ms et maximum de 1,202 ms. Ce test mesure le délai de prise en charge d’une tâche, sans prétendre mesurer la fréquence d’affichage. Le laboratoire de protocoles a traité 250 000 messages en 1,264 s avec p95 de 0,326 ms.
- **PASS** pour `ServerExportCheck`. Export privé du modèle en 842,79 ms, ZIP de 18 924 576 octets sur la construction intégrée. Compilation avec `build.cmd`, seconde compilation par Maven hors ligne, neuf tests exécutés séparément sur chaque résultat. Deux clients indépendants ont comparé les douze réponses avec leurs références, vérifié des compteurs de 2 et 1 et constaté deux fins de flux et une sortie normale.

## Non-régression et stockage

- **PASS** pour `LoadCheck` inchangé, 134 217 757 octets développés et dernière URL détectée, 100 000 événements inscrits sur 100 000.
- **PASS** pour les mêmes séries `CaptureBench` avec WAL et contrôles d’intégrité maintenus. Le million d’événements de 128 octets prenait 79,905 s au rapport précédent, puis 83,319 s sur la base dev.8 rejouée. Deux passages dev.9 ont pris 93,539 et 93,780 s avec d’autres vérifications en parallèle. Un passage isolé a pris 85,516 s, soit 11 694 événements/s, avec un pic échantillonné de 70 424 480 octets, zéro rejet et zéro événement incomplet. Les empreintes des quatre passages de cette phase concordent. Les pannes et la saturation injectées signalent explicitement les données non écrites. Réouverture après arrêt, 50 000 événements à la fermeture et 300 000 événements en continu vérifiés.
- **PASS** pour le protocole, 351,687 ms par million de corps simples, 1 065,396 ms en structure imbriquée et 395,613 ms pour découper un million de messages fragmentés. Zéro octet inexpliqué. Vérification du corpus, 50 comparaisons persistées, 50 allers-retours ZIP et 100 annulations.
- **PASS** pour `StreamBench` sur un million de segments, 128 000 000 octets, 1 654,63 ms et p95 de navigation de 0,1282 ms. `InspectionBench` confirme la réouverture et l’empreinte sur 12,8 Mo. `BinaryBench` valide la recherche, les jokers, l’alignement, l’annulation et les transformations.
- **PASS** pour l’import PCAP d’un million de paquets en 45,151 s, 45 407 752 octets de tas échantillonné. Aucun rejet, paquet incomplet ou tronqué. Pertes antérieures au fichier inconnues. PCAPNG de 10 000 paquets et quatre flux vérifié. Capture Npcap 1.79 sur deux sockets locaux pendant 120 s, 24 000 datagrammes émis, reçus, stockés puis vérifiés sur 59 parties. Zéro perte rapportée. Le parcours guidé conserve 36 octets utiles sur 68.
- **PASS** pour les six écoutes V2, démarrage avec conflit isolé, dix relances et intégrité après arrêt. Le cas TCP historique à 16 clients a pris 16,621 s pour la fermeture sur le disque partagé. Ce délai et la variabilité SQLite restent au suivi. Le banc de stockage sous 96 Mio a traité 128 versions, 128 rapports, 4 096 résultats et 8 Mio simulés. L’export filtré comptait 75 fichiers et a pris 3,683 s.
- **PASS** pour 300 relances en concurrence avec Investigation, 40 redémarrages JavaFX et le contrôle de migration de 50 anciennes tables, restauration et reprise après interruption.

## Reproduire sur des données neuves

Depuis le dépôt, compiler avec JDK 21. Adapter les chemins de sortie et choisir un nouveau répertoire pour chaque essai. Les bancs de capture native exigent le paramètre explicite `--loopback`. Conserver les fenêtres de test sur un profil temporaire.

```powershell
.\mvnw.cmd -o -B -ntp "-Dotd.buildDirectory=target/verify9" "-Dotd.ui=true" clean verify
.\scripts\benchmark.ps1 -Build target/verify9 -TestDesktop
$dir = New-Item -ItemType Directory -Path "out/server-bench-$([guid]::NewGuid())"
$lib = "target/verify9/lib"
$cp = "target/verify9/OpenTheDoor.jar;$lib/*;$dir"
javac -encoding UTF-8 -cp $cp -d $dir scripts/ScenarioBench.java scripts/ServerDesktopBench.java scripts/LiveServerBench.java scripts/validation/ServerExportCheck.java
java -Xms64m -Xmx192m -cp $cp ScenarioBench
java -Xms64m -Xmx192m --module-path $lib --add-modules javafx.controls,javafx.swing -cp $cp openthedoor.desktop.ServerDesktopBench "$dir/desktop"
java -Xmx512m -cp $cp LiveServerBench "$dir/network"
java -cp $cp ServerExportCheck export "$dir/Orbite.zip"
Expand-Archive -LiteralPath "$dir/Orbite.zip" -DestinationPath "$dir/lab"
& "$dir/lab/build.cmd"
java -cp $cp ServerExportCheck test "$dir/lab"
```

Le test autonome démarre uniquement le lanceur issu de l’export synthétique construit pendant le contrôle. N’utilisez pas de projet exécutable reçu d’un tiers. Le [rapport de livraison](DELIVERY_00_9.md) conserve les résultats finaux et les contrôles non réalisés.
