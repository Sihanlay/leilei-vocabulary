#!/bin/bash
set -euo pipefail
cd "$(dirname "$0")"
bundle="build/累累单词本.app"
mkdir -p "$bundle/Contents/"{MacOS,Resources}
iconset="build/AppIcon.iconset"
mkdir -p "$iconset"
for size in 16 32 128 256 512; do
    sips -z "$size" "$size" Resources/AppIcon.png --out "$iconset/icon_${size}x${size}.png" >/dev/null
    retina=$((size * 2))
    sips -z "$retina" "$retina" Resources/AppIcon.png --out "$iconset/icon_${size}x${size}@2x.png" >/dev/null
done
iconutil --convert icns --output "$bundle/Contents/Resources/AppIcon.icns" "$iconset"
cp Info.plist "$bundle/Contents/Info.plist"
MACOSX_DEPLOYMENT_TARGET=13.0 swiftc -O -module-cache-path "$PWD/build/ModuleCache" Sources/*.swift -o "$bundle/Contents/MacOS/LeileiVocabulary"
plutil -lint "$bundle/Contents/Info.plist"
codesign --force --sign - "$bundle"
