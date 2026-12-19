# Release signing role

The release workflow assumes the AWS OIDC role in repository variable
`AWS_ROLE_ARN`, reads the keystore from Secrets Manager, and checks the APK
certificate against `ANDROID_CERT_SHA256`. Published cert SHA-256 for comparison:
`A7:AC:98:C9:3F:DF:3E:96:70:33:97:51:98:9E:4D:50:66:9F:86:D9:A9:3D:C4:D6:53:B6:0A:B8:04:94:54:14`.

[`release-keystore-role.yaml`](release-keystore-role.yaml) is that role. It does
not create the secret or the GitHub OIDC provider, and it does not contain key
material. `AWS_ROLE_ARN` is `arn:aws:iam::<aws-account-id>:role/rp6-dock-pad-swap-release`.

The secret `rp6-dock-pad-swap-release-keystore` lives in account `<aws-account-id>`,
`us-west-2`. JSON fields: `keystore_base64`, `store_password`, `key_alias`,
`key_password`. The OIDC provider for `token.actions.githubusercontent.com` must
already exist in that account. Trust is limited to
`repo:jessemull/rp6-dock-doctor:environment:release`. The secret, role, and stack keep the
`rp6-dock-pad-swap` names from before the repository was renamed.

## GitHub `release` environment protection

Tag builds use the `release` environment. Required reviewer: `jessemull`
(`prevent_self_review` enabled). To reproduce or repair:

```bash
gh api --method PUT repos/jessemull/rp6-dock-doctor/environments/release --input - <<'EOF'
{
  "wait_timer": 0,
  "prevent_self_review": true,
  "reviewers": [{ "type": "User", "id": <maintainer-user-id> }]
}
EOF
```

Replace the user `id` if the owner account changes. Set repository variable
`AWS_ROLE_ARN` to the stack output role ARN.

Dependabot is enabled on the repository (no separate infra change).

Deploy:

```bash
aws cloudformation deploy \
  --template-file infra/release-keystore-role.yaml \
  --stack-name rp6-dock-pad-swap-release \
  --region us-west-2 \
  --capabilities CAPABILITY_NAMED_IAM \
  --parameter-overrides \
    GitHubOidcProviderArn=arn:aws:iam::<aws-account-id>:oidc-provider/token.actions.githubusercontent.com \
    KeystoreSecretArn=arn:aws:secretsmanager:us-west-2:<aws-account-id>:secret:rp6-dock-pad-swap-release-keystore-SUFFIX
```

Replace `SUFFIX` with the secret's actual suffix.