# Données privées et partage · 00.9.5

Dans [Mes messages](SIMPLE_WORKSPACE.md), le choix de conserver le contenu autorise aussi sa lecture locale automatique. Les aperçus ne reprennent aucune chaîne arbitraire du contenu. Le masquage du détail est heuristique et peut être incomplet. Les valeurs privées ne doivent pas être partagées. L’option **Données sensibles** concerne l’affichage pendant cette consultation. Le presse-papiers reçoit le texte affiché uniquement sur **Copier**. L’historique simple et les sélections restent privés. Le ZIP simple utilise des alias de session et exclut par défaut les noms, identifiants, adresses, aperçus et valeurs décodées. Les comptes, tailles et combinaisons de formats peuvent rester reconnaissables. Un choix supplémentaire suivi d’une confirmation peut inclure dans `PRIVATE_MESSAGES.json` le texte affiché de la sélection lisible. Il peut contenir des secrets et des données personnelles. Ouvrez et vérifiez le ZIP avant tout partage. Aucun envoi automatique.

Sur Android jusqu’à l’API 28, l’observation autorisée consulte par ADB les seules lignes de connexions de l’UID vérifié du jeu. L’appareil filtre avant l’envoi. Le dernier relevé reste en mémoire pendant la vérification, sans historique de tables. L’arrêt invalide le relevé. L’attribution retenue, son origine et sa confiance restent privées dans le projet. Un UID différent est écarté et seuls des compteurs par catégorie sont conservés. Une trame sans propriétaire peut être enregistrée, y compris si elle appartient à un autre programme. Réservez une instance aux essais.

Les [identités](APPLICATION_IDENTITY.md) peuvent être conservées même sans corps. Protégez aussi les noms d’application et d’appareil, versions, UID, PID, horaires et identifiants d’instance. Les extensions PCAPdroid figurent dans les trames originales autorisées. Un export brut peut donc inclure des noms et UID. Un journal de test volontaire est lu localement, sans copie dans le projet ou l’export.

La découverte nécessite une source choisie explicitement. Les imports restent hors ligne. Le direct Windows utilise une interface et une règle numérique ciblée. Le choix du port peut inclure plusieurs applications. Réduisez le périmètre, la durée et le volume à ce qui est autorisé. L’enregistrement brut et l’attribution de processus sont désactivés par défaut pour le direct. L’inventaire et le diagnostic ne démarrent aucune capture.

## Observation Android

La préparation vérifie les packages concernés sur un appareil local. L’[observation](ANDROID_LIVE_CAPTURE.md) transmet les trames à OpenTheDoor pour décodage. En mode Informations de connexion, les corps de ces trames ne sont pas écrits en base. Les noms DNS, SNI et hôtes lisibles, adresses, ports, volumes, le package et l’empreinte de l’appareil restent privés. Le mode approfondi ajoute les octets. L’application Android externe gère son propre historique. Ne partagez pas les captures, journaux de diagnostic et sauvegardes sans revue.

## Ce qui reste local

- Le projet SQLite, son journal, les sauvegardes et les dossiers de test sont privés et en clair. Leurs droits dépendent du compte et du stockage choisi. Le nom du fichier, son empreinte, le chemin, les interfaces, filtres, horodatages, noms lisibles, adresses, ports, associations et notes sont potentiellement identifiants. Des indices de PID et de nom de processus sont possibles sur demande.
- Par défaut, l’import conserve une référence et les métadonnées. Une copie autorisée conserve les trames dans la base, même si elles contiennent des données personnelles. Le lecteur saute les blocs DSB. Il ne collecte pas de champs d’authentification et n’exécute pas le contenu du fichier. Gardez les originaux et leurs sauvegardes sous contrôle.
- Figer, masquer ou filtrer l’affichage ne modifie aucune donnée persistée. La suppression confirmée d’une capture terminée retire ses lignes et ses liens. Elle ne modifie ni le fichier original, ni les sauvegardes, ni les notes d’investigation conservées. Elle ne garantit pas un effacement physique des pages du disque.
- Un export local échoue si le nom existe déjà. Le PCAP et le PCAPNG demandent un choix explicite. Ils peuvent révéler les échanges complets, des attributs de carte et des noms. Les [limites de réécriture](PCAP_COMPATIBILITY.md) précisent les pertes de métadonnées. Le JSON, le CSV et le Markdown de découverte donnent les flux avec des alias propres au rapport. Ils couvrent la capture sélectionnée indépendamment du filtre d’affichage.

## Export for Codex V5

Le bureau crée un ZIP local de **40 fichiers**. Les quatre versions historiques restent disponibles dans l’API. L’archive V5 comprend les 29 fichiers de V4 et les onze entrées suivantes.

| Entrées | Lecture |
| --- | --- |
| CAPTURE_SUMMARY.json, CAPTURE_INTERFACES.json, CAPTURE_STATISTICS.json | Source, période UTC en millisecondes lorsqu’elle existe, état, alias de filtre, liaison, résolution et compteurs. Une valeur nulle signale une statistique indisponible. |
| NETWORK_FLOWS.json, OBSERVED_ENDPOINTS.json | Paires pseudonymisées, transport, ports, temps, débits déductibles et volumes par sens. |
| DNS_OBSERVATIONS.json, TLS_OBSERVATIONS.json, PROCESS_OBSERVATIONS.json | Noms et valeurs remplacés par des alias, type, durée, indices de négociation et confiance d’attribution. |
| STATIC_DYNAMIC_CORRELATIONS.json | Lien entre alias d’endpoint, paquet témoin, flux, règle, niveau et décision d’enquête. |
| CAPTURE_LIMITATIONS.md, DISCOVERY_REPORT.md | Limites et parcours de lecture pour reprendre l’investigation. |

Le manifeste précise la version du producteur, le schéma, les sources et la période, le nombre de filtres et de statistiques disponibles ou inconnues, les exclusions et la portée des preuves. Les expressions exactes sont remplacées par un alias dans le résumé. Les neuf tables de découverte sont lues dans une même transaction. Arrêtez toutes les écritures avant de comparer plusieurs modules. Une capture active ne fournit qu’un état provisoire des données validées.

Les entrées de découverte excluent les trames et fichiers originaux, chemins, notes libres, noms de processus, PID, identifiants de carte et filtres littéraux. Les alias salés permettent de comparer des lignes du même ZIP. Les ports, volumes, dates, associations et empreintes de l’inventaire peuvent encore identifier un contexte. Relisez le ZIP avant partage. Le logiciel ne l’envoie à aucun service.
