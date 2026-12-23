package main

/*
#include <launch.h>
#include <stdlib.h>
*/
import "C"

import (
	"errors"
	"fmt"
	"net"
	"os"
	"syscall"
	"unsafe"
)

func inheritedListener() (net.Listener, error) {
	name := C.CString(launchdSocketName)
	defer C.free(unsafe.Pointer(name))
	var fds *C.int
	var count C.size_t
	switch code := syscall.Errno(C.launch_activate_socket(name, &fds, &count)); code {
	case 0:
	case syscall.ESRCH, syscall.ENOENT:
		return nil, nil
	default:
		return nil, fmt.Errorf("launch_activate_socket: %w", code)
	}
	defer C.free(unsafe.Pointer(fds))
	if count != 1 {
		return nil, errors.New("launchd must pass exactly one socket")
	}
	file := os.NewFile(uintptr(*fds), "erkin.sock")
	defer file.Close()
	return net.FileListener(file)
}
