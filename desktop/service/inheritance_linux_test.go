package main

import (
	"net"
	"net/netip"
	"os"
	"os/exec"
	"path/filepath"
	"syscall"
	"testing"
	"time"
)

func noHelpers() owners { return newOwners(nil, nil) }

func TestACommandInATerminalBelongsToTheTerminal(t *testing.T) {
	chain := []processNode{{40, "/usr/bin/curl", "", ""}, {30, "/usr/bin/fish", "", ""}, {20, "/usr/bin/ghostty", "", ""}, {10, "/usr/bin/Hyprland", "", ""}, {1, "/usr/lib/systemd/systemd", "", ""}}
	if owner := ownerOf(chain, noHelpers()); owner.exe != "/usr/bin/ghostty" || owner.id != "ghostty" {
		t.Fatalf("got %+v", owner)
	}
}

func TestAnInterpreterWithAnEntryOfItsOwnStillBelongsToItsTerminal(t *testing.T) {
	chain := []processNode{{50, "/usr/bin/python3.14", "", ""}, {40, "/usr/bin/zsh", "", ""}, {20, "/usr/bin/ghostty", "", ""}, {10, "/usr/bin/Hyprland", "", ""}}
	if owner := ownerOf(chain, noHelpers()); owner.exe != "/usr/bin/ghostty" {
		t.Fatalf("got %+v", owner)
	}
}

func TestAProgramStartedByTheDesktopOwnsItself(t *testing.T) {
	for _, root := range []processNode{{10, "/usr/bin/Hyprland", "", ""}, {1, "/usr/lib/systemd/systemd", "", ""}, {12, "/usr/bin/fuzzel", "", ""}} {
		chain := []processNode{{40, "/opt/zen/zen-bin", "", ""}, root, {1, "/usr/lib/systemd/systemd", "", ""}}
		if owner := ownerOf(chain, noHelpers()); owner.exe != "/opt/zen/zen-bin" || owner.id != "zen-bin" {
			t.Fatalf("under %s got %+v", root.exe, owner)
		}
	}
}

func TestAnUnreadableAncestorEndsTheWalk(t *testing.T) {
	chain := []processNode{{40, "/usr/bin/curl", "", ""}, {30, "", "", ""}, {20, "/usr/bin/ghostty", "", ""}}
	if owner := ownerOf(chain, noHelpers()); owner.exe != "/usr/bin/curl" {
		t.Fatalf("got %+v", owner)
	}
}

func TestErkinHelpersOwnThemselves(t *testing.T) {
	chain := []processNode{{60, "/app/lib/erkin/ciadpi", "io.github.yulbax.erkin", ""}, {55, "/app/lib/erkin/ERKIN", "io.github.yulbax.erkin", ""}, {50, "/usr/bin/bwrap", "io.github.yulbax.erkin", ""}, {1, "/usr/lib/systemd/systemd", "", ""}}
	if owner := ownerOf(chain, newOwners([]string{"ciadpi"}, nil)); owner.id != "ciadpi" || owner.exe != "/app/lib/erkin/ciadpi" {
		t.Fatalf("got %+v", owner)
	}
	replaced := append([]processNode{{61, "/app/lib/erkin/ciadpi (deleted)", "io.github.yulbax.erkin", ""}}, chain[1:]...)
	if owner := ownerOf(replaced, newOwners([]string{"ciadpi"}, nil)); owner.id != "ciadpi (deleted)" {
		t.Fatalf("a helper replaced on disk, got %+v", owner)
	}
}

func TestARuledProgramInATerminalOwnsItsConnections(t *testing.T) {
	chain := []processNode{{40, "/usr/bin/curl", "", ""}, {30, "/usr/bin/fish", "", ""}, {20, "/usr/bin/ghostty", "", ""}, {10, "/usr/bin/Hyprland", "", ""}}
	if owner := ownerOf(chain, newOwners(nil, []string{"/usr/bin/curl", "/usr/bin/ghostty"})); owner.exe != "/usr/bin/curl" || owner.id != "curl" {
		t.Fatalf("got %+v", owner)
	}
}

func TestTheNearestRuledAncestorOwnsItsChildren(t *testing.T) {
	chain := []processNode{{50, "/usr/bin/git-remote-https", "", ""}, {45, "/usr/bin/git", "", ""}, {40, "/usr/bin/python3.14", "", ""}, {30, "/usr/bin/fish", "", ""}, {20, "/usr/bin/ghostty", "", ""}, {10, "/usr/bin/Hyprland", "", ""}}
	if owner := ownerOf(chain, newOwners(nil, []string{"/usr/bin/git", "/usr/bin/python3.14"})); owner.exe != "/usr/bin/git" {
		t.Fatalf("got %+v", owner)
	}
}

func TestARuledFlatpakStartedFromATerminalOwnsItself(t *testing.T) {
	chain := []processNode{{62, "/app/lib/firefox/firefox", "org.mozilla.firefox", ""}, {61, "/usr/bin/bwrap", "org.mozilla.firefox", ""}, {30, "/usr/bin/fish", "", ""}, {20, "/usr/bin/ghostty", "", ""}, {10, "/usr/bin/Hyprland", "", ""}}
	if owner := ownerOf(chain, newOwners(nil, []string{"org.mozilla.firefox"})); owner.id != "org.mozilla.firefox" {
		t.Fatalf("got %+v", owner)
	}
}

func TestARuledProgramReplacedOnDiskStillOwnsItself(t *testing.T) {
	chain := []processNode{{40, "/usr/bin/curl (deleted)", "", ""}, {30, "/usr/bin/fish", "", ""}, {20, "/usr/bin/ghostty", "", ""}, {10, "/usr/bin/Hyprland", "", ""}}
	if owner := ownerOf(chain, newOwners(nil, []string{"/usr/bin/curl"})); owner.exe != "/usr/bin/curl (deleted)" {
		t.Fatalf("got %+v", owner)
	}
}

func TestARuleBeyondTheSessionRootIsIgnored(t *testing.T) {
	chain := []processNode{{40, "/usr/bin/curl", "", ""}, {20, "/usr/bin/ghostty", "", ""}, {10, "/usr/bin/Hyprland", "", ""}, {1, "/usr/lib/systemd/systemd", "", ""}}
	if owner := ownerOf(chain, newOwners(nil, []string{"/usr/lib/systemd/systemd"})); owner.exe != "/usr/bin/ghostty" {
		t.Fatalf("got %+v", owner)
	}
}

func ruledScriptIn(t *testing.T) (string, string) {
	dir := t.TempDir()
	script := filepath.Join(dir, "yt-dlp")
	if err := os.WriteFile(script, []byte("#!/usr/bin/env python3\n"), 0o755); err != nil {
		t.Fatal(err)
	}
	link := filepath.Join(dir, "ytdl")
	if err := os.Symlink(script, link); err != nil {
		t.Fatal(err)
	}
	return script, link
}

func TestARuledScriptOwnsItsInterpreter(t *testing.T) {
	script, link := ruledScriptIn(t)
	chain := []processNode{{50, "/usr/bin/python3.14", "", link}, {30, "/usr/bin/fish", "", ""}, {20, "/usr/bin/ghostty", "", ""}, {10, "/usr/bin/Hyprland", "", ""}}
	if owner := ownerOf(chain, newOwners(nil, []string{script, "/usr/bin/python3.14"})); owner.exe != script || owner.id != "yt-dlp" {
		t.Fatalf("got %+v", owner)
	}
}

func TestAScriptWithoutARuleFollowsTheUsualOwner(t *testing.T) {
	_, link := ruledScriptIn(t)
	chain := []processNode{{50, "/usr/bin/python3.14", "", link}, {30, "/usr/bin/fish", "", ""}, {20, "/usr/bin/ghostty", "", ""}, {10, "/usr/bin/Hyprland", "", ""}}
	if owner := ownerOf(chain, newOwners(nil, []string{"/usr/bin/python3.14"})); owner.exe != "/usr/bin/python3.14" {
		t.Fatalf("got %+v", owner)
	}
}

func TestARuledProgramPassedAsAnArgumentIsNotAScript(t *testing.T) {
	dir := t.TempDir()
	binary := filepath.Join(dir, "curl")
	if err := os.WriteFile(binary, []byte("\x7fELF"), 0o755); err != nil {
		t.Fatal(err)
	}
	chain := []processNode{{50, "/usr/bin/vim", "", binary}, {20, "/usr/bin/ghostty", "", ""}, {10, "/usr/bin/Hyprland", "", ""}}
	if owner := ownerOf(chain, newOwners(nil, []string{binary})); owner.exe != "/usr/bin/ghostty" {
		t.Fatalf("got %+v", owner)
	}
}

func TestTheScriptIsTheFirstArgumentAfterInterpreterFlags(t *testing.T) {
	cases := []struct {
		args []string
		cwd  string
		want string
	}{
		{[]string{"/bin/sh", "-e", "/usr/bin/tool", "--flag"}, "/home/u", "/usr/bin/tool"},
		{[]string{"python3", "./s.py", "x"}, "/home/u/work", "/home/u/work/s.py"},
		{[]string{"python3", "s.py"}, "", ""},
		{[]string{"/usr/bin/curl"}, "/home/u", ""},
		{[]string{"python3", "-c", ""}, "/home/u", ""},
	}
	for _, c := range cases {
		if got := scriptOf(c.args, c.cwd); got != c.want {
			t.Fatalf("%v in %q: got %q, want %q", c.args, c.cwd, got, c.want)
		}
	}
}

func TestARunningScriptIsReadFromItsCommandLine(t *testing.T) {
	dir := t.TempDir()
	script := filepath.Join(dir, "wait.sh")
	if err := os.WriteFile(script, []byte("#!/bin/sh\nread line\n"), 0o755); err != nil {
		t.Fatal(err)
	}
	command := exec.Command(script)
	stdin, err := command.StdinPipe()
	if err != nil {
		t.Fatal(err)
	}
	if err := command.Start(); err != nil {
		t.Skip(err)
	}
	defer func() { stdin.Close(); command.Wait() }()
	for range 100 {
		if got := scriptRunBy(command.Process.Pid, ""); got == script {
			return
		}
		time.Sleep(10 * time.Millisecond)
	}
	t.Fatalf("got %q, want %q", scriptRunBy(command.Process.Pid, ""), script)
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
	chain := []processNode{{40, "/app/bin/Telegram", "org.telegram.desktop", ""}, {30, "/usr/bin/bwrap", "org.telegram.desktop", ""}, {10, "/usr/bin/Hyprland", "", ""}}
	if owner := ownerOf(chain, noHelpers()); owner.id != "org.telegram.desktop" {
		t.Fatalf("owner %+v", owner)
	}
	fromTerminal := []processNode{{40, "/app/bin/Telegram", "org.telegram.desktop", ""}, {30, "/usr/bin/bwrap", "org.telegram.desktop", ""}, {25, "/usr/bin/flatpak", "", ""}, {20, "/usr/bin/ghostty", "", ""}, {10, "/usr/bin/Hyprland", "", ""}}
	if owner := ownerOf(fromTerminal, noHelpers()); owner.exe != "/usr/bin/ghostty" {
		t.Fatalf("a Flatpak app started from a terminal, owner %+v", owner)
	}
}

func TestASnapAppIsKnownByItsNameAcrossRevisions(t *testing.T) {
	scope := "0::/user.slice/user-1000.slice/user@1000.service/app.slice/snap.firefox.firefox-b6de3145-0c3d-40ff-a165-02b6269b8978.scope\n"
	cases := []struct {
		exe, cgroup string
		confined    bool
		want        string
	}{
		{"/snap/firefox/9036/usr/lib/firefox/firefox", scope, true, "snap.firefox"},
		{"/snap/firefox/9362/usr/lib/firefox/firefox", "", false, "snap.firefox"},
		{"/var/lib/snapd/snap/brave/512/opt/brave.com/brave/brave", "", false, "snap.brave"},
		{"/usr/bin/python3.14", scope, true, "snap.firefox"},
		{"/usr/bin/curl", scope, false, ""},
		{"/usr/bin/firefox", "0::/user.slice/user-1000.slice/session-3.scope\n", false, ""},
	}
	for _, c := range cases {
		if got := snapAppOf(c.exe, c.cgroup, c.confined); got != c.want {
			t.Fatalf("%s: %q, want %q", c.exe, got, c.want)
		}
	}
}

func TestTheHostProcessTableDescribesTheTestItself(t *testing.T) {
	own := os.Getpid()
	for _, process := range hostProcesses(nil) {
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
		{PID: 50, Parent: 10, Exe: "/usr/bin/bwrap", Name: "bwrap", Package: "org.telegram.desktop"},
		{PID: 51, Parent: 50, Exe: "/app/bin/Telegram", Name: "Telegram", Package: "org.telegram.desktop"},
		{PID: 60, Parent: 30, Exe: "/usr/bin/bwrap", Name: "bwrap", Package: "org.mozilla.firefox"},
	}
	withOwners(processes, noHelpers())
	want := map[int]string{1: "", 10: "", 20: "", 30: "/usr/bin/ghostty", 40: "/usr/bin/ghostty", 50: "", 51: "", 60: "/usr/bin/ghostty"}
	for _, process := range processes {
		if process.Owner != want[process.PID] {
			t.Fatalf("pid %d owner %q, want %q", process.PID, process.Owner, want[process.PID])
		}
	}
}

func TestTheHostProcessTableHonoursRuledPrograms(t *testing.T) {
	processes := []hostProcess{
		{PID: 10, Parent: 1, Exe: "/usr/bin/Hyprland", Name: "Hyprland"},
		{PID: 20, Parent: 10, Exe: "/usr/bin/ghostty", Name: "ghostty"},
		{PID: 30, Parent: 20, Exe: "/usr/bin/fish", Name: "fish"},
		{PID: 40, Parent: 30, Exe: "/usr/bin/git", Name: "git"},
		{PID: 50, Parent: 40, Exe: "/usr/bin/ssh", Name: "ssh"},
	}
	withOwners(processes, newOwners(nil, []string{"/usr/bin/git"}))
	want := map[int]string{10: "", 20: "", 30: "/usr/bin/ghostty", 40: "", 50: "/usr/bin/git"}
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
