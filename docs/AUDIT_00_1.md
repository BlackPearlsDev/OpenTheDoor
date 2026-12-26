# Audit initial · 119923b → 3.0.0-dev.1

Audit réalisé le 26 décembre 2026. Le dépôt comportait 29 sources Java, deux scripts de compilation, un lanceur Windows, un profil exemple, un mock, une icône, deux JAR suivis par Git, une licence MIT et deux guides. Aucun test automatisé, POM, wrapper ou workflow CI. Examen des chemins actifs par Main, Swing et les deux scripts, y compris les sept anciennes classes exclues.

## Référence avant modification

Copie de HEAD obtenue par git archive sous out/baseline-119923b. Compilation du build.bat historique avec Java 21 dans cette copie. Lancement de la CLI originale avec son JAR et Netty 4.1.68.Final sur le classpath. Ports éphémères sur 127.0.0.1. Aucun client réel. Le scénario Python local baseline.py a également été rejoué sur le ZIP extrait avec le lanceur embarqué.

| Vérification | Version initiale | Version de développement |
| --- | --- | --- |
| Compilation | PASS | PASS |
| Adresse HTTPS directe | PASS | PASS |
| Adresse WSS, domaine seul, adresse dans un APK imbriqué, adresse après 9 Mio de zéros | FAIL, quatre absences dans le rapport | PASS, quatre présentes |
| Fichier invalide | FAIL, code 0 et rapport généré | PASS, code 1 sans rapport |
| POST /default.json | PASS, 200 | PASS, 200 |
| POST /no-file | FAIL, faux 200 | PASS, 404 |
| auto et tcp-listen avec savePackets=false | FAIL, texte de test visible en console | PASS, métadonnées seules |
| Proxy TCP avec serveur local d’écho | PASS, ping reçu en retour | PASS, ping reçu en retour |
| Interface historique au commit initial | PASS, ouverture et fermeture du JAR recompilé dans la copie | PASS, ouverture et fermeture de l’éditeur fourni |

## Défauts et risques vérifiés

| Zone | Observation initiale | Traitement en 00.1 |
| --- | --- | --- |
| Archives | Limite de 8 Mio par entrée et décompression du reste sans budget global. Pas de récursion. | Flux, empreinte SHA-256, deux niveaux imbriqués sous la racine, plafonds contrôlés, refus des chemins suspects. |
| Adresses | URL limitées à HTTP(S). Filtrage des domaines en majuscules et des domaines sans mots-clés. Pondérations liées à un éditeur et un jeu. | WS(S), domaines seuls, règles génériques, première origine, distinction entre chaîne et hypothèse. Les suffixes reconnus restent limités. |
| Interprétation | Port non standard assimilé à TCP. Suggestion HTTP même sans preuve. AMF sur un seul octet et MQTT masquant GZIP. | Indices renforcés, suggestions HTTP locales conditionnées à des preuves, aucune promesse de décodage. |
| TCP | Une réception était étiquetée comme un paquet applicatif. | Lectures et octets comptés séparément. La reconstruction des trames reste prévue. |
| HTTP et TLS | Absence de TLS. Le port 443 pouvait laisser croire au contraire. | Avertissement explicite et HTTP en clair. HTTPS et WSS restent absents. |
| Corps HTTP | Requête décodée puis réencodée en UTF-8. FF FE devenaient deux séquences EF BF BD. Réponse consignée sans corps. | Octets du corps conservés si autorisés, dans les deux sens. Les en-têtes de requête et l’URI sont écartés. |
| Mocks | Suppression textuelle de deux points, lecture complète du fichier et recours à default.json ou à un succès générique. | Validation des chemins, périmètre du dossier réel, plafond et 404. Comportement modifié volontairement. |
| Confidentialité | Écoute sur toutes les interfaces et enregistrement brut par défaut. Console brute même sans stockage. | Boucle locale, aucune conservation brute par défaut. Les réglages explicites de la CLI restent prioritaires. |
| Journalisation | Écritures synchrones sur le thread réseau, deux fichiers par lecture et résumé, dossiers en collision à la seconde. | File bornée, compteur de pertes, dossiers distincts. Multiplication des fichiers toujours présente sur activation. |
| Maintenance | Sept doubles inutilisés, listes manuelles de sources, ancien Netty, classpath Swing figé, erreurs CLI parfois renvoyées comme succès. | Sources actives consolidées, Maven, nouveau lanceur, validation et codes d’échec. Voir SECURITY.md. |
| Découverte passive | Absente, aucune lecture Npcap ou PCAP. | Toujours absente. La présence d’une DLL ne vaut pas capture. |

## Risques suivis

Priorité haute pour la confidentialité des fichiers bruts, la rotation et la mesure des pertes à débit soutenu. Priorité haute également pour les limites sur archives hétérogènes, la revue du contenu des exports et les essais sur d’autres installations Windows. Le support de clients réels, la classification et les niveaux de confiance devront être validés sur un corpus autorisé. Aucun résultat de cette mission ne prouve qu’un jeu fonctionne.
