#!/usr/bin/env bash
# Builds ciadpi for the desktop app from the byedpi commit pinned in gradle.properties
# (erkin.byeDpiCommit), checked against erkin.byeDpiSha256:
#   windows  desktop/libs/windows/ciadpi.exe with byedpi-windows-protect.patch applied: it
#            enables --protect-path on Windows, where ciadpi asks erkin-service for the
#            physical interface index and pins its outgoing sockets to it (IP_UNICAST_IF),
#            so desync packets bypass the TUN untouched.
#   linux    desktop/libs/linux/ciadpi, static against musl so it runs on any distribution,
#            inside the Flatpak and embedded in the terminal version.
#   macos-arm64, macos-amd64
#            desktop/libs/macos-<arch>/ciadpi with byedpi-macos-protect.patch applied: it
#            enables the Linux --protect-path, erkin-service binds the socket (IP_BOUND_IF).
#
# Knobs (env vars):
#   TARGETS         default "windows linux"
#   WINDOWS_CC      Windows C compiler (default x86_64-w64-mingw32-gcc)
#   LINUX_CC        static Linux C compiler (default zig cc -target x86_64-linux-musl)
#   MACOS_CC        macOS C compiler (default zig cc for the target)
#   FORCE_REBUILD=1 build even if the binary already exists
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO_ROOT="$(cd "$SCRIPT_DIR/.." && pwd)"

TARGETS="${TARGETS:-windows linux}"
BYEDPI_COMMIT="$(sed -n 's/^erkin\.byeDpiCommit=//p' "${REPO_ROOT}/gradle.properties" | head -n1)"
BYEDPI_SHA256="$(sed -n 's/^erkin\.byeDpiSha256=//p' "${REPO_ROOT}/gradle.properties" | head -n1)"
WINDOWS_CC="${WINDOWS_CC:-x86_64-w64-mingw32-gcc}"
LINUX_CC="${LINUX_CC:-zig cc -target x86_64-linux-musl}"

say() { printf '\033[1;36m>>> %s\033[0m\n' "$*"; }

WORK="$(mktemp -d)"
trap 'rm -rf "$WORK"' EXIT

source_tree() {
  local dir="$WORK/$1"
  mkdir -p "$dir"
  if [ ! -f "$WORK/byedpi.tar.gz" ]; then
    curl -fsSL -o "$WORK/byedpi.tar.gz" "https://github.com/hufrea/byedpi/archive/${BYEDPI_COMMIT}.tar.gz"
    if command -v sha256sum >/dev/null; then sha256=sha256sum; else sha256="shasum -a 256"; fi
    echo "${BYEDPI_SHA256}  $WORK/byedpi.tar.gz" | $sha256 -c - >/dev/null
  fi
  tar -xzf "$WORK/byedpi.tar.gz" -C "$dir" --strip-components=1
  echo "$dir"
}

for os in $TARGETS; do
  case "$os" in
    windows) out="${REPO_ROOT}/desktop/libs/windows/ciadpi.exe" ;;
    linux) out="${REPO_ROOT}/desktop/libs/linux/ciadpi" ;;
    macos-arm64 | macos-amd64) out="${REPO_ROOT}/desktop/libs/${os}/ciadpi" ;;
    *) echo "unknown target: $os" >&2; exit 1 ;;
  esac
  if [ "${FORCE_REBUILD:-0}" != "1" ] && [ -f "$out" ]; then
    say "$(basename "$out") already built — skipping (FORCE_REBUILD=1 to override)."
    continue
  fi
  say "Building ciadpi for ${os} from byedpi ${BYEDPI_COMMIT:0:8}"
  src="$(source_tree "$os")"
  case "$os" in
    windows)
      command -v "${WINDOWS_CC%% *}" >/dev/null || { echo "$WINDOWS_CC not found (install the mingw-w64 gcc cross compiler)" >&2; exit 1; }
      patch -s -d "$src" -p1 < "$SCRIPT_DIR/byedpi-windows-protect.patch"
      make -s -C "$src" windows CC="$WINDOWS_CC" WIN_LDFLAGS="-lws2_32 -lmswsock -s"
      built="$src/ciadpi.exe"
      ;;
    linux)
      command -v "${LINUX_CC%% *}" >/dev/null || { echo "${LINUX_CC%% *} not found (install zig, or set LINUX_CC to a static musl compiler)" >&2; exit 1; }
      make -s -C "$src" CC="$LINUX_CC" LDFLAGS="-static -s"
      built="$src/ciadpi"
      ;;
    macos-*)
      arch=aarch64; [ "$os" = macos-amd64 ] && arch=x86_64
      cc="${MACOS_CC:-zig cc -target ${arch}-macos.12.0}"
      command -v "${cc%% *}" >/dev/null || { echo "${cc%% *} not found (install zig, or set MACOS_CC)" >&2; exit 1; }
      patch -s -d "$src" -p1 < "$SCRIPT_DIR/byedpi-macos-protect.patch"
      make -s -C "$src" CC="$cc"
      built="$src/ciadpi"
      ;;
  esac
  mkdir -p "$(dirname "$out")"
  cp "$built" "$out"
  say "Built $out"
done
