#!/usr/bin/env bash
# Builds the desktop erkin-service (desktop/service) for Windows, Linux and macOS. The service
# embeds the official mihomo core (version pinned in core/mihomo/go.mod) and runs it
# with the privileges a TUN needs, driven by the ERKIN app over a local socket.
#
# macos-arm64 and macos-amd64 build only on a Mac: launchd hands the socket over through cgo.
#
# Knobs: TARGETS (default "windows linux"), FORCE_REBUILD=1 to rebuild existing binaries.
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO_ROOT="$(cd "$SCRIPT_DIR/.." && pwd)"
APP_VERSION="$(sed -n 's/^erkin\.versionName=//p' "${REPO_ROOT}/gradle.properties" | head -n1)"
TARGETS="${TARGETS:-windows linux}"

say() { printf '\033[1;36m>>> %s\033[0m\n' "$*"; }

source "${SCRIPT_DIR}/mihomo-patched.sh"
cd "${REPO_ROOT}/desktop/service"
go mod download github.com/metacubex/mihomo
MIHOMO_VERSION="$(go list -m -f '{{.Version}}' github.com/metacubex/mihomo)"
MIHOMO_DIR="$(go list -m -f '{{.Dir}}' github.com/metacubex/mihomo)"
PATCHED="$(mihomo_patched "$REPO_ROOT" "$MIHOMO_DIR")"
MODFILE="${REPO_ROOT}/build/mihomo-patched/service.mod"
cp go.mod "$MODFILE"
cp go.sum "${MODFILE%.mod}.sum"
go mod edit -modfile="$MODFILE" -replace "github.com/metacubex/mihomo=${PATCHED}"
for os in $TARGETS; do
  suffix=""
  goos="$os"; goarch=amd64; cgo=0
  case "$os" in macos-*) goos=darwin; goarch="${os#macos-}"; cgo=1 ;; esac
  [ "$os" = "windows" ] && suffix=".exe"
  out="${REPO_ROOT}/desktop/libs/${os}/erkin-service${suffix}"
  if [ "${FORCE_REBUILD:-0}" != "1" ] && [ -f "$out" ]; then
    say "$(basename "$out") for $os already built — skipping (FORCE_REBUILD=1 to override)."
    continue
  fi
  say "Building erkin-service ${APP_VERSION} for ${goos}/${goarch} with mihomo ${MIHOMO_VERSION}"
  mkdir -p "$(dirname "$out")"
  tags="with_gvisor,no_tailscale,no_easytier,no_zerotier,no_fake_tcp"
  [ "$os" = "linux" ] && tags="$tags,cmfa"
  CGO_ENABLED="$cgo" GOOS="$goos" GOARCH="$goarch" go build -trimpath -buildvcs=false -modfile="$MODFILE" -tags "$tags" \
    -ldflags "-X github.com/metacubex/mihomo/constant.Version=${MIHOMO_VERSION} -X main.version=${APP_VERSION} -s -w -buildid=" \
    -o "$out" .
  install -m644 "${MIHOMO_DIR}/LICENSE" "$(dirname "$out")/mihomo-LICENSE.txt"
  ls -la "$out"
done
