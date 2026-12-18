#!/usr/bin/env bash
set -euo pipefail

REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
VERSION="$(sed -n 's/^erkin\.cliVersionName=//p' "$REPO_ROOT/gradle.properties" | head -n1)"
BIN="$REPO_ROOT/cli/build/bin/linuxX64/erkinReleaseExecutable/erkin.kexe"
OUT="$REPO_ROOT/cli/build/dist"
WORK="$(mktemp -d)"
trap 'rm -rf "$WORK"' EXIT
STAGE="$WORK/erkin-$VERSION"
GLIBC="$STAGE/glibc"
mkdir -p "$GLIBC"

install -m755 "$BIN" "$STAGE/erkin"
install -m644 "$REPO_ROOT/LICENSE" "$REPO_ROOT"/cli/libs/linux-x64/{mihomo,OpenTUI}-LICENSE.txt "$STAGE/"

ldd "$BIN" | sed -n 's/^.* => \(\/[^ ]*\) .*$/\1/p' | grep -v '/ld-linux' | while read -r library; do
  install -m755 "$(readlink -f "$library")" "$GLIBC/$(basename "$library")"
done
install -m755 "$(readlink -f /lib64/ld-linux-x86-64.so.2)" "$GLIBC/erkin"
for package in libc6 libgcc-s1 zlib1g; do
  notice="/usr/share/doc/$package/copyright"
  if [ -f "$notice" ]; then
    install -m644 "$notice" "$GLIBC/LICENSE-$package.txt"
  elif [ -n "${CI:-}" ]; then
    echo "no license notice for $package" >&2
    exit 1
  fi
done

starts() {
  local code=0
  "$@" --help > "$WORK/usage.txt" 2>&1 || code=$?
  [ "$code" -eq 2 ] && grep -q '^usage: erkin' "$WORK/usage.txt" \
    || { echo "did not start: $* (exit $code)" >&2; cat "$WORK/usage.txt" >&2; exit 1; }
}
starts "$STAGE/erkin"
[ "$("$STAGE/erkin" --version)" = "erkin $VERSION" ] || { echo "erkin --version does not print $VERSION" >&2; exit 1; }
starts "$GLIBC/erkin" --library-path "$GLIBC" "$STAGE/erkin"

rm -rf "$OUT"
mkdir -p "$OUT"
tar -C "$WORK" -czf "$OUT/ERKIN-$VERSION-linux-x86_64-terminal.tar.gz" "erkin-$VERSION"
tar -tzvf "$OUT/ERKIN-$VERSION-linux-x86_64-terminal.tar.gz"
