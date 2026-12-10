//go:build cli

package main

import "C"

import (
	"io"
	"os"
	"os/signal"
	"syscall"

	"github.com/sirupsen/logrus"
)

var stopSignals = make(chan os.Signal, 1)

//export erkinServe
func erkinServe(fd C.int, workDir *C.char, protectPath *C.char) *C.char {
	logrus.SetOutput(io.Discard)
	signal.Notify(stopSignals, os.Interrupt, syscall.SIGTERM, syscall.SIGHUP)
	s, err := newServer(C.GoString(workDir), C.GoString(protectPath))
	if err != nil {
		return C.CString(err.Error())
	}
	go s.serveOne(os.NewFile(uintptr(fd), "erkin-cli"))
	return nil
}

//export erkinNetworkManagerRunning
func erkinNetworkManagerRunning() C.int {
	if networkManagerRunning() {
		return 1
	}
	return 0
}

//export erkinAwaitStopSignal
func erkinAwaitStopSignal() C.int {
	return C.int((<-stopSignals).(syscall.Signal))
}
