# Release signing role

The release workflow signs with GitHub environment secrets today
(`ANDROID_KEYSTORE_BASE64`, `ANDROID_KEYSTORE_PASSWORD`, `ANDROID_KEY_ALIAS`,
`ANDROID_KEY_PASSWORD`) and checks the APK certificate against
`ANDROID_CERT_SHA256`.

The preferred long-term path is AWS OIDC: the `release` environment assumes a
role that can read only the keystore secret. [`release-keystore-role.yaml`](release-keystore-role.yaml)
is that role. It does not create the secret or the GitHub OIDC provider, and it
does not contain key material.

The secret `rp6-dock-pad-swap-release-keystore` lives in account `<aws-account-id>`,
`us-west-2`. The OIDC provider for `token.actions.githubusercontent.com` must
already exist in that account. Trust is limited to
`repo:jessemull/rp6-dock-pad-swap:environment:release`.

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

Replace `SUFFIX` with the secret's actual suffix. The workflow does not assume
this role yet; wire that only after the stack exists and the GitHub secret path
is ready to retire.
