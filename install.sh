#!/bin/sh
set -eu

repo="${ERKIN_REPO:-yulbax/ERKIN}"
bin_dir="${ERKIN_BIN_DIR:-$HOME/.local/bin}"
doc_dir="${XDG_DATA_HOME:-$HOME/.local/share}/doc/erkin"
flatpak_app="io.github.yulbax.erkin"
flatpakref="https://${repo%%/*}.github.io/${repo#*/}/erkin.flatpakref"
lib_dir="$HOME/.local/lib/erkin"

fail() {
  printf 'erkin install: %s\n' "$*" >&2
  exit 1
}

warn() {
  printf 'erkin install: %s\n' "$*" >&2
}

choose() {
  given="${1:-${ERKIN_INSTALL:-}}"
  case "$given" in
    terminal | tui) echo terminal; return ;;
    flatpak) echo flatpak; return ;;
    '') ;;
    *) fail "unknown choice '$given', use terminal or flatpak" ;;
  esac
  ( : < /dev/tty ) 2>/dev/null || fail "no terminal to ask on, pass the choice: sh -s -- terminal  or  sh -s -- flatpak"
  printf 'Install ERKIN as:\n  1) terminal version: erkin in %s\n  2) Flatpak: the desktop app\nChoose [1/2]: ' "$bin_dir" > /dev/tty
  read -r answer < /dev/tty
  case "$answer" in
    1) echo terminal ;;
    2) echo flatpak ;;
    *) fail "nothing chosen" ;;
  esac
}

network_manager_running() {
  if command -v nmcli >/dev/null 2>&1; then
    [ "$(nmcli -t -f RUNNING general 2>/dev/null)" = running ]
  elif command -v pgrep >/dev/null 2>&1; then
    pgrep -x NetworkManager >/dev/null
  else
    return 1
  fi
}

starts() {
  code=0
  "$@" --help >/dev/null 2>&1 || code=$?
  [ "$code" -eq 2 ]
}

install_program() {
  program="$1"
  if starts "$program/erkin"; then
    install -m 755 "$program/erkin" "$bin_dir/erkin"
    [ ! -e "$lib_dir/erkin.bin" ] || rm -rf "$lib_dir"
    return
  fi
  starts "$program/glibc/erkin" --library-path "$program/glibc" "$program/erkin" \
    || fail "this system cannot run the terminal version: $("$program/erkin" --help 2>&1 | head -n 1)"
  printf 'This system has no suitable glibc, so ERKIN uses its own from %s\n' "$lib_dir"
  mkdir -p "$lib_dir"
  for file in "$program/glibc/"*; do
    install -m 755 "$file" "$lib_dir/"
  done
  install -m 755 "$program/erkin" "$lib_dir/erkin.bin"
  printf '#!/bin/sh\nexec "%s/erkin" --library-path "%s" "%s/erkin.bin" "$@"\n' "$lib_dir" "$lib_dir" "$lib_dir" > "$work/launcher"
  install -m 755 "$work/launcher" "$bin_dir/erkin"
}

shell_config() {
  case "${SHELL##*/}" in
    bash) echo "$HOME/.bashrc" ;;
    zsh) echo "${ZDOTDIR:-$HOME}/.zshrc" ;;
    fish) echo "${XDG_CONFIG_HOME:-$HOME/.config}/fish/conf.d/erkin.fish" ;;
    *) echo "$HOME/.profile" ;;
  esac
}

add_to_path() {
  case ":$PATH:" in
    *":$bin_dir:"*) return ;;
  esac
  SHELL="${SHELL:-/bin/sh}"
  config="$(shell_config)"
  now="export PATH=\"$bin_dir:\$PATH\""
  line="case \":\$PATH:\" in *\":$bin_dir:\"*) ;; *) $now ;; esac"
  if [ "${SHELL##*/}" = fish ]; then
    now="set -gx PATH \"$bin_dir\" \$PATH"
    line="contains -- \"$bin_dir\" \$PATH; or $now"
  fi
  if ! grep -qxF "$line" "$config" 2>/dev/null; then
    if ! (mkdir -p "${config%/*}" && printf '\n%s\n' "$line" >> "$config") 2>/dev/null; then
      warn "cannot write $config; add $bin_dir to PATH yourself"
      return
    fi
    printf 'Added %s to PATH in %s\n' "$bin_dir" "$config"
  fi
  if [ "$asked" = yes ] && [ -t 1 ] && command -v "$SHELL" >/dev/null 2>&1; then
    open_shell=yes
  else
    printf 'Open a new terminal to run erkin by name, or run this in the current one:\n  %s\n' "$now"
  fi
}

start_shell() {
  [ "$open_shell" = yes ] || return 0
  rm -rf "$work"
  trap - EXIT INT TERM
  export PATH="$bin_dir:$PATH"
  printf 'Opening a new shell, type erkin to start.\n'
  exec "$SHELL" < /dev/tty
}

install_terminal() {
  [ "$(uname -m)" = x86_64 ] || fail "only x86_64 builds are published, this machine is $(uname -m)"
  for tool in curl tar install; do
    command -v "$tool" >/dev/null 2>&1 || fail "$tool is required"
  done

  version="${ERKIN_VERSION:-}"
  if [ -z "$version" ]; then
    releases="$(curl -fsSL "https://api.github.com/repos/$repo/releases?per_page=100")" \
      || fail "cannot reach github.com"
    version="$(printf '%s\n' "$releases" | tr ',{' '\n\n' | sed -n 's/^ *"tag_name": *"cli-v\([^"]*\)".*/\1/p' | head -n 1)"
  fi
  version="${version#cli-v}"
  version="${version#v}"
  case "$version" in
    '' | */* | *:*) fail "cannot tell the latest ERKIN version" ;;
  esac

  asset="ERKIN-$version-linux-x86_64-terminal.tar.gz"
  cache_dir="${XDG_CACHE_HOME:-$HOME/.cache}"
  mkdir -p "$cache_dir"
  work="$(mktemp -d "$cache_dir/erkin-install.XXXXXX")"
  trap 'rm -rf "$work"' EXIT
  trap 'exit 1' INT TERM

  printf 'Downloading ERKIN %s\n' "$version"
  curl -fL --progress-bar -o "$work/$asset" "https://github.com/$repo/releases/download/cli-v$version/$asset" \
    || fail "ERKIN $version has no terminal build to download"
  tar -xzf "$work/$asset" -C "$work"

  mkdir -p "$bin_dir" "$doc_dir"
  bin_dir="$(cd "$bin_dir" && pwd)"
  install_program "$work/erkin-$version"
  for license in "$work/erkin-$version/"*LICENSE*; do
    install -m 644 "$license" "$doc_dir/"
  done

  printf 'Installed %s\n' "$bin_dir/erkin"
  add_to_path
  [ -c /dev/net/tun ] || warn "the tun kernel module is not loaded, erkin needs it to connect; load it as root: modprobe tun"
  [ "$(id -u)" = 0 ] || network_manager_running || warn "NetworkManager is not running, so start erkin as root: sudo $bin_dir/erkin"
}

install_flatpak() {
  command -v flatpak >/dev/null 2>&1 || fail "flatpak is not installed; install it from your distribution first"
  network_manager_running || warn "NetworkManager is not running; the ERKIN Flatpak needs it to connect"
  if flatpak info "$flatpak_app" >/dev/null 2>&1; then
    flatpak update -y "$flatpak_app"
  else
    flatpak install --user -y "$flatpakref"
  fi
  printf 'The ERKIN Flatpak is installed and up to date; start it from the app menu or with: flatpak run %s\n' "$flatpak_app"
}

[ "$(uname -s)" = Linux ] || fail "this installer is for Linux"
asked=no
open_shell=no
[ -n "${1:-${ERKIN_INSTALL:-}}" ] || asked=yes
choice="$(choose "${1:-}")"
case "$choice" in
  terminal)
    install_terminal
    start_shell
    ;;
  flatpak) install_flatpak ;;
esac
