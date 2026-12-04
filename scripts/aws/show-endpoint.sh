#!/usr/bin/env bash
# Prints the ALB hostname of this session and the Namecheap CNAME to set — the ALB is re-created every
# session, so its DNS name changes and the CNAME <app_subdomain> -> <ALB DNS name> must be updated.
# Called at the end of deploy-eks.sh; can be re-run at any time.
#
#   ./scripts/aws/show-endpoint.sh            # waits up to 5 min for the ALB
#   APP_DOMAIN=app.aulara.study ./scripts/aws/show-endpoint.sh   # without Terraform outputs at hand
#
# Read-only: kubectl get ingress + a public DNS lookup of your domain. Nothing is changed at Namecheap.
set -euo pipefail
source "$(dirname "$0")/lib.sh"

TF_DIR="${TF_DIR:-terraform}"
APP_DOMAIN="${APP_DOMAIN:-$(terraform -chdir="$TF_DIR/foundation" output -raw app_domain 2>/dev/null || true)}"

alb=""
for _ in $(seq 1 60); do
  alb=$(k get ingress aulara -o jsonpath='{.status.loadBalancer.ingress[0].hostname}' 2>/dev/null || true)
  [ -n "$alb" ] && break
  sleep 5
done
[ -n "$alb" ] || die "the Ingress has no load balancer yet — check: kubectl -n $NS describe ingress aulara (ALB controller logs)"

host="${APP_DOMAIN%%.*}"            # app.aulara.study -> app
zone="${APP_DOMAIN#*.}"             # app.aulara.study -> aulara.study
current=""
if [ -z "$APP_DOMAIN" ]; then :
elif command -v nslookup >/dev/null 2>&1; then
  current=$(nslookup -type=CNAME "$APP_DOMAIN" 2>/dev/null | awk -F'= ' '/canonical name/{print $2}' | sed 's/\.$//' | head -1 || true)
else   # CloudShell has no nslookup/dig: the resolver's canonical name is the CNAME target (the ALB resolves to A records)
  current=$(py -c 'import socket,sys; n=socket.gethostbyname_ex(sys.argv[1])[0]; print("" if n == sys.argv[1] else n)' "$APP_DOMAIN" 2>/dev/null || true)
fi

cat <<EOF

================================================================================
 ALB DNS name (this session):  $alb
--------------------------------------------------------------------------------
 Namecheap > Domain List > $zone > Manage > Advanced DNS > CNAME Record
     Host:   $host
     Value:  $alb
     TTL:    1 min
 Then open:  https://$APP_DOMAIN        (http:// redirects to https://)
================================================================================
EOF
if [ -z "$APP_DOMAIN" ]; then
  log "app domain unknown (no Terraform output) — set APP_DOMAIN to check the DNS record"
elif [ "$current" = "$alb" ]; then
  log "DNS is already up to date: $APP_DOMAIN -> $alb"
else
  log "DNS currently resolves $APP_DOMAIN -> ${current:-<no CNAME>} : update the CNAME above"
fi
