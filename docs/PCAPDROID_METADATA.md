# Identifier une application avec PCAPdroid

## Utilisation dans OpenTheDoor 00.9.4

Le parcours [Android en direct](ANDROID_LIVE_CAPTURE.md) conserve le choix d’un seul appareil local et d’une seule application autorisée. Ouvrir un APK ne démarre aucune écoute. Au démarrage, OpenTheDoor vérifie de nouveau le transport ADB, la présence du jeu et de PCAPdroid, leurs versions et l’absence de capture concurrente. La demande à PCAPdroid reste soumise au consentement Android. Aucun certificat, accès root ou déchiffrement ne sont nécessaires.

Le [contrat de l’API](https://github.com/emanuele-f/PCAPdroid/blob/master/docs/app_api.md) documente `dump_extensions` depuis le code de version 79 et `collector_host` depuis le code 92. L’export TCP vers la boucle locale utilise `app_filter` avec un seul package, `dump_extensions=true` et `pcapng_format=false`. Le format PCAP classique suffit. L’option payante de production PCAPNG reste facultative.

Dans la version 2.0.5, [CaptureSettings](https://github.com/emanuele-f/PCAPdroid/blob/v2.0.5/app/src/main/java/com/emanuelef/remote_capture/model/CaptureSettings.java#L95-L117) lit ces paramètres. [CaptureService](https://github.com/emanuele-f/PCAPdroid/blob/v2.0.5/app/src/main/java/com/emanuelef/remote_capture/CaptureService.java#L514-L548) configure la liste autorisée du VPN. Cette demande de filtre ne prouve à elle seule l’identité d’aucun paquet.

## PCAP classique et résolution pendant l’observation

Le [guide des extensions](https://emanuele-f.github.io/PCAPdroid/advanced_features.html) présente les métadonnées. Le lecteur suit les [structures](https://github.com/emanuele-f/PCAPdroid/blob/v2.0.5/app/src/main/jni/core/pcap_dump.h) et [l’écriture de la version 2.0.5](https://github.com/emanuele-f/PCAPdroid/blob/v2.0.5/app/src/main/jni/core/pcap_dump.c#L359-L444).

| Partie de la trame | Vérification |
| --- | --- |
| En-tête Ethernet synthétique | 14 octets, adresses MAC nulles, type IPv4 ou IPv6 cohérent |
| Datagramme IP | Version et longueur vérifiées dans les limites du relevé complet |
| Alignement | De zéro à trois octets nuls avant l’extension |
| Extension finale de 32 octets | Marqueur `0x01072021` et UID sur 4 octets chacun en ordre réseau, champ de nom de 20 octets, CRC32 final de 4 octets en ordre petit-boutiste sur Android |

La vérification ne réécrit aucun octet. Le datagramme commence à l’octet 14 et sa longueur exclut le remplissage et l’extension. Le CRC couvre tout ce qui le précède dans la trame. Il détecte une incohérence accidentelle et ne prouve pas l’authenticité d’un fichier. Une coupure, un CRC incorrect ou une extension absente ne justifient aucune attribution. Si la taille maximale de capture est dépassée, PCAPdroid peut omettre l’extension.

Le champ court contient un **nom lisible**, limité à 19 octets utiles par [le code natif](https://github.com/emanuele-f/PCAPdroid/blob/v2.0.5/app/src/main/jni/core/pcapdroid.c#L377-L404). La [méthode Java](https://github.com/emanuele-f/PCAPdroid/blob/v2.0.5/app/src/main/java/com/emanuelef/remote_capture/CaptureService.java#L1688-L1704) distingue le nom du package. Un caractère UTF-8 coupé, un texte vide ou un caractère de contrôle peut rendre le nom inutilisable. Le package vérifié sert alors de nom de repli.

Avant le premier paquet, `AndroidResolver` fige les contrôles ciblés du jeu et de PCAPdroid sur l’appareil sélectionné. Les commandes `pm list packages --user 0` avec filtre et `dumpsys package` vérifient le nom exact, l’installation pour le profil 0, l’UID, le partage déclaré et la version. Voir [le format Android 7.1.2](https://github.com/aosp-mirror/platform_frameworks_base/blob/android-7.1.2_r39/services/core/java/com/android/server/pm/Settings.java). La résolution ne demande aucun inventaire complet et ne lance aucune commande par paquet.

* Une correspondance unique entre UID de l’extension et UID vérifié du jeu fournit une confiance élevée pour cette application locale sur cette instance. La capture conserve le nom observé et la version de cet instant.
* Un UID connu différent de celui autorisé est exclu du périmètre. Un UID partagé déclaré ou identique pour les deux packages empêche le démarrage ciblé. Un profil de travail ou un utilisateur secondaire ne sont pas couverts.
* L’UID `-1`, une correspondance ambiguë ou des données absentes laissent l’application inconnue. Le nom de l’APK ouvert, un port et une adresse distante ne remplacent jamais une preuve.

Lors d’un import PCAP classique, le couple UID et nom lisible de l’extension fournit seulement une indication de confiance faible. Sans cet ensemble, l’application reste inconnue. Le fichier ne fournit ni package vérifié, ni version, ni appareil, ni direction certaine.

En direct VPN, la présence d’une seule [adresse virtuelle locale de la version 2.0.5](https://github.com/emanuele-f/PCAPdroid/blob/v2.0.5/app/src/main/java/com/emanuelef/remote_capture/CaptureService.java#L180-L185) en source ou en destination permet de distinguer envoi et réception. L’UID identifie l’application locale dans les deux sens. L’autre extrémité peut être un résolveur DNS, un relais ou un service tiers. Son rôle de serveur de jeu reste à établir.

## Limites d’Android 7.1.2 sur Nox

Sur Android 7.1.2 (API 25), [le résolveur de PCAPdroid](https://github.com/emanuele-f/PCAPdroid/blob/v2.0.5/app/src/main/jni/common/uid_resolver.c#L40-L146) recherche les sockets dans les tables réseau de `/proc/net`. La [voie plus récente](https://github.com/emanuele-f/PCAPdroid/blob/v2.0.5/app/src/main/jni/common/uid_resolver.c#L257-L270) requiert une API supérieure à 28. Une socket déjà fermée, une table inaccessible ou plusieurs sockets UDP candidates peuvent empêcher une association fiable. Android peut aussi confier le DNS à `netd`. PCAPdroid tente alors une [corrélation avec une connexion ultérieure](https://github.com/emanuele-f/PCAPdroid/blob/v2.0.5/app/src/main/jni/core/pcapdroid.c#L624-L657). OpenTheDoor ne transforme pas cette corrélation en preuve du rôle distant. La confiance reste conditionnée à l’UID communiqué par le fournisseur et au contrôle ADB initial. La réinstallation d’une application en cours de capture impose une nouvelle vérification.

## Import d’un PCAPNG déjà disponible

Le lecteur accepte les [blocs de correspondance UID](https://github.com/emanuele-f/PCAPdroid/blob/v2.0.5/app/src/main/jni/core/pcap_dump.c#L445-L495) personnalisés `0x00000bad`, PEN 62652, version 1, type 1. Pour un [paquet amélioré](https://github.com/emanuele-f/PCAPdroid/blob/v2.0.5/app/src/main/jni/core/pcap_dump.c#L562-L645) IP brut, un seul commentaire exact `u-<UID décimal>` doit correspondre à une entrée précédente de la même section. Les autres commentaires restent ignorés. Le lecteur borne chaque corps après PEN à 136 octets, les deux chaînes à 63 octets chacune et la table à 4 096 UID par section. Une contradiction neutralise cet UID pour la suite de la section. La lecture en flux ne réattribue pas les paquets antérieurs.

L’origine `PCAPNG` indique une déclaration du fichier, de confiance moyenne. L’appareil, la version, le groupe et le sens restent indéterminés. Des noms peuvent déjà être raccourcis par le producteur. Aucun appareil connecté ni APK actuel ne complète ce fichier. Les blocs de secrets restent ignorés.

## Vérification

Les tests générés `PcapdroidTest`, `AndroidDevicesTest` et `AndroidLiveTest` couvrent les trames IPv4 et IPv6, les quatre alignements, les erreurs, les UID ambigus, les instances distinctes, l’ouverture du flux et les sections PCAPNG. Ils utilisent des données fictives et des liaisons locales contrôlées. La [validation sur appareil](ANDROID_CAPTURE_VALIDATION.md) reste une vérification distincte. Un échantillon synthétique ne valide ni le fournisseur installé ni les deux applications du laboratoire.
