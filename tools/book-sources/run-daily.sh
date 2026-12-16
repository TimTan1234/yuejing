#!/usr/bin/env bash
# Run from a packaged release, with private state outside the release tree.
set -euo pipefail
umask 077
cd "$(dirname "$0")"
state=${1:?expected absolute state directory}
[[ "$state" == /* ]] || exit 64
mkdir -p "$state"
exec 9>"$state/run.lock"
flock -n 9 || exit 75
stamp=$(date -u +%Y%m%dT%H%M%SZ)-$$
tmp="$state/$stamp.partial"
rc=0
timeout -k 30s 45m bash ./bin/source-monitor >"$tmp" 2>"$state/$stamp.stderr" || rc=$?
if (( rc > 1 )) || ! awk -F'|' '
    /^\|[男女]\|/ && NF == 9 { rows++; sites[$3]++; if ($6 != "通过") bad++ }
    END { for (s in sites) if (sites[s] != 2) exit 1
          if (rows != 14 || length(sites) != 7 || (bad > 0) != code) exit 1 }
' code="$rc" "$tmp"; then
    echo "运行异常，检查 $tmp 和同名 stderr" >&2
    exit 2
fi
mv "$tmp" "$state/$stamp.md"
ln -s "$stamp.md" "$state/$stamp.link"
mv -Tf "$state/$stamp.link" "$state/latest.md"
echo "$state/$stamp.md (monitor=$rc)"
if (( rc == 1 )); then exit 10; fi
