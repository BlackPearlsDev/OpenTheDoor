# Moteur de scénarios · 3.0.0-dev.9

Pour essayer sans ouvrir de port, chargez le modèle **Ping / Pong** dans le simulateur. Envoyez `PING`, puis `OTHER`. Avec le cadrage TCP du modèle, la forme hexadécimale des deux entrées est `50494e470d0a` puis `4f544845520d0a`. La première produit `504f4e470d0a`. La seconde se termine sur la branche `NO`, sans réponse. Dans le débogueur, observez la condition avant de modifier sa valeur.

Consultez la [référence des blocs](SCENARIO_NODE_REFERENCE.md), les [états](STATE_MACHINE_ENGINE.md) et les [variables](SESSION_CONTEXT.md).

## Du document à l’exécution

1. `Scenario.Server` est un instantané immuable. `ServerJson` vérifie le schéma fermé et le volume du document, y compris les brouillons.
2. `ScenarioEngine.validate` fournit des diagnostics avec sévérité, identifiants de scénario et de bloc lorsqu’ils existent, code et détail. `ScenarioEngine.compile` refuse toute erreur et prépare les tables de transitions. Ces deux opérations ne démarrent aucune écoute.
3. `ScenarioEngine.session` crée le contexte d’un client. `run` consomme un événement. `begin` fournit exactement le même interpréteur en pas à pas. `current` donne le prochain bloc, `step` en exécute un et `snapshot` lit le résultat provisoire ou final.
4. Le moteur produit des octets et des dates relatives. Le service réseau gère les connexions, les files et les écritures. La couche de stockage gère les sauvegardes. Une erreur de livraison ultérieure ne peut pas annuler un événement déjà validé dans le moteur.

L’évaluation est déterministe pour un même instantané, les mêmes entrées et le même ordre de traitement des événements. Une annulation ou un délai de sécurité peut interrompre ce calcul. Le moteur n’exécute aucun script, requête SQL, programme ou accès au réseau. Il n’ouvre aucun fichier désigné par une définition.

## Sélection d’une règle

Sur TCP, une lecture peut contenir plusieurs messages ou une partie d’un message. Le transport regroupe les octets au moyen de [LabFraming](FRAMING_ENGINE.md). Le simulateur fournit une seule enveloppe complète par événement. Le moteur vérifie l’enveloppe et extrait le corps. `SINGLE` est interdit sur TCP. Les autres transports conservent leurs limites de datagramme, de requête ou de message WebSocket. Un corps vide est admis en `SINGLE` simple.

Avec un profil embarqué, sa version, son transport et son cadrage doivent être compatibles. Le [Protocol Lab](PROTOCOL_LAB.md) traite les octets originaux en direction A. Seul un décodage complet et unique donne accès aux champs et aux actions. Une règle d’écho ne dispense pas de cette vérification. La définition embarquée reste fixe même si le registre change. Vérifiez manuellement la nouvelle version, remplacez l’association, puis rejouez les tests.

La priorité numérique la plus élevée gagne. Une règle `MESSAGE` et une règle spécialisée du même transport peuvent se chevaucher. Deux racines de même priorité compatibles sur les mêmes filtres provoquent `AMBIGUOUS` avant le démarrage. Deux conditions `IF` en aval ne résolvent pas cette ambiguïté. Réunissez-les derrière une seule racine. Lorsqu’une règle couvre entièrement une autre de priorité plus basse, `SHADOWED` le signale. Aucune autre règle n’est essayée après le choix de la racine.

| Résultat | Interprétation |
| --- | --- |
| `RUNNING` | Les valeurs et réponses sont provisoires. Abandonner le curseur suffit pour les écarter |
| `OK` | Traitement terminé. Un événement de cycle de vie sans règle est sans effet |
| `UNKNOWN` | Aucun traitement de données correspondant, état terminal, décodage non concluant, ou arrêt sans écriture, fermeture ni réponse |
| `ERROR` | Erreur explicite, enveloppe incomplète ou multiple, conversion impossible, limite, annulation ou conflit de contexte. Les modifications et réponses préparées sont annulées |

Un message inconnu ne reçoit aucune réponse générée par le graphe. HTTP renvoie 404 en l’absence de réponse explicite. Une réponse de succès exige une action `SEND`.

## Validation et limites

Le compilateur vérifie les noms, références, transports, profils, ports et types. Il vérifie aussi la forme des tests. Les sorties manquantes, liens vers une racine, cycles et actions déconnectées bloquent la compilation. Un parcours topologique calcule les maximums par chemin, y compris aux jonctions. Les tailles connues sont contrôlées avant le lancement. Les substitutions, les champs conditionnels et les conversions de données reçues sont revérifiés en exécution. Cette analyse ne démontre pas qu’une condition métier peut être satisfaite.

| Ressource | Par défaut | Plage autorisée |
| --- | ---: | ---: |
| Blocs parcourus par événement | 128 | 1 à 512 |
| Réponses par événement | 8 | 1 à 32, au plus une en HTTP |
| Octets par entrée et, séparément, somme des réponses avec cadrage | 65 536 | 1 à 1 048 576 |
| Attente cumulée par événement, ms | 5 000 | 0 à 60 000 |
| Sessions réseau simultanées par instance | 64 | 1 à 256 |
| Délai d’inactivité par écoute, s | 30 dans les modèles | 1 à 3 600 |

Une définition accepte au plus 16 écoutes, 16 profils, 128 scénarios, 128 variables, 128 états et 1 024 blocs au total. Un scénario peut contenir 512 blocs et 1 024 liens. Les identifiants internes ont de 1 à 48 caractères ASCII, commencent par une lettre ou un trait de soulignement et peuvent ensuite inclure des chiffres.

Les erreurs `EDGE`, `EXIT` et `CYCLE` invitent à vérifier les liens. `REFERENCE`, `VARIABLE` et `STATE` signalent des noms ou des références à corriger. `VERSION` et `FRAMING` concernent l’association au profil. `UNVERIFIED` avertit que la validation expérimentale sur un corpus indépendant n’est pas incluse dans l’instantané, même si sa structure est correcte. `VALID` indique uniquement l’absence d’erreur de compilation.

## Vérification et mesures isolées

`ScenarioEngineTest` couvre les ambiguïtés de priorité et de décodage, les messages partiels ou concaténés, les graphes invalides, les limites, la portée des variables, la concurrence, les erreurs d’encodage, les en-têtes HTTP et le débogueur. Les douze tests ciblés ont réussi sous JDK 21. Les neuf modèles ont aussi produit les résultats attendus sur leurs dix-sept cas synthétiques lors du contrôle ciblé.

Après compilation, exécutez le banc avec les classes du projet et leurs dépendances. Exemple PowerShell pour une distribution déployant ses dépendances dans `target/lib`. Adaptez ce dernier chemin au répertoire de la construction.

```powershell
$cp = "target/classes;target/lib/*"
javac -encoding UTF-8 -cp $cp -d out/bench scripts/ScenarioBench.java
java -Xms64m -Xmx192m -cp "out/bench;$cp" ScenarioBench
```

Mesure locale Windows, JDK 21, tas limité à 192 Mio. Les sources du moteur ont été compilées dans `out/engine9` avec les dépendances et classes du témoin `target/baseline9`. Le banc vérifie les réponses et erreurs attendues à chaque événement. Il préchauffe la JVM avec 20 000 événements. Les durées incluent l’exécution des clients et les contrôles d’intégrité. Les percentiles mesurent uniquement `Session.run`. La colonne mémoire représente le maximum observé du tas utilisé par la JVM, échantillonné tous les 256 événements par client.

| Cas | Événements | Clients / instances | s | Événements/s | p50 / p95 / p99 en µs | Mio | Réponses | Erreurs attendues |
| --- | ---: | ---: | ---: | ---: | --- | ---: | ---: | ---: |
| PING | 1 000 | 1 / 1 | 0,005 | 191 110 | 3,40 / 4,80 / 11,30 | 8,9 | 1 000 | 0 |
| PING | 10 000 | 1 / 1 | 0,036 | 280 588 | 2,40 / 3,60 / 4,70 | 34,2 | 10 000 | 0 |
| PING | 100 000 | 1 / 1 | 0,203 | 492 027 | 1,30 / 2,40 / 3,10 | 39,0 | 100 000 | 0 |
| PING | 1 000 000 | 1 / 1 | 1,588 | 629 915 | 1,20 / 1,90 / 2,80 | 56,0 | 1 000 000 | 0 |
| PING concurrent | 100 000 | 8 / 2 | 0,039 | 2 595 811 | 1,90 / 2,60 / 4,00 | 57,0 | 100 000 | 0 |
| Orbite INC, état ACTIVE, compteur et codec | 10 000 | 4 / 2 | 0,418 | 23 910 | 116,90 / 371,50 / 733,60 | 55,7 | 10 000 | 0 |
| Attente logique de 25 ms | 10 000 | 1 / 1 | 0,059 | 168 927 | 4,80 / 8,20 / 12,10 | 56,3 | 10 000 | 0 |
| Échec demandé | 10 000 | 1 / 1 | 0,023 | 431 911 | 1,80 / 2,80 / 4,40 | 43,5 | 0 | 10 000 |
| Entrées incomplètes | 10 000 | 1 / 1 | 0,078 | 128 777 | 6,40 / 10,20 / 19,00 | 56,0 | 0 | 10 000 |
| Dépassement du budget de 65 536 octets | 1 000 | 4 / 1 | 0,010 | 102 114 | 25,30 / 37,80 / 141,60 | 29,3 | 0 | 1 000 |

**PASS** pour l’intégrité sur chaque ligne. Les 10 000 entrées incomplètes sont comptées dans les erreurs prévues. Aucune réponse parasite. L’essai distinct d’annulation a terminé 1 002 événements puis observé l’arrêt en 95,60 µs, sans réponse de l’événement interrompu.

Après renforcement du budget des substitutions incomplètes et mise en cache des échecs UTF-8, le même banc a confirmé **PASS** sur chaque cas. Le million de PING a pris 1,799 s, soit 555 945 événements/s, p95 de 1,90 µs et 47 Mio échantillonnés. Orbite a traité 22 267 événements/s avec un p95 de 382,30 µs. L’annulation a été observée en 172,60 µs après 1 001 événements. Ces observations locales varient avec la charge. Ce banc isolé exclut les délais réels de transport, les files réseau, SQLite, JavaFX et l’export.
