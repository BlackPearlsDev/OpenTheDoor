# Contrôle de PCAPdroid avec deux applications dans Nox

Ce contrôle technique utilise les services de la distribution Windows 3.0.0-dev.9.5. Le propriétaire installe les applications, décide des autorisations Android et déclenche chaque envoi. Le script ne lance aucun client de jeu. Il appelle le composant de contrôle de PCAPdroid au moyen du service Android d’OpenTheDoor.

## Préparer l’essai

1. Réserver une instance sans données personnelles de NoxPlayer 7.0.6.2 avec Android 7.1.2, API 25, profil principal. Vérifier la version dans Nox et le transport ADB local `127.0.0.1:62001`. Le script contrôle le propriétaire du port et la version déclarée dans le registre si elle est disponible. La passerelle attendue est `172.16.75.2`. Ne pas utiliser un autre réseau.
2. Sur cette instance, installer soi-même PCAPdroid 2.0.5 code 98 et les deux APK de référence `out/android-lab/nox/LabGame.apk` et `LabOther.apk`. S’ils sont déjà présents, vérifier leur provenance. Ne pas remplacer une installation. Les empreintes des fichiers Windows sont fixes. Une [nouvelle compilation](README.md) changerait ces empreintes. Côté Android, la vérification porte sur les packages, versions et UID distincts. Elle ne compare pas les fichiers installés.
3. Fermer le serveur LaboratoireNox et laisser le port local 49392 disponible. Arrêter toute observation antérieure et vérifier qu’aucun autre VPN n’est en cours. Laisser Nox visible. Depuis la racine du dépôt, exécuter le contrôle hors ligne avec un JDK 21.

```powershell
.\scripts\android-lab\Test-Real95.ps1 -Jdk out/tools/jdk-21.0.13.1+2
```

Le mode par défaut vérifie les APK de référence s’ils existent et les deux échanges de test sur un port temporaire de boucle locale. Il lit des trames générées, contrôle les deux connexions TCP par application, les coupures, l’extension invalide, les octets et la réouverture des projets. Il ne contacte ni ADB ni Nox. **NOT TESTED** pour le fournisseur réel dans ce mode.

## Lancer l’observation réelle

`-AuthorizedNoxLab` confirme la version de l’instance, la permission d’utiliser le VPN de test et la conservation des octets en local. Chaque observation demande le filtre du seul package cible. Un fournisseur peut néanmoins livrer d’autres données. Des trames sans propriétaire identifié peuvent être enregistrées. Réserver le profil au laboratoire. Durée maximale de 300 secondes et volume maximal de 2 Mio de trames par observation. Les projets privés restent dans le nouveau dossier `out/real95-…/proof` indiqué par la console. Ne pas les diffuser.

```powershell
.\scripts\android-lab\Test-Real95.ps1 -Jdk out/tools/jdk-21.0.13.1+2 -Target Both -AuthorizedNoxLab
```

1. Après vérification de la route et d’un défi aléatoire vers le serveur Windows lié à `127.0.0.1:49392`, examiner la demande de PCAPdroid et du VPN. Accepter uniquement la demande attendue.
2. À chaque indication de la console, ouvrir l’application demandée dans Nox et toucher **Envoyer un message de test** une seule fois. La première série suit l’ordre **Game → Other → Game**. Attendre la confirmation du serveur après chaque envoi. Le délai total est de 150 secondes après établissement de la liaison.
3. Contrôler l’arrêt du VPN. Si tous les contrôles de la première série réussissent, une deuxième observation est demandée avec les rôles inversés. Répéter dans l’ordre **Other → Game → Other**.
4. Si une série s’interrompt, vérifier l’arrêt dans Nox. Refuser toute demande tardive. Pour essayer une seule série après vérification, remplacer `Both` par `Game` ou `Other`. Seul `Both` teste une relance dans le même processus.

## Lire les résultats

- Le serveur attend `LAB_GAME` ou `LAB_OTHER`, entre la salutation `OTD_READY` et la réponse `OK`. Chaque ligne se termine par LF. Il écrit la salutation en deux temps. Si PCAPdroid regroupe les deux écritures, l’essai de fragmentation reste **NOT TESTED**.
- Avant le filtre d’OpenTheDoor, le contrôle lit le PCAP classique petit-boutiste du laboratoire et vérifie l’extension Ethernet IPv4, le CRC et les UID. Il compare les empreintes des trames de test dans l’ordre avec les octets relus. Il ne crée pas de deuxième fichier de capture. Au-delà de 2 048 trames, ce contrôle échoue.
- Pour chaque série, les trois marqueurs doivent arriver au serveur. Seules les deux connexions de la cible doivent apparaître dans les octets reçus de PCAPdroid pour ce serveur. Une trame du témoin rejetée ensuite par OpenTheDoor ne valide pas l’exclusion par le fournisseur. Ce contrôle ne démontre pas une exclusivité générale.
- Le lecteur TCP doit restituer les données exactes dans les deux sens. La vue automatique doit retrouver les quatre contenus, directions, destination, nom, package, UID et instance. Les corrélations de sockets Android sont comptées séparément. Le contrôle strict demande un UID cible explicite sur toutes les trames de test. L’état des pertes reste inconnu si le fournisseur ne le donne pas.
- La fermeture puis la réouverture du projet vérifient son intégrité et la répétabilité de la lecture. Le contrôle ne manipule pas l’interface JavaFX et ne teste pas le redémarrage de Windows. Une série incomplète ou en échec donne un code de sortie non nul. Sans les autorisations et envois réels, la validation de PCAPdroid reste **NOT TESTED**.
