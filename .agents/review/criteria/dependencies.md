# Dependencies and supply chain (DEP)

**Review kinds:** pr, repo
**Applies when:** any Gradle file, the version catalog, the Gradle wrapper, third-party assets, pinned images, or the NDK version is in scope, and on every repo review.
**References:** OWASP Mobile Top 10 2024 M2 (Inadequate Supply Chain Security).

## How to review

Dependencies come from `android/gradle/libs.versions.toml` through the module `build.gradle` files. Third-party data ships as assets with notices under `third-party/`. Review tooling pins container images by digest in `.agents/review/scripts/review-lib.js`.

## Criteria

- **DEP-01** (MUST) A new dependency is justified, comes from Google Maven or Maven Central, and has a license compatible with GPL-2.0. Verify: the dependency's POM and license.
- **DEP-02** (MUST) Versions are declared in `libs.versions.toml` with no dynamic versions (`+`, `latest.release`, ranges). Verify: `rg -n '\+"|latest\.' android -g '*.gradle' -g '*.gradle.kts' -g '*.toml'`.
- **DEP-03** (MUST) A Gradle wrapper change updates the jar and the properties together, from an official distribution, with `distributionSha256Sum` set. Verify: `android/gradle/wrapper/gradle-wrapper.properties` and the jar diff.
- **DEP-04** (SHOULD) Open Dependabot alerts are triaged. Verify: the `dependencies` gate.
- **DEP-05** (SHOULD) A major upgrade (AGP, Kotlin, Compose BOM, coroutines) had its changelog checked against how this repo uses it. Verify: name the breaking changes and the call sites read.
- **DEP-06** (SHOULD) Third-party assets record their source and version in their `NOTICE.md`, and `LICENSE.txt` is current. Verify: `third-party/*/NOTICE.md` against the asset diff.
- **DEP-07** (SHOULD) Build images and toolchains are pinned: container images by digest, and the NDK version used for the committed daemon recorded. Verify: the image references and the build script output.
- **DEP-08** (NICE) Dependencies no code uses any more are removed in the same change. Verify: search the import.

## Automatic-fail signals

- A dynamic dependency version.
- A wrapper jar change with no matching properties change.
- A dependency with a license incompatible with GPL-2.0.
