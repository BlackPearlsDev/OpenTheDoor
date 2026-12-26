# Observer un client Android ou émulé

## Choisir le point d’observation

Ouvrez **Découverte réseau → Android et diagnostic** dans le projet de votre client. Le contrôle vérifie les emplacements habituels d’ADB, demande la liste des appareils au service déjà actif sur la boucle locale et présente des nombres. Les séries ne sont pas incluses dans le rapport. Un processus Windows dont le nom correspond à Nox est un indice. Le décompte Android Emulator utilise les appareils prêts portant un identifiant emulator-N. Les interfaces virtuelles restent des candidates. Un tiret signifie que l’information manque ou n’a pas été observée.

| Objectif | Méthode et limite |
| --- | --- |
| Examiner une capture déjà produite dans Android | Conservez l’original. Demandez à l’outil autorisé, par exemple PCAPdroid, un PCAP ou PCAPNG standard non compressé. Le logiciel vérifie le contenu et prend en charge les liaisons décrites dans les [décodeurs](DECODERS_00_6.md). Les champs propriétaires d’identification d’application ne sont pas repris. |
| Examiner un service de laboratoire sur le PC | Sélectionnez une interface compatible avec le trajet connu, par exemple la boucle locale pour deux applications Windows. Limitez la durée et le filtre au service que vous contrôlez. Le NAT peut combiner les applications de l’invité. Un PID Windows associé au flux ne fournit pas le nom de l’application Android. |
| Aucun échange visible | Vérifiez la période, le filtre et le point d’observation sur une communication de test connue. Un nom peut rester en cache ou être chiffré. L’absence de trames ne démontre ni blocage ni panne. |

## Associer et vérifier

1. Choisissez le projet du client. Indiquez la provenance, l’outil et le périmètre autorisé dans vos notes privées.
2. Choisissez **Importer un PCAP**. Vérifiez le fichier, puis décidez si vous souhaitez conserver les octets des trames dans le projet. Si vous gardez une référence, préservez aussi le fichier externe.
3. Vérifiez la signature reconnue, le SHA-256, la période, les interfaces et la couverture. Ouvrez les vues Erreurs et Protocoles avant de lire les flux.
4. Examinez DNS et TLS, puis [rapprochez les preuves](CORRELATION_ENGINE.md) du client déjà analysé. Distinguez les sessions par leur source.
5. Revenez au diagnostic et enregistrez le bilan local. Vérifiez son contenu avant partage. Le contrôle de fichier relit l’original et peut prendre du temps.

Aucun APK n’est modifié. Le diagnostic ne lance pas ADB, n’envoie pas de commande à l’appareil et ne modifie ni certificats ni routage. La capture depuis l’appareil, la compatibilité effective d’un export PCAPdroid et les parcours sur Nox ou Android Emulator sont **NOT TESTED**. Les fixtures RAW IP et les essais Windows ne valident pas ces appareils.
