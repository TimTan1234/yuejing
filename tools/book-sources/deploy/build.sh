#!/bin/sh
set -eu
cd "$(dirname "$0")"
deploy=$PWD
cd ../../../android
./gradlew :source-checker:installDist --max-workers=2 "$@"
docker build -t yuejing-source-checker:ab -f "$deploy/Dockerfile" source-checker/build/install/source-checker
