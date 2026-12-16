#!/bin/sh
# Build on a Linux system with the same CPU architecture as the server.
set -eu
cd "$(dirname "$0")"
units=$PWD
cd ../../../../android
./gradlew :source-checker:installDist --max-workers=2 "$@"
dest=$PWD/source-checker/build
package=$(mktemp -d)
trap 'rm -rf "$package"' EXIT
"${JAVA_HOME:?Use JDK 17}/bin/jlink" --add-modules java.se,jdk.crypto.ec,jdk.charsets,jdk.unsupported,jdk.zipfs \
    --no-man-pages --no-header-files --strip-debug --output "$package/runtime"
cp -R "$dest/install/source-checker/lib" "$package/"
cp "$units"/yuejing-checker.* "$units/install.sh" "$units/probe.sh" "$package/"
tar czf "$dest/checker-linux-$(uname -m).tar.gz" -C "$package" .
