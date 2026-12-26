# Compatibilité PCAP et PCAPNG · Phase 00.6

Le [lecteur](../src/openthedoor/discovery/pcap/PcapReader.java) ouvre un fichier local en lecture seule et reconnaît sa signature indépendamment du nom. Les deux formats fonctionnent hors ligne sans Npcap. Le lecteur transmet à l’application une trame complète au sens du fichier. Si la taille capturée est inférieure à la taille originale, les octets manquants demeurent inconnus. Le décodeur traite séparément la liaison et les protocoles.

## PCAP classique

Référence technique [PCAP Capture File Format, draft-ietf-opsawg-pcap-09](https://datatracker.ietf.org/doc/draft-ietf-opsawg-pcap/).

- Version 2.4, petit et grand boutisme. La signature détermine les microsecondes ou les nanosecondes. La partie fractionnaire doit rester inférieure à une seconde. Les secondes non signées gardent toute leur plage.
- Une seule interface. Le type de liaison occupe les 16 bits bas. Une indication supplémentaire de FCS déclenche un avertissement. Cette indication n’est pas reproduite. Les bits réservés non nuls du mot de liaison entraînent un refus.
- La longueur de capture maximale annoncée par le fichier doit être positive. Une trame de taille nulle reste possible. Les deux champs réservés de l’en-tête du fichier sont ignorés.
- Les horodatages conservés sont les nombres entiers d’unités depuis l’époque Unix. Les positions des données désignent leur premier octet dans le fichier, à partir de zéro.

## PCAPNG

Référence technique [PCAP Now Generic, draft-ietf-opsawg-pcapng-06](https://datatracker.ietf.org/doc/draft-ietf-opsawg-pcapng/). Les références de cette page sont des projets de spécification.

| Bloc | Lecture et vérification | Réécriture par le module binaire |
| --- | --- | --- |
| SHB | Version 1.0 ou 1.2. L’ordre des octets est relu à chaque section. La longueur déclarée après le bloc doit correspondre aux limites, ou valoir −1. | Version 1.0, petit boutisme, longueur indéterminée. |
| IDB | Identifiant local à la section, liaison, longueur limite, nom, description, résolution, décalage temporel. Un plafond nul signifie sans limite déclarée. | Informations transmises au module, y compris les unités et le décalage. |
| EPB | Interface déjà déclarée dans cette section, deux mots de temps, tailles, octets et alignement. | Mêmes tailles et horodatage entier brut. |
| SPB | Première interface de la section. La taille capturée est déduite de la taille originale et du plafond. Aucun temps n’est fabriqué. | SPB si l’interface et la taille permettent cette représentation exacte. |
| ISB | Interface, horodatage, compteurs facultatifs `isb_ifrecv` et `isb_ifdrop`. Un compteur absent reste absent. | Compteurs transmis, si le temps est connu. |
| NRB | Adresses IPv4 et IPv6 avec noms terminés par NUL. Liste de noms ASCII limitée aux lettres, chiffres, point, tiret et soulignement. Les autres noms et types de fiches sont ignorés avec avertissement. | Associations transmises au module, une par bloc. |
| DSB | Corps ignoré, avertissement indiquant l’exclusion du bloc. Aucun secret de déchiffrement n’est interprété ni transmis au consommateur. | Exclu. |
| Ancien Packet Block et blocs inconnus | Saut jusqu’à la fin avec validation des tailles et avertissement. Les enregistrements de paquets obsolètes ne sont pas inclus dans le total décodé. | Exclus. |

Chaque section possède son propre espace d’identifiants. Le temps par défaut est en microsecondes. Le champ `if_tsresol` contient un exposant en base 10 ou, lorsque le bit haut est présent, en base 2. Le champ `if_tsoffset` ajoute des secondes signées. Les ticks bruts non signés de 64 bits sont conservés par leur motif binaire, même si le `long` Java est négatif. La conversion en millisecondes pour l’affichage n’intervient pas dans la réécriture. Une association NRB constitue un indice de fichier sans preuve de requête DNS ni de durée de validité.

## Intégrité, limites et confidentialité

Le lecteur conserve un tampon de 64 Kio et traite une trame à la fois. Il vérifie l’annulation entre les enregistrements et pendant la traversée des grands blocs. Il contrôle la taille minimale par type, les limites de fichier et de section, l’alignement sur quatre octets, les longueurs des valeurs et le double champ de taille. Le dernier enregistrement n’est transmis qu’après validation de sa limite. Les octets de remplissage non nuls génèrent un avertissement. Un enregistrement physiquement incomplet produit une erreur de fin prématurée. Une incohérence structurelle arrête la lecture sans recherche heuristique de la prochaine signature.

- Au plus 1 Mio capturé par trame, 4 096 interfaces au total, 65 536 sections, 65 536 éléments par liste de champs et 4 096 noms par bloc NRB. Les tailles originales et les plafonds annoncés doivent tenir dans un entier positif signé de 32 bits ou valoir zéro lorsque le format le permet.
- Une longueur capturée supérieure à la longueur originale ou au plafond non nul est refusée. Cette règle stricte exclut certains fichiers historiques incohérents. La taille totale d’un bloc inconnu n’entraîne aucune allocation proportionnelle.
- Les noms et descriptions d’interface de plus de 4 096 octets sont omis avec avertissement. Les caractères de contrôle et de formatage sont retirés. Les commentaires, filtres, options non retenues et blocs propriétaires ne sont pas reproduits.
- Le [module d’écriture](../src/openthedoor/discovery/pcap/PcapWriter.java) reçoit les informations choisies par le service d’export. Une archive de sortie ne fait pas une copie identique du conteneur original. Les sections sans contenu retenu peuvent disparaître. Les identifiants locaux doivent être contigus et les observations suivre l’ordre des sections.
- En PCAP classique, le module exige une seule interface et une résolution de 6 ou 9 en base 10. Il applique le décalage aux secondes et refuse les temps absents ou hors plage. Si le plafond PCAPNG était nul, il écrit le plafond de traitement de 1 Mio. Il n’exporte pas les blocs de statistiques ou de résolution de noms dans ce format.
- Les paquets bruts et les champs d’interface peuvent contenir des données sensibles. Limitez toute réécriture à des données autorisées, avec une sélection explicite. L’export brut n’est pas anonymisé.

## Validation

**PASS** pour les six essais [PcapTest](../src/test/java/openthedoor/discovery/pcap/PcapTest.java) dans une copie isolée sous JDK 21. Les vecteurs d’entrée sont construits indépendamment du module de réécriture. Les contrôles couvrent les quatre signatures PCAP, les sections d’ordres opposés, les interfaces locales, les résolutions binaires et décimales, les longueurs, les octets, les blocs ignorés, l’absence d’une valeur témoin sensible en sortie, les erreurs, les limites, la progression et l’annulation.

**PASS** pour la lecture indépendante des sorties binaires par Npcap 1.79, libpcap 1.10.4, avec [pcap_open_offline_with_tstamp_precision](https://npcap.com/guide/wpcap/pcap_open_offline.html) et [pcap_next_ex](https://npcap.com/guide/wpcap/pcap_next_ex.html). Quatre fichiers synthétiques sur Ethernet combinent les deux formats et les deux précisions. Chaque fichier contient 1 000 observations, dont 500 trames conservées sur 61 des 76 octets originaux. Les 4 000 horodatages à la nanoseconde, longueurs, octets disponibles, types de liaison et fins de fichier concordent. Les journaux de contrôle locaux sont `out/dev6-format/format.log` et `out/dev6-format/cross.log`. Cet essai hors ligne n’ouvre aucune interface réseau.

**NOT TESTED** dans cette comparaison indépendante pour les sections mixtes, les résolutions binaires, les SPB, les fichiers provenant d’un émulateur et les blocs propriétaires. Les tests de structure internes couvrent les trois premiers cas.
