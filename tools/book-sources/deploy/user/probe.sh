#!/bin/sh
set -eu
umask 077
cd "$HOME/.local/share/yuejing-checker"
exec current/runtime/bin/java -Xmx320m -XX:ActiveProcessorCount=2 -Djava.io.tmpdir="$PWD/tmp" \
    -cp 'current/lib/*' com.yuejing.checker.MainKt data --probe "${1:?请提供完整书名}"
