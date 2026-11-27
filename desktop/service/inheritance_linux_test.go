package main

import (
	"net"
	"net/netip"
	"os"
	"path/filepath"
	"syscall"
	"testing"
)

func noHelpers() map[string]struct{} { return map[string]struct{}{} }

func TestACommandInATerminalBelongsToTheTerminal(t *testing.T) {
	chain := []processNode{{40, "/usr/bin/curl", ""}, {30, "/usr/bin/fish", ""}, {20, "/usr/bin/ghostty", ""}, {10, "/usr/bin/Hyprland", ""}, {1, "/usr/lib/systemd/systemd", ""}}
	if owner := ownerOf(chain, noHelpers()); owner.exe != "/usr/bin/ghostty" || owner.id != "ghostty" {
		t.Fatalf("got %+v", owner)
	}
}

func TestAnInterpreterWithAnEntryOfItsOwnStillBelongsToItsTerminal(t *testing.T) {
	chain := []processNode{{50, "/usr/bin/python3.14", ""}, {40, "/usr/bin/zsh", ""}, {20, "/usr/bin/ghostty", ""}, {10, "/usr/bin/Hyprland", ""}}
	if owner := ownerOf(chain, noHelpers()); owner.exe != "/usr/bin/ghostty" {
		t.Fatalf("got %+v", owner)
	}
}

func TestAProgramStartedByTheDesktopOwnsItself(t *testing.T) {
	for _, root := range []processNode{{10, "/usr/bin/Hyprland", ""}, {1, "/usr/lib/systemd/systemd", ""}, {12, "/usr/bin/fuzzel", ""}} {
		chain := []processNode{{40, "/opt/zen/zen-bin", ""}, root, {1, "/usr/lib/systemd/systemd", ""}}
		if owner := ownerOf(chain, noHelpers()); owner.exe != "/opt/zen/zen-bin" || owner.id != "zen-bin" {
			t.Fatalf("under %s got %+v", root.exe, owner)
		}
	}
}

func TestAnUnreadableAncestorEndsTheWalk(t *testing.T) {
	chain := []processNode{{40, "/usr/bin/curl", ""}, {30, "", ""}, {20, "/usr/bin/ghostty", ""}}
	if owner := ownerOf(chain, noHelpers()); owner.exe != "/usr/bin/curl" {
		t.Fatalf("got %+v", owner)
	}
}

func TestErkinHelpersOwnThemselves(t *testing.T) {
	chain := []processNode{{60, "/app/lib/erkin/ciadpi", "io.github.yulbax.erkin"}, {55, "/app/lib/erkin/ERKIN", "io.github.yulbax.erkin"}, {50, "/usr/bin/bwrap", "io.github.yulbax.erkin"}, {1, "/usr/lib/systemd/systemd", ""}}
	if owner := ownerOf(chain, map[string]struct{}{"ciadpi": {}}); owner.id != "ciadpi" || owner.exe != "/app/lib/erkin/ciadpi" {
		t.Fatalf("got %+v", owner)
	}
	replaced := append([]processNode{{61, "/app/lib/erkin/ciadpi (deleted)", "io.github.yulbax.erkin"}}, chain[1:]...)
	if owner := ownerOf(replaced, map[string]struct{}{"ciadpi": {}}); owner.id != "ciadpi (deleted)" {
		t.Fatalf("a helper replaced on disk, got %+v", owner)
	}
}

func TestTheParentIsReadPastAProcessNameWithBrackets(t *testing.T) {
	parent, ok := parentPid("4242 (weird ) name) S 17 4242 4242 0 -1")
	if !ok || parent != 17 {
		t.Fatalf("got %d %v", parent, ok)
	}
}

func TestTheOwnerOfALiveSocketIsFound(t *testing.T) {
	listener, err := net.Listen("tcp4", "127.0.0.1:0")
	if err != nil {
		t.Skip(err)
	}
	defer listener.Close()
	port := uint16(listener.Addr().(*net.TCPAddr).Port)
	pid, uid, ok := connectionOwner("tcp", netip.MustParseAddr("127.0.0.1"), port)
	if !ok {
		t.Skip("sock_diag is unavailable")
	}
	if pid != os.Getpid() || uid != uint32(os.Getuid()) {
		t.Fatalf("owner %d/%d, want %d/%d", pid, uid, os.Getpid(), os.Getuid())
	}
}

func TestAUDPSocketBoundToEveryAddressIsFound(t *testing.T) {
	conn, err := net.ListenUDP("udp4", &net.UDPAddr{IP: net.IPv4zero})
	if err != nil {
		t.Skip(err)
	}
	defer conn.Close()
	port := uint16(conn.LocalAddr().(*net.UDPAddr).Port)
	if !sockDiagWorks() {
		t.Skip("sock_diag is unavailable")
	}
	pid, _, ok := connectionOwner("udp", netip.MustParseAddr("198.18.0.1"), port)
	if !ok || pid != os.Getpid() {
		t.Fatalf("owner %d, want %d", pid, os.Getpid())
	}
}

func TestADualStackSocketTalkingToIPv4IsFound(t *testing.T) {
	listener, err := net.Listen("tcp4", "127.0.0.1:0")
	if err != nil {
		t.Skip(err)
	}
	defer listener.Close()
	fd, err := syscall.Socket(syscall.AF_INET6, syscall.SOCK_STREAM, 0)
	if err != nil {
		t.Skip(err)
	}
	defer syscall.Close(fd)
	_ = syscall.SetsockoptInt(fd, syscall.IPPROTO_IPV6, syscall.IPV6_V6ONLY, 0)
	mapped := netip.AddrFrom16(netip.MustParseAddr("127.0.0.1").As16()).As16()
	if err = syscall.Connect(fd, &syscall.SockaddrInet6{Port: listener.Addr().(*net.TCPAddr).Port, Addr: mapped}); err != nil {
		t.Skip(err)
	}
	local, _ := syscall.Getsockname(fd)
	port := uint16(local.(*syscall.SockaddrInet6).Port)
	pid, _, ok := connectionOwner("tcp", netip.MustParseAddr("127.0.0.1"), port)
	if !ok || pid != os.Getpid() {
		t.Fatalf("a dual-stack socket was not found (%d, %v)", pid, ok)
	}
}

func TestAFlatpakAppIsKnownByItsIdInsideAndAroundItsSandbox(t *testing.T) {
	scope := "0::/user.slice/user-1000.slice/user@1000.service/app.slice/app-flatpak-org.telegram.desktop-1443230209.scope\n"
	info := "[Application]\nname=org.telegram.desktop\nruntime=runtime/org.kde.Platform/x86_64/6.9\n\n[Instance]\nname=other\n"
	if got := flatpakAppOf(info, ""); got != "org.telegram.desktop" {
		t.Fatalf("info: %q", got)
	}
	if got := flatpakAppOf("", scope); got != "org.telegram.desktop" {
		t.Fatalf("scope: %q", got)
	}
	if got := flatpakAppOf("", "0::/user.slice/user-1000.slice/session-3.scope\n"); got != "" {
		t.Fatalf("host: %q", got)
	}
	chain := []processNode{{40, "/app/bin/Telegram", "org.telegram.desktop"}, {30, "/usr/bin/bwrap", "org.telegram.desktop"}, {10, "/usr/bin/Hyprland", ""}}
	if owner := ownerOf(chain, noHelpers()); owner.id != "org.telegram.desktop" {
		t.Fatalf("owner %+v", owner)
	}
	fromTerminal := []processNode{{40, "/app/bin/Telegram", "org.telegram.desktop"}, {30, "/usr/bin/bwrap", "org.telegram.desktop"}, {25, "/usr/bin/flatpak", ""}, {20, "/usr/bin/ghostty", ""}, {10, "/usr/bin/Hyprland", ""}}
	if owner := ownerOf(fromTerminal, noHelpers()); owner.exe != "/usr/bin/ghostty" {
		t.Fatalf("a Flatpak app started from a terminal, owner %+v", owner)
	}
}

func TestTheHostProcessTableDescribesTheTestItself(t *testing.T) {
	own := os.Getpid()
	for _, process := range hostProcesses() {
		if process.PID != own {
			continue
		}
		if process.Parent != os.Getppid() || process.Exe == "" || process.Name != filepath.Base(process.Exe) || process.Unit == "" {
			t.Fatalf("unexpected %+v", process)
		}
		return
	}
	t.Fatal("own process missing")
}

func TestTheUnitIsTheLastCgroupComponent(t *testing.T) {
	if got := cgroupUnit("0::/user.slice/user-1000.slice/user@1000.service/app.slice/app-flatpak-org.telegram.desktop-1.scope\n"); got != "app-flatpak-org.telegram.desktop-1.scope" {
		t.Fatalf("%q", got)
	}
}

func TestTheHostProcessTableNamesTheOwnerOfEachProcess(t *testing.T) {
	processes := []hostProcess{
		{PID: 1, Parent: 0, Exe: "/usr/lib/systemd/systemd", Name: "systemd"},
		{PID: 10, Parent: 1, Exe: "/usr/bin/Hyprland", Name: "Hyprland"},
		{PID: 20, Parent: 10, Exe: "/usr/bin/ghostty", Name: "ghostty"},
		{PID: 30, Parent: 20, Exe: "/usr/bin/fish", Name: "fish"},
		{PID: 40, Parent: 30, Exe: "/usr/bin/python3.14", Name: "python3.14"},
		{PID: 50, Parent: 10, Exe: "/usr/bin/bwrap", Name: "bwrap", Flatpak: "org.telegram.desktop"},
		{PID: 51, Parent: 50, Exe: "/app/bin/Telegram", Name: "Telegram", Flatpak: "org.telegram.desktop"},
		{PID: 60, Parent: 30, Exe: "/usr/bin/bwrap", Name: "bwrap", Flatpak: "org.mozilla.firefox"},
	}
	withOwners(processes)
	want := map[int]string{1: "", 10: "", 20: "", 30: "/usr/bin/ghostty", 40: "/usr/bin/ghostty", 50: "", 51: "", 60: "/usr/bin/ghostty"}
	for _, process := range processes {
		if process.Owner != want[process.PID] {
			t.Fatalf("pid %d owner %q, want %q", process.PID, process.Owner, want[process.PID])
		}
	}
}

func sockDiagWorks() bool {
	listener, err := net.Listen("tcp4", "127.0.0.1:0")
	if err != nil {
		return false
	}
	defer listener.Close()
	_, _, ok := connectionOwner("tcp", netip.MustParseAddr("127.0.0.1"), uint16(listener.Addr().(*net.TCPAddr).Port))
	return ok
}
