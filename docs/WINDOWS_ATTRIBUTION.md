# Identifier une application Windows · 00.9.4

Lors d’une observation passive avec Npcap, la recherche de processus exige l’accord de l’utilisateur. Elle peut donner le nom du programme et le côté local d’un échange. Une adresse trouvée dans le fichier du jeu ne suffit jamais à lui attribuer une communication. Si un émulateur possède la connexion Windows, seul son processus hôte est visible par cette méthode. L’identité de l’application Android exige ses propres preuves.

## Ce que signifie le résultat

| Information | Origine et limite |
| --- | --- |
| Application | Description du fichier du processus Windows, puis nom du produit ou nom de l’exécutable. Une description est déclarative. Deux programmes peuvent avoir le même libellé. |
| Instance | PID et date de démarrage locale du processus. Les anciens enregistrements sans ces deux données restent incomplets. |
| Envoyé ou reçu | Le côté local correspond respectivement à la source ou à la destination du paquet. Un paquet reçu peut appartenir au jeu tout en provenant de son serveur. Un même processus aux deux extrémités laisse le sens indéterminé. |
| Mon jeu | Concordance exacte du chemin de l’EXE sélectionné avec celui de l’instance active, sur un échantillon TCP dont le côté local est connu. Confiance moyenne. Cette concordance ne prouve ni le contenu du binaire en mémoire, ni l’identité de son éditeur. Un lanceur et un processus enfant peuvent différer. |
| Autre application | La comparaison a abouti et les deux fichiers locaux sont distincts. Un nom différent seul ne permet pas de conclure. |
| Application ou relation inconnue | Aucune association fiable, informations manquantes ou ambiguïté. Un processus peut avoir un nom connu alors que son lien avec le jeu reste indéterminé. |

## Méthodes et limites

Le service [WindowsAttribution](../src/openthedoor/discovery/nativecap/WindowsAttribution.java) interroge les tables système seulement pendant le direct Windows autorisé. Les deux sens sont recherchés. Les observations déjà enregistrées ne sont jamais enrichies à partir des processus actuels.

- **TCP** — [GetExtendedTcpTable](https://learn.microsoft.com/en-us/windows/win32/api/iphlpapi/nf-iphlpapi-getextendedtcptable) fournit des lignes [IPv4](https://learn.microsoft.com/en-us/windows/win32/api/tcpmib/ns-tcpmib-mib_tcprow_owner_pid) et [IPv6](https://learn.microsoft.com/en-us/windows/win32/api/tcpmib/ns-tcpmib-mib_tcp6row_owner_pid). Le service vérifie adresses, ports et état. Il écarte notamment les sockets en écoute et l’état TIME_WAIT. Des PID en conflit annulent l’attribution.
- **UDP** — [GetExtendedUdpTable](https://learn.microsoft.com/en-us/windows/win32/api/iphlpapi/nf-iphlpapi-getextendedudptable) indique le propriétaire de la liaison locale [IPv4](https://learn.microsoft.com/en-us/windows/win32/api/udpmib/ns-udpmib-mib_udprow_owner_pid) ou [IPv6](https://learn.microsoft.com/en-us/windows/win32/api/udpmib/ns-udpmib-mib_udp6row_owner_pid). Le correspondant distant manque. Une adresse générique ou plusieurs propriétaires possibles empêchent l’attribution. La confiance reste faible et la relation au jeu reste inconnue.
- **Temps et charge** — La mesure arrive après le paquet. Le processus doit avoir démarré au plus tard à l’instant observé. L’écart maximal est de 1,5 seconde, avec 50 ms de tolérance pour une horloge en avance. Le service limite les interrogations à 16 par seconde et les tables à 2 Mio. Il peut réutiliser un résultat pendant 250 ms pour les mêmes adresses, ports, sens et transport. Un processus mort, une connexion trop courte, un port réutilisé, un changement d’horloge, une interface non prise en charge ou une file en retard peuvent empêcher ou fragiliser l’identification.
- **Nom** — [ProcessHandle.Info](https://docs.oracle.com/en/java/javase/21/docs/api/java.base/java/lang/ProcessHandle.Info.html) donne le chemin de commande et la date de démarrage lorsque le système le permet. [WindowsProcessLabel](../src/openthedoor/discovery/nativecap/WindowsProcessLabel.java) vérifie la [correspondance du lecteur](https://learn.microsoft.com/en-us/windows/win32/api/fileapi/nf-fileapi-querydosdevicew), son [type](https://learn.microsoft.com/en-us/windows/win32/api/fileapi/nf-fileapi-getdrivetypew) et les [attributs du chemin](https://learn.microsoft.com/en-us/windows/win32/fileio/file-attribute-constants). Le libellé détaillé est réservé aux EXE sur volume local fixe, sans point de réanalyse, accès hors ligne ou rappel à la demande. Les chemins réseau, trop longs ou ambigus sont écartés. Le contrôle du chemin suppose un poste de confiance et ne protège pas contre un remplacement concurrent du fichier.
- **Ressource de version** — Les fonctions système [GetFileVersionInfoSizeExW](https://learn.microsoft.com/en-us/windows/win32/api/winver/nf-winver-getfileversioninfosizeexw), [GetFileVersionInfoExW](https://learn.microsoft.com/en-us/windows/win32/api/winver/nf-winver-getfileversioninfoexw) et [VerQueryValueW](https://learn.microsoft.com/en-us/windows/win32/api/winver/nf-winver-verqueryvaluew) consultent les métadonnées de version. Les limites sont de 256 Kio par ressource, huit traductions examinées, 128 caractères par libellé et 128 instances en cache. Une ressource inaccessible ou un libellé suspect entraîne le retour au nom de l’exécutable.

Aucun démarrage de programme, aucune injection, aucune lecture de mémoire privée, aucun argument de commande ni titre de fenêtre. La comparaison ne conserve pas le chemin de l’exécutable du processus. Le PID, sa date de lancement, le nom et le libellé restent des données locales privées. Consulter les [précautions de partage](CAPTURE_PRIVACY.md).

## Vérification

Les [tests de tables générées](../src/test/java/openthedoor/discovery/nativecap/WindowsAttributionTest.java) couvrent les deux sens TCP et UDP, IPv4 et IPv6, les conflits, les libellés de secours et les champs hors limites. Les [tests natifs](../src/test/java/openthedoor/discovery/nativecap/WindowsAttributionIT.java) s’activent explicitement avec le contrôle [Npcap sur boucle locale](../src/test/java/openthedoor/discovery/nativecap/NpcapLoopbackIT.java).

```powershell
.\mvnw.cmd "-Dtest=WindowsAttributionTest,WindowsAttributionIT,NpcapTest,NpcapLoopbackIT" "-Dotd.npcap.loopback=true" test
```

Le 27 décembre 2026, sur Windows x64, JDK 21 et Npcap 1.79, 14 tests isolés ont réussi. L’essai réel a identifié la JVM propriétaire des deux extrémités TCP et UDP et retrouvé sa description de version. Le sens est resté indéterminé sur cette paire locale. Le contrôle UDP a retrouvé 200 datagrammes distincts sur 200 et le pilote a rapporté zéro perte. La comparaison des chemins utilise un côté unique simulé à partir de cette instance connue. Les sens uniques sur une carte physique, les processus protégés et les données de jeux tiers n’ont pas été testés.
