# Secrets & rotation (BUILD_PLAN_V3 Phase 28)

Outside dev, no secret is a plaintext file at rest. Deployed-environment settings are held
**SOPS-encrypted (age)** in `secrets/.env.<env>.sops` — committed *encrypted* — and decrypted **on the
VM** to `.env.<env>` at deploy time (`scripts/deploy-remote.sh`), then read by Compose. The dev `.env`
stays plaintext and dev-only.

## The secret inventory

| Secret | Used by | Rotation note |
|---|---|---|
| `JWT_SECRET` | user-service (issuer) + api-gateway (validator) | ≥ 32 bytes; use the `kid` + dual-accept window (Phase 29) so live sessions survive |
| `POSTGRES_PASSWORD` | all relational services → managed PG | rotate in the managed PG, then re-encrypt + redeploy |
| `AULARA_PLATFORM_ADMIN_PASSWORD` | platform console login | rotate + re-encrypt + redeploy |
| `AULARA_BOOTSTRAP_ADMIN_PASSWORD` | first-run owner seed | one-time; change the account password in-app after first login |
| `RABBITMQ_PASSWORD` (if set) | broker auth | rotate the broker user + re-encrypt |
| Email provider API key (Phase 24) | notification-service | rotate at the provider + re-encrypt |
| SOPS age key | decrypts the above on the VM / in CI | keep an offline backup; rotation = re-encrypt to a new recipient |

## One-time setup

1. Generate an age key: `age-keygen -o age.key` (prints `# public key: age1...`).
2. Put the `age1...` public key into `.sops.yaml` (the `age:` recipient).
3. Install the private key on the VM and point SOPS at it:
   `sudo install -m600 age.key /etc/aulara/age.key` and set `SOPS_AGE_KEY_FILE=/etc/aulara/age.key` in
   the deploy user's environment.

## Encrypt an env-file

```bash
cp .env.deploy.example .env.staging      # fill in the real values (gitignored)
sops --encrypt --input-type dotenv --output-type dotenv .env.staging > secrets/.env.staging.sops
git add secrets/.env.staging.sops        # the ENCRYPTED file is safe to commit
rm .env.staging                          # never keep the plaintext
```

Repeat for `.env.prod` → `secrets/.env.prod.sops`.

## Rotate a secret

1. `sops secrets/.env.staging.sops` — edit in place (decrypts, you edit, re-encrypts on save).
2. Commit the updated `.sops` file.
3. Redeploy (push a tag, or run the **Deploy** workflow): `deploy-remote.sh` decrypts the new values on
   the VM and restarts the stack. For `JWT_SECRET`, follow the dual-accept window (Phase 29) so live
   sessions are not cut.

## Rotate the age key

Generate a new key, add its `age1...` recipient to `.sops.yaml` (keep the old one during the window),
`sops updatekeys secrets/*.sops`, deploy, then drop the old recipient and `updatekeys` again.
