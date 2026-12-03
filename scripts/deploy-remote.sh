#!/usr/bin/env bash
# Runs ON the deploy target VM (invoked by the Deploy / Rollback workflow over SSH). Pulls the tagged
# images, brings the stack up with the deploy overlay, then smoke-tests. Rollback is the same script
# with an older IMAGE_TAG — "rollback = redeploy the previous tag".
#
# Prereqs on the VM (see docs/DEPLOYMENT.md): docker + the compose plugin; the compose files + scripts
# present (the pipeline scp's them here); the env-file present (from the secret store, NOT from CI);
# GHCR_TOKEN set if the images are private.
set -euo pipefail

ENV_FILE="${ENV_FILE:-.env.staging}"
TAG="${IMAGE_TAG:?set IMAGE_TAG to the release tag to deploy}"

# Secret store: if the env-file is delivered SOPS-encrypted (secrets/<env-file>.sops, committed
# encrypted), decrypt it in place with the VM's key (SOPS_AGE_KEY_FILE). Otherwise ENV_FILE is expected
# to already exist on the VM. See docs/SECRETS.md.
SOPS_FILE="secrets/$(basename "${ENV_FILE}").sops"
if [ -f "${SOPS_FILE}" ]; then
  command -v sops >/dev/null || { echo "sops is required to decrypt ${SOPS_FILE}" >&2; exit 1; }
  echo "==> decrypting ${SOPS_FILE} -> ${ENV_FILE}"
  sops -d "${SOPS_FILE}" > "${ENV_FILE}"
  chmod 600 "${ENV_FILE}"
fi
[ -f "${ENV_FILE}" ] || { echo "missing ${ENV_FILE} (provide it, or a ${SOPS_FILE} to decrypt)" >&2; exit 1; }

if [ -n "${GHCR_TOKEN:-}" ]; then
  echo "${GHCR_TOKEN}" | docker login ghcr.io -u "${GHCR_USER:-x-access-token}" --password-stdin
fi

export IMAGE_TAG="${TAG}"
compose() { docker compose --env-file "${ENV_FILE}" -f docker-compose.yml -f docker-compose.deploy.yml "$@"; }

echo "==> pulling images @ ${TAG}"
compose pull
echo "==> starting stack"
compose up -d --remove-orphans
echo "==> smoke test"
BASE_URL="${BASE_URL:-http://localhost:${GATEWAY_PORT:-8080}}" bash scripts/smoke.sh
echo "==> deploy OK @ ${TAG}"
