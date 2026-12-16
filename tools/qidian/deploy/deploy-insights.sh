#!/usr/bin/env bash
# Upgrade an existing catalog checkout. Keep the same Compose project and data mounts.
set -euo pipefail
set +x
cd "$(dirname "$0")"
umask 077
mode=${1:-caddy}
case "$mode" in
    caddy|host|internal) ;;
    *) echo 'Usage: bash deploy-insights.sh [caddy|host|internal]' >&2; exit 2 ;;
esac
config=${CATALOG_ENV:-.env}
if [[ -z ${CATALOG_ENV:-} && -f /etc/yuejing/catalog.env ]]; then
    config=/etc/yuejing/catalog.env
fi
args=()
if [[ "$config" != .env && -f .env ]]; then args+=(--env-file .env); fi
args+=(--env-file "$config" -f docker-compose.yml --profile insights)
if [[ $mode == host ]]; then args+=(-f compose.host.yml); fi
if [[ $mode == caddy ]]; then args+=(--profile caddy); fi
compose() { docker compose "${args[@]}" "$@"; }
unset DAOSEARCH_KEY YUEJING_DISCOVERY_TOKEN
python3 - "$config" <<'PY'
import getpass, os, pathlib, re, secrets, sys, tempfile
path = pathlib.Path(sys.argv[1])
if path.is_symlink():
    sys.exit("Set CATALOG_ENV to the actual file path")
old = path.read_text() if path.exists() else ""
def current(name):
    values = re.findall(r"(?m)^\s*(?:export\s+)?" + name + r"\s*=([^\n]*)", old)
    return values[-1].strip().strip("\"'") if values else ""
key = getpass.getpass("New DaoSearch key (Enter keeps configured key): ") or current("DAOSEARCH_KEY")
if not re.fullmatch(r"[a-zA-Z0-9_.-]{16,}", key):
    sys.exit("Missing or unsupported key format")
token = current("YUEJING_DISCOVERY_TOKEN") or secrets.token_hex(32)
if not re.fullmatch(r"[!-~]{24,}", token) or token.startswith("ds_") or token == key:
    sys.exit("Invalid discovery token. Configure a separate access code.")
lines = [s for s in old.splitlines() if not re.match(r"^\s*(?:export\s+)?(DAOSEARCH_KEY|YUEJING_DISCOVERY_TOKEN)\s*=", s)]
lines.append("DAOSEARCH_KEY=" + key)
lines.append("YUEJING_DISCOVERY_TOKEN=" + token)
with tempfile.NamedTemporaryFile("w", dir=path.parent, delete=False) as f:
    f.write("\n".join(lines) + "\n")
os.replace(f.name, path)
print("Configuration saved in", path)
PY
compose config --quiet
if [[ $mode == caddy ]]; then
    compose config --format json | python3 -c '
import json,sys
domain=json.load(sys.stdin)["services"]["caddy"]["environment"]["QIDIAN_DOMAIN"]
if not domain or domain == "books.example.com":
    sys.exit("Set QIDIAN_DOMAIN to the Android catalog hostname first")
print("Caddy domain:", domain)'
fi
compose build discovery-api
compose up -d discovery-api
if [[ $mode == caddy ]]; then
    compose up -d --force-recreate caddy
fi
compose exec -T discovery-api python3 - <<'PY'
import httpx, os, time
url = "http://127.0.0.1:18083/discovery/v1/search"
for i in range(15):
    try:
        r = httpx.post(url, json={})
        break
    except httpx.ConnectError:
        time.sleep(1)
else:
    raise SystemExit("API unavailable")
if r.status_code != 401:
    raise SystemExit("Unexpected unauthenticated response")
r = httpx.post(url, headers={"Authorization":"Bearer "+os.environ["YUEJING_DISCOVERY_TOKEN"]},
               json={"mode":"q","query":"诡秘之主"}, timeout=15)
print("Search HTTP", r.status_code)
if r.status_code != 200:
    raise SystemExit(1)
print("Books:", len(r.json()["books"]))
PY
echo "Read YUEJING_DISCOVERY_TOKEN from $config for the app. Keep DAOSEARCH_KEY server-side."
