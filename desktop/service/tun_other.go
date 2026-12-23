//go:build !linux && !darwin

package main

func openTunnel(config string) (string, tunnelSession, error) {
	return config, nil, nil
}

func dropStaleTunnels(string) {}

func networkManagerRunning() bool {
	return false
}
