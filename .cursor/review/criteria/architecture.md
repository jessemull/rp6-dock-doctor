# Architecture and maintainability (ARCH)

**Review kinds:** pr, repo
**Applies when:** any new file, class, module dependency, or layering change is in scope, and on every repo review.
**Policy:** `docs/TECHNICAL.md` (Architecture).

## How to review

The dependency direction is `app -> data -> domain`. `:domain` is plain Kotlin (`org.jetbrains.kotlin.jvm`); `:data` owns the privileged shell and Android repositories; `:app` owns UI and Android components. `InputMirrorGraph` wires the singletons.

```bash
rg -n "^import android\.|^import androidx\." android/domain/src/main
rg -n "MirrorShell|PServerShell|shellQuote" android/app/src/main
```

## Criteria

- **ARCH-01** (MUST) `:domain` has no Android or AndroidX imports, and no module depends against the `app -> data -> domain` direction. Verify: the first search and the module `build.gradle` dependencies.
- **ARCH-02** (MUST) Root and shell access goes only through `MirrorShell` implementations in `:data`; `:app` does not build shell commands. Verify: the second search.
- **ARCH-03** (SHOULD) Shared singletons are created once, in `InputMirrorGraph`, not constructed a second time elsewhere. Verify: search the class constructor calls.
- **ARCH-04** (SHOULD) New pure logic lives in `:domain` use cases or models, not in services or composables. Verify: the new code's location.
- **ARCH-05** (SHOULD) Logic is not duplicated: identity parsing, MAC normalization, `shellQuote`, and file-path building have one home. Verify: search for a copied block.
- **ARCH-06** (SHOULD) Dead code is removed: unused classes, R8 keep rules for deleted classes, scripts nothing calls. Verify: search each name.
- **ARCH-07** (NICE) Files stay focused; growth of an already large file (`InputMirrorSupervisorService.kt`, `input_mirror.c`) is noted. Verify: line counts before and after.

## Automatic-fail signals

- An Android import in `:domain`.
- A shell command built in `:app`.
