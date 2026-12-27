# Quelle application échange avec quel serveur ?

Dans **Mes messages**, choisissez une ligne puis **Détails**. Le nom à gauche désigne l’application locale associée à la communication. Une réponse reçue par le jeu porte le nom du jeu. L’émetteur de cette réponse est le serveur. Le détail sépare l’appareil, l’application, la source, la destination, le sens et l’origine de chaque déduction.

## Interpréter le nom

| Indice | Ce que la vue peut en déduire |
| --- | --- |
| [PCAPdroid en direct](PCAPDROID_METADATA.md) | L’UID d’une extension valide correspond à l’UID contrôlé pour le package choisi, sur l’instance autorisée. Le nom court fourni par PCAPdroid est prioritaire, le package sert de repli. Confiance élevée sous réserve de la mesure Android. |
| PCAP ou PCAPNG fourni | L’UID et le nom du PCAP classique constituent un indice faible. Un bloc de correspondance PCAPNG cohérent avec le commentaire du paquet fournit une indication moyenne. Le fichier ne prouve pas l’appareil ni le lien avec le client importé. |
| [Windows](WINDOWS_ATTRIBUTION.md) | Avec votre accord, les tables TCP et UDP identifient parfois un processus. La description du fichier, puis son produit ou le nom de l’EXE servent de libellé. L’instance comprend PID et date de démarrage. La relation au jeu exige notamment une comparaison locale de fichiers en TCP. |
| Identité incertaine | Un point d’interrogation signale un indice à confirmer. Sans preuve exploitable, la colonne indique **Application inconnue**. Les adresses trouvées dans le client, le nom du projet et le package demandé ne permettent pas d’inventer un propriétaire. |

Le détail conserve la version Android disponible, le package, l’UID ou le processus et son PID, la source et la confiance. L’instance Android est un identifiant pseudonyme de l’appareil. La date provient de la trame pour PCAPdroid et du relevé de processus sous Windows. Une horloge incorrecte peut fausser cette indication. Le schéma 11 ajoute `capture_identity` dans la même transaction que le paquet. Sa suppression suit celle du paquet. Une réouverture relit les observations enregistrées sans interroger les appareils actuels. Les anciens noms de processus restent consultables sans sens local supposé. Les attributions absentes des anciens projets ne sont pas complétées automatiquement.

## Choisir ce qui apparaît

**Mon jeu** est proposé automatiquement lorsqu’une ligne de la page dispose d’une attribution forte au jeu. Une identification Windows de confiance moyenne permet le filtre manuel. **Autres applications** exige une distinction vérifiable. **Communications système** repère le processus système Windows identifié. **Applications inconnues** regroupe aussi les liens au jeu non vérifiés. Le compteur permet de retrouver ces lignes. **Tout le trafic enregistré** revient au périmètre sauvegardé. La recherche et les filtres de format et de sens s’appliquent ensemble sur la page.

Ces filtres de lecture ne changent aucune autorisation. Sur Android le direct demande un seul package, sans inventaire général. Un UID valide différent de l’UID autorisé est rejeté avant stockage et compte dans les rejets. Un UID absent ou inexploitable reste visible comme inconnu dans le périmètre demandé au fournisseur. Ne présumez pas une isolation parfaite du VPN. Sur Windows, tous les programmes qui utilisent l’adresse et le port approuvés peuvent être concernés. Une écoute locale ne dispose pas automatiquement du nom du programme distant.

## Lire le sens et le serveur

La présence du côté local dans la mesure Windows, d’une extrémité VPN reconnue en direct ou de l’écoute locale permet de lire **Envoyé** et **Reçu**. À défaut, A et B désignent seulement les côtés du flux. Les deux adresses originales restent dans les détails. Un serveur indéterminé est indiqué par un tiret.

Un nom peut venir d’un hôte HTTP ou du nom visible dans un début de conversation TLS. Les rapprochements DNS utilisent requête et réponse, même client et point de capture, période de validité et absence de conflit dans le cache. Une adresse partagée ne suffit pas. En cas de doute la vue conserve l’adresse du correspondant si elle est établie. Sur une écoute locale, il s’agit du pair connecté. Une adresse ne confirme ni un rôle de serveur de jeu ni l’identité de l’éditeur. Aucun contact avec les destinations n’est nécessaire.

[Confidentialité et partage](CAPTURE_PRIVACY.md) · [Lecture automatique](AUTOMATIC_PACKET_ANALYSIS.md) · [Guide rapide](QUICK_START_FR.md)
