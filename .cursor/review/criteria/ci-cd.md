# Workflows and releases (CI)

**Review kinds:** pr, repo
**Applies when:** any file under `.github/` is in scope, and on every repo review.
**References:** GitHub Actions secure use, script injections, OIDC, artifact attestations; OpenSSF Scorecard (Pinned-Dependencies, Token-Permissions, Dangerous-Workflow).

## How to review

Read every workflow in full. For each job, list its trigger, its token permissions, the secrets and environments it can reach, and every third-party action it runs. Releases are the supply chain for every user: a compromised action or dependency in the release job can sign and publish anything.

```bash
rg -n "uses:" .github
rg -n "\$\{\{\s*github\.(event|head_ref)" .github
```

## Criteria

- **CI-01** (MUST) Every action is pinned to a full commit SHA with a version comment. Verify: the first search.
- **CI-02** (MUST) Token permissions are least-privilege: `contents: read` at the top level, and write only on the job that publishes. Verify: each `permissions:` block.
- **CI-03** (MUST) Pull-request jobs reach no secrets and no environments, and there is no `pull_request_target` that checks out PR code. Verify: the triggers and the secrets each job uses.
- **CI-04** (MUST) No untrusted context is expanded inside `run:`; values go through `env:`. Verify: the second search.
- **CI-05** (MUST) `actions/checkout` uses `persist-credentials: false` unless a step needs to push. Verify: each checkout.
- **CI-06** (MUST) Release signing reads the keystore through the AWS OIDC role, only in the `release` environment with a required reviewer; writes it to the runner's temp directory; runs `apksigner verify --print-certs -Werr`; fails if the certificate SHA-256 is not the published one or the APK is unsigned. Verify: read the release job.
- **CI-07** (SHOULD) Releases publish `SHA256SUMS` and a build-provenance attestation alongside the APK. Verify: read the publish job.
- **CI-08** (SHOULD) Workflows pass zizmor and actionlint. Verify: run them or read the CI result.
- **CI-09** (SHOULD) Triggers are scoped (tags `v*`, `main`, PRs), jobs have timeouts, and release runs cannot overlap. Verify: read `on:`, `timeout-minutes`, and `concurrency`.
- **CI-10** (SHOULD) CI runs the same checks as this review's gates (tests, lint, native tests, daemon sync, secrets). Verify: compare the workflow steps with `REQUIRED_GATES`.

## Automatic-fail signals

- A tag-pinned or branch-pinned third-party action in a job that can reach secrets.
- Secrets reachable from a pull-request trigger.
- A release that can be published unsigned or signed by another key.
