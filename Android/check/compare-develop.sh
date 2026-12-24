#!/bin/sh
# iPhone 版と Android 版の調整の結果を、8bit の色で比べる。
# 使い方: check/compare-develop.sh 作業フォルダ DNG...  (先に ./gradlew assembleDebug と check/compare.sh)
set -eu
here=$(cd "$(dirname "$0")" && pwd)
kit="$here/../../Sources/DecoderKit"
app="$here/../app"
work=$1
shift
java="${JAVA_HOME:-/Applications/Android Studio.app/Contents/jbr/Contents/Home}/bin/java"
stdlib=$(find ~/.gradle/caches/modules-2 -name 'kotlin-stdlib-1.9.22.jar' | head -1)
swiftc -O -swift-version 5 -suppress-warnings -o "$work/mac-develop" "$here/develop/main.swift" \
    "$kit"/DevelopPipeline.swift "$kit"/ShadowTone.swift "$kit"/ColorAdjust.swift "$kit"/LookStore.swift "$kit"/LookMatch.swift "$kit"/RawDecoder.swift
# いろいろな色を並べた画像(写真にない色も確かめる)
python3 -I -c "
import random, struct, sys
random.seed(1)
w = h = 512
v = []
for i in range(w * h):
    k = 2 ** random.uniform(-7, 1)
    v += [k * random.uniform(0, 1) ** 2 for _ in range(3)] if i % 2 else [k * random.uniform(0.8, 1) for _ in range(3)]
open(sys.argv[1], 'wb').write(struct.pack('<2i', w, h) + struct.pack('<%df' % len(v), *v))" "$work/colors.bin"
for raw in colors "$@"; do
    input="$work/colors.bin"
    if [ "$raw" != colors ]; then
        input="$work/input.bin"
        "$work/mac-decoder" "$raw" "$input" half
    fi
    echo "$(basename "$raw")"
    "$work/mac-develop" "$input" "$here/cases.txt" "$work/developed.bin"
    "$java" -Xmx4g -cp "$app/build/tmp/kotlin-classes/debug:$app/src/main/resources:$stdlib" \
        io.github.kamemamo.rawlab.DevelopCheck "$input" "$here/cases.txt" "$work/developed.bin"
done
rm -f "$work/developed.bin" "$work/input.bin"
