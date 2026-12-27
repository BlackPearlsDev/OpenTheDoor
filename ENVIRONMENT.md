# Environnement vérifié le 27 décembre 2026

Phase 00.8. JDK 21 et bibliothèques d’exécution inchangés. Validation sur données générées, tests de bouclage avec les seuls ports locaux réservés par les bancs et mesures JavaFX. Voir les [résultats du laboratoire](docs/PROTOCOL_BENCHMARKS.md).

Phase 00.7. Même poste Windows et JDK que la phase 00.6. Aucun pilote, certificat ou outil de développement supplémentaire n’a été installé. Le banc de réassemblage utilise un oracle Java indépendant sur données générées. Voir les [campagnes de mesure](docs/RECONSTRUCTION_BENCHMARKS.md).

Phase 00.6. Npcap 1.79 et libpcap 1.10.4 déjà installés, JNA 5.17.0, dpkt 1.9.8 isolé pour le contrôle indépendant. Wireshark et tshark non trouvés. Voir la [validation du corpus](docs/CAPTURE_VALIDATION_CORPUS.md). Windows 10 x64 build 19045, Ryzen 5 3600, 16 Gio de RAM, disque SATA ST1000DM010. Temurin 21.0.13.1+2, JSSE, Netty 4.1.142.Final et SQLite JDBC 3.55.0.0. Les essais indépendants utilisent également Python 3.12.2 et OpenSSL 3.0.13. L’application portable garde son runtime Java privé. Les essais s’exécutent sur la boucle locale avec des profils isolés. Voir les [mesures](docs/NETWORK_BENCHMARKS.md).

Phase 00.4. Les essais utilisent le JDK Temurin 21.0.13.1+2 dans out/tools. Android Build Tools 36.0.0, plateforme 37.0, compilateurs C# et MSVC locaux et Unity 6000.7.0f1 avec Unity CLI 1.4.0 portable ont servi aux échantillons. Aucun de ces outils de compilation n’est nécessaire à l’utilisateur. Voir le [corpus](docs/CLIENT_VALIDATION_CORPUS.md).

Instantané de la machine de développement, sans identifiants matériels, adresse réseau ou chemin de profil personnel. Réinspecter avant chaque nouvelle mission.

| Élément | Observation |
| --- | --- |
| Dépôt | OpenTheDoor, branche main, HEAD initial de la phase 00.4 c719613, suivi local origin/main, dépôt de travail initialement propre. URL origin conforme au [dépôt annoncé](https://github.com/BlackPearlsDev/OpenTheDoor). Aucune synchronisation distante. |
| Banc de test | Ryzen 5 3600, 6 cœurs, 12 processeurs logiques, 17 086 861 312 octets de mémoire physique, volume E sur disque SATA ST1000DM010-2EP102. |
| Système | Windows 10 x64, build 19045, session sans élévation. Écriture vérifiée dans le dépôt. |
| Outillage | Git 2.46.2.windows.1, Codex CLI 0.177.1. Configuration utilisateur présente, aucune modification globale. Profils de projet sous .codex. |
| Java | Temurin 21.0.12.1 actif au départ, javac, jar, jlink et jpackage disponibles. Installations Java 8, 11 et 17 également repérées. La distribution a été produite avec Temurin x64 21.0.13.1+2 dans out/tools. |
| Compilation | Maven et Gradle absents du PATH initial. Cache Maven présent. Maven Wrapper 3.4.0, Maven 3.10.3, POM pour Java 21. L’ancien fichier Eclipse privé ciblait Java 17 et le JAR historique. Il est inchangé. |
| Android | SDK sous LocalAppData, platform-tools/adb 1.0.41 (37.0.1), binaire Android Emulator présent, Nox et nox_adb actifs, dossier BlueStacks MSI installé. Aucun émulateur piloté. |
| Réseau | Ethernet actif, Hamachi signalé absent, pilote Npcap actif et DLL présente. Wireshark et TShark non trouvés dans le PATH ou le dossier standard sondé. Aucune capture démarrée. |
| Configuration locale | Le profil historique active l’écoute étendue et le stockage brut avec HTTP sur 443. Il n’a été ni lancé ni migré. Le nouveau bureau utilise un profil local distinct. |

La vérification de présence dans JavaFX teste des fichiers. Les constats sur les processus, le service Npcap et les interfaces ci-dessus viennent de l’inspection Windows de cette mission. Ils ne constituent pas une fonctionnalité du bureau.

Phase 00.9. Les [mesures des scénarios](docs/SERVER_BENCHMARKS.md) utilisent le même JDK 21. Les essais Npcap ciblent uniquement des sockets de test ouverts par le banc sur 127.0.0.1. L’exécution du projet serveur exporté utilise son propre dossier de travail. Le test du portable utilise OPENTHEDOOR_HOME dans un répertoire neuf.
