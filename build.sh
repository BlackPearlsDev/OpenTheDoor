#!/usr/bin/env sh
set -eu
cd "$(dirname "$0")"
exec sh ./mvnw --batch-mode --no-transfer-progress clean verify "$@"
