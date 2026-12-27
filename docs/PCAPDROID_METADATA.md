# Identifier une application avec PCAPdroid

## Utilisation dans OpenTheDoor 00.9.5

Le parcours [Android en direct](ANDROID_LIVE_CAPTURE.md) conserve le choix d’un seul appareil local et d’une seule application autorisée. Ouvrir un APK ne démarre aucune écoute. Au démarrage, OpenTheDoor vérifie de nouveau le transport ADB, la présence du jeu et de PCAPdroid, leurs versions et l’absence de capture concurrente. La demande à PCAPdroid reste soumise au consentement Android. Aucun certificat, accès root ou déchiffrement ne sont nécessaires.

Le [contrat de l’API 2.0.5](https://github.com/emanuele-f/PCAPdroid/blob/v2.0.5/docs/app_api.md) documente `dump_extensions` depuis le code de version 79 et `collector_host` depuis le code 92. [CaptureCtrl](https://github.com/emanuele-f/PCAPdroid/blob/v2.0.5/app/src/main/java/com/emanuelef/remote_capture/activities/CaptureCtrl.java#L253-L291) transmet à la capture les [réglages de la demande](https://github.com/emanuele-f/PCAPdroid/blob/v2.0.5/app/src/main/java/com/emanuelef/remote_capture/model/CaptureSettings.java#L88-L172). Les options ADB `-e` au format texte sont acceptées pour les entiers, les booléens et la liste de packages. OpenTheDoor ne modifie pas les préférences générales de PCAPdroid.

| Demande envoyée par AndroidLive | Effet attendu dans les sources 2.0.5 |
| --- | --- |
| `app_filter` avec un seul package et `root_capture=false` | [CaptureService](https://github.com/emanuele-f/PCAPdroid/blob/v2.0.5/app/src/main/java/com/emanuelef/remote_capture/CaptureService.java#L487-L548) ajoute le package à la liste autorisée du VPN. Le filtre ne prouve pas l’identité d’un paquet. |
| `pcap_dump_mode=tcp_exporter`, `collector_host=127.0.0.1`, `collector_port` temporaire | [TCPDumper](https://github.com/emanuele-f/PCAPdroid/blob/v2.0.5/app/src/main/java/com/emanuelef/remote_capture/pcap_dump/TCPDumper.java#L46-L94) envoie l’en-tête au premier lot de données, puis les enregistrements. Une liaison TCP ouverte peut donc rester vide. Le port local rejoint le PC par la redirection ADB de la session. |
| `ip_mode=both`, `auto_block_private_dns=false`, `block_quic=never` | IPv4 et IPv6 demandés, sans blocage automatique du DNS privé ni blocage de QUIC. La [liste des valeurs](https://github.com/emanuele-f/PCAPdroid/blob/v2.0.5/app/src/main/java/com/emanuelef/remote_capture/model/Prefs.java#L178-L192) distingue les deux familles IP. |
| `tls_decryption=false`, `socks5_enabled=false` | Aucun déchiffrement ni proxy demandé. Les règles propres au fournisseur restent à vérifier sur l’appareil. |
| `pcapng_format=false`, `dump_extensions=true` | PCAP classique avec extensions lorsque la place le permet. L’option payante PCAPNG reste facultative. |
| `snaplen=32768` | La [limite VPN](https://github.com/emanuele-f/PCAPdroid/blob/v2.0.5/app/src/main/jni/core/pcapdroid.h#L38-L42) est de 32 768 octets. Le [code natif](https://github.com/emanuele-f/PCAPdroid/blob/v2.0.5/app/src/main/jni/core/pcapdroid.c#L1522-L1536) ramenait déjà l’ancienne demande de 65 535 à cette limite. L’ajustement explicite ne récupère aucun octet perdu. |
| `max_dump_size=67108864`, `max_pkts_per_flow` omis | Le fournisseur peut [arrêter l’export avant le bloc qui atteindrait 64 Mio](https://github.com/emanuele-f/PCAPdroid/blob/v2.0.5/app/src/main/jni/core/pcap_dump.c#L171-L192). Le nombre maximal de paquets par flux vaut zéro par défaut, donc aucune coupe par ce compteur. |
| `full_payload=false` | Le journal interne du fournisseur reste en mode minimal dans les deux modes de confidentialité. L’expérience ci-dessous vérifie séparément le chemin PCAP. |

Ces paramètres décrivent une **demande**. Pour vérifier une session, relever dans Android le périmètre et le VPN actifs, puis contrôler le format, la taille maximale déclarée et les extensions des enregistrements reçus. Une égalité entre longueur capturée et longueur originale exclut une troncature déclarée pour cet enregistrement. Elle ne renseigne ni sur les paquets absents ni sur les segments antérieurs au démarrage. Les [essais sur appareil](ANDROID_CAPTURE_VALIDATION.md) sont distincts du contrôle du code source.

## Effet de full_payload

[CaptureService](https://github.com/emanuele-f/PCAPdroid/blob/v2.0.5/app/src/main/java/com/emanuelef/remote_capture/CaptureService.java#L1119-L1124) traduit `false` en `MINIMAL` et `true` en `FULL`. Le [passage au code natif](https://github.com/emanuele-f/PCAPdroid/blob/v2.0.5/app/src/main/jni/core/jni_impl.c#L695-L705) sépare ce mode des réglages PCAP. Sans déchiffrement, [le journal de connexion](https://github.com/emanuele-f/PCAPdroid/blob/v2.0.5/app/src/main/jni/core/pcapdroid.c#L826-L909) reçoit en mode minimal au plus 512 octets du premier bloc utile par sens. [L’export PCAP](https://github.com/emanuele-f/PCAPdroid/blob/v2.0.5/app/src/main/jni/core/pcapdroid.c#L1446-L1492) utilise directement le tampon du paquet et sa longueur.

**Essai hors ligne réussi** avec Python 3.12 et MSVC 14.16. Depuis une invite développeur C++ à la racine du projet, indiquer le chemin des [sources officielles 2.0.5](https://github.com/emanuele-f/PCAPdroid/tree/v2.0.5/app/src/main/jni/core).

```powershell
python scripts/validation/CheckPcapdroidPayload.py "C:\sources\PCAPdroid-2.0.5\app\src\main\jni\core"
```

Le script vérifie les empreintes SHA-256 de quatre fichiers et compile six fonctions du fournisseur dans un dossier temporaire. Une même connexion simulée reçoit deux blocs de 1 024 puis 257 octets dans chaque sens.

| Mode interne | Blocs transmis au journal | Octets utiles retrouvés dans le PCAP | Enregistrements PCAP, hors en-tête global |
| --- | --- | --- | --- |
| MINIMAL | 2, soit 1 024 octets | 2 562 | 4, soit 2 976 octets |
| FULL | 4, soit 2 562 octets | 2 562 | 4, soit 2 976 octets |

Les quatre enregistrements sont identiques octet par octet entre modes, avec longueurs capturée et originale égales. Le test isole les fonctions natives avant l’envoi TCP. Il simule notamment le nom, le CRC et les services Android. Il ne valide ni le transport ni la version installée sur Nox. Aucun indice dans cet essai ne justifie d’augmenter la conservation chez le fournisseur pour corriger les pertes.

Dans les deux modes, les octets exportés transitent en mémoire. **Informations de connexion** écarte les corps des trames dans OpenTheDoor. **Analyse approfondie des messages** autorise leur conservation locale dans les limites du projet. Le journal minimal de PCAPdroid peut lui aussi contenir des données sensibles.

## PCAP classique et résolution pendant l’observation

Le [guide des extensions](https://emanuele-f.github.io/PCAPdroid/advanced_features.html) présente les métadonnées. Le lecteur suit les [structures](https://github.com/emanuele-f/PCAPdroid/blob/v2.0.5/app/src/main/jni/core/pcap_dump.h) et [l’écriture de la version 2.0.5](https://github.com/emanuele-f/PCAPdroid/blob/v2.0.5/app/src/main/jni/core/pcap_dump.c#L359-L444).

| Partie de la trame | Vérification |
| --- | --- |
| En-tête Ethernet synthétique | 14 octets, adresses MAC nulles, type IPv4 ou IPv6 cohérent |
| Datagramme IP | Version et longueur vérifiées dans les limites du relevé complet |
| Alignement | De zéro à trois octets nuls avant l’extension |
| Extension finale de 32 octets | Marqueur `0x01072021` et UID sur 4 octets chacun en ordre réseau, champ de nom de 20 octets, CRC32 final de 4 octets en ordre petit-boutiste sur Android |

La vérification ne réécrit aucun octet. Le datagramme commence à l’octet 14 et sa longueur exclut le remplissage et l’extension. Le CRC couvre tout ce qui le précède dans la trame. Il détecte une incohérence accidentelle et ne prouve pas l’authenticité d’un fichier. Une coupure, un CRC incorrect ou une extension absente ne justifient aucune attribution. Si la taille maximale de capture est dépassée, PCAPdroid peut omettre l’extension.

Le champ court contient un **nom lisible**, limité à 19 octets utiles par [le code natif](https://github.com/emanuele-f/PCAPdroid/blob/v2.0.5/app/src/main/jni/core/pcapdroid.c#L377-L404). La [méthode Java](https://github.com/emanuele-f/PCAPdroid/blob/v2.0.5/app/src/main/java/com/emanuelef/remote_capture/CaptureService.java#L1688-L1704) distingue le nom du package. Un caractère UTF-8 coupé, un texte vide ou un caractère de contrôle peut rendre le nom inutilisable. Une fois l’attribution établie, OpenTheDoor privilégie le libellé installé disponible, puis le libellé de l’APK si le package et la version concordent, puis le nom utilisable de l’extension. Le package vérifié sert de dernier recours.

Avant le premier paquet, `AndroidResolver` fige les contrôles ciblés du jeu et de PCAPdroid sur l’appareil sélectionné. Les commandes `pm list packages --user 0` avec filtre et `dumpsys package` vérifient le nom exact, l’installation pour le profil 0, l’UID, le partage déclaré et la version. Voir [le format Android 7.1.2](https://github.com/aosp-mirror/platform_frameworks_base/blob/android-7.1.2_r39/services/core/java/com/android/server/pm/Settings.java). La résolution ne demande aucun inventaire complet et ne lance aucune commande par paquet.

* Une correspondance unique entre UID de l’extension et UID vérifié du jeu fournit une confiance élevée pour cette application locale sur cette instance. La capture conserve le nom observé et la version de cet instant.
* Un UID connu différent de celui autorisé est exclu du périmètre. Un UID partagé déclaré ou identique pour les deux packages empêche le démarrage ciblé. Un profil de travail ou un utilisateur secondaire ne sont pas couverts.
* L’UID `-1` signale un échec d’attribution chez le fournisseur. En l’absence de preuve indépendante, l’application reste inconnue. Le nom de l’APK ouvert, un port et une adresse distante ne remplacent jamais une preuve.

Lors d’un import PCAP classique, le couple UID et nom lisible de l’extension fournit seulement une indication de confiance faible. Sans cet ensemble, l’application reste inconnue. Le fichier ne fournit ni package vérifié, ni version, ni appareil, ni direction certaine.

En direct VPN, la présence d’une seule [adresse virtuelle locale de la version 2.0.5](https://github.com/emanuele-f/PCAPdroid/blob/v2.0.5/app/src/main/java/com/emanuelef/remote_capture/CaptureService.java#L180-L185) en source ou en destination permet de distinguer envoi et réception. L’UID identifie l’application locale dans les deux sens. L’autre extrémité peut être un résolveur DNS, un relais ou un service tiers. Son rôle de serveur de jeu reste à établir.

## Limites d’Android 7.1.2 sur Nox

Sur Android 7.1.2 (API 25), [le résolveur de PCAPdroid](https://github.com/emanuele-f/PCAPdroid/blob/v2.0.5/app/src/main/jni/common/uid_resolver.c#L40-L146) recherche les sockets dans les tables réseau de `/proc/net`. La [voie plus récente](https://github.com/emanuele-f/PCAPdroid/blob/v2.0.5/app/src/main/jni/common/uid_resolver.c#L257-L270) requiert une API supérieure à 28. Le fournisseur recherche l’UID [à la création de la connexion](https://github.com/emanuele-f/PCAPdroid/blob/v2.0.5/app/src/main/jni/core/capture_vpn.c#L299-L309) et [signale un UID inconnu en cas d’échec](https://github.com/emanuele-f/PCAPdroid/blob/v2.0.5/app/src/main/jni/core/capture_vpn.c#L29-L46). Une socket déjà fermée, une table inaccessible ou plusieurs sockets UDP candidates peuvent empêcher une association fiable. L’UID `-1` seul ne distingue pas ces causes. Android peut aussi confier le DNS à `netd`. PCAPdroid tente alors une [corrélation avec une connexion ultérieure](https://github.com/emanuele-f/PCAPdroid/blob/v2.0.5/app/src/main/jni/core/pcapdroid.c#L624-L657). Elle ne prouve aucun rôle distant.

Dans une observation autorisée sur Android jusqu’à l’API 28, OpenTheDoor peut relever par ADB les sockets connectées de l’UID vérifié du jeu. Lorsque l’extension intègre contient `-1`, il cherche dans un relevé récent de cette instance le protocole, les deux adresses et les deux ports dans le bon sens, à l’heure du paquet. Une correspondance fournit une attribution de confiance moyenne d’origine `ANDROID_SOCKET`. L’UID original reste inchangé dans la trame. Une lecture impossible, une socket trop brève ou un relevé périmé laissent l’application inconnue. Le contrôle cesse avec l’observation. La réinstallation d’une application impose une nouvelle vérification.

## Import d’un PCAPNG déjà disponible

Le lecteur accepte les [blocs de correspondance UID](https://github.com/emanuele-f/PCAPdroid/blob/v2.0.5/app/src/main/jni/core/pcap_dump.c#L445-L495) personnalisés `0x00000bad`, PEN 62652, version 1, type 1. Pour un [paquet amélioré](https://github.com/emanuele-f/PCAPdroid/blob/v2.0.5/app/src/main/jni/core/pcap_dump.c#L562-L645) IP brut, un seul commentaire exact `u-<UID décimal>` doit correspondre à une entrée précédente de la même section. Les autres commentaires restent ignorés. Le lecteur borne chaque corps après PEN à 136 octets, les deux chaînes à 63 octets chacune et la table à 4 096 UID par section. Une contradiction neutralise cet UID pour la suite de la section. La lecture en flux ne réattribue pas les paquets antérieurs.

L’origine `PCAPNG` indique une déclaration du fichier, de confiance moyenne. L’appareil, la version, le groupe et le sens restent indéterminés. Des noms peuvent déjà être raccourcis par le producteur. Aucun appareil connecté ni APK actuel ne complète ce fichier. Les blocs de secrets restent ignorés.

## Vérification

Les tests générés `PcapdroidTest`, `AndroidDevicesTest` et `AndroidLiveTest` couvrent les trames IPv4 et IPv6, les quatre alignements, les erreurs, les UID ambigus, les instances distinctes, l’ouverture du flux et les sections PCAPNG. Ils utilisent des données fictives et des liaisons locales contrôlées. La [validation sur appareil](ANDROID_CAPTURE_VALIDATION.md) reste une vérification distincte. Un échantillon synthétique ne valide ni le fournisseur installé ni les deux applications du laboratoire.
