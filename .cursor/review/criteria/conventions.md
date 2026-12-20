# Conventions tooling does not enforce (CONV)

**Review kinds:** pr, repo
**Applies when:** always.
**Policy:** `README.md` (Development), the owner's standing rules.

## How to review

Read the change for consistency with the code around it. The Kotlin namespace is `com.odininputmirror` (inherited from upstream) while the application id is `com.jessemull.rp6dockdoctor`; the two differ on purpose.

## Criteria

- **CONV-01** (MUST) Commits are Conventional Commits and carry no AI attribution (co-author trailers, "Generated with", "Made-with"). Verify: the `commits` gate.
- **CONV-02** (MUST) The Kotlin namespace and application id are not changed, and new code goes into the existing `com.odininputmirror` packages. Verify: `android/app/build.gradle` and new file paths.
- **CONV-03** (SHOULD) Naming matches the surrounding code: Kotlin camelCase with `UPPER_SNAKE` constants in companions, C `snake_case`. Verify: read new names.
- **CONV-04** (SHOULD) Logging uses `AppLog` with the file's `TAG`, the same way the rest of the module does. Verify: read new log calls.
- **CONV-05** (SHOULD) A script with a `.sh` or `.ps1` sibling changes in both, and new scripts follow the same pairing where Windows contributors need them. Verify: the script diff.
- **CONV-06** (SHOULD) No drive-by changes unrelated to the stated purpose. Verify: group the diff by purpose.
- **CONV-07** (NICE) Formatting matches the file: four-space Kotlin indentation, trailing commas, and wrapping as nearby code does. Verify: read the diff.

## Automatic-fail signals

- An AI attribution trailer in any commit.
- A namespace or application id change without the owner's decision.
