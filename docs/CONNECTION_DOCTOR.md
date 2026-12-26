# Diagnostic de connexion · Version 3

Dans **Découverte réseau → Android et diagnostic**, vérifiez fournisseur et sélection, espace, file, avertissements, empreinte du fichier, indices ADB, liaisons et pertes. Le filtre est vérifié localement. Seule une ouverture demandée établit les droits réels. Les contrôles portent sur le projet et la session sélectionnés. Le rapport texte local écarte adresses, noms et identifiants. [Parcours Android](ANDROID_CAPTURE_WORKFLOW.md).

## Écoutes locales

Dans **Moniteur réseau → Écoutes**, sélectionnez une seule ligne et cliquez sur **Diagnostic**. Pour HTTPS ou WSS, fournissez le mot de passe de l’identité locale. Le diagnostic utilise le service choisi. Il peut ouvrir un pair et envoyer un exemple ou GET /, donc produire des événements dans la session. Arrêtez les autres essais si vous voulez les distinguer. Le diagnostic général conserve les vérifications de présence des outils et de disponibilité d’un port TCP.

Les résultats décrivent seulement l’instant du contrôle. PASS signifie que la vérification indiquée a réussi. WARNING appelle une vérification complémentaire. FAIL signale un essai en échec. NOT TESTED indique que le test n’a pas été effectué ou que les données ne permettent pas de conclure.

| Vérification | Interprétation et action conseillée |
| --- | --- |
| Adresse et port | 0 demande un port libre au système. Lisez le numéro attribué après démarrage. Sur une écoute locale arrêtée, le test ouvre puis libère brièvement le port TCP ou UDP. Un autre programme peut le réserver ensuite. En cas d’échec, vérifiez l’interface et essayez le port 0. |
| Interface | Une adresse absente du poste ou non admissible empêche le démarrage. Choisissez 127.0.0.1. Les autres adresses peuvent rendre le test accessible à des tiers. Le diagnostic ne démarre pas d’écoute de contrôle sur une interface exposée. |
| TCP, UDP | Avec écho, le client vérifie les octets reçus. Sans écho, un envoi accepté ne prouve pas sa livraison. Un délai dépassé peut provenir d’un pair indisponible, d’une limite ou d’une saturation. Consultez la console et les compteurs. |
| HTTP | Un 404 confirme qu’un serveur a répondu au chemin demandé. Vérifiez la méthode et la route, puis testez le statut attendu avec le client. Le numéro 443 seul ne prouve jamais HTTPS. |
| TLS | Contrôlez les dates, le fichier, le mot de passe, les noms autorisés et la version. Vérifiez le schéma HTTP ou HTTPS. La console distingue les préfaces manifestement incompatibles. En cas d’échec du test sécurisé complet, le diagnostic peut laisser la négociation seule non vérifiée. Le [guide TLS](TLS_CONFIGURATION.md) décrit les contrôles indépendants. |
| WebSocket | Le client tente le passage sur la route configurée, puis l’échange de test. Vérifiez la route exacte, le schéma WS ou WSS et les limites. La réussite ne certifie pas la compatibilité métier. |
| Stockage | Le contrôle lit les compteurs du dernier lancement et vérifie l’accès en écriture. En cas de pression, réduisez le débit, arrêtez proprement, contrôlez l’espace et le quota puis relisez la session. La disponibilité actuelle ne garantit pas les écritures futures. |
| ADB et émulateur | Recherche du fichier ADB dans les chemins locaux connus. Si présent, interrogation bornée de l’inventaire d’un serveur ADB déjà actif sur la boucle locale, port 5037. Un émulateur déclaré disponible ne prouve pas la connectivité vers le service. Aucun démarrage d’ADB, aucune commande envoyée à l’appareil, aucune redirection de port. |

Dans l’émulateur Android standard, 127.0.0.1 désigne normalement le système invité. L’adresse spéciale 10.0.2.2 désigne la boucle locale de l’hôte dans la configuration décrite par [Android Developers](https://developer.android.com/studio/run/emulator-networking-address). Les appareils réels et d’autres émulateurs peuvent avoir un routage différent. Vérifiez les noms du certificat avant tout essai TLS. Le trajet depuis un appareil réel ou un émulateur est **NOT TESTED** dans cette livraison.

Le diagnostic ne déduit aucune panne de pare-feu, de DNS ou d’Android d’une simple absence de réponse. Il ne modifie aucun réglage global. Les derniers résultats enregistrés par écoute sont remplacés au contrôle suivant et supprimés lors d’une modification des paramètres. Les exports utilisent des codes filtrés.
