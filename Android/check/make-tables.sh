#!/bin/sh
# Core Image のフィルターを測って、Android 版の調整に使う表を作り直す
set -eu
here=$(cd "$(dirname "$0")" && pwd)
work=$(mktemp -d)
swiftc -O -swift-version 5 -o "$work/make-tables" "$here/tables/main.swift"
"$work/make-tables" "$here/../app/src/main/resources/io/github/kamemamo/rawlab/develop/adjust.bin"
rm -r "$work"
