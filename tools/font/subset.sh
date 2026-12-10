#!/usr/bin/env bash
# Usage: tools/font/subset.sh <SourceHanSansSC-VF.ttf> [output]
# Input: https://github.com/adobe-fonts/source-han-sans/raw/release/Variable/TTF/SourceHanSansSC-VF.ttf (TTF variable, not CFF2 otf).
# Needs: pip install fonttools brotli
set -euo pipefail
here="$(cd "$(dirname "$0")" && pwd)"
in="${1:?input SourceHanSansSC-VF.ttf}"
out="${2:-$here/../../android/feature/reader/src/main/assets/fonts/SourceHanSansSC-VF.subset.ttf}"
tmp="$(mktemp)"
trap 'rm -f "$tmp"' EXIT
grep -v '^#' "$here/chars-8105.txt" | tr -d '\n' > "$tmp"
pyftsubset "$in" \
  --text-file="$tmp" \
  --unicodes='U+0020-007E,U+2000-206F,U+3000-303F,U+FF00-FFEF' \
  --layout-features='kern,locl,vert,vrt2' --notdef-outline --no-hinting \
  --output-file="$out"
python3 - "$out" <<'P'
import sys
from fontTools.ttLib import TTFont
f = TTFont(sys.argv[1])
print("fvar axes:", [(a.axisTag, a.minValue, a.defaultValue, a.maxValue) for a in f["fvar"].axes])
P
ls -l "$out"
