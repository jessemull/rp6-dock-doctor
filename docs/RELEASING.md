# Releasing

Pushing a `v*` tag runs [.github/workflows/release.yml](../.github/workflows/release.yml). It re-runs
the CI gates, assumes an AWS role through GitHub OIDC, reads the release keystore from AWS Secrets
Manager, builds and signs the release APK, checks the signer certificate, attests build provenance,
and publishes a GitHub release.

Published signing certificate SHA-256:

```
A7:AC:98:C9:3F:DF:3E:96:70:33:97:51:98:9E:4D:50:66:9F:86:D9:A9:3D:C4:D6:53:B6:0A:B8:04:94:54:14
```

## Repository configuration

| Name | Kind | Value |
|---|---|---|
| `AWS_ROLE_ARN` | variable | The `RoleArn` output of the signing stack below |
| `AWS_KEYSTORE_SECRET_ID` | variable (optional) | Secrets Manager id of the keystore; defaults to the name in `release.yml` |
| `ANDROID_CERT_SHA256` | variable | The certificate SHA-256 above (colon-separated or bare hex) |
| `release` | environment | Required reviewer: the maintainer, with `prevent_self_review` enabled |

The keystore secret is a JSON document with `keystore_base64`, `store_password`, `key_alias` and
`key_password`. It never enters the repository.

## Signing role

[infra/release-keystore-role.yaml](../infra/release-keystore-role.yaml) is the IAM role the release
job assumes. Trust is limited to `repo:<owner>/<repo>:environment:release`, and the role may only
read the keystore secret. The template contains no key material and does not create the secret or
the GitHub OIDC provider; both must already exist in the account.

```bash
aws cloudformation deploy \
  --template-file infra/release-keystore-role.yaml \
  --stack-name <stack-name> \
  --region <region> \
  --capabilities CAPABILITY_NAMED_IAM \
  --parameter-overrides \
    GitHubOrg=<owner> \
    GitHubOidcProviderArn=arn:aws:iam::<account-id>:oidc-provider/token.actions.githubusercontent.com \
    KeystoreSecretArn=arn:aws:secretsmanager:<region>:<account-id>:secret:<secret-name>-<suffix>
```

Then set `AWS_ROLE_ARN` to the stack's `RoleArn` output.

## Release environment protection

```bash
gh api --method PUT repos/<owner>/<repo>/environments/release --input - <<'EOF'
{
  "wait_timer": 0,
  "prevent_self_review": true,
  "reviewers": [{ "type": "User", "id": <maintainer-user-id> }]
}
EOF
```

`<maintainer-user-id>` is the numeric id from `gh api users/<login> --jq .id`.
