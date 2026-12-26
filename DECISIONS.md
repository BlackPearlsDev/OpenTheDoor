# Décisions techniques · 00.1

| Décision | Motivation et conséquence |
| --- | --- |
| D01 · Java 21 et Maven Wrapper | Remplacer les listes manuelles de sources et le classpath non reproductible. Les scripts restent des entrées compatibles. Le JAR actif est dans target avec son dossier lib. Les deux binaires historiques suivis par Git sont préservés, exclus du build et du ZIP. |
| D02 · Paquets Java par responsabilité | Stabiliser les interfaces avec des tests avant d’introduire plusieurs artefacts Maven. Sept anciennes classes directement dans net étaient exclues par les deux builds et sans appelant. Les implémentations actives restent sous net.http, net.tcp, net.proxy et detect. |
| D03 · Deux bureaux durant la migration | JavaFX est le démarrage par défaut. Swing reste accessible via --ui et Éditeur classique pour ne pas perdre l’édition des propriétés, le proxy ou la lecture d’anciens rapports. Il ouvre son propre processus. |
| D04 · Paramètres séparés | La fenêtre guidée n’active ni le profil historique ni l’enregistrement de corps. La CLI lit explicitement les profils. Les valeurs invalides déclenchent une erreur avant ouverture du port. Une configuration absente passée explicitement ne déclenche plus de démarrage par défaut. |
| D05 · Éléments de preuve | Empreinte du fichier, première source par adresse, limites et hypothèses explicites. Un domaine sans port ni transport ne suggère aucun serveur. HTTP sur 443 reste HTTP. |
| D06 · Entrées et stockage bornés | Lecture ZIP sans extraction, limites explicites et annulation. Métadonnées par défaut. Conservation brute seulement sur activation. Une file bornée protège les threads réseau et compte les pertes. Le format historique par fichiers reste temporaire. |
| D07 · Réponses HTTP | 404 en l’absence de route. Un fichier default.json répond seulement à /default.json. La suppression du faux succès modifie volontairement les tests reposant sur le fallback implicite. |
| D08 · Distribution | Image jpackage avec runtime jlink et lanceur CLI séparé. Un ancien dossier de build portable est conservé sous un nom horodaté. Le ZIP n’inclut aucun profil local. La publication reste manuelle. |

Les prochaines décisions portent sur le format de projet versionné, la migration des données et la politique de rétention. Aucun format persistant de session 3.x n’est encore figé.
