# Créer et essayer son premier serveur local

Ouvrez **Serveurs** dans le projet de votre choix. Le premier écran propose un échange de démonstration. Tant que vous ne confirmez pas un lancement dans **En direct**, vous pouvez tout essayer hors ligne. Aucun jeu, accès Internet ni pilote de capture n’est nécessaire.

## Obtenir une première réponse

1. Dans **Démarrer**, donnez un nom au serveur, par exemple *Aurore*.
2. Gardez **TCP** et le port **0** pour laisser Windows choisir un port libre au lancement.
3. Choisissez **Texte**.
4. Saisissez `PING` comme requête. Le modèle TCP ajoute automatiquement la fin de ligne CRLF.
5. Saisissez `PONG` comme réponse.
6. Cliquez sur **Créer et simuler**, puis **Exécuter ou reprendre**. Le simulateur montre la réponse `50 4f 4e 47 0d 0a`, soit PONG et la fin de ligne. Dans **Tests**, cliquez sur **Lancer les tests**. Le test généré compare la réponse aux octets attendus.
7. Cliquez sur **Enregistrer**. Si vous souhaitez vraiment ouvrir une écoute, passez dans **En direct**, cliquez sur **Démarrer** et confirmez. L’adresse locale est `127.0.0.1`. Relevez le numéro de port effectivement attribué.
8. Utilisez **Client de test** pour transmettre le message complet `50 49 4e 47 0d 0a` en HEX. Revenez dans **Serveurs → En direct**. Choisissez l’instance puis la connexion pour voir ses événements. Terminez avec **Arrêter**.

Le premier onglet **Démarrer** contient l’assistant de création. Seul le lancement confirmé dans **En direct** ouvre un port. Conservez les options de stockage des octets et des variables décochées pour ce premier essai.

## Modifier le comportement sans écrire de code

Dans **Éditeur visuel**, cherchez `PONG`. Double-cliquez sur le bloc **Répondre**, remplacez sa valeur par `OK` puis cliquez sur **Aperçu HEX**. Vous devriez lire `4F 4B 0D 0A`. Cliquez sur **Appliquer**. Le graphe représente immédiatement le nouveau comportement.

Relancez les tests. L’ancien test attend encore PONG. Cet échec est utile, il montre ce qui a changé. Cliquez sur **Annuler** dans la barre du serveur pour retrouver PONG ou adaptez volontairement le contrôle dans **Tests → Modifier le test** si OK est votre nouvelle référence. Enregistrez une nouvelle version quand le résultat vous convient.

Pour un échange HTTP, choisissez **HTTP** et saisissez une route comme `/ping` à la place du texte attendu. L’assistant crée une requête GET. Le bloc de réponse permet de préciser un statut et un type de contenu. Pour HTTPS ou WSS, utilisez un certificat de test prévu pour ce laboratoire et un client configuré pour lui faire confiance.

## Essayer plusieurs états

Dans **Démarrer**, cliquez sur **Démo Orbite** puis **Enregistrer**. Ce protocole est entièrement fictif. La première requête binaire contient deux octets de longueur puis le code du message.

| Étape | Message complet en HEX | Effet attendu dans la même session |
| --- | --- | --- |
| READY | `00 01 01` | Le serveur passe à READY et répond `00 01 81`. |
| PING | `00 01 02` | Le serveur passe à ACTIVE et répond `00 01 82`. |
| INC | `00 01 03` | Le compteur augmente. |
| GET | `00 01 04` | Après un seul INC, la réponse vaut `00 05 83 00 00 00 01`. |
| BYE | `00 01 05` | La session passe à CLOSED et se ferme. |

Le **Simulateur** propose des exemples de messages. Sélectionnez **READY / 2** puis **PING / 1**. Pour INC et GET, utilisez les messages 4 et 5 de **INC + GET**. Finissez par **BYE / 1**, sans réinitialiser la session entre deux essais. Pour examiner un seul bloc, cliquez sur **Pas à pas**. Double-cliquez sur une ligne de la chronologie pour atteindre ce bloc dans le graphe. Les tests incluent aussi les cas d’expiration, de message inconnu et d’erreur volontaire. Une erreur attendue par un test peut donner un résultat PASS.

## Partir d’un profil du labo

Dans l’accueil de **Protocol Lab**, utilisez **Créer un scénario serveur de test**. Une copie du profil actuel et de son découpage est intégrée au brouillon. Vérifiez le transport dans **Serveur → Modifier l’écoute**. Ce transfert ne crée aucune réponse. À vous de choisir le message attendu, la condition et la réponse synthétique autorisée.

Pour changer de version du profil, choisissez explicitement une autre version dans le formulaire d’écoute, appliquez, vérifiez les alertes et rejouez les tests. Un profil peut rester incertain même si le graphe est valide. Un exécutable ou un APK analysé peut fournir des indices pour l’enquête. Il ne suffit pas pour déterminer les règles d’un serveur distant.

## Retrouver et partager son travail

- L’astérisque indique une modification en mémoire. **Enregistrer** crée une version dans le projet actif. Le menu des serveurs enregistrés se trouve dans **Démarrer** et **Serveur**.
- Avant d’archiver ou de supprimer un serveur, arrêtez-le. Vérifiez le nom dans la confirmation. Cochez **Archives** pour restaurer un serveur archivé.
- Dans **Fichiers et historique → Versions**, comparez deux versions ou restaurez celle de gauche dans une nouvelle révision.
- Dans **Import et export**, choisissez explicitement les tests synthétiques à inclure. Relisez les réponses, profils et valeurs avant tout partage. Un fichier importé comme réponse est copié dans la définition.

Pour créer un graphe et comprendre les alertes, consultez le [guide de l’éditeur](VISUAL_SERVER_BUILDER.md) et la [référence des blocs](SCENARIO_NODE_REFERENCE.md).
