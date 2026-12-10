//go:build !linux

package main

func hostProcesses([]string) []hostProcess { return nil }
