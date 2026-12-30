# Releasing

Pushing a `v*` tag runs [.github/workflows/release.yml](../.github/workflows/release.yml) in three
jobs:

1. **build** checks the tag against `appVersion` and the CHANGELOG, refuses a commit that is not on
   `main`, verifies the daemon sync, rebuilds the daemon and compares it with the committed binary,
   runs the native daemon tests, the secrets scan, unit tests and Android Lint, and assembles an
   unsigned release APK. It has no signing material.
2. **sign** (the `release` environment) assumes an AWS role through GitHub OIDC, reads the release
   keystore from AWS Secrets Manager, signs the APK without running any build code, checks the signer
   certificate and attests build provenance.
3. **publish** creates the GitHub release.

Pack schemas, script tests, commit messages, Spotless, Detekt, Kover, fuzzing, clang-tidy, CodeQL and
screenshots do not run on a tag, only on pull requests or `main`, so tag a commit whose CI passed.

Published signing certificate SHA-256:

```
A7:AC:98:C9:3F:DF:3E:96:70:33:97:51:98:9E:4D:50:66:9F:86:D9:A9:3D:C4:D6:53:B6:0A:B8:04:94:54:14
```

## Versions

`appVersion` in [android/gradle.properties](../android/gradle.properties) is the version the next
release carries. Tags must be `v<appVersion>` for a release or `v<appVersion>-rcN` (N from 1 to 98)
for a release candidate; the workflow and the Gradle build both reject any other tag.

`versionCode` is derived as `MMmmpprr`: major, minor and patch, then the rc number, or 99 for the
final release. Untagged builds use 00 and report `<appVersion>-dev`. So `0.2.0-rc1` is 20001 and
`0.2.0` is 20099. Codes only increase, and Android refuses to install a lower one over a higher
one. To go back to an older release: uninstall, then install the older APK. App data does not
carry across a downgrade.

## Cutting a release

0. Run the automated and manual checks in [DEVICE_TESTING.md](DEVICE_TESTING.md), and check the
   [firmware canaries](#firmware-canaries).
1. Fill in the version's section in [CHANGELOG.md](../CHANGELOG.md). A candidate may keep the
   heading `## [X.Y.Z] - Unreleased`; the final release needs a date.
2. Tag `main` and push the tag: `git tag vX.Y.Z-rc1 && git push origin vX.Y.Z-rc1`.
3. Approve the `release` environment deployment. Candidates are published as pre-releases.
4. After the final release, bump `appVersion` for the next one.

The release notes are that version's CHANGELOG section plus the signer certificate.

Each release also carries `rp6-dock-doctor-<tag>-mapping.txt`, R8's record of the names it shortened. To
read a crash trace from that build, run it through the Android SDK's `retrace`:

```sh
retrace rp6-dock-doctor-vX.Y.Z-mapping.txt trace.txt
```

## Firmware canaries

The app depends on `PServerBinder`, which Retroid can change or remove in any OTA. Other apps depend
on the same service and hear about a change first. Before a release, and whenever an OTA ships,
check:

- [PULSE](https://github.com/keiretrogaming/pulse) issues and releases: the same PServer technique.
- ClusterTune: the performance tool PULSE took the technique from.
- HandyTuner: another PServer-based tuning app.
- [r/retroid](https://www.reddit.com/r/retroid/) OTA threads: reports of tools that stopped working
  after an update.

If any of them reports PServer missing or refusing access on a new build, test that build on a device
before releasing, and record the result in [COMPATIBILITY.md](COMPATIBILITY.md).

## Repository configuration

| Name | Kind | Value |
|---|---|---|
| `AWS_ROLE_ARN` | variable | The `RoleArn` output of the signing stack below |
| `AWS_KEYSTORE_SECRET_ID` | variable (optional) | Secrets Manager id of the keystore; defaults to the name in `release.yml` |
| `ANDROID_CERT_SHA256` | `release` environment secret | The certificate SHA-256 above (colon-separated or bare hex) |
| `Protect release tags` | tag ruleset | `v*` tags cannot be moved or deleted |
| `release` | environment | Deploys only from `v*` tags; required reviewer: the maintainer, who may approve their own release; administrator bypass is off |

The keystore secret is a JSON document with `keystore_base64`, `store_password`, `key_alias` and
`key_password`. It never enters the repository.

## Signing role

[infra/release-keystore-role.yaml](../infra/release-keystore-role.yaml) is the IAM role the release
job assumes. Trust is limited to the repository's `release` environment: the subject
`repo:<owner>/<repo>:environment:release`, or `<sub_claim_prefix>:environment:release` when
`GitHubSubjectPrefix` is set (see below). The role may only
read the keystore secret. The template contains no key material and does not create the secret or
the GitHub OIDC provider; both must already exist in the account.

Create the secret and the stack in **us-west-2**: `release.yml` configures AWS with that region and
reads the secret by name there.

```bash
aws cloudformation deploy \
  --template-file infra/release-keystore-role.yaml \
  --stack-name <stack-name> \
  --region us-west-2 \
  --capabilities CAPABILITY_NAMED_IAM \
  --parameter-overrides \
    GitHubOrg=<owner> \
    GitHubSubjectPrefix=<sub_claim_prefix> \
    GitHubOidcProviderArn=arn:aws:iam::<account-id>:oidc-provider/token.actions.githubusercontent.com \
    KeystoreSecretArn=arn:aws:secretsmanager:us-west-2:<account-id>:secret:<secret-name>-<suffix>
```

`<sub_claim_prefix>` is the `sub_claim_prefix` from
`gh api repos/<owner>/<repo>/actions/oidc/customization/sub`. A repository created recently sends
an immutable subject (`repo:<owner>@<id>/<repo>@<id>`) and the role must trust that form; omit the
parameter only if that call reports no prefix. A mismatch shows up as "Not authorized to perform
sts:AssumeRoleWithWebIdentity" in the release job.

Then set `AWS_ROLE_ARN` to the stack's `RoleArn` output.

## Release environment protection

```bash
gh api --method PUT repos/<owner>/<repo>/environments/release --input - <<'EOF'
{
  "wait_timer": 0,
  "prevent_self_review": false,
  "can_admins_bypass": false,
  "reviewers": [{ "type": "User", "id": <maintainer-user-id> }],
  "deployment_branch_policy": { "protected_branches": false, "custom_branch_policies": true }
}
EOF

# Deploy only from v* tags.
gh api --method POST repos/<owner>/<repo>/environments/release/deployment-branch-policies \
  -f name='v*' -f type=tag
```

`<maintainer-user-id>` is the numeric id from `gh api users/<login> --jq .id`.

## Release tag protection

A tag ruleset stops any `v*` tag from being moved or deleted, so a version keeps naming the code it
was built from. No one bypasses it. When a release candidate is wrong, tag the next `-rcN`; to remove
a tag anyway, disable the ruleset first and enable it again afterwards.

```bash
gh api --method POST repos/<owner>/<repo>/rulesets --input - <<'EOF'
{
  "name": "Protect release tags",
  "target": "tag",
  "enforcement": "active",
  "bypass_actors": [],
  "conditions": { "ref_name": { "include": ["refs/tags/v*"], "exclude": [] } },
  "rules": [{ "type": "deletion" }, { "type": "update" }]
}
EOF
```
