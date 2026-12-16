#!/bin/sh
# Run from an unpacked release. This never starts a publication service.
set -eu
umask 077
cd "$(dirname "$0")"
test "$(id -u)" != 0
./runtime/bin/java -version
dir=$HOME/.local/share/yuejing-checker
units=$HOME/.config/systemd/user
mkdir -p "$dir/releases" "$dir/data" "$dir/tmp" "$units"
release=$(mktemp -d "$dir/releases/build.XXXXXX")
cp -R runtime lib probe.sh "$release/"
cp yuejing-checker.service yuejing-checker.timer "$units/"
ln -s "$release" "$dir/current.new"
mv -Tf "$dir/current.new" "$dir/current"
systemctl --user daemon-reload
systemctl --user enable yuejing-checker.timer
systemctl --user restart yuejing-checker.timer
systemctl --user list-timers yuejing-checker.timer
