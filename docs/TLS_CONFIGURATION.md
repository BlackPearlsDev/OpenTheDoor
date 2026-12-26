# TLS et certificats locaux · Phase 00.5

## Préparer une écoute

1. Choisir HTTPS ou WSS. HTTP et WS restent en clair quel que soit le numéro de port. L’écoute locale par défaut utilise `127.0.0.1`.
2. Générer une nouvelle identité dans un fichier privé `.p12` hors des dossiers de mocks, de Git et des exports. Choisir un nom de 1 à 80 caractères et un mot de passe unique de 8 à 256 caractères ASCII imprimables. Conserver ce mot de passe séparément.
3. Vérifier le nom, les noms alternatifs, les dates de validité et l’empreinte SHA-256. Pour remplacer un certificat arrivé à expiration, créer un nouveau fichier et reconfigurer les clients explicitement. Les certificats créés ici couvrent uniquement `localhost`, `127.0.0.1` et `::1`. Le nom d’affichage ne définit aucun nom supplémentaire.
4. Si nécessaire, sélectionner un PKCS#12 de serveur déjà autorisé, avec une seule clé privée et le même mot de passe pour le conteneur et la clé. Le fichier reste à son emplacement. Vérifier sa provenance auprès du responsable du laboratoire.
5. Pour un autre client de test, exporter le certificat public X.509, encodé en DER, vers un nouveau fichier `.cer`. Vérifier son empreinte avant de le déclarer fiable dans la configuration propre à ce client. Un client externe peut requérir le certificat d’une autorité de test et sa chaîne. Le PKCS#12 contient la clé privée et doit rester sur le serveur. OpenTheDoor ne modifie aucun magasin système.

La session locale observe les données applicatives remises à son propre serveur par JSSE. Les corps décodés ne représentent pas les octets chiffrés sur le fil. L’activation de l’enregistrement peut conserver des données sensibles. Utiliser uniquement des valeurs de laboratoire.

## Mise en œuvre et limites

- Le [fournisseur TLS du JDK 21](https://docs.oracle.com/en/java/javase/21/security/java-secure-socket-extension-jsse-reference-guide.html) alimente [Netty SslHandler](https://netty.io/4.1/api/io/netty/handler/ssl/SslHandler.html). La politique du listener permet TLS 1.2, TLS 1.3 ou une sélection automatique entre les deux. Les suites disponibles dépendent des politiques de sécurité et des deux participants. Le choix du fournisseur JDK évite une nouvelle bibliothèque native OpenSSL, un fournisseur externe ou une dépendance à un outil installé sur la machine.
- [LoopbackCertificate](../src/openthedoor/network/LoopbackCertificate.java) génère une clé RSA de 3 072 bits par identité. Il assemble l’enveloppe DER d’un profil X.509 v3 fixe, limité au serveur local, valable 90 jours avec cinq minutes de tolérance au début. Le JDK réalise la génération de clé, la signature SHA256withRSA, la lecture et la vérification. La contrainte CA est fausse. Aucun certificat de signature d’autres identités n’est délivré. Voir le [profil X.509](https://www.rfc-editor.org/rfc/rfc5280.html).
- [Certificates](../src/openthedoor/network/Certificates.java) utilise le [stockage PKCS#12 du JDK](https://docs.oracle.com/en/java/javase/21/docs/api/java.base/java/security/KeyStore.html). Le fichier est limité à 1 Mio et la chaîne à dix certificats. Les liens symboliques, chemins spéciaux et destinations déjà occupées sont refusés. La génération n’écrase jamais un fichier existant. Protéger les permissions du dossier et utiliser des conteneurs de confiance.
- L’import accepte des clés RSA d’au moins 2 048 bits ou EC d’au moins 256 bits. Vérifications de validité, usages serveur, noms alternatifs DNS ou IP, cohérence des émetteurs et correspondance de la clé avec le certificat. La date de début affichée correspond à la validité déclarée. Un conteneur illisible ou un mot de passe incorrect empêche l’inspection. Un certificat expiré, futur ou impropre à l’usage serveur peut être inspecté mais ne peut pas être activé.
- Le contexte du client intégré dispose de sa propre ancre locale. Il n’accepte que la feuille choisie. Le gestionnaire délègue au mécanisme PKIX du JDK en lui transmettant le moteur ou la socket d’origine. La date de validité de l’identité sélectionnée est aussi contrôlée explicitement. [La vérification HTTPS du nom](https://docs.oracle.com/en/java/javase/21/docs/api/java.base/javax/net/ssl/SSLParameters.html) doit rester activée sur chaque client. Une identité locale approuvée ne garantit aucune confiance publique, aucune vérification de révocation en ligne et aucune compatibilité avec une politique imposée par un autre client.
- Aucun proxy TLS, déchiffrement de sessions tierces, modification de magasin ou contournement de vérification. Pas d’authentification mutuelle du client par certificat dans cette livraison.

## Diagnostics

| Observation | Interprétation et vérification locale |
| --- | --- |
| Certificat illisible | Vérifier le chemin local, le format PKCS#12 et le mot de passe de la clé. Éviter les conteneurs contenant plusieurs clés. |
| Certificat expiré ou futur | Vérifier les dates et l’horloge du poste. Remplacer ou renouveler l’identité lorsque nécessaire. |
| Nom incompatible | Comparer le nom demandé au SAN. Utiliser une adresse déjà couverte ou obtenir une identité autorisée correspondante. |
| Certificat non approuvé | Contrôler l’empreinte et la chaîne, puis la confiance explicite du client local. |
| Échec de négociation | Vérifier les schémas HTTP/HTTPS ou WS/WSS, les versions compatibles et les erreurs des deux participants. Un éventuel abandon du client ne prouve pas une panne du réseau. |

## Validation

**PASS** pour quatre tests unitaires avec Temurin 21, sans test ignoré. Les essais [CertificatesTest](../src/test/java/openthedoor/network/CertificatesTest.java) utilisent des dossiers temporaires. Vérifications de l’unicité des identités, du DER public, des dates, des mots de passe, du refus des destinations existantes et des clés manquantes, multiples ou incompatibles. Les tests de liens symboliques nécessitent le droit de les créer.

### Échanges réels sur la boucle locale

**PASS** pour les huit contrôles [TlsTransportTest](../src/test/java/openthedoor/network/TlsTransportTest.java), avec les gestionnaires Netty de production et le client JSSE du JDK 21. Le client indépendant importe exclusivement le certificat DER public dans un magasin en mémoire. Les quatre tests de certificats et les huit tests réseau ont été lancés ensemble dans une copie isolée avec `mvnw.cmd -o -B -ntp "-Dotd.buildDirectory=target/security5" "-Dtest=CertificatesTest,TlsTransportTest" clean test`. Les ports éphémères sont attribués par le système. La configuration personnelle reste hors de l’essai.

| Cas | Verdict | Observation |
| --- | --- | --- |
| HTTP/1.1 clair | PASS | POST, statut 201, six octets de requête et de réponse inchangés. Aucune négociation TLS déclarée. |
| HTTPS TLS 1.2 puis TLS 1.3 | PASS | Même échange. Le client et le serveur relèvent la même version et la même suite. Les marqueurs d’autorisation et de paramètre sensible restent absents des métadonnées. |
| TLS 1.2 vers serveur limité à TLS 1.3 | PASS | Échec de négociation. Une nouvelle connexion avec une version autorisée réussit. |
| Certificat non approuvé | PASS | Une autre identité locale de confiance ne permet pas de valider la feuille de ce serveur. Aucun événement applicatif. |
| Nom incompatible | PASS | Le client contrôle `127.0.0.2` sur une socket reliée à `127.0.0.1`. La négociation échoue avec le gestionnaire indépendant et celui d’OpenTheDoor. La bonne identité réussit. |
| HTTPS vers HTTP, HTTP vers HTTPS | PASS | Deux diagnostics distincts TLS_TO_HTTP et HTTP_TO_TLS. Aucune capture du préambule incompatible. Les deux listeners répondent toujours à une requête valable. |
| Client interrompu et client silencieux | PASS | Une négociation écourtée et un dépassement du délai de deux secondes ferment chacun leur socket avec un diagnostic. Le service reste disponible. |
| WSS | PASS | Passage HTTP 101, TLS 1.3, écho binaire identique dans les deux sens et fermeture 1000 avec le client WebSocket du JDK. |
| Dates incompatibles | PASS | Les identités expirées ou dont la validité commence demain restent inspectables. La création des contextes locaux serveur et client est refusée. |

### Vérification indépendante avec OpenSSL

**PASS** sur Windows avec Python 3.12.2 et OpenSSL 3.0.13. Deux serveurs Netty sur `127.0.0.1` ont utilisé respectivement l’identité RSA 3 072 bits d’OpenTheDoor et une identité EC P-256 produite à part avec keytool du JDK 21, au format PKCS#12. Le client Python a utilisé un contexte `PROTOCOL_TLS_CLIENT` par essai et le seul certificat DER exporté comme confiance explicite. Pour chaque combinaison, GET /health renvoie 200 et les trois octets `00 2a ff`. Les suites indiquées sont celles observées sur ce poste.

| Identité | TLS 1.2 | TLS 1.3 |
| --- | --- | --- |
| RSA | ECDHE-RSA-AES256-GCM-SHA384 | TLS_AES_256_GCM_SHA384 |
| EC | ECDHE-ECDSA-AES256-GCM-SHA384 | TLS_AES_256_GCM_SHA384 |

Une troisième identité EC expirée a été refusée à l’ouverture par OpenTheDoor. Un serveur JSSE temporaire distinct a présenté cette identité expirée au client OpenSSL, qui l’a refusée avec le code de validation 10. Tous les fichiers d’identité de ce banc sont temporaires. Les journaux locaux de cette campagne sont `out/dev5-security/tls.log` et `out/dev5-security/cross.log`. Ils ne sont pas distribués. **NOT TESTED** pour des chaînes d’entreprise, la révocation en ligne, les magasins de confiance externes et les appareils Android.
