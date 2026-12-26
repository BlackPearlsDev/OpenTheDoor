# Rapprocher un client et une capture

## Exemple reproductible

Dans un même projet, analysez [ce fichier de configuration](examples/discovery-client.json), puis lancez **Découverte réseau → Démo locale**. Si vous avez commencé par l’exemple, utilisez **Recalculer** dans les corrélations après l’analyse. Les dix trames sont générées localement. Le client et la capture ont des provenances distinctes.

| Indice | Observation dans l’exemple | Portée |
| --- | --- | --- |
| Analyse statique | Le fichier mentionne http://api.game.example:80/v1 | Référence de configuration. Son existence ne prouve aucune exécution. |
| DNS_QUERY | La trame 1 demande le nom | Un intérêt pour le nom est possible. |
| DNS_TTL | La réponse 2 renvoie 198.51.100.42 pour 120 s. Le flux 3 commence dans ce délai | Liaison temporelle possible entre le client observé et la destination. |
| VISIBLE_HOST | La requête HTTP 6 porte le même nom et un port compatible | Rapprochement probable pour le flux 3. Le chemin de la requête n’est pas extrait. |
| Jugement | Sélectionnez une ligne puis liez-la à une enquête | L’utilisateur peut qualifier ou réfuter la relation. La preuve d’origine reste disponible. |

Une règle d’adresse directe, ADDRESS, reconnaît aussi une destination IP littérale trouvée dans le client. Les correspondances de noms sont littérales après normalisation de casse et suppression du point final. Elles couvrent l’historique des endpoints du projet. Les occurrences, configurations, sources, ports, transports, annotations, preuves de l’analyse et paquets témoins sont accessibles depuis les vues liées. Une preuve DNS peut être dans un autre flux que celui qu’elle aide à expliquer. La carte ne dessine que les flux observés et signale les rapprochements d’une autre couleur. La table Flux fournit les valeurs séparées et les volumes dans les deux sens.

## Suivi et limites

- La clé réunit capture, section, interface, VLAN, transport et paire d’adresses et ports indépendamment du sens. Le sens initial dépend du premier paquet disponible, avec inversion pour SYN-ACK ou réponse DNS initiale. Un flux est un regroupement observable. Un port recyclé sans signal de reprise identifiable reste ambigu.
- Une période d’inactivité de 30 s en UDP ou 300 s en TCP, un retour temporel, certains nouveaux SYN et les réinitialisations séparent les flux. Les FIN observés dans les deux sens sont signalés sans conclure que toute la fermeture a été capturée. Aucun réassemblage, aucune déduplication des retransmissions. Les octets sont ceux des trames capturées.
- La fenêtre conserve 8 192 flux actifs, 8 192 questions DNS et 16 384 associations. Une éviction peut fractionner un flux ou perdre un rapprochement. Les données déjà persistées restent présentes.
- Une réponse DNS visible exige une question compatible dans les 30 s, le même identifiant et les mêmes pairs. Les alias CNAME sont suivis sur au plus 16 étapes, avec la durée minimale observée. Le client et l’interface doivent correspondre. Deux noms concurrents pour la même adresse neutralisent l’indice tant que la résolution est ambiguë. Un nom HTTP ou SNI visible et cohérent peut donner un indice plus direct. Un marqueur ECH ne confirme pas le nom intérieur. Des noms contradictoires affaiblissent ou annulent le lien. Les NRB ne prouvent pas qu’une requête a eu lieu.
- Un nom effectivement lisible avec port et transport compatibles peut être probable. Les rapprochements DNS et IP restent possibles. L’absence de lien signifie que les données ne suffisent pas. Une limite par règle de 25 000 lignes candidates déclenche MATCH_LIMIT lorsqu’elle est atteinte. Vérifier les erreurs avant de conclure.
- Le verdict humain reste distinct, avec UNKNOWN, POSSIBLE, LIKELY, CONFIRMED ou REFUTED. Une confirmation doit mentionner ses preuves et limites. Aucun niveau n’est une probabilité statistique. Le NAT, les CDN, les domaines mutualisés et les résolutions en cache compliquent l’inférence. Aucun rôle métier ni serveur interne n’est établi automatiquement.

Dans [Codex V5](CAPTURE_PRIVACY.md), la règle, le niveau et le verdict sont exportés séparément. Les notes textuelles restent dans le projet privé.
