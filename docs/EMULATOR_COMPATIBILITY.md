# Compatibilité Android et choix du fournisseur

Évaluation locale du 27 décembre 2026 pour la version 3.0.0-dev.9.2. [Parcours et diagnostic](ANDROID_LIVE_CAPTURE.md)

| Environnement | Résultat et limites |
| --- | --- |
| NoxPlayer 7.0.6.2 · Windows x64 | Une instance active. Le processus NoxVMHandle possède le port ADB local. Android 7.1.2, API 25, x86 et compatibilité ARM 32 bits déclarée. Google Play présent. Vérification du package, aller-retour local, deux observations Npcap du laboratoire et deux flux PCAP synthétiques via Nox réussis. PCAPdroid et jeux de contrôle absents. Aucune preuve de filtrage effectif par application sur cette instance. |
| Android Emulator | SDK et émulateur détectés, aucun appareil virtuel de ce type actif. Le protocole local et les identifiants emulator-N sont pris en charge. Recette réelle à faire. |
| Téléphone ou autre émulateur local | Transport USB ou boucle locale du serveur ADB existant, profil principal. Pas d’appareil réel testé. Portée limitée aux appareils de confiance. Les identifiants ADB réseau distants sont refusés. |
| Plusieurs appareils | Sélection explicite ou reprise du choix antérieur. Inventaire borné à 16 transports. Tests automatisés sur plusieurs identifiants, une seule instance Nox disponible en réel. |
| APK seul | Installation assistée à partir d’Android 7, confirmation ponctuelle, double contrôle SHA-256, aucune suppression ni mise à jour automatique. Le fichier doit être local, disponible, au format APK et dans les limites du lecteur. Installation réelle non essayée. |
| XAPK, APKS, AAB, APKM, APK fractionné | Analyse selon les [formats pris en charge](SUPPORTED_FORMATS.md). Le direct requiert une identité exploitable et une application déjà installée. L’assistant ne recompose pas de paquet. |

## Direct par application

L’[API officielle PCAPdroid](https://github.com/emanuele-f/PCAPdroid/blob/master/docs/app_api.md) documente le contrôle par Android, le filtre d’application, le consentement et les options de transmission. Le [journal](https://github.com/emanuele-f/PCAPdroid/blob/master/CHANGELOG.md) indique l’apparition de PCAP-over-IP avec la version 1.8.6. Le seuil retenu ici est le code 92 pour le paramètre collector_host. La [configuration amont consultée](https://github.com/emanuele-f/PCAPdroid/blob/master/app/build.gradle) indique 2.0.5, code 98 et API Android minimale 23. Le niveau d’API de Nox convient sur le papier. Le fonctionnement du VPN, les bibliothèques correspondant à l’architecture, les autorisations et le filtrage restent à éprouver ensemble.

- L’[exporteur TCP](https://github.com/emanuele-f/PCAPdroid/blob/master/app/src/main/java/com/emanuelef/remote_capture/pcap_dump/TCPDumper.java) établit la connexion puis envoie l’en-tête avec les premières trames. OpenTheDoor attend le service Android et sa connexion avant d’inviter au lancement. Le décodeur valide ensuite PCAP 2.4, Ethernet ou IP brut, avant de compter les paquets.
- La destination est la boucle locale Android. Une [liaison ADB inverse](https://developer.android.com/develop/ui/views/layout/webapps/access-local-server) temporaire mène au récepteur lié à la seule boucle locale Windows. Le fournisseur impose des restrictions sur les adresses distantes. Aucune adresse distante, clé d’API, règle de déchiffrement ou clé TLS n’est fournie. L’[autorisation VPN Android](https://developer.android.com/develop/connectivity/vpn) reste sous le contrôle du propriétaire.
- La demande utilise le filtre de package avec IPv4 et IPv6, sans root, déchiffrement, proxy SOCKS, blocage QUIC ni blocage DNS privé. Les règles personnelles de pare-feu et de redirection existantes dans [PCAPdroid](https://github.com/emanuele-f/PCAPdroid/blob/master/app/src/main/java/com/emanuelef/remote_capture/CaptureService.java) ne sont pas toutes pilotables par cette API. Il faut utiliser une configuration de test sans ces règles. Aucun changement de préférence de sécurité global.
- UDP est documenté. La liaison inverse utilisée ici transporte TCP et le format PCAP suppose une suite ordonnée. L’export UDP, le serveur HTTP et la collecte à distance ne sont pas activés. Les variantes payantes ne sont pas indispensables au format PCAP classique.
- PCAPdroid est un composant indépendant facultatif. Ses sources portent la [licence GNU GPL v3 ou ultérieure](https://github.com/emanuele-f/PCAPdroid/blob/master/app/src/main/java/com/emanuelef/remote_capture/activities/CaptureCtrl.java). La distribution Windows contient uniquement l’intégration par l’API publique. Elle ne contient ni code amont, ni APK tiers, ni ADB, ni pilote Npcap. Toute redistribution de ces composants imposerait sa propre revue.

## Autres méthodes

- **Npcap**. Seule la carte Ethernet physique était active hors boucle locale. Le réseau virtuel de Nox utilise la traduction d’adresses. L’identité d’un processus Windows ne permet pas de déduire le package Android. Le mode de repli exige un [filtre numérique](https://npcap.com/guide/wpcap/pcap-filter.html) limité au transport, à l’hôte et au port, une carte et un démarrage distinct. Aucune observation automatique de tout Windows.
- **Android Emulator**. L’[option officielle de capture au lancement](https://developer.android.com/studio/run/emulator-commandline) écrit un fichier pour l’appareil virtuel. Elle ne répond pas au besoin de cibler un seul jeu sur un Nox déjà démarré.
- **Enregistrement existant**. PCAP et PCAPNG restent disponibles dans le volet replié et les outils complets. L’import ne constitue jamais une validation du direct.
