package main

import (
	"encoding/json"
	"errors"
	"net"
	"net/netip"
	"slices"
	"sync"

	"github.com/metacubex/mihomo/log"
	"github.com/yulbax/erkin/mihomocore"
)

type tunDevice struct {
	name      string
	addresses []netip.Prefix
}

type tunnelSession interface {
	followResolvers(changed func())
	adopt(config string) (string, error)
	close()
}

type engine struct {
	mutex    sync.Mutex
	running  bool
	tun      tunDevice
	tunnel   tunnelSession
	config   string
	resolved string
	resolver string
}

var errTunChanged = errors.New("tun-changed")

func check(config string) error {
	return mihomocore.Validate(config, true)
}

func (e *engine) start(config string, resolvedProxy string, resolver string) error {
	e.mutex.Lock()
	defer e.mutex.Unlock()
	if e.running {
		return errors.New("mihomo is already running")
	}
	if err := checkProcessLookup(); err != nil {
		return err
	}
	tun := tunDeviceOf(config)
	if tun.name != "" {
		dropStaleTunnels(tun.name)
		if err := releaseAdapter(tun.name, tun.addresses); err != nil {
			return err
		}
	}
	config, tunnel, err := openTunnel(config)
	if err != nil {
		return err
	}
	if err := mihomocore.Apply(config, true, resolvedProxy, resolver); err != nil {
		mihomocore.Shutdown()
		if tunnel != nil {
			tunnel.close()
		}
		return err
	}
	e.running = true
	e.tun = tun
	e.tunnel = tunnel
	e.config, e.resolved, e.resolver = config, resolvedProxy, resolver
	if tunnel != nil {
		tunnel.followResolvers(func() { e.reapply(tunnel) })
	}
	return nil
}

func (e *engine) reload(config string, resolvedProxy string, resolver string) error {
	e.mutex.Lock()
	defer e.mutex.Unlock()
	if !e.running {
		return errors.New("mihomo is not running")
	}
	if !e.tun.same(tunDeviceOf(config)) {
		return errTunChanged
	}
	applied := config
	if e.tunnel != nil {
		adopted, err := e.tunnel.adopt(config)
		if err != nil {
			return err
		}
		applied = adopted
	}
	if err := mihomocore.Reapply(applied, resolvedProxy, resolver); err != nil {
		return err
	}
	e.config, e.resolved, e.resolver = config, resolvedProxy, resolver
	return nil
}

func (e *engine) reapply(tunnel tunnelSession) {
	e.mutex.Lock()
	defer e.mutex.Unlock()
	if !e.running || e.tunnel != tunnel {
		return
	}
	adopted, err := tunnel.adopt(e.config)
	if err == nil {
		err = mihomocore.Apply(adopted, true, e.resolved, e.resolver)
	}
	if err != nil {
		log.Errorln("[DNS] could not switch to the new network resolvers: %s", err)
	}
}

func (e *engine) stop() error {
	e.mutex.Lock()
	defer e.mutex.Unlock()
	if !e.running {
		return nil
	}
	e.running = false
	mihomocore.Shutdown()
	if e.tunnel != nil {
		e.tunnel.close()
		e.tunnel = nil
	}
	if e.tun.name != "" {
		return releaseAdapter(e.tun.name, e.tun.addresses)
	}
	return nil
}

func (e *engine) isRunning() bool {
	e.mutex.Lock()
	defer e.mutex.Unlock()
	return e.running
}

func (e *engine) traffic() (up int64, down int64, ok bool) {
	if !e.isRunning() {
		return 0, 0, false
	}
	total := mihomocore.TotalTraffic()
	return total.Up, total.Down, true
}

func (e *engine) defaultInterfaceIndex() (int, error) {
	if !e.isRunning() {
		return unboundInterface, nil
	}
	name := mihomocore.DefaultInterface()
	if name == "" {
		return 0, errors.New("no default interface")
	}
	defaultInterface, err := net.InterfaceByName(name)
	if err != nil {
		return 0, err
	}
	return defaultInterface.Index, nil
}

func (d tunDevice) same(other tunDevice) bool {
	return d.name == other.name && slices.Equal(d.addresses, other.addresses)
}

func tunDeviceOf(config string) tunDevice {
	var parsed struct {
		Tun struct {
			Enable       bool     `json:"enable"`
			Device       string   `json:"device"`
			Inet4Address []string `json:"inet4-address"`
			Inet6Address []string `json:"inet6-address"`
		} `json:"tun"`
	}
	if err := json.Unmarshal([]byte(config), &parsed); err != nil || !parsed.Tun.Enable {
		return tunDevice{}
	}
	device := tunDevice{name: parsed.Tun.Device}
	for _, address := range append(parsed.Tun.Inet4Address, parsed.Tun.Inet6Address...) {
		if prefix, err := netip.ParsePrefix(address); err == nil {
			device.addresses = append(device.addresses, prefix)
		}
	}
	return device
}
