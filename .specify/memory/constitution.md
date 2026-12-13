# NTConfig Constitution

## Core Principles

### I. Le modèle de configuration est la seule source de vérité

Les classes et records annotés décrivent la configuration une seule fois. La sauvegarde, le schéma
pour l'éditeur, la validation et les contraintes DOIVENT en être dérivés, jamais décrits à part.
Toute information qui ne peut pas se lire dans le modèle (nom de clé effectif, valeur par défaut)
DOIT être obtenue en sérialisant l'instance par défaut, pas recalculée.

**Rationale** : deux descriptions d'une même forme finissent toujours par diverger ; c'est la raison
pour laquelle `ConfigSpec` de night-config n'est pas utilisé.

### II. Aucune perte de données, aucun comportement silencieux

- Une sauvegarde NE DOIT jamais retirer une donnée en silence. Une clé que le modèle ne connaît pas
  DOIT être signalée avec son chemin complet avant d'être retirée, et le fichier DOIT être copié dans
  un backup avant toute écriture qui la retire. En mode strict, rien n'est écrit.
- Les commentaires écrits par l'utilisateur au-dessus d'une clé DOIVENT survivre à une sauvegarde et
  à une migration. Le commentaire du fichier l'emporte sur celui du modèle, sauf réinitialisation
  explicite par une migration.
- Toute conversion implicite, clé inconnue ou valeur refusée DOIT être signalée, avec le chemin
  complet de la valeur (index de liste inclus), ce qui était attendu et ce qui a été trouvé.
- Une erreur NE DOIT PAS être masquée par une autre : un rapport liste toutes les anomalies.

**Rationale** : les fichiers de configuration sont édités à la main par des administrateurs qui n'ont
souvent pas d'autre retour que la console.

### III. Java d'abord, Kotlin facultatif

- Les modules principaux (core et formats) DOIVENT être écrits en Java et toute leur fonctionnalité
  DOIT être accessible depuis Java.
- Un module Java PEUT contenir du Kotlin de production uniquement sous forme d'extensions
  facultatives destinées aux projets Kotlin ; aucune fonctionnalité NE DOIT n'être accessible que
  par elles. Ces modules appliquent le plugin de convention `ntconfig-kotlin`.
- La bibliothèque standard Kotlin NE DOIT jamais apparaître dans le POM ni dans les dépendances
  d'exécution publiées d'un module : elle est en `compileOnly`, fournie par le projet Kotlin
  consommateur. Un module dont seuls les tests sont en Kotlin applique `ntconfig-kotlin-tests`, qui
  interdit le Kotlin dans `src/main`.
- Deux JAR publiés NE DOIVENT jamais contenir le même package.

**Rationale** : dans l'écosystème Minecraft, la stdlib Kotlin n'est pas garantie à l'exécution, et
les chargeurs à modules (NeoForge, JPMS) refusent les packages partagés entre JAR.

### IV. Dépendances minimales et optionnelles

- Toute nouvelle dépendance DOIT être déclarée dans `gradle/libs.versions.toml` et justifiée.
- Les intégrations optionnelles (Gson, Jackson, Kotlin) DOIVENT être des modules séparés, avec la
  bibliothèque intégrée en `compileOnly` lorsque l'environnement la fournit.
- Un projet qui n'utilise pas une intégration NE DOIT PAS en hériter transitivement.
- Les modules de bibliothèque NE DOIVENT PAS publier de fat JAR.
- La publication est opt-in : un module est publié si et seulement s'il applique le plugin de
  convention `ntconfig-publish`. Une tâche de publication sans aucun module publiable DOIT échouer.

### V. Tests d'abord (NON NÉGOCIABLE)

- Un comportement nouveau commence par un test qui échoue (JUnit Platform).
- Chaque bug corrigé DOIT avoir un test de régression qui échouait avant la correction.
- `./gradlew build` DOIT passer avant toute fusion.

## Contraintes techniques

- Java 21 via les toolchains Gradle ; projet Gradle multi-module (`modules/`), logique de build dans
  `buildSrc` (plugins de convention `ntconfig-build`, `ntconfig-kotlin`,
  `ntconfig-kotlin-tests` et `ntconfig-publish`).
- Spotless est obligatoire et NE DOIT PAS être contourné : Cleanthat, suppression des imports inutilisés et formatage des annotations pour Java, ktlint
  pour Kotlin. `./gradlew spotlessApply` après chaque modification.
- Fins de ligne LF ; variables `final` partout où c'est possible ; Javadoc sur toute API publique.
- Références entre modules par les accesseurs de projet typés.
- night-config est consommé via le fork `re.neotamia.night-config` ; tout besoin de modification du
  fork passe par une spec dans le dépôt night-config.

## Flux de développement

- Les branches partent de `dev` ; une branche par spec ou par correctif.
- Commits conventionnels ; les versions et le changelog sont produits par release-please.
- En 0.x, une rupture d'API est permise si elle est marquée `!` dans le commit et décrite dans le
  changelog.
- Les specs vivent dans `specs/` ; la feuille de route inter-dépôts dans `docs/roadmap.md`.
- Le modèle de schéma et le format du rapport de validation sont définis par NTSchema ; NTConfig y
  renvoie et NE DOIT PAS les redéfinir.

## Governance

Cette constitution prime sur les autres pratiques du dépôt. Toute spec, tout plan et toute revue
DOIVENT vérifier leur conformité ; un écart DOIT être justifié dans la section « Complexity
Tracking » du plan.

Amendement : modification de ce fichier par une PR dédiée, avec mise à jour de la version selon
SemVer (MAJOR : principe retiré ou redéfini de façon incompatible ; MINOR : principe ou section
ajouté, ou règle notablement étendue ; PATCH : clarification). `AGENTS.md` donne les consignes
d'exécution au quotidien et DOIT rester cohérent avec cette constitution.

**Version**: 2.0.0 | **Ratified**: 2026-12-01 | **Last Amended**: 2026-12-03
