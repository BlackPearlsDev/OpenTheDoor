# Essai Android sur Nox

Ces deux applications de laboratoire utilisent la même destination et des marqueurs distincts. Le contrôle vérifie que le filtre Android distingue deux applications, même quand les adresses et ports de destination sont identiques.

## Sans terminal pour la recette

Ouvrez `out/android-lab/nox/LaboratoireNox/LaboratoireNox.exe` et gardez sa fenêtre visible. Elle compte uniquement les deux marqueurs connus. Le délai est de cinq minutes. Fermez-la pour arrêter le serveur. Le service reste limité à la boucle locale Windows. Les deux APK de test sont dans `out/android-lab/nox`. Ils ne sont jamais installés automatiquement. La fenêtre et les APK sont séparés de la distribution principale.

## Préparation locale

Le script de développement utilise JDK 21, les outils Android 36.0.0 et la plateforme android-37.0 installés localement. Il ne télécharge et n’installe rien. Il construit les deux APK dans un dossier neuf, vérifie leurs signatures et supprime la clé de test. Chaque génération crée une nouvelle identité de signature. Conservez les mêmes APK pour les essais successifs.

```powershell
.\scripts\android-lab\Build-Lab.ps1
.\scripts\android-lab\Build-LabWindow.ps1
```

Le premier appel utilise le dossier ignoré `out/android-lab/nox`. Pour une autre compilation, utilisez `-Name essai2` et le dossier correspondant. Le contrôle automatique `--self-test` utilise uniquement la JVM Windows et un port de boucle locale temporaire.

Le second appel produit la fenêtre autonome. Le lancement de la fenêtre ouvre le serveur du laboratoire sur `127.0.0.1:49392` pendant cinq minutes ou seize messages reconnus. Le serveur ne lit aucune donnée de projet. Le serveur de test en console reste accessible avec `java -jar out/android-lab/nox/LabHost.jar --loopback`. Un seul serveur à la fois peut posséder ce port.

## Recette avec autorisation

Réservez ces APK à une instance de laboratoire dont la passerelle NAT `172.16.75.2` rejoint effectivement la boucle locale du PC. Cette adresse dépend de l’instance. Les APK vérifient la présence de la route attendue avant l’envoi. La présence d’une passerelle ne garantit pas à elle seule qu’elle mène à votre PC. N’utilisez pas les APK sur un autre réseau. Le test utilise une connexion TCP ordinaire, sans imposer de route à Android.

| Fichier | Application | Package | Message |
| --- | --- | --- | --- |
| LabGame.apk | OTD Lab Game | org.openthedoor.lab.game | LAB_GAME |
| LabOther.apk | OTD Lab Other | org.openthedoor.lab.other | LAB_OTHER |

1. Installez les deux APK de test avec accord explicite sur une instance de laboratoire. Analysez `LabGame.apk` dans OpenTheDoor. Sélectionnez cette instance et uniquement le jeu. Pour vérifier le contenu, choisissez l’analyse approfondie.
2. Démarrez l’observation et acceptez les autorisations requises. Ouvrez **OTD Lab Game** et appuyez sur **Envoyer un message de test**. Chaque pression lance un seul échange. Le client attend `OTD_READY` puis envoie son marqueur et attend `OK`. Chaque chaîne ASCII se termine par un saut de ligne LF.
3. Vérifiez le marqueur `LAB_GAME` côté serveur et dans l’inspecteur. Recommencez avec **OTD Lab Other**. Son marqueur `LAB_OTHER` doit apparaître côté serveur et rester absent de la capture ciblée. Sans confirmation du serveur pour les deux envois, le contrôle d’attribution est incomplet.
4. Arrêtez, rouvrez la preuve enregistrée, démarrez une nouvelle observation puis répétez l’essai. Distinguez le nombre de messages confirmés du nombre de paquets mesuré dans OpenTheDoor.

Pour la 00.9.4, inversez ensuite les deux rôles et observez uniquement LabOther. Vérifiez le nom, l’UID, le sens et l’adresse du serveur. Sélectionnez **Tout le trafic enregistré** pour vérifier l’absence du témoin au-delà du filtre d’affichage. La [recette actuelle](../../docs/ANDROID_CAPTURE_VALIDATION.md) précise les preuves attendues.

La lecture du manifeste, un essai du serveur depuis le shell Android et la boucle locale JVM ne valident pas la réception PCAPdroid. Seule la recette avec les applications installées permet de vérifier ce parcours.

## Contrôles automatisés de développement

Après la génération de la distribution et de `LabGame.apk`, utiliser JDK 21 et un bureau Windows interactif. Les commandes suivantes lisent les classes de `out/OpenTheDoor/app` et créent chacune un profil isolé sous `out`. Le mode par défaut est la simulation française. Les modes simulation, english et refusal n’utilisent aucun appareil réel.

```powershell
.\scripts\android-lab\Test-Android.ps1 -Mode simulation
.\scripts\android-lab\Test-Android.ps1 -Mode english -Width 2560 -Height 1440
.\scripts\android-lab\Test-Android.ps1 -Mode refusal
```

Le paramètre facultatif `-Jdk` désigne le JDK en l’absence de `JAVA_HOME`. Les modes ci-dessous utilisent l’instance Nox autorisée. Avec `device`, le guide vérifie l’appareil, le jeu et la liaison. Avec `nox`, réserver le réseau du laboratoire décrit ci-dessus et vérifier sa passerelle avant le test. La sonde exige Npcap, une seule instance Nox et la route de laboratoire. Elle utilise des connexions locales temporaires et injecte des trames synthétiques. Aucun mode ne confirme d’autorisation ni n’installe d’APK.

```powershell
.\scripts\android-lab\Test-Android.ps1 -Mode device
.\scripts\android-lab\Test-Android.ps1 -Mode nox
```

Voir le [rapport de recette](../../docs/ANDROID_CAPTURE_VALIDATION.md) pour les limites de chaque mesure.
