#!/bin/bash
set -euo pipefail
cd "$(dirname "$0")"
target="${1:-}"
version="${RELEASE_VERSION:-0.1.0}"
build_number="${RELEASE_CODE:-1}"
[[ "$version" =~ ^[0-9]+\.[0-9]+\.[0-9]+$ && "$build_number" =~ ^[0-9]+$ ]] || exit 2
base="${CARGO_TARGET_DIR:-target}"
case "$target" in
    aarch64-apple-darwin|x86_64-apple-darwin)
        cargo build --release --locked --target "$target"
        base="$base/$target"
        bundle="dist/$target/Safe Plus Plus.app"
        ;;
    "")
        cargo build --release --locked
        bundle="dist/Safe Plus Plus.app"
        ;;
    *) echo "Unsupported macOS target" >&2; exit 2 ;;
esac
mkdir -p "$bundle/Contents/MacOS" "$bundle/Contents/Resources"
install -m 755 "$base"/release/safe-plus-plus "$bundle/Contents/MacOS/safe-plus-plus"
icons=$(mktemp -d)/Vault.iconset
mkdir -p "$icons"
for n in 16 32 128 256 512; do
    for scale in 1 2; do
        suffix=""
        if [ "$scale" = 2 ]; then suffix="@2x"; fi
        size=$((n * scale))
        sips -s format png -z "$size" "$size" ../app/src/main/res/mipmap-xxxhdpi/ic_launcher.webp \
            --out "$icons/icon_${n}x${n}${suffix}.png" >/dev/null
    done
done
python3 - "$icons" "$bundle/Contents/Resources/Vault.icns" <<'PYICON'
from pathlib import Path
import struct,sys
def chunk(tag, data):
    return struct.pack('>4sI',tag.encode(),len(data)+8)+data
codes = {16:('icp4','ic11'),32:('icp5','ic12'),128:('ic07','ic13'),
         256:('ic08','ic14'),512:('ic09','ic10')}
body = bytearray()
for n,tags in codes.items():
    for tag,suffix in zip(tags,('', '@2x')):
        body.extend(chunk(tag,(Path(sys.argv[1])/f'icon_{n}x{n}{suffix}.png').read_bytes()))
Path(sys.argv[2]).write_bytes(chunk('icns',body))
PYICON
rm -r "$icons"
rmdir "$(dirname "$icons")"
cat > "$bundle/Contents/Info.plist" <<PLIST
<?xml version="1.0" encoding="UTF-8"?>
<!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" "http://www.apple.com/DTDs/PropertyList-1.0.dtd">
<plist version="1.0"><dict>
<key>CFBundleName</key><string>Safe Plus Plus</string>
<key>CFBundleExecutable</key><string>safe-plus-plus</string>
<key>CFBundleIdentifier</key><string>ru.easty.safepp.desktop</string>
<key>CFBundleIconFile</key><string>Vault.icns</string>
<key>CFBundleVersion</key><string>$build_number</string>
<key>CFBundleShortVersionString</key><string>$version</string>
<key>CFBundlePackageType</key><string>APPL</string>
<key>NSHighResolutionCapable</key><true/>
</dict></plist>
PLIST
plutil -lint "$bundle/Contents/Info.plist"
codesign --force --sign - "$bundle"
codesign --verify --strict "$bundle"
echo "$bundle"
