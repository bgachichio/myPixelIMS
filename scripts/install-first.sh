#!/usr/bin/env bash
# First install from the Lenovo over USB (build sheet §7): downloads a signed release, checks its
# SHA-256 and signing certificate, then installs it with adb.
# Usage: scripts/install-first.sh v1.0.0
set -euo pipefail
REPO=bgachichio/myPixelIMS
BT=${BUILD_TOOLS:-$(ls -d "${ANDROID_HOME:-$HOME/Android/Sdk}"/build-tools/*/ | sort -V | tail -1)}
tag=${1:?usage: $0 vX.Y.Z}
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
cd "$work"
gh release download "$tag" -R "$REPO" -p "myPixelIMS-$tag.apk" -p "myPixelIMS-$tag.apk.sha256"
sha256sum -c "myPixelIMS-$tag.apk.sha256"
"$BT/apksigner" verify --print-certs "myPixelIMS-$tag.apk" | grep "SHA-256"
echo "Compare that SHA-256 with the fingerprint in the README before you go on."
read -r -p "Same fingerprint? [y/N] " yes
[ "$yes" = y ] || { echo "Stopped; nothing installed."; exit 1; }
adb devices | grep -q 'device$' || { echo "No phone on USB with debugging allowed."; exit 1; }
adb install -r "myPixelIMS-$tag.apk"
echo "Installed. Later updates install the same way; Android refuses one signed with a different key."
