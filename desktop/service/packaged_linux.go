package main

import (
	"os"
	"regexp"
	"strconv"
	"strings"
)

const (
	flatpakApplicationGroup = "[Application]"
	snapPrefix              = "snap."
)

var (
	flatpakScope = regexp.MustCompile(`(?m)app-flatpak-(.+)-\d+\.scope$`)
	snapUnit     = regexp.MustCompile(`(?m)/snap\.([a-z0-9_-]+)\.[^/]+\.(?:scope|service)$`)
	snapProgram  = regexp.MustCompile(`^(?:/var/lib/snapd)?/snap/([a-z0-9_-]+)/[^/]+/`)
)

func packagedApp(pid int, exe string) string {
	dir := "/proc/" + strconv.Itoa(pid)
	info, _ := os.ReadFile(dir + "/root/.flatpak-info")
	cgroup, _ := os.ReadFile(dir + "/cgroup")
	if app := flatpakAppOf(string(info), string(cgroup)); app != "" {
		return app
	}
	return snapAppOf(exe, string(cgroup), isConfined(dir))
}

func isConfined(dir string) bool {
	own, err := os.Readlink("/proc/self/ns/mnt")
	if err != nil {
		return false
	}
	other, err := os.Readlink(dir + "/ns/mnt")
	return err == nil && other != own
}

func snapAppOf(exe, cgroup string, confined bool) string {
	if match := snapUnit.FindStringSubmatch(strings.TrimSpace(cgroup)); match != nil && confined {
		return snapPrefix + match[1]
	}
	if match := snapProgram.FindStringSubmatch(exe); match != nil {
		return snapPrefix + match[1]
	}
	return ""
}

func flatpakAppOf(info, cgroup string) string {
	inApplication := false
	for _, line := range strings.Split(info, "\n") {
		line = strings.TrimSpace(line)
		if strings.HasPrefix(line, "[") {
			inApplication = line == flatpakApplicationGroup
			continue
		}
		if name, ok := strings.CutPrefix(line, "name="); ok && inApplication {
			return strings.TrimSpace(name)
		}
	}
	if match := flatpakScope.FindStringSubmatch(cgroup); match != nil {
		return match[1]
	}
	return ""
}
