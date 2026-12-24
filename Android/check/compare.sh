#!/bin/sh
# Mac 版と Android 版の自前デコーダーの値を、画素ごとに比べる。
# 使い方: check/compare.sh 作業フォルダ DNG...  (先に ./gradlew assembleDebug)
set -eu
here=$(cd "$(dirname "$0")" && pwd)
kit="$here/../../Sources/DecoderKit"
work=$1
shift
java="${JAVA_HOME:-/Applications/Android Studio.app/Contents/jbr/Contents/Home}/bin/java"
stdlib=$(find ~/.gradle/caches/modules-2 -name 'kotlin-stdlib-1.9.22.jar' | head -1)
mkdir -p "$work"
swiftc -O -swift-version 5 -o "$work/mac-decoder" "$here/mac/main.swift" "$kit"/Native/*.swift \
    "$kit"/BayerMosaic.swift "$kit"/Demosaic.swift "$kit"/HighlightReconstruction.swift "$kit"/ShadowDenoise.swift \
    "$kit"/SensorSaturationDetect.swift "$kit"/RawDecoder.swift "$kit"/DNGCompression.swift
status=0
for raw in "$@"; do
    for size in half full; do
        "$work/mac-decoder" "$raw" "$work/reference.bin" $size || continue
        "$java" -Xmx4g -cp "$here/../app/build/tmp/kotlin-classes/debug:$stdlib" \
            io.github.kamemamo.rawlab.DecoderCheck "$raw" "$work/reference.bin" $size || status=1
    done
done
rm -f "$work/reference.bin"
exit $status
