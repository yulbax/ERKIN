package main

import (
	"os"
	"path/filepath"
	"strconv"
	"strings"
)

func hostProcesses(ruled []string) []hostProcess {
	entries, err := os.ReadDir("/proc")
	if err != nil {
		return nil
	}
	processes := make([]hostProcess, 0, len(entries))
	for _, entry := range entries {
		pid, err := strconv.Atoi(entry.Name())
		if err != nil {
			continue
		}
		if process, ok := hostProcessOf(pid); ok {
			processes = append(processes, process)
		}
	}
	withOwners(processes, newOwners(nil, ruled))
	return processes
}

func withOwners(processes []hostProcess, known owners) {
	byPid := make(map[int]hostProcess, len(processes))
	for _, process := range processes {
		byPid[process.PID] = process
	}
	for index, process := range processes {
		if process.Exe == "" {
			continue
		}
		var chain []processNode
		for pid := process.PID; len(chain) < maxAncestry; {
			node, ok := byPid[pid]
			if !ok {
				break
			}
			chain = append(chain, processNode{pid: node.PID, exe: node.Exe, app: node.Flatpak, script: node.Script})
			if node.Parent == pid {
				break
			}
			pid = node.Parent
		}
		owner := ownerOf(chain, known)
		if owner.exe != process.Exe && (process.Flatpak == "" || owner.id != process.Flatpak) {
			if owner.id != filepath.Base(owner.exe) {
				processes[index].Owner = owner.id
			} else {
				processes[index].Owner = owner.exe
			}
		}
	}
}

func hostProcessOf(pid int) (hostProcess, bool) {
	dir := "/proc/" + strconv.Itoa(pid)
	stat, err := os.ReadFile(dir + "/stat")
	if err != nil {
		return hostProcess{}, false
	}
	parent, ok := parentPid(string(stat))
	if !ok {
		return hostProcess{}, false
	}
	exe, _ := os.Readlink(dir + "/exe")
	name := strings.TrimSuffix(filepath.Base(exe), " (deleted)")
	if exe == "" {
		comm, _ := os.ReadFile(dir + "/comm")
		name = strings.TrimSpace(string(comm))
	}
	cgroup, _ := os.ReadFile(dir + "/cgroup")
	flatpak := flatpakApp(pid)
	return hostProcess{
		PID:     pid,
		Parent:  parent,
		Exe:     exe,
		Name:    name,
		Unit:    cgroupUnit(string(cgroup)),
		Flatpak: flatpak,
		Script:  scriptRunBy(pid, flatpak),
	}, true
}

func cgroupUnit(cgroup string) string {
	line := strings.TrimSpace(cgroup)
	if index := strings.LastIndexByte(line, '\n'); index >= 0 {
		line = line[index+1:]
	}
	return line[strings.LastIndexByte(line, '/')+1:]
}
