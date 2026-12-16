#!/bin/sh
set -eu
umask 077
cd "$(dirname "$0")"
PATH="/usr/local/bin:/usr/bin:/bin:/usr/sbin:/sbin:$PATH"
export PATH
mkdir -p data
export CHECKER_UID="$(id -u)" CHECKER_GID="$(id -g)"
if [ "$CHECKER_UID" = 0 ]; then
    echo '请以有 Docker 权限的普通用户运行' >&2
    exit 1
fi
docker compose -p yuejing-source-checker -f compose.yaml run --rm --no-deps -T checker
