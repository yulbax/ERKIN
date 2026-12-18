#!/usr/bin/env bash
# Builds what the Kotlin/Native ERKIN CLI links in: the desktop service code (desktop/service)
# with the official mihomo core as a static C archive, and the official static ciadpi from
# the pinned byedpi release wrapped into an object file. Both use the Kotlin/Native Linux
# toolchain, so they need no newer glibc than the CLI itself.
#
# Knobs: FORCE_REBUILD=1 to rebuild an existing archive.
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO_ROOT="$(cd "$SCRIPT_DIR/.." && pwd)"
CLI_VERSION="$(sed -n 's/^erkin\.cliVersionName=//p' "${REPO_ROOT}/gradle.properties" | head -n1)"
OUT_DIR="${REPO_ROOT}/cli/libs/linux-x64"
OUT="${OUT_DIR}/liberkin-core.a"
BLOB="${OUT_DIR}/libciadpi-blob.a"
BYEDPI_VERSION="$(sed -n 's/^erkin\.byeDpiVersion=//p' "${REPO_ROOT}/gradle.properties" | head -n1)"
BYEDPI_SHA256="$(sed -n 's/^erkin\.byeDpiLinuxX64Sha256=//p' "${REPO_ROOT}/gradle.properties" | head -n1)"
TOOLCHAIN="$(ls -d "${HOME}"/.konan/dependencies/x86_64-unknown-linux-gnu-gcc-*-glibc-* 2>/dev/null | sort | tail -n1)"

say() { printf '\033[1;36m>>> %s\033[0m\n' "$*"; }

if [ "${FORCE_REBUILD:-0}" != "1" ] && [ -f "$OUT" ] && [ -f "$BLOB" ]; then
  say "$(basename "$OUT") and $(basename "$BLOB") already built — skipping (FORCE_REBUILD=1 to override)."
  exit 0
fi
[ -n "$TOOLCHAIN" ] || { echo "Kotlin/Native Linux toolchain not found in ~/.konan; build the :cli module once first" >&2; exit 1; }
mkdir -p "$OUT_DIR"

WORK="$(mktemp -d)"
trap 'rm -rf "$WORK"' EXIT
say "Embedding ciadpi from byedpi ${BYEDPI_VERSION}"
curl -fsSL -o "$WORK/byedpi.tar.gz" "https://github.com/hufrea/byedpi/releases/download/v0.${BYEDPI_VERSION}/byedpi-${BYEDPI_VERSION}-x86_64.tar.gz"
echo "${BYEDPI_SHA256}  $WORK/byedpi.tar.gz" | sha256sum -c -
tar -xzf "$WORK/byedpi.tar.gz" -C "$WORK" ciadpi-x86_64
mv "$WORK/ciadpi-x86_64" "$WORK/ciadpi"
(cd "$WORK" && "${TOOLCHAIN}/bin/x86_64-unknown-linux-gnu-ld" -r -b binary -z noexecstack -o ciadpi.o ciadpi)
rm -f "$BLOB"
"${TOOLCHAIN}/bin/x86_64-unknown-linux-gnu-ar" rcs "$BLOB" "$WORK/ciadpi.o"

source "${SCRIPT_DIR}/mihomo-patched.sh"
cd "${REPO_ROOT}/desktop/service"
go mod download github.com/metacubex/mihomo
MIHOMO_VERSION="$(go list -m -f '{{.Version}}' github.com/metacubex/mihomo)"
MIHOMO_DIR="$(go list -m -f '{{.Dir}}' github.com/metacubex/mihomo)"
PATCHED="$(mihomo_patched "$REPO_ROOT" "$MIHOMO_DIR")"
MODFILE="${REPO_ROOT}/build/mihomo-patched/cli.mod"
cp go.mod "$MODFILE"
cp go.sum "${MODFILE%.mod}.sum"
go mod edit -modfile="$MODFILE" -replace "github.com/metacubex/mihomo=${PATCHED}"

say "Building the ERKIN CLI core ${CLI_VERSION} for linux/amd64 with mihomo ${MIHOMO_VERSION}"
CGO_ENABLED=1 GOOS=linux GOARCH=amd64 CC="${TOOLCHAIN}/bin/x86_64-unknown-linux-gnu-gcc" \
  go build -buildmode=c-archive -trimpath -buildvcs=false -modfile="$MODFILE" \
  -tags "with_gvisor,no_tailscale,no_easytier,no_zerotier,no_fake_tcp,cmfa,cli" \
  -ldflags "-X github.com/metacubex/mihomo/constant.Version=${MIHOMO_VERSION} -X main.version=${CLI_VERSION} -s -w -buildid=" \
  -o "$OUT" .
install -m644 "${MIHOMO_DIR}/LICENSE" "${OUT_DIR}/mihomo-LICENSE.txt"
ls -la "$OUT_DIR"
