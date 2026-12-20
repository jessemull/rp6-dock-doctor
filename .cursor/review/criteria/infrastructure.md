# AWS infrastructure (INF)

**Review kinds:** pr, repo
**Applies when:** any file under `infra/` is in scope, a workflow assumes an AWS role, or the AWS resources for this project change. Region us-west-2; resource names and tags match `infra/release-keystore-role.yaml`.
**References:** GitHub OIDC with AWS, IAM least privilege.

## How to review

The only AWS resources for this project are the keystore secret `rp6-dock-pad-swap-release-keystore` and the IAM role that lets the release job read it. Scope matters as much as permissions. Template behavior that cannot be confirmed from the repo is VERIFY with the exact `aws` command that would prove it.

## Criteria

- **INF-01** (MUST) The role's trust policy accepts only `token.actions.githubusercontent.com`, with `aud` `sts.amazonaws.com` and `sub` exactly this repository's `release` environment: `repo:jessemull/rp6-dock-doctor:environment:release`, or `<sub_claim_prefix>:environment:release` when the template's `GitHubSubjectPrefix` is set for an immutable-subject repository (`docs/RELEASING.md`). No wildcard, branch, or other environment subject. Verify: read the trust policy and, for the prefix form, `gh api repos/<owner>/<repo>/actions/oidc/customization/sub`.
- **INF-02** (MUST) The role can only call `secretsmanager:GetSecretValue` on the keystore secret's ARN; no wildcard actions or resources. Verify: read the policy.
- **INF-03** (MUST) Every resource is tagged `Project=rp6-dock-pad-swap`, so the resource group lists it. Verify: the template, or `aws resource-groups list-group-resources --group-name rp6-dock-pad-swap`.
- **INF-04** (MUST) Nothing references or changes another project's resources, and the existing GitHub OIDC provider is reused, not replaced. Verify: read every ARN and import in the template.
- **INF-05** (SHOULD) The template passes `cfn-lint`, and the deployed stack matches it. Verify: run `cfn-lint`, and `aws cloudformation detect-stack-drift` or VERIFY.
- **INF-06** (MUST) No secret value appears in a template, parameter default, output, or workflow log. Verify: read the template and the workflow steps.
- **INF-07** (SHOULD) The deploy command and what the role is for are documented next to the template. Verify: read the docs.

## Automatic-fail signals

- A trust policy that accepts any branch, any repository, or no `sub` condition.
- A wildcard action or resource on the release role.
