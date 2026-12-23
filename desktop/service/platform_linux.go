package main

import (
	"net"
	"os"
	"strconv"
)

const systemdFirstFd = 3

var serviceCommands = map[string]func() error{}

const serviceUsage = ""

func defaultSocketPath() string { return "/run/erkin/erkin.sock" }

func defaultWorkDir() string { return "/var/lib/erkin" }

func recoverSystem(string) error { return nil }

func inheritedListener() (net.Listener, error) {
	if os.Getenv("LISTEN_PID") != strconv.Itoa(os.Getpid()) || os.Getenv("LISTEN_FDS") != "1" {
		return nil, nil
	}
	file := os.NewFile(systemdFirstFd, "erkin.sock")
	defer file.Close()
	return net.FileListener(file)
}
