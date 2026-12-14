#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO_ROOT="$(cd "$SCRIPT_DIR/.." && pwd)"
OUT_DIR="${REPO_ROOT}/cli/libs/linux-x64"
OUT="${OUT_DIR}/libopentui.a"
VERSION="$(sed -n 's/^erkin\.opentuiVersion=//p' "${REPO_ROOT}/gradle.properties" | head -n1)"
SHA256="$(sed -n 's/^erkin\.opentuiSha256=//p' "${REPO_ROOT}/gradle.properties" | head -n1)"
STAMP="${OUT_DIR}/opentui.version"
ZIG="${ZIG:-zig}"

say() { printf '\033[1;36m>>> %s\033[0m\n' "$*"; }

if [ "${FORCE_REBUILD:-0}" != "1" ] && [ -f "$OUT" ] && [ "$(cat "$STAMP" 2>/dev/null)" = "$VERSION" ]; then
  say "OpenTUI ${VERSION} already built — skipping (FORCE_REBUILD=1 to override)."
  exit 0
fi
command -v "$ZIG" >/dev/null || { echo "zig not found; set ZIG to the Zig compiler OpenTUI ${VERSION} names" >&2; exit 1; }
mkdir -p "$OUT_DIR"

WORK="$(mktemp -d)"
trap 'rm -rf "$WORK"' EXIT
say "Downloading OpenTUI ${VERSION}"
curl -fsSL -o "$WORK/opentui.tar.gz" "https://github.com/anomalyco/opentui/archive/refs/tags/v${VERSION}.tar.gz"
echo "${SHA256}  $WORK/opentui.tar.gz" | sha256sum -c -
tar -xzf "$WORK/opentui.tar.gz" -C "$WORK"
NATIVE="$WORK/opentui-${VERSION}/packages/native"

WANTED="$(sed -n 's/.*\.minimum_zig_version = "\(.*\)".*/\1/p' "$NATIVE/build.zig.zon")"
HAVE="$("$ZIG" version)"
[ "$HAVE" = "$WANTED" ] || { echo "OpenTUI ${VERSION} builds with Zig ${WANTED}, found ${HAVE}" >&2; exit 1; }

say "Building the OpenTUI native core with Zig ${HAVE}"
sh "$NATIVE/scripts/prepare-zig-deps.sh"
(cd "$NATIVE" && "$ZIG" build -Dvideo=false -Doptimize=ReleaseFast -Dlibrary-target=x86_64-linux-gnu.2.17 -j"${JOBS:-1}")

install -m644 "$NATIVE/lib/x86_64-linux/libopentui.a" "$OUT"
install -m644 "$NATIVE/include/opentui.h" "${OUT_DIR}/opentui.h"
install -m644 "$WORK/opentui-${VERSION}/LICENSE" "${OUT_DIR}/OpenTUI-LICENSE.txt"
echo "$VERSION" > "$STAMP"
ls -la "$OUT_DIR"
