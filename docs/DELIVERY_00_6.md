# OpenTheDoor 3.0.0-dev.6 · Livraison 00.6

26 décembre 2026 · Windows x64 · **GO conditionnel** pour l’analyse de captures locales autorisées et l’observation sur la boucle locale validée.

La version portable réunit analyse du client, sélection d’une source, suivi de flux, preuves DNS et HTTP ou TLS visibles, carte interactive et décision humaine. Le fonctionnement hors ligne n’exige aucun pilote de capture. Les résultats réels concernent Npcap 1.79 sur ce poste. Les interfaces physiques et les applications Android restent à qualifier.

## Distribution locale

| Élément | Emplacement ou valeur |
| --- | --- |
| Exécutable | `E:\Logiciel_Dofus\java-2023-06\OpenTheDoor\out\OpenTheDoor\OpenTheDoor.exe` |
| Archive | `out/OpenTheDoor-3.0.0-dev.6-windows-x64.zip` |
| Taille | 65 721 804 octets, soit 65,72 Mo |
| Somme | `out/OpenTheDoor-3.0.0-dev.6-windows-x64.zip.sha256` |
| SHA-256 | `2ab2b813045ef23d23951de85ac921d0416f6dc11f0bdade0de6f736613ba28c` |

**PASS** pour les 217 fichiers comparés individuellement entre le ZIP et le dossier portable. Java 21 est fourni. Le répertoire précédent est conservé dans `out/OpenTheDoor-previous-20261226-223504` et les ZIP dev.1 à dev.5 restent disponibles. L’empreinte du ZIP dev.5 demeure `7baf902ae1e0a8757d24722fa4cef610a720a99ac0a104ae223c9e91dd5ac0a4`. La configuration personnelle reste inchangée. Aucun commit ni envoi distant.

OpenTheDoor reste sous [licence MIT](../LICENSE). La nouvelle dépendance JNA 5.17.0 est fournie sans modification avec la [licence Apache 2.0 choisie](../distribution/licenses/jna-5.17.0.txt). Les notices historiques sont conservées. Npcap possède ses propres conditions, reste externe et facultatif. Aucun pilote, installateur Npcap, Pcap4J, outil Wireshark ou dpkt n’est livré. Voir [étude technique et licences](NPCAP_INTEGRATION.md).

## Recette utilisateur

1. Extrayez tout le ZIP et lancez **OpenTheDoor.exe**. Créez un projet de test.
2. Dans **Analyse du jeu**, analysez [discovery-client.json](examples/discovery-client.json), fourni dans `docs/examples`.
3. Choisissez **Découverte réseau → Assistant de découverte → Exemple hors ligne**. Confirmez le périmètre et démarrez.
4. Vérifiez dix paquets, deux flux et un domaine. Dans les corrélations, suivez la question DNS, la réponse et le nom visible en HTTP. Ouvrez la preuve statique puis les paquets du flux. Ajoutez votre verdict séparément.
5. Pour une observation autorisée, importez un PCAP ou PCAPNG local, ou sélectionnez une interface et une règle de capture avec Npcap. Vérifiez les compteurs avant tout partage. Le gel de la vue laisse la capture active.

[Guide français](USER_GUIDE_FR.md) · [English guide](USER_GUIDE_EN.md) · [Parcours graphique](DISCOVERY_UI.md) · [CLI](CLI_REFERENCE.md) · [Android](ANDROID_CAPTURE_WORKFLOW.md) · [Confidentialité et V5](CAPTURE_PRIVACY.md)

## Contrôles de livraison

| Domaine | Verdict | Résultat observé |
| --- | --- | --- |
| Compilation et tests | **PASS** | JDK 21, Maven, JavaFX. 308/308 tests sans échec, erreur ou exclusion dans `out/dev6-package.log`. Les 266 noms de tests de la référence sont retrouvés, 42 tests supplémentaires. |
| Analyse statique | **PASS** | 11 formats sur 11, 2 repères Unity, 4 cas APK, 16 témoins sur 16 avec offsets et encodages. Régression sur 335 546 549 octets décompressés en 956,77 ms puis cache en 41 ms. Les limites connues subsistent, dont deux faux positifs sur le bruit synthétique. |
| Imports et sécurité des conteneurs | **PASS** | PCAP 2.4 dans les deux ordres, µs et ns. PCAPNG multi-section et multi-interface, SHB, IDB, EPB, SPB, ISB, NRB, résolutions décimales ou binaires. Fichiers tronqués et malformés diagnostiqués, blocs inconnus bornés et DSB écartés. [Détail](PCAP_COMPATIBILITY.md). |
| Décodeurs | **PASS** | Ethernet, VLAN, NULL, LOOP, IP brut, SLL et SLL2, ARP, IPv4, IPv6, ICMP et ICMPv6, TCP, UDP, DNS, HTTP/1.x, indice de passage à WebSocket et métadonnées TLS visibles. 4 096 itérations de mutations et essais de troncature. [Limites par couche](DECODERS_00_6.md). |
| Npcap et permissions | **PASS** | Détection réelle de la version 1.79, ouverture explicite de la boucle locale, contrôle d’un filtre et exclusion du trafic témoin. Deux essais natifs optionnels séparés de la suite Maven par défaut. |
| Absence de Npcap et erreurs | **PASS** | Fournisseur absent, incompatible et permissions refusées simulés. Les imports, l’exemple et les services historiques n’initialisent pas une acquisition native. |
| Système sans pilote, autres versions et droits restreints réels | **NOT TESTED** | Aucune désinstallation ni modification des permissions du poste. |
| Capture réelle contrôlée et arrêt | **PASS** | Essais de 200, 2 200 puis 24 000 datagrammes UDP. Sur 120 s à 200/s, 24 000 observés, transmis, acceptés et persistés. Pertes signalées 0, aucune troncature ni rejet, arrêt en 162,09 ms, tas échantillonné maximal de 35 462 920 octets. |
| Attribution Windows | **PASS** | PID du test retrouvé pour TCP et UDP. 16 914 correspondances UDP de confiance faible sur 24 000 trames. Les autres restent inconnues. |
| Ethernet et Wi-Fi réels, VPN, émulateurs et PCAPdroid | **NOT TESTED** | Le direct accepte DLT_NULL et Ethernet lorsque fourni par le pilote. Aucun essai externe, aucune attribution d’application Android. |
| Référence indépendante | **PASS** | dpkt 1.9.8, zéro écart sur 242 champs de la démo et sur les tuples, tailles, conversions temporelles et contenus vérifiés des 24 000 trames réelles. Npcap/libpcap a relu 4 000 trames synthétiques, dont 2 000 tronquées. [Corpus](CAPTURE_VALIDATION_CORPUS.md). |
| Wireshark, tshark et capinfos | **NOT TESTED** | Outils indisponibles sur ce poste. Les autres lecteurs indépendants ont été utilisés dans les limites indiquées. |
| Flux, DNS et corrélations | **PASS** | Sens, réutilisation, délais, TTL, isolement des interfaces, règle de nom, paquet témoin et preuve de configuration. Le passage d’un verdict confirmé à réfuté ne change pas la preuve. [Règles](CORRELATION_ENGINE.md). |
| Persistance et migration | **PASS** | Schéma 6 → 7, 26 tables historiques préservées, onze nouvelles, deux sauvegardes, trois restaurations et cinq réouvertures. Trois projets de test incohérents refusés sans altération. Répétition sur le JAR final. [Résultats](DISCOVERY_MIGRATION.md). |
| Simultanéité et isolation | **PASS** | Sur la même base, 400 événements d’écoute UDP, 200 paquets réellement captés dans un sens, import de 100 000 trames et 11 lectures Session Explorer non vides en parallèle. Contrôle séparé d’un deuxième projet. |
| Import volumineux et intégrité | **PASS** | Sur la livraison, PCAP de 10 000 en 1,057 s, 100 000 en 5,464 s et 1 000 000 en 45,994 s. Tas maximal échantillonné du million de 44 998 504 octets. PCAPNG à quatre interfaces en 1,219 s pour 10 000. Réexports identiques sur les quatre fixtures. |
| Pertes et défaillances | **PASS** | Reprise après annulation, changement de source refusé, 15 903 rejets explicites sous saturation simulée, 4 097 acceptés tous persistés. Le quota provoque 1 024 incomplets signalés. Erreur SQLite 13 réelle sous plafond de pages artificiel. |
| Régression listeners | **PASS** | Six transports, seize pairs TCP, dix redémarrages et contrôle d’intégrité. Arrêt groupé en 4,363 s lors de cette mesure. Un million d’événements en 101,623 s sur le JAR final, 0 rejet et incomplet, empreinte historique identique. |
| Bureau, arrêt et langues | **PASS** | Assistant, carte, rapprochements, preuve, consentement, annulation et fermeture lors d’une écoute. 100 000 paquets et 185 sondes JavaFX, p95 de 7,25 ms. 1 158 clés par langue, réparties en 733, 133, 226 et 66. Les thèmes clair et sombre sont conservés. |
| Glisser-déposer système et sélecteur natif de fichier | **NOT TESTED** | Les parcours sont implémentés. L’automatisation exerce le dialogue d’autorisation et l’import en aval. |
| Exports | **PASS** | PCAP, PCAPNG avec accord, JSON, CSV, Markdown et ZIP V5 de 40 fichiers. Contrôle des alias, champs exclus, refus d’écrasement et absence des marqueurs privés dans les rapports testés. |
| Distribution | **PASS** | Démarrage, fermeture, deuxième extraction, préférences et projet temporaire, Java embarqué, scan et Markdown, CLI et import/export, capture ciblée de 100 datagrammes sur le lanceur extrait. |
| Signature et environnement externe | **NOT TESTED** | Pas de signature Windows ajoutée. Pas de test multiheure ni de répertoire système saturé. |

Une exécution de développement isolée a échoué sur la relance de l’analyse d’exemple après annulation. Le défaut ne s’est pas reproduit lors des reprises ni sur la compilation finale. Sa cause demeure inconnue. La première erreur de quota classée comme résultat partiel a été corrigée et testée. Les [mesures détaillées](CAPTURE_BENCHMARKS_00_6.md) distinguent les données injectées, le trafic réellement observé et les pertes inconnues. Le [moteur](CAPTURE_ENGINE.md) documente la file, les quotas, la rotation logique, la reprise et la portée des compteurs.

## Suite

**Phase 00.7 — Packet Inspector, Stream Reconstruction & Binary Analysis.** Conserver les identifiants de paquet, rendre visibles trous et retransmissions, rattacher chaque octet interprété à sa source et vérifier les limites de mémoire. La présente version ne réassemble pas les flux TCP ou fragments IP. Elle ne déchiffre aucun trafic et ne garantit ni une visibilité exhaustive ni l’absence de pertes avant observation.

Configuration Codex recommandée pour la suite, `gpt-6.3-astra` avec `xhigh` pour la direction, les structures binaires, les limites et la concurrence. Utiliser `medium` pour les lots indépendants et au plus quatre sous-agents selon les places disponibles, répartis entre Network, Protocol, Desktop et Security & QA.

## Proposition de commit en anglais

```text
Add opt-in network discovery and PCAP investigation to OpenTheDoor

Import PCAP and PCAPNG offline and capture targeted local traffic using optional Npcap.
Link DNS, visible TLS metadata and flows to static findings and manual decisions.
Persist separate capture records in schema 7 and export filtered Codex V5 archives.
Verify migration, saturation, binary integrity and portable Windows workflows.
```
