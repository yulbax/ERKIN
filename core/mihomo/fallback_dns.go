package mihomocore

import (
	"context"
	"encoding/json"
	"fmt"
	"net"
	"net/netip"
	"strings"
	"time"

	"github.com/metacubex/mihomo/component/resolver"
	"github.com/metacubex/mihomo/config"
	"github.com/metacubex/mihomo/dns"
	D "github.com/miekg/dns"
)

const (
	serverNameFallbackKey = "erkin-proxy-server-fallback"
	serverNamePrimaryWait = 2 * time.Second
	systemNameserver      = "system://"
	tlsNameserverPrefix   = "tls://"
)

func serverNameFallbacks(content string) ([]dns.NameServer, error) {
	var extra map[string]json.RawMessage
	if err := json.Unmarshal([]byte(content), &extra); err != nil {
		return nil, nil
	}
	raw, found := extra[serverNameFallbackKey]
	if !found {
		return nil, nil
	}
	var addresses []string
	if err := json.Unmarshal(raw, &addresses); err != nil {
		return nil, fmt.Errorf("%s: %w", serverNameFallbackKey, err)
	}
	servers := make([]dns.NameServer, 0, len(addresses))
	for _, address := range addresses {
		server, err := fallbackNameServer(address)
		if err != nil {
			return nil, err
		}
		servers = append(servers, server)
	}
	return servers, nil
}

func fallbackNameServer(address string) (dns.NameServer, error) {
	switch {
	case address == systemNameserver:
		return dns.NameServer{Net: "system"}, nil
	case strings.HasPrefix(address, tlsNameserverPrefix):
		host := strings.TrimPrefix(address, tlsNameserverPrefix)
		if host == "" {
			return dns.NameServer{}, fmt.Errorf("fallback resolver %q has no host", address)
		}
		if _, _, err := net.SplitHostPort(host); err != nil {
			host = net.JoinHostPort(host, "853")
		}
		return dns.NameServer{Net: "tls", Addr: host}, nil
	}
	if ip, err := netip.ParseAddr(address); err == nil {
		return dns.NameServer{Addr: net.JoinHostPort(ip.String(), "53")}, nil
	}
	if addrPort, err := netip.ParseAddrPort(address); err == nil {
		return dns.NameServer{Addr: addrPort.String()}, nil
	}
	return dns.NameServer{}, fmt.Errorf("unsupported fallback resolver %q", address)
}

func useServerNameFallback(servers []dns.NameServer, parsed *config.Config) {
	primary := resolver.ProxyServerHostResolver
	if len(servers) == 0 || primary == nil {
		return
	}
	var defaults []dns.NameServer
	if parsed.DNS != nil {
		defaults = parsed.DNS.DefaultNameserver
	}
	fallback := dns.NewResolver(dns.Config{Main: servers, Default: defaults, IPv6: parsed.General.IPv6}).Resolver
	resolver.ProxyServerHostResolver = &fallbackResolver{Resolver: primary, fallback: fallback, wait: serverNamePrimaryWait}
}

type fallbackResolver struct {
	resolver.Resolver
	fallback resolver.Resolver
	wait     time.Duration
}

func firstAnswer[T any](ctx context.Context, r *fallbackResolver, ask func(context.Context, resolver.Resolver) (T, error)) (T, error) {
	primaryCtx, cancel := context.WithTimeout(ctx, r.wait)
	answer, err := ask(primaryCtx, r.Resolver)
	cancel()
	if err == nil || ctx.Err() != nil {
		return answer, err
	}
	return ask(ctx, r.fallback)
}

func (r *fallbackResolver) LookupIP(ctx context.Context, host string) ([]netip.Addr, error) {
	return firstAnswer(ctx, r, func(ctx context.Context, by resolver.Resolver) ([]netip.Addr, error) { return by.LookupIP(ctx, host) })
}

func (r *fallbackResolver) LookupIPv4(ctx context.Context, host string) ([]netip.Addr, error) {
	return firstAnswer(ctx, r, func(ctx context.Context, by resolver.Resolver) ([]netip.Addr, error) { return by.LookupIPv4(ctx, host) })
}

func (r *fallbackResolver) LookupIPv6(ctx context.Context, host string) ([]netip.Addr, error) {
	return firstAnswer(ctx, r, func(ctx context.Context, by resolver.Resolver) ([]netip.Addr, error) { return by.LookupIPv6(ctx, host) })
}

func (r *fallbackResolver) ResolveECH(ctx context.Context, host string) ([]byte, error) {
	return firstAnswer(ctx, r, func(ctx context.Context, by resolver.Resolver) ([]byte, error) { return by.ResolveECH(ctx, host) })
}

func (r *fallbackResolver) ExchangeContext(ctx context.Context, m *D.Msg) (*D.Msg, error) {
	return firstAnswer(ctx, r, func(ctx context.Context, by resolver.Resolver) (*D.Msg, error) { return by.ExchangeContext(ctx, m) })
}

func (r *fallbackResolver) ClearCache() {
	r.Resolver.ClearCache()
	r.fallback.ClearCache()
}

func (r *fallbackResolver) ResetConnection() {
	r.Resolver.ResetConnection()
	r.fallback.ResetConnection()
}
