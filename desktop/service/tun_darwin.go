package main

import "github.com/metacubex/mihomo/log"

const engineStateDir = "."

type pinnedDNS struct{}

func openTunnel(config string) (string, tunnelSession, error) {
	if tunDeviceOf(config).name == "" {
		return config, nil, nil
	}
	return config, pinnedDNS{}, nil
}

func (pinnedDNS) followResolvers(func()) {
	if err := pinSystemDNS(engineStateDir); err != nil {
		log.Errorln("[DNS] could not point the system DNS into the tunnel: %s", err)
	}
}

func (pinnedDNS) adopt(config string) (string, error) { return config, nil }

func (pinnedDNS) close() { restoreDNSAfterTunnel() }

func dropStaleTunnels(string) { restoreDNSAfterTunnel() }

func restoreDNSAfterTunnel() {
	if err := restoreSystemDNS(engineStateDir); err != nil {
		log.Errorln("[DNS] could not restore the system DNS: %s", err)
	}
}

func networkManagerRunning() bool { return false }
