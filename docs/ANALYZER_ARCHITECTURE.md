# Architecture de l’analyse hors ligne · 3.0.0-dev.4

## Révision 00.4

Les contrats historiques ci-dessous sont complétés par la résolution ARSC, les [profils IL2CPP et .NET](IL2CPP_COMPATIBILITY.md), les fragments de Signals 4 et [l’adaptateur AAPT2](EXTERNAL_ANALYZERS.md). La version du lecteur est enregistrée avec chaque observation. La clé de cache inclut l’empreinte du programme facultatif autorisé. Un échec du contrôle est conservé sans empêcher une nouvelle tentative.

La couverture répartit chaque élément inventorié entre lecture structurée, lecture partielle, lecture structurelle désactivée, format non pris en charge et structure invalide. Les fichiers simplement reconnus sont un sous-ensemble des formats non pris en charge. Ces comptes ne décrivent ni le pourcentage d’octets compris ni l’exhaustivité des résultats. Les chaînes de champs décodés ont priorité sur les aperçus génériques. Six familles très répétitives de lignes CLI ont chacune un plafond de 6 000. Sur le plafond global de 80 000 observations, les 4 000 dernières places sont réservées aux moteurs et adresses, hors avertissements.

## Du fichier à l’enquête

1. JavaFX appelle `Research.analyze` sur un travailleur annulable. L’exemple intégré produit une archive temporaire synthétique supprimée en fin de traitement. Un fichier importé reste à sa place. L’analyse ne charge pas de code depuis le client.
2. `UniversalAnalyzer.fingerprint` vérifie un fichier ordinaire et lit le contenu par blocs. Le cache privé utilise le SHA-256 du contenu, la version de politique, les descripteurs des lecteurs et tous les paramètres, y compris les règles. Une nouvelle exécution conserve sa date. Sur succès du cache, la durée de lecture affichée reste celle du calcul initial. La relecture de l’empreinte reste nécessaire.
3. En cas d’absence du cache, `UniversalAnalyzer` lit une seconde fois le fichier. Il vérifie l’égalité des empreintes avant toute écriture. `ArchiveReader` lit les en-têtes ZIP et les entrées sans créer de fichiers. Le calcul du condensat suit chaque octet du contenu logique de chaque membre, y compris les conteneurs. Une taille compressée indisponible vaut −1.
4. Le lecteur de flux `Signals` examine les feuilles jusqu’à la fin. Les lecteurs `Formats` consomment un préfixe et les noms d’enfants directs. La [matrice](SUPPORTED_FORMATS.md) précise ce que chaque lecteur sait réellement interpréter. Les [indices de moteurs](ENGINE_DETECTION.md) sont regroupés après la visite, avec traitement distinct des splits compatibles.
5. Les [règles d’adresse et de protocole](PROTOCOL_ENGINE.md) recoupent les occurrences avec les déclarations, fichiers et bibliothèques. Aucune résolution DNS, requête réseau ni invocation d’utilitaire externe. Les fragments courts sans contexte issus de binaires opaques restent accessibles avec une confiance faible. Les modules enregistrés par le code déclarent leurs limites. Une erreur de lecteur produit un avertissement, les autres lecteurs peuvent poursuivre. Une erreur de conteneur ou de budget de décompression invalide toute la lecture.
6. `ResearchData` écrit l’inventaire, les observations et les rôles dans la même transaction que le journal historique du projet. Les analyses de la version précédente restent accessibles depuis les rapports. Elles ne contiennent pas d’offsets récupérables. Les nouvelles analyses permettent la [comparaison](VERSION_COMPARATOR.md) et la [gestion des preuves](EVIDENCE_MODEL.md).
7. La CLI et l’éditeur classique passent par le même moteur au moyen de `Workbench`, avec le profil par défaut et le résumé Markdown historique. Ils ne créent pas de projet. `ApkScanner` reste disponible pour la compatibilité et le test historique de charge, dont les résultats ne mesurent pas la vitesse du nouveau moteur.

## Budgets et couverture

| Ressource | Par défaut | Limite de configuration ou comportement |
| --- | --- | --- |
| Entrée de conteneur | 512 Mio | 2 Gio |
| Fichier racine et, séparément, somme décompressée | 1 Gio | 8 Gio. Les octets de chaque conteneur imbriqué et ceux de ses enfants comptent. |
| Profondeur sous la racine | 2 | 0 à 8 |
| Entrées et observations par type ordinaire | 20 000 chacune | 50 000 chacune. 8 millions de caractères de chemins cumulés. |
| Chaînes | 10 000, minimum 4 caractères | 0 à 50 000, minimum 2 à 128 |
| Structure | 16 Mio par feuille | 512 octets par conteneur, 8 Kio en reconnaissance réduite. Les lecteurs ont leurs propres plafonds. |
| Aperçus | 512 octets de texte, 96 octets en hexadécimal | Budget cumulé d’environ 4 millions de caractères |
| Observations | 80 000 lignes ordinaires et environ 12 millions de caractères cumulés | Valeur de 2 048 caractères, contexte de 512, clé de 256. Maximum de 128 indices moteur, 1 024 indices protocole et 256 avertissements. |
| Recherche | 1 024 caractères en mode normal | [RE2/J](https://github.com/google/re2j) 1.9, motif de 128 caractères au plus, accolades interdites. Pas de références arrière. |
| Signatures personnelles | Aucune | 50 lignes et 5 000 caractères au total. Réglages temporaires de la vue du projet. |

Les filtres et tris du résumé opèrent sur la liste distincte bornée. Les explorateurs de preuves et de différences paginent des collections bornées en mémoire. Les sessions restent paginées en SQL. Le cache n’est pas purgé automatiquement. Le quota du projet reste applicable. Un export ou une comparaison peut nécessiter deux inventaires simultanément. Le tas observé sur une fixture ne constitue pas un plafond garanti sur toutes les données.

Le lecteur vérifie les noms, doublons, limites, CRC lus, compteurs et bornes du répertoire final classique. Il ne valide pas toute la table centrale ni l’authenticité des signatures APK. Une entrée dangereuse, chiffrée, illisible ou trop coûteuse provoque un refus sans import partiel. Les formats inconnus restent inventoriés et leurs chaînes peuvent rester accessibles. Les fichiers malformés dont les avertissements sont plafonnés ne deviennent pas des indices positifs de moteur.

## Contrats internes

`Modules` définit sept interfaces et un descripteur. Un identifiant ne peut être enregistré deux fois. Plusieurs lecteurs de métadonnées, détecteurs et classificateurs peuvent coopérer. Un seul extracteur consomme le flux, le premier enregistré. Le premier rôle par valeur est retenu. Le fournisseur de preuves et l’exporteur du projet sont implémentés par `Research`. L’application ne découvre ni ne charge de plugins externes. Voir le [statut des extensions](PLUGIN_API.md).
