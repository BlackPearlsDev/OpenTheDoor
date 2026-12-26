# Comparer deux analyses du projet

Sélectionner **Comparer les versions**, puis les lectures A et B et cliquer sur **Comparer**. A est la référence, B la version examinée. Les deux lectures doivent appartenir au projet ouvert et disposer d’un inventaire créé à partir de la dev.3. Les originaux peuvent avoir été déplacés. Deux exécutions différentes peuvent partager les mêmes octets.

| Objet | Clé et règle |
| --- | --- |
| Fichier | Chemin virtuel complet sensible à la casse. Comparaison du format, de la taille et de SHA-256. La racine est toujours `@`. |
| Configuration ou bibliothèque native | Présentation supplémentaire des manifestes, configurations et fichiers natifs selon leur catégorie. |
| Adresse | Valeur normalisée. Un changement de transport, de catégorie automatique ou de statut modifie l’élément. Un changement de port explicite peut produire un retrait et un ajout. |
| Moteur ou protocole | Nom et ensemble trié des indices et statuts distincts. |
| Métadonnée | Fichier, champ et ensemble trié des valeurs. |
| Assemblage, bibliothèque, classe ou méthode | Fichier, clé et valeur disponibles. Les espaces de noms figurent dans les métadonnées. Le moteur ne compare pas le corps des fonctions. |

Les états ajoutés, retirés, modifiés et identiques portent sur les éléments affichés de tous les types. Pour compter les fichiers seuls, filtrer sur **Fichier**. Une même modification peut affecter le conteneur et plusieurs lignes. Sélectionner une ligne pour voir les deux valeurs intégrales.

L’outil ne rapproche pas les renommages. Un déplacement apparaît comme une suppression et un ajout. Des réglages, un changement de lecteur, une version non prise en charge ou des plafonds différents peuvent faire varier le résultat. Un changement d’empreinte de conteneur peut résulter de la compression ou des dates ZIP. Le cache réutilise un inventaire si le contenu et la politique correspondent. Les fichiers du client restent externes.
