# Convention PDF des histoires

**Statut : validée par le client. Le PDF d'une histoire est importé tel quel, il n'est jamais modifié : c'est l'analyse qui s'adapte à sa mise en page.**
Établie à partir de l'histoire « RED MOON — The Ending » (export Word, 69 pages), analysée ligne par ligne (police, taille, position). RED MOON doit s'importer sans aucune retouche ; les écarts de mise en page qu'il contient sont tolérés (section 8).

L'application lit le PDF à l'import : elle doit savoir qui parle, où commence chaque réplique et où se trouvent les images. Elle ne refuse un PDF que lorsqu'elle ne peut pas l'interpréter (section 9), avec la liste précise des erreurs (page, texte en cause, règle non respectée).

## 1. Reconnaissance des éléments

L'analyse se fonde sur la mise en page réelle du PDF, sans dépendre d'un style Word précis.

| Élément | Comment il est reconnu | Rôle |
| --- | --- | --- |
| **Nom de personnage** | Times New Roman gras, seul sur sa ligne (taille tolérée à ±1 pt autour de 21 pt : Word écrit par exemple 20,88 pt). Aussi : toute ligne, quelle que soit sa police, dont le texte est exactement un personnage déclaré (section 3) | Indique qui parle |
| **Réplique** | Texte **centré** qui n'est pas un nom, quelle que soit sa police, sa taille, son gras ou son italique | Lu par le joueur du personnage |
| **Transition** | Texte **aligné à gauche** qui n'est pas un nom, quelle que soit sa police | Affichée chez tous, lue par personne |

- **Aligné à gauche** : le paragraphe commence à la marge gauche et n'est pas centré. Pour une ligne pleine largeur, où l'alignement est ambigu, la police tranche : Aptos indique une transition, Arial une réplique.
- Les retours à la ligne d'un même paragraphe sont distingués des nouveaux paragraphes par l'écart vertical (environ 24 pt pour une ligne qui continue, 30 pt et plus pour un nouveau paragraphe).

## 2. Répliques

```
                Yann                      ← nom
   C'est bon, ça devrait suffire          ← réplique (centrée)
                Alice                     ← nom
  Wow, elle fonctionne ! J'ai une         ← réplique (une ou plusieurs lignes,
     vraie prothèse métallique !            un ou plusieurs paragraphes)
Plus tard                                 ← transition (à gauche)
```

- Une réplique commence au nom du personnage et s'arrête au nom suivant ou à la prochaine transition.
- **Le premier paragraphe qui suit un nom fait toujours partie de sa réplique**, même s'il est aligné à gauche (cas de `???` puis `*se lève*`, p38).
- Elle peut contenir plusieurs paragraphes (`*soupire* *respire*`, puis `Je suis calme`) : ils restent attribués au même personnage.
- Un texte centré qui suit une transition, sans nouveau nom, est lui aussi une transition (cas de « A SUIVRE », p69).
- Un saut de page n'a aucun effet : la mise en page des pages n'est pas prise en compte.
- **Didascalies** entre astérisques (`*se lève*`) et **pensées** entre parenthèses font partie de la réplique et sont lues par le même joueur.

## 3. Noms de personnages

**Déclaration des personnages** : dès que l'administrateur choisit le PDF dans le formulaire d'import, l'application l'analyse et pré-remplit la liste des personnages avec les noms trouvés (normalisés et dédoublonnés comme ci-dessous, formes particulières découpées, narrateur toujours présent). L'administrateur vérifie cette liste et la corrige (renommer, ajouter, supprimer) avant de valider ; deux noms très proches (« MONODOM » et « Monodome ») sont signalés comme faute de frappe possible. C'est la liste validée qui fait foi pour l'import.

Le nom trouvé dans le PDF est rapproché des personnages déclarés, après normalisation :

- les espaces en début et fin, et un `:` final, sont retirés (`Alice :` → `Alice`) ;
- les majuscules ne comptent pas (`MONODOM` et `Monodom` désignent le même personnage) ;
- une précision entre parenthèses après le nom est séparée du nom et affichée à sa suite en couleur normale (`Draculord (et une horde de robots)` → personnage `Draculord`, précision « et une horde de robots »).

Un nom qui, après normalisation, ne correspond à aucun personnage déclaré bloque l'import (section 9).

### Formes particulières

| Écriture | Sens | Qui lit | Affichage |
| --- | --- | --- | --- |
| `Tout le monde` | Réplique dite en chœur | Tous les joueurs | Nom en couleur de texte normale |
| `Tout le monde sauf Mike` | Chœur avec exceptions | Tous les joueurs sauf ceux de Mike | Couleur de texte normale |
| `Yann et Rouge`, `Alice, Yann et Rouge` | Plusieurs personnages ensemble | Les joueurs de chacun | Chaque nom dans la couleur de son joueur |
| `??? (Spade)` | Personnage dont l'identité est cachée | Le joueur de Spade | `???` seul, en couleur normale |
| `???` | Personnage mystère, sans identité dans le PDF | Le joueur du personnage déclaré `???` | `???` coloré comme un nom (proposition, section 10) |

- Un nom déclaré prime sur ces formes : si un personnage s'appelle réellement « Yann et Rouge », c'est lui.
- Les noms utilisés dans ces formes (Mike, Yann, Rouge, Spade…) doivent eux aussi être des personnages déclarés.
- `???` seul est traité comme un nom ordinaire : un personnage `???` est déclaré à l'import (le pré-remplissage le propose). Pour RED MOON, il désigne Spade (p2, p32) puis MONODOM (p38), sans que le PDF permette de les distinguer.

## 4. Narration et transitions

- Le **Narrateur** est un personnage comme les autres : il est attribué à un joueur et son nom est coloré. Sa narration s'écrit avec le nom `Narrateur` suivi d'une réplique.
- Les **transitions** (« Plus tard », « Ailleurs », « Du côté de Yann », « Générateurs activés : 1/5 »…) sont **affichées chez tous les joueurs sans être lues** : elles n'appartiennent à aucun personnage et ne changent pas le lecteur en cours (décision du client).
- Tout texte aligné à gauche sans nom est une transition, y compris de la narration ou des didascalies écrites ainsi dans RED MOON (section 8).

## 5. Images

- Les images sont prises à l'endroit où elles apparaissent dans le texte, entre deux blocs, d'après leur position sur la page. Aucun marqueur n'est nécessaire.
- Elles sont extraites à l'import ; le créateur de la room peut ensuite les afficher en plein écran chez tous les joueurs.
- Pas de légende (décision du client). Dans la vue de lecture, l'image est affichée **centrée**.
- Formats : ceux que Word insère (JPEG, PNG).

## 6. Ignoré par l'application

- La **page de titre** (première page), images comprises : le titre et la description viennent du formulaire d'import.
- Les **numéros de page**, en-têtes et pieds de page.
- La **bordure de page** si c'est un trait simple (dessin vectoriel). Une bordure artistique (motif répété) est exportée en images : une image identique répétée sur toutes les pages, ou collée aux bords de la page, est ignorée.

## 7. Réservé pour le lot 2 (audio)

Les crochets sont réservés aux commandes : `[son : pluie]`, `[musique : combat]`, `[stop musique]`. La syntaxe exacte sera définie avec le lot 2 ; d'ici là, un texte entre crochets est signalé par un avertissement, sans bloquer l'import.

## 8. Tolérances et limites connues (RED MOON)

Écarts présents dans RED MOON, gérés sans modifier le PDF :

| Page | Écart | Traitement |
| --- | --- | --- |
| 3 | `Alice :` | Normalisé en `Alice` |
| — | `MONODOM` / `Monodom`, espaces en fin de nom | Majuscules et espaces ignorés |
| 29 | `Draculord (et une horde de robots)` | Personnage `Draculord`, précision affichée après le nom |
| 2, 32, 38 | `???` sans identité | Personnage déclaré `???` (section 3) |
| 38 | `???` écrit en Aptos à gauche | Reconnu comme nom : son texte est un personnage déclaré |
| 16, 17, 21, 39, 68 | Transitions en Arial à gauche (« Le lendemain », « Plus tard », « Ailleurs », « Spirit forrest », « Générateurs activés : 4/5 ») | Transitions (alignement à gauche) |
| 30, 31, 37, 38, 40–43, 52, 57 | Didascalies et cris à gauche (`*silence*`, `*insère la clé*`, `*clank*`, `...`, `AU SECOURS !`) | Transitions : affichées, lues par personne |
| 35, 57, 67 | Passages en 47 ou 24 pt dans une réplique (`*explosion*`, `CREVE !!!!!!`, `Crevure !!`) | Réplique (texte centré) |
| 69 | `Je compte sur vous` à gauche, puis `A SUIVRE` centré | Deux transitions |

Limites acceptées (sauf décision contraire du client, section 10) :

| Page | Limite | Effet |
| --- | --- | --- |
| 16, 57 | Narration écrite à gauche sans `Narrateur` (« Stella arriva au campement de fortune », « Mohliot activa le générateur… ») | Affichée comme transition, **pas lue** |
| 19, 54 | Transitions centrées en Arial (« Plus tard », « Flashback », « Retour au présent ») | Indiscernables d'une réplique : **ajoutées à la réplique précédente** |
| 2, 32, 38 | `???` désigne deux personnages différents | Un seul joueur lit tous les `???` |

Personnages à déclarer à l'import de RED MOON (ceux que le pré-remplissage propose) : Narrateur, ???, Spade, Alice, Yann, Mike, Mohliot, Wendy, Stella, Rouge, Luminès, MONODOM, Draculord, Ruby.

## 9. Erreurs et avertissements à l'import

Toutes les erreurs sont listées en une fois, pas seulement la première. Un PDF avec au moins une erreur est refusé avant tout enregistrement. Les mêmes erreurs et avertissements sont montrés dès l'analyse qui pré-remplit les personnages, avant de valider l'import.

| Type | Cas | Exemple de message (illustratif) |
| --- | --- | --- |
| Erreur | Nom inconnu après normalisation | Page 38 : « Monodome » n'est pas un personnage déclaré. Vouliez-vous dire « MONODOM » ? |
| Erreur | Nom dans une forme particulière inconnu | Page 65 : « Yann et Rougee » — « Rougee » n'est pas un personnage déclaré. |
| Erreur | PDF illisible, protégé ou sans texte (scan) | Le PDF ne contient pas de texte exploitable. |
| Erreur | Aucun nom de personnage reconnu | Aucun nom de personnage trouvé : vérifiez la police des noms (Times New Roman gras). |
| Avertissement | Personnage déclaré jamais utilisé | « Ruby » est déclaré mais ne parle jamais dans l'histoire. |
| Avertissement | Nom sans réplique | Page 12 : « Wendy » n'est suivi d'aucune réplique. |
| Avertissement | Texte entre crochets | Page 20 : « [rire] » — les crochets seront réservés aux commandes audio. |
| Avertissement | Image illisible (format autre que JPEG ou PNG) | Page 30 : une image n'a pas pu être lue, elle est ignorée. |
| Avertissement (pré-remplissage) | Deux noms très proches | « MONODOM » et « Monodome » se ressemblent : s'agit-il d'une faute de frappe ? |

## 10. Décisions du client et questions ouvertes

Réponses du client (et décisions de mise en œuvre) :

1. Le PDF importé **n'est jamais modifié** : l'analyse s'adapte (sections 1 et 8).
2. Transitions : **affichées seulement**, pas lues (section 4).
3. Formes particulières (`Tout le monde`, `X et Y`, `??? (Nom)`) : elles ne servent que dans RED MOON (section 3).
4. Images : **pas de légende**, image centrée (section 5).
5. Personnages : **pré-remplis par l'analyse du PDF**, corrigés si besoin par l'administrateur avant l'import (section 3). Décision du prestataire, à présenter au client.

Encore ouvert :

6. **`???` sans identité** : est-il acceptable de le déclarer comme un personnage à part, lu par un seul joueur, alors qu'il désigne Spade puis MONODOM ?
7. **Transitions centrées** (p19, p54) : accepter qu'elles soient ajoutées à la réplique précédente, ou reconnaître une liste fixe de mots de transition (« Plus tard », « Flashback », « Retour au présent »…) ?
8. **Narration écrite à gauche** (p16, p57) : est-il acceptable qu'elle soit affichée sans être lue ?
9. Le modèle Word ([modele-histoire.dotx](modele-histoire.dotx)) reste recommandé pour les prochaines histoires : convient-il à l'auteur ? Il n'est pas obligatoire pour importer.
