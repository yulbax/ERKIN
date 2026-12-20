<div align="center">

<img src="app/src/main/res/mipmap-xxxhdpi/ic_launcher_round.webp" width="192" alt="ERKIN icon" />

# ERKIN

**A per-app split VPN for Android, Windows and Linux.**

[Русский](README.ru.md)

</div>

ERKIN tunnels each app independently. Instead of an all-or-nothing VPN switch,
you decide — per app — whether traffic should go through a proxy, through a built-in
DPI-bypass engine, or straight out untouched. All of them can run at the same time.

## Download

Get the latest APKs, the Windows installer and the Linux builds from
[Releases](https://github.com/yulbax/ERKIN/releases/latest).

- **Android** — `ERKIN-<version>-android-arm64-v8a.apk` fits almost every phone; `universal`
  works everywhere. Android 10 or newer.
- **Windows** — `ERKIN-<version>-windows-x86_64.msi`, Windows 10/11. To update, install the newer
  MSI over the old one; your servers and settings are kept.
  `ERKIN-<version>-windows-x86_64-portable.zip` is the portable build: it runs from any folder
  without installation and shares its data with the installed ERKIN.
- **Linux** — the installer asks whether to install the Flatpak desktop app or the terminal
  version and checks that the system can run it; run it again to update:

  ```bash
  curl -fsSL https://raw.githubusercontent.com/yulbax/ERKIN/main/install.sh | sh
  ```

  Add `-s -- flatpak` or `-s -- terminal` after `sh` to skip the question.
  - **Flatpak** — also `ERKIN-<version>-linux-x86_64.flatpak`, or the ERKIN Flatpak repository:
    `flatpak install --user https://yulbax.github.io/ERKIN/erkin.flatpakref`. Needs NetworkManager.
  - **Terminal** — `ERKIN-<version>-linux-x86_64-terminal.tar.gz` from the
    [terminal releases](https://github.com/yulbax/ERKIN/releases), tagged `cli-v<version>` and
    versioned apart from the apps: one `erkin` binary for desktops
    and servers, installed into `~/.local/bin`, which the installer adds to `PATH` for bash, zsh
    and fish. `erkin` opens the interface, `erkin run` connects without it. Needs NetworkManager or root (`sudo erkin`).
    Without glibc 2.17 or newer, as on Alpine, the installer adds the one from the archive.

The Flatpak is updated by Flatpak from the ERKIN repository.

## Features

### Routing

- **Per-app routing.** Assign every app one of five modes:
  - **Bypass** — leaves the device around ERKIN, with its real IP; the app does not see
    the VPN. On a computer the app still passes ERKIN: it goes straight out ahead of every
    rule, but it sees the VPN.
  - **Direct** — goes through ERKIN straight out, so rules apply and it shows up in
    Connections.
  - **VPN** — tunnelled through your proxy server, the main one or a server or chain of its own.
  - **ByeDPI** — routed through a built-in engine that defeats DPI-based censorship
    locally, without any remote server.
  - **Block** — no network at all while ERKIN is connected.
- **Routing rules.** Send domains, keywords, IP ranges, GeoSite categories, countries, GeoIP
  networks and rule lists to Direct, ByeDPI, VPN or Block, for every app or for a single one,
  each VPN rule through the main server or a server or chain of its own. Rules apply from top
  to bottom.
- **Rule presets.** Ready sets for services, AI, games, ads, telemetry, Russian sites and
  utilities. Sets, ByeDPI site lists and strategies come from the
  [ERKIN rules](https://github.com/yulbax/ERKIN-rules) catalog, checked at every start and every
  six hours.
- **Traffic waits for the rules.** While rule lists and geo databases are still downloading on
  connect, only ERKIN's own downloads pass; everything else is held until the rules are in place.
- **Profiles.** A profile holds the app channels, rules, ByeDPI strategy, DNS and network
  settings, and the main server. Servers and subscriptions are shared by all profiles.
- **Chains.** Route through several servers in a row, optionally starting with ByeDPI, and
  measure the whole chain.
- **Connections.** See where every app goes while connected — traffic per channel, the
  addresses each app opened and the channel or rule that routed them — and turn an address
  into a rule for that app.
- **Desktop.** On Windows and Linux apps are matched by their program. On Windows programs
  without a channel of their own use the channel for new apps — the VPN on a new install.
- **Inherited channels on Linux.** A program without a channel of its own goes through the
  channel of the nearest program that started it and has one, or through the channel for new
  apps, so everything run from a terminal goes through the terminal's channel. A program with
  a channel of its own keeps it whoever starts it. All apps lists every program on `$PATH`
  next to the apps from the menu. Inheriting breaks when a program is started by a background
  service rather than by you, as in GNOME Terminal, whose windows all share one process.

### Servers

- **Protocols.** VLESS, VMess, Trojan, Shadowsocks (with obfs and v2ray-plugin,
  UDP over TCP), ShadowsocksR, Hysteria, Hysteria2 (with port hopping), TUIC, AnyTLS, Naive,
  mieru, SSH, SOCKS5, HTTP and HTTPS proxies, WireGuard, AmneziaWG and OpenVPN. Snell, sudoku,
  MASQUE, TrustTunnel, ShadowQUIC and GOST relay servers come in through Clash/mihomo
  subscriptions.
- **Transports.** TCP, WebSocket, gRPC, HTTP/2, HTTPUpgrade and XHTTP, with TLS /
  Reality and configurable uTLS fingerprints.
- **Import formats.** Share links, including ones with spaces in names or HTML-escaped
  parameters, pasted lists of links, base64 subscriptions, Clash/mihomo YAML, sing-box and
  Xray JSON configs, SIP008, WireGuard and AmneziaWG config files, Amnezia `vpn://` and
  `amneziawg://` links, and OpenVPN `.ovpn` files or `ovpn://` links. On Android `.ovpn`
  files and share links such as `vless://` or `hy2://`, for example from a QR code scanned by
  the phone camera, open straight in ERKIN, and an OpenVPN server that needs a login asks for it.
- **QR codes.** Share a server or subscription as a QR code, on Android as a picture with the
  link as its caption, or copy the link. Add one from a QR code photographed with the camera on
  Android, from an image file or from a picture in the clipboard.
- **Subscriptions and groups.** Servers added together form a group; a subscription keeps
  its group up to date and shows its traffic, expiry date, last update and the provider's
  announcement and links. Each group remembers its server, and servers can move between groups.
- **Subscription rules.** A Clash/mihomo subscription can bring its rules. They are off by
  default and, when on, apply after your own rules while the main server comes from that
  subscription.
- **Whole group.** Run every server of a group or subscription at once. Sites are spread
  across the servers that answer, each site always through the same one, and servers that
  stop answering are skipped.
- **Latency.** Test the servers on any page of the server picker and sort a group by ping;
  while connected, the servers bound to apps and rules are checked in the background.
- **Self-healing.** A health check watches the VPN and ByeDPI. When the server misses
  several checks in a row (three by default, one to five in Settings), ERKIN switches to
  another server of its group or subscription that answers; if none does, it reloads the
  core and refreshes the subscription.

### ByeDPI

- **Strategies.** Test strategies against the site lists you pick, find a working one from
  a ready list, and see per-network results. Tested strategies are kept in a history you
  can pin and reuse.

### Privacy

- **No leak to other apps.** On Android an app reaches your server only through the VPN
  tunnel, and only if you route it there. ERKIN exposes no password-free SOCKS or HTTP port
  into the core: its only local listener, used for health checks and latency tests, takes a
  random password generated on every connect, so another app cannot send traffic through
  your server or learn its exit IP. On Android Bypass apps never enter the tunnel at all.
- **No system proxy, control API or telemetry.** ERKIN does not change the system proxy
  settings, opens no control API and sends no telemetry.

### Everyday use

- **Quick Settings tile and notification.** On Android, turn ERKIN on or off from the
  notification shade without opening the app. Pause in the notification disconnects and
  leaves it with a Connect button; Stop turns ERKIN off and removes it.
- **Widget.** On Android, a home-screen widget connects and disconnects and shows the
  connection; widgets two cells high also show the state of VPN and ByeDPI.
- **Auto-connect.** Optionally connect when ERKIN starts and, on Android, after a reboot.
- **Backups.** Export servers, profiles and settings to a file and import them on another
  device.
- **Desktop window.** Closing the window while connected asks first, and minimizing hides
  ERKIN to the system tray.
- **Palettes.** System colors, Catppuccin, Tokyo Night, Nord, Gruvbox, Rosé Pine, Dracula and
  Neon sunset, each light and dark.
- **Log.** Levels, filter and search; crashes and unexpected exits are recorded.
- **Languages.** English, Russian, Ukrainian, Uzbek, Turkish, Persian and Chinese, switchable
  inside the app, with built-in help in every language.

## How it works

ERKIN combines two engines behind a single tunnel interface:

- **[mihomo](https://github.com/MetaCubeX/mihomo)** owns the tunnel and dispatches traffic
  per app — *VPN* apps to the upstream server, *ByeDPI* apps to the local bypass proxy,
  *Direct* apps straight out; on Android *Bypass* apps never enter the tunnel, and on a
  computer they go straight out ahead of every rule. ERKIN uses
  the official mihomo release behind a thin wrapper (`core/mihomo`). The same core runs
  everywhere: as a Go Mobile library inside the app on Android, and inside the `erkin-service`
  background service on the desktop, which starts with the app and stops shortly after it
  closes. On Windows it is a Windows service; the portable build runs it as a child process.
  On Linux the Flatpak starts it outside its sandbox as the user, and it gets the tunnel from
  NetworkManager. The
  desktop app talks to it over a local connection; if the app goes away, the tunnel is torn
  down. The terminal version links the core into its single binary.
- **[ByeDPI](https://github.com/hufrea/byedpi)** runs as a local proxy that
  desynchronizes packets to slip past Deep Packet Inspection.

## Building

ERKIN is fully open-source — no Google services, no proprietary dependencies.

The mihomo core is built from source by `scripts/build-mihomo.sh` (Android) and
`scripts/build-service.sh` (desktop service) rather than committed as a binary. It needs
Go 1.24 or newer.

### Android

Install the `gomobile` tools and point `ANDROID_NDK_HOME` at NDK 28:

```bash
go install golang.org/x/mobile/cmd/gomobile@v0.0.0-20250808145247-395d808d53cd
go install golang.org/x/mobile/cmd/gobind@v0.0.0-20250808145247-395d808d53cd
export PATH="$(go env GOPATH)/bin:$PATH"
export ANDROID_NDK_HOME="$ANDROID_HOME/ndk/28.0.13004108"
bash scripts/build-mihomo.sh
./gradlew assembleGithubRelease
```

Building requires Android SDK 37 and CMake 3.22.1. A physical device is recommended;
Android's VPN APIs are unreliable on emulators.

### Desktop

The desktop app is a GraalVM 25 native image; set `GRAALVM_HOME` or `-Perkin.graalvm` to a
GraalVM JDK. `-Perkin.desktopOnly` skips the Android modules, so no Android SDK is needed there.

### Windows

The tunnel runs in a small background service, `erkin-service.exe`, built from the same core
(no C toolchain needed), and `ciadpi.exe`, built from the ByeDPI source with mingw-w64:

```bash
TARGETS=windows bash scripts/build-service.sh   # → desktop/libs/windows/erkin-service.exe
TARGETS=windows bash scripts/build-ciadpi.sh    # → desktop/libs/windows/ciadpi.exe
```

The installer and the portable zip must be built on Windows with the Visual Studio C++ build
tools and the Windows SDK:

```bash
./gradlew -Perkin.desktopOnly :desktop:packageNativeMsi :desktop:packageNativePortableZip
```

### Linux

One script builds the service, a static ciadpi and the app and installs the Flatpak for the
current user. It needs Zig, `flatpak-builder` and the Flathub remote:

```bash
bash scripts/build-flatpak.sh
flatpak run io.github.yulbax.erkin
```

The terminal version is a Kotlin/Native binary with the core, ciadpi and
[OpenTUI](https://github.com/anomalyco/opentui) linked in. It needs Go and Zig 0.17.1; the first
command downloads the Kotlin/Native toolchain the scripts use:

```bash
./gradlew -Perkin.desktopOnly :shared:compileKotlinLinuxX64
bash scripts/build-cli-core.sh
bash scripts/build-opentui.sh
./gradlew -Perkin.desktopOnly :cli:linkErkinReleaseExecutableLinuxX64
```

The binary is `cli/build/bin/linuxX64/erkinReleaseExecutable/erkin.kexe`.

## Built with

- [mihomo](https://github.com/MetaCubeX/mihomo) — the VPN core
- [ByeDPI](https://github.com/hufrea/byedpi) — the DPI-bypass engine
- [OpenTUI](https://github.com/anomalyco/opentui) — the terminal interface
- Kotlin Multiplatform, Compose Multiplatform, Room, Koin, JNA, GraalVM Native Image,
  [ComposeNativeTray](https://github.com/kdroidfilter/ComposeNativeTray)

## License

ERKIN is licensed under the **GNU General Public License v3.0** — see [`LICENSE`](LICENSE).

ByeDPI retains its own license; see `app/src/main/cpp/byedpi/LICENSE`.
