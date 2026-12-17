package main

import (
	"encoding/binary"
	"io"
	"net/netip"
	"os"
	"path/filepath"
	"strconv"
	"strings"
	"sync/atomic"
	"syscall"

	"github.com/metacubex/mihomo/component/process"
	C "github.com/metacubex/mihomo/constant"
)

const (
	deletedSuffix        = " (deleted)"
	scriptMark           = "#!"
	maxAncestry          = 64
	inetDiagMessageSize  = 72
	inetDiagUidOffset    = 64
	inetDiagInodeOffset  = 68
	inetDiagSourceOffset = 8
	inetDiagPortOffset   = 4
)

var (
	connectionOwners atomic.Pointer[owners]
	sessionRoots     = map[string]struct{}{
		"systemd": {}, "init": {}, "erkin-service": {}, "login": {},
		"Hyprland": {}, "sway": {}, "river": {}, "niri": {}, "labwc": {}, "wayfire": {}, "hyprland": {},
		"kwin_wayland": {}, "kwin_x11": {}, "plasmashell": {}, "krunner": {}, "ksmserver": {}, "startplasma-wayland": {}, "startplasma-x11": {},
		"gnome-shell": {}, "gnome-session-binary": {}, "xfce4-session": {}, "xfce4-panel": {}, "cinnamon": {}, "mate-session": {}, "mate-panel": {},
		"lxqt-session": {}, "lxqt-panel": {}, "sddm-helper": {}, "gdm-wayland-session": {}, "gdm-x-session": {}, "lightdm": {},
		"rofi": {}, "wofi": {}, "fuzzel": {}, "tofi": {}, "walker": {}, "anyrun": {}, "ulauncher": {}, "albert": {},
	}
)

type processNode struct {
	pid    int
	exe    string
	app    string
	script string
}

func init() {
	process.DefaultPackageNameResolver = inheritedOwnerOf
}

type owners struct {
	helpers map[string]struct{}
	ruled   map[string]struct{}
}

func newOwners(helpers []string, ruled []string) owners {
	return owners{helpers: setOf(helpers), ruled: setOf(ruled)}
}

func setOf(values []string) map[string]struct{} {
	set := make(map[string]struct{}, len(values))
	for _, value := range values {
		set[value] = struct{}{}
	}
	return set
}

func (o owners) isHelper(node processNode) bool {
	_, ok := o.helpers[strings.TrimSuffix(filepath.Base(node.exe), deletedSuffix)]
	return ok
}

func (o owners) ruledScript(node processNode) (string, bool) {
	if node.script == "" || len(o.ruled) == 0 {
		return "", false
	}
	script, err := filepath.EvalSymlinks(node.script)
	if err != nil {
		return "", false
	}
	if _, ok := o.ruled[script]; !ok || !isScript(script) {
		return "", false
	}
	return script, true
}

func isScript(path string) bool {
	file, err := os.Open(path)
	if err != nil {
		return false
	}
	defer file.Close()
	mark := make([]byte, len(scriptMark))
	_, err = io.ReadFull(file, mark)
	return err == nil && string(mark) == scriptMark
}

func scriptOf(args []string, cwd string) string {
	if len(args) < 2 {
		return ""
	}
	for _, arg := range args[1:] {
		if arg == "" || strings.HasPrefix(arg, "-") {
			continue
		}
		if !filepath.IsAbs(arg) {
			if cwd == "" {
				return ""
			}
			arg = filepath.Join(cwd, arg)
		}
		return filepath.Clean(arg)
	}
	return ""
}

func scriptRunBy(pid int, app string) string {
	if app != "" {
		return ""
	}
	dir := "/proc/" + strconv.Itoa(pid)
	cmdline, err := os.ReadFile(dir + "/cmdline")
	if err != nil {
		return ""
	}
	args := strings.Split(strings.TrimRight(string(cmdline), "\x00"), "\x00")
	if len(args) < 2 {
		return ""
	}
	cwd, _ := os.Readlink(dir + "/cwd")
	return scriptOf(args, cwd)
}

func (o owners) isRuled(node processNode) bool {
	if _, ok := o.ruled[strings.TrimSuffix(node.exe, deletedSuffix)]; ok {
		return true
	}
	_, ok := o.ruled[node.app]
	return ok && node.app != ""
}

func setConnectionOwners(helpers []string, ruled []string) {
	current := newOwners(helpers, ruled)
	connectionOwners.Store(&current)
}

func inheritedOwnerOf(metadata *C.Metadata) (string, error) {
	pid, uid, ok := connectionOwner(metadata.NetWork.String(), metadata.SrcIP, uint16(metadata.SrcPort))
	if !ok {
		return "", process.ErrNotFound
	}
	chain := ancestry(pid)
	if len(chain) == 0 || chain[0].exe == "" {
		return "", process.ErrNotFound
	}
	current := newOwners(nil, nil)
	if loaded := connectionOwners.Load(); loaded != nil {
		current = *loaded
	}
	owner := ownerOf(chain, current)
	metadata.ProcessPath = owner.exe
	metadata.Uid = uid
	return owner.id, nil
}

type processOwner struct {
	exe string
	id  string
}

func ownerOf(chain []processNode, known owners) processOwner {
	self := chain[0]
	if known.isHelper(self) {
		return processOwner{exe: self.exe, id: filepath.Base(self.exe)}
	}
	owner := self
	for index, node := range chain {
		if index > 0 && (node.exe == "" || isSessionRoot(node)) {
			break
		}
		if script, ok := known.ruledScript(node); ok {
			return processOwner{exe: script, id: filepath.Base(script)}
		}
		owner = node
		if known.isRuled(node) {
			break
		}
	}
	if owner.app != "" {
		return processOwner{exe: owner.exe, id: owner.app}
	}
	return processOwner{exe: owner.exe, id: filepath.Base(owner.exe)}
}

func isSessionRoot(node processNode) bool {
	if node.pid == 1 {
		return true
	}
	_, ok := sessionRoots[strings.TrimSuffix(filepath.Base(node.exe), deletedSuffix)]
	return ok
}

func ancestry(pid int) []processNode {
	var chain []processNode
	for pid > 0 && len(chain) < maxAncestry {
		exe, _ := os.Readlink("/proc/" + strconv.Itoa(pid) + "/exe")
		app := packagedApp(pid, exe)
		chain = append(chain, processNode{pid: pid, exe: exe, app: app, script: scriptRunBy(pid, app)})
		stat, err := os.ReadFile("/proc/" + strconv.Itoa(pid) + "/stat")
		if err != nil {
			break
		}
		parent, ok := parentPid(string(stat))
		if !ok || parent == pid {
			break
		}
		pid = parent
	}
	return chain
}

func parentPid(stat string) (int, bool) {
	end := strings.LastIndexByte(stat, ')')
	if end < 0 {
		return 0, false
	}
	fields := strings.Fields(stat[end+1:])
	if len(fields) < 2 {
		return 0, false
	}
	parent, err := strconv.Atoi(fields[1])
	return parent, err == nil
}

func connectionOwner(network string, source netip.Addr, port uint16) (int, uint32, bool) {
	inode, uid, ok := socketOf(network, source, port)
	if !ok {
		return 0, 0, false
	}
	pid, ok := pidHolding(inode, uid)
	return pid, uid, ok
}

func pidHolding(inode uint32, uid uint32) (int, bool) {
	entries, err := os.ReadDir("/proc")
	if err != nil {
		return 0, false
	}
	target := "socket:[" + strconv.FormatUint(uint64(inode), 10) + "]"
	for _, entry := range entries {
		pid, err := strconv.Atoi(entry.Name())
		if err != nil {
			continue
		}
		var info syscall.Stat_t
		if syscall.Stat("/proc/"+entry.Name(), &info) != nil || info.Uid != uid {
			continue
		}
		if holdsSocket(pid, target) {
			return pid, true
		}
	}
	return 0, false
}

func holdsSocket(pid int, target string) bool {
	dir := "/proc/" + strconv.Itoa(pid) + "/fd/"
	entries, err := os.ReadDir(dir)
	if err != nil {
		return false
	}
	for _, entry := range entries {
		if link, err := os.Readlink(dir + entry.Name()); err == nil && link == target {
			return true
		}
	}
	return false
}

func socketOf(network string, source netip.Addr, port uint16) (uint32, uint32, bool) {
	if inode, uid, ok := socketIn(network, source, port); ok {
		return inode, uid, true
	}
	if source.Is4() {
		return socketIn(network, netip.AddrFrom16(source.As16()), port)
	}
	return 0, 0, false
}

func socketIn(network string, source netip.Addr, port uint16) (uint32, uint32, bool) {
	protocol := uint8(syscall.IPPROTO_UDP)
	if strings.HasPrefix(network, "tcp") {
		protocol = syscall.IPPROTO_TCP
	}
	family := uint8(syscall.AF_INET6)
	if source.Is4() {
		family = syscall.AF_INET
	}
	messages, ok := sockDiagDump(family, protocol, port, source.AsSlice())
	if !ok {
		return 0, 0, false
	}
	native := nativeEndian()
	var wildcard []byte
	for _, message := range messages {
		data := message.Data
		if len(data) < inetDiagMessageSize || binary.BigEndian.Uint16(data[inetDiagPortOffset:]) != port {
			continue
		}
		var address netip.Addr
		if family == syscall.AF_INET {
			address = netip.AddrFrom4([4]byte(data[inetDiagSourceOffset : inetDiagSourceOffset+4]))
		} else {
			address = netip.AddrFrom16([16]byte(data[inetDiagSourceOffset : inetDiagSourceOffset+16])).Unmap()
		}
		if address == source.Unmap() {
			return native.Uint32(data[inetDiagInodeOffset:]), native.Uint32(data[inetDiagUidOffset:]), true
		}
		if address.IsUnspecified() && wildcard == nil {
			wildcard = data
		}
	}
	if wildcard != nil {
		return native.Uint32(wildcard[inetDiagInodeOffset:]), native.Uint32(wildcard[inetDiagUidOffset:]), true
	}
	return 0, 0, false
}
