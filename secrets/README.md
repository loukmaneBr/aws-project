# secrets/

SOPS-encrypted (age) deployed-environment files live here: `.env.staging.sops`, `.env.prod.sops`. They
are committed **encrypted** and decrypted on the VM at deploy time by `scripts/deploy-remote.sh`. Never
commit a decrypted `.env.*` (the `.gitignore` here blocks it). Full runbook: [../docs/SECRETS.md](../docs/SECRETS.md).
