package mihomocore

import (
	"context"
	"encoding/json"
	"errors"
	"fmt"
	"io"
	"math"
	"net"
	"net/http"
	"net/netip"
	"net/url"
	"os"
	"strings"
	"sync"
	"sync/atomic"
	"syscall"
	"time"
	_ "time/tzdata"

	mhttp "github.com/metacubex/http"
	"github.com/metacubex/mihomo/adapter"
	"github.com/metacubex/mihomo/component/ca"
	"github.com/metacubex/mihomo/component/dialer"
	"github.com/metacubex/mihomo/component/resolver"
	"github.com/metacubex/mihomo/config"
	C "github.com/metacubex/mihomo/constant"
	"github.com/metacubex/mihomo/dns"
	"github.com/metacubex/mihomo/hub/executor"
	"github.com/metacubex/mihomo/listener"
	LC "github.com/metacubex/mihomo/listener/config"
	"github.com/metacubex/mihomo/log"
	"github.com/metacubex/mihomo/tunnel"
	"github.com/metacubex/mihomo/tunnel/statistic"
)

const (
	siteConcurrency      = 12
	siteDeadlineFactor   = 4
	siteBodyLimit        = 1 << 20
	testConcurrency      = 10
	delayFailed          = -1
	delayLoginRejected   = -2
	delayAccessDenied    = -3
	delayTimedOut        = -4
	delayNoAddress       = -5
	delayRefused         = -6
	delayUnreachable     = -7
	delayDropped         = -8
	delayHandshakeFailed = -9
	delayServerError     = -10
	plainAttempts        = 2
	openVpnLoginRejected = "openvpn authentication failed"
	invalidInterface     = "<invalid>"
	logFileMode          = 0o644
	retryPause           = 250 * time.Millisecond
	repeatLimit          = 2 * time.Second
)

type Traffic struct {
	Up   int64
	Down int64
}

type LogSink interface {
	Write(level string, message string)
}

var (
	logOnce   sync.Once
	sinkMutex sync.RWMutex
	logSink   LogSink
	applied   atomic.Bool
)

func SetLogSink(sink LogSink) {
	sinkMutex.Lock()
	defer sinkMutex.Unlock()
	logSink = sink
}

func Init(homeDir string, logPath string, timezone string) {
	if timezone != "" {
		if location, err := time.LoadLocation(timezone); err == nil {
			time.Local = location
		}
	}
	C.SetHomeDir(homeDir)
	logOnce.Do(func() { go writeLog(logPath) })
}

func Validate(content string, keepTun bool) error {
	_, err := parseConfig(content, keepTun)
	return err
}

func Apply(content string, keepTun bool, resolvedProxy string, resolverAddresses string) error {
	parsed, err := parseConfig(content, keepTun)
	if err != nil {
		return err
	}
	servers, err := resolverNameServers(resolverAddresses, resolvedProxy)
	if err != nil {
		return err
	}
	fallbacks, err := serverNameFallbacks(content)
	if err != nil {
		return err
	}
	executor.ApplyConfig(parsed, true)
	useServerNameFallback(fallbacks, parsed)
	applied.Store(true)
	if len(servers) > 0 {
		resolveBeforeDial(resolvedProxy, servers, parsed.DNS, parsed.General.IPv6)
	}
	countTraffic()
	return nil
}

func Reapply(content string, resolvedProxy string, resolverAddresses string) error {
	if err := Apply(content, true, resolvedProxy, resolverAddresses); err != nil {
		return err
	}
	closeConnections()
	return nil
}

func Shutdown() {
	applied.Store(false)
	traffic.clear()
	closeConnections()
	executor.Shutdown()
	listener.ReCreateTun(LC.Tun{}, tunnel.Tunnel)
}

func loadedProxies() map[string]C.Proxy {
	if !applied.Load() {
		return nil
	}
	return tunnel.Proxies()
}

type testTunnel struct {
	proxies map[string]C.Proxy
}

func (t *testTunnel) HandleTCPConn(conn net.Conn, _ *C.Metadata) { _ = conn.Close() }

func (t *testTunnel) HandleUDPPacket(packet C.UDPPacket, _ *C.Metadata) { packet.Drop() }

func (t *testTunnel) NatTable() C.NatTable { return nil }

func (t *testTunnel) Proxies() map[string]C.Proxy { return t.proxies }

func TestProxies(proxies string, url string, timeoutMs int32, ipv6 bool, runningOnly bool) (string, error) {
	if !applied.Load() {
		resolver.DisableIPv6 = !ipv6
	}
	var mappings []map[string]any
	if err := json.Unmarshal([]byte(proxies), &mappings); err != nil {
		return "", err
	}
	results := make(map[string]int32, len(mappings))
	table := &testTunnel{proxies: make(map[string]C.Proxy, len(mappings))}
	loaded := loadedProxies()
	var temporary []C.Proxy
	for _, mapping := range mappings {
		name, _ := mapping["name"].(string)
		if proxy, running := loaded[name]; running {
			table.proxies[name] = proxy
			continue
		}
		if runningOnly {
			results[name] = delayFailed
			continue
		}
		proxy, err := adapter.ParseProxy(mapping, adapter.WithTunnelForAPI(table))
		if err != nil {
			results[name] = delayFailed
			continue
		}
		table.proxies[name] = proxy
		temporary = append(temporary, proxy)
	}
	var resultsAccess sync.Mutex
	var group sync.WaitGroup
	slots := make(chan struct{}, testConcurrency)
	for name, proxy := range table.proxies {
		group.Add(1)
		go func() {
			defer group.Done()
			slots <- struct{}{}
			defer func() { <-slots }()
			delay, err := measure(proxy.Type(), timeoutMs, func(ctx context.Context) (uint16, error) {
				return delayThrough(ctx, proxy, url)
			})
			if err != nil {
				log.Warnln("[Test] %s: %v", name, err)
			}
			resultsAccess.Lock()
			results[name] = delay
			resultsAccess.Unlock()
		}()
	}
	group.Wait()
	for _, proxy := range temporary {
		_ = proxy.Close()
	}
	encoded, err := json.Marshal(results)
	return string(encoded), err
}

func Version() string {
	return C.Version
}

func CurrentTraffic() *Traffic {
	up, down := statistic.DefaultManager.Now()
	return &Traffic{Up: up, Down: down}
}

func TotalTraffic() *Traffic {
	up, down := statistic.DefaultManager.Total()
	return &Traffic{Up: up, Down: down}
}

func DefaultInterface() string {
	if name := dialer.DefaultInterface.Load(); name != "" {
		return name
	}
	finder := dialer.DefaultInterfaceFinder.Load()
	if finder == nil {
		return ""
	}
	if name := finder.FindInterfaceName(netip.IPv4Unspecified()); name != invalidInterface {
		return name
	}
	return ""
}

type resolvingProxy struct {
	C.Proxy
	resolver resolver.Resolver
	ipv6     bool
}

func (p *resolvingProxy) DialContext(ctx context.Context, metadata *C.Metadata) (C.Conn, error) {
	resolved, err := p.resolve(ctx, metadata)
	if err != nil {
		return nil, err
	}
	return p.Proxy.DialContext(ctx, resolved)
}

func (p *resolvingProxy) ListenPacketContext(ctx context.Context, metadata *C.Metadata) (C.PacketConn, error) {
	resolved, err := p.resolve(ctx, metadata)
	if err != nil {
		return nil, err
	}
	conn, err := p.Proxy.ListenPacketContext(ctx, resolved)
	if err != nil {
		return nil, err
	}
	return &resolvingPacketConn{PacketConn: conn, proxy: p}, nil
}

func (p *resolvingProxy) resolve(ctx context.Context, metadata *C.Metadata) (*C.Metadata, error) {
	if metadata.Host == "" {
		return metadata, nil
	}
	ip, err := p.lookup(ctx, metadata.Host)
	if err != nil {
		return nil, err
	}
	resolved := metadata.Clone()
	resolved.DstIP = ip
	resolved.Host = ""
	return resolved, nil
}

func (p *resolvingProxy) lookup(ctx context.Context, host string) (netip.Addr, error) {
	if p.ipv6 {
		return resolver.ResolveIPWithResolver(ctx, host, p.resolver)
	}
	return resolver.ResolveIPv4WithResolver(ctx, host, p.resolver)
}

type resolvingPacketConn struct {
	C.PacketConn
	proxy *resolvingProxy
}

func (c *resolvingPacketConn) ResolveUDP(ctx context.Context, metadata *C.Metadata) error {
	if metadata.Resolved() {
		return nil
	}
	ip, err := c.proxy.lookup(ctx, metadata.Host)
	if err != nil {
		return fmt.Errorf("can't resolve ip: %w", err)
	}
	metadata.DstIP = ip
	return nil
}

var resolverTransports = map[string]struct{ network, port string }{
	"udp": {"", "53"},
	"tls": {"tls", "853"},
}

func resolverNameServers(addresses string, proxy string) ([]dns.NameServer, error) {
	var servers []dns.NameServer
	for _, address := range strings.Fields(addresses) {
		server, err := resolverNameServer(address, proxy)
		if err != nil {
			return nil, err
		}
		servers = append(servers, server)
	}
	return servers, nil
}

func resolverNameServer(address string, proxy string) (dns.NameServer, error) {
	parsed, err := url.Parse(address)
	if err != nil {
		return dns.NameServer{}, err
	}
	transport, known := resolverTransports[parsed.Scheme]
	if !known {
		return dns.NameServer{}, fmt.Errorf("unsupported resolver %q", address)
	}
	ip, err := netip.ParseAddr(parsed.Hostname())
	if err != nil {
		return dns.NameServer{}, fmt.Errorf("resolver %q is not an IP address", address)
	}
	port := parsed.Port()
	if port == "" {
		port = transport.port
	}
	return dns.NameServer{Net: transport.network, Addr: net.JoinHostPort(ip.String(), port), ProxyName: proxy}, nil
}

func resolveBeforeDial(name string, main []dns.NameServer, servers *config.DNS, ipv6 bool) {
	current := tunnel.Proxies()
	proxy, loaded := current[name]
	if !loaded {
		return
	}
	var defaults []dns.NameServer
	if servers != nil {
		defaults = servers.DefaultNameserver
	}
	resolvers := dns.NewResolver(dns.Config{
		Main:    main,
		Default: defaults,
		IPv6:    ipv6,
	})
	wrapped := &resolvingProxy{Proxy: proxy, resolver: resolvers.Resolver, ipv6: ipv6}
	replaceProxies(func(proxyName string, original C.Proxy) C.Proxy {
		if proxyName == name {
			return wrapped
		}
		return original
	})
}

func replaceProxies(replace func(name string, proxy C.Proxy) C.Proxy) {
	current := tunnel.Proxies()
	next := make(map[string]C.Proxy, len(current))
	for name, proxy := range current {
		next[name] = replace(name, proxy)
	}
	tunnel.UpdateProxies(next, tunnel.Providers())
}

func parseConfig(content string, keepTun bool) (*config.Config, error) {
	raw, err := config.UnmarshalRawConfig([]byte(content))
	if err != nil {
		return nil, err
	}
	raw.ExternalController = ""
	raw.ExternalControllerTLS = ""
	raw.ExternalControllerUnix = ""
	raw.ExternalControllerPipe = ""
	raw.Profile.StoreSelected = false
	raw.Profile.StoreFakeIP = true
	pinGeoData(raw)
	if !keepTun {
		raw.Interface = ""
		raw.RoutingMark = 0
		raw.Tun.Enable = false
		raw.Tun.AutoRoute = false
		raw.Tun.AutoDetectInterface = false
	}
	return config.ParseRawConfig(raw)
}

func TestSites(port int32, resolverAddresses string, sites string, timeoutMs int32, ipv6 bool) (string, error) {
	proxy, err := adapter.ParseProxy(map[string]any{
		"name":   "byedpi-test",
		"type":   "socks5",
		"server": "127.0.0.1",
		"port":   int(port),
		"udp":    true,
	})
	if err != nil {
		return "", err
	}
	defer proxy.Close()
	servers, err := resolverNameServers(resolverAddresses, "")
	if err != nil {
		return "", err
	}
	if len(servers) == 0 {
		return "", errors.New("no resolver for the site check")
	}
	for index := range servers {
		servers[index].ProxyAdapter = proxy
	}
	resolvers := dns.NewResolver(dns.Config{Main: servers, IPv6: ipv6})
	defer resolvers.Resolver.ResetConnection()
	tested := &resolvingProxy{Proxy: proxy, resolver: resolvers.Resolver, ipv6: ipv6}
	hosts := strings.Fields(sites)
	results := make(map[string]bool, len(hosts))
	var resultsAccess sync.Mutex
	var group sync.WaitGroup
	slots := make(chan struct{}, siteConcurrency)
	for _, host := range hosts {
		group.Add(1)
		go func() {
			defer group.Done()
			slots <- struct{}{}
			defer func() { <-slots }()
			target := host
			if !strings.Contains(host, "://") {
				target = "https://" + host
			}
			reachable := fetchThrough(tested, target, timeoutMs)
			resultsAccess.Lock()
			results[host] = reachable
			resultsAccess.Unlock()
		}()
	}
	group.Wait()
	encoded, err := json.Marshal(results)
	return string(encoded), err
}

func fetchThrough(proxy *resolvingProxy, url string, timeoutMs int32) bool {
	idle := time.Duration(timeoutMs) * time.Millisecond
	ctx, cancel := context.WithTimeout(context.Background(), idle*siteDeadlineFactor)
	defer cancel()
	transport := &http.Transport{
		DisableKeepAlives:  true,
		DisableCompression: true,
		DialContext: func(ctx context.Context, network, address string) (net.Conn, error) {
			metadata := &C.Metadata{NetWork: C.TCP}
			if err := metadata.SetRemoteAddress(address); err != nil {
				return nil, err
			}
			dialCtx, cancelDial := context.WithTimeout(ctx, idle)
			defer cancelDial()
			conn, err := proxy.DialContext(dialCtx, metadata)
			if err != nil {
				return nil, err
			}
			return &idleConn{Conn: conn, idle: idle}, nil
		},
	}
	defer transport.CloseIdleConnections()
	request, err := http.NewRequestWithContext(ctx, http.MethodGet, url, nil)
	if err != nil {
		return false
	}
	response, err := (&http.Client{Transport: transport}).Do(request)
	if err != nil {
		return false
	}
	defer response.Body.Close()
	declared := response.ContentLength
	limit := declared
	if limit <= 0 {
		limit = siteBodyLimit
	}
	read, _ := io.Copy(io.Discard, io.LimitReader(response.Body, limit))
	return declared <= 0 || read >= declared
}

type idleConn struct {
	net.Conn
	idle time.Duration
}

func (c *idleConn) Read(b []byte) (int, error) {
	if err := c.Conn.SetReadDeadline(time.Now().Add(c.idle)); err != nil {
		return 0, err
	}
	return c.Conn.Read(b)
}

func measure(kind C.AdapterType, timeoutMs int32, probe func(context.Context) (uint16, error)) (int32, error) {
	ctx, cancel := context.WithTimeout(context.Background(), time.Duration(timeoutMs)*time.Millisecond)
	defer cancel()
	var reported int32
	var reportedErr error
	for attempt := 1; ; attempt++ {
		delay, err := probe(ctx)
		result := delayOf(delay, err)
		if result != delayTimedOut || reportedErr == nil {
			reported, reportedErr = result, err
		}
		if !worthRetrying(kind, result, attempt) || nameMissing(err) {
			return reported, reportedErr
		}
		select {
		case <-ctx.Done():
			return reported, reportedErr
		case <-time.After(retryPause):
		}
	}
}

func worthRetrying(kind C.AdapterType, result int32, attempt int) bool {
	switch {
	case result > 0, result == delayLoginRejected, result == delayAccessDenied:
		return false
	case kind == C.WireGuard:
		return true
	}
	return attempt < plainAttempts
}

func delayThrough(ctx context.Context, proxy C.Proxy, target string) (uint16, error) {
	metadata, err := testMetadata(target)
	if err != nil {
		return 0, err
	}
	tlsConfig, err := ca.GetTLSConfig(ca.Option{})
	if err != nil {
		return 0, err
	}
	started := time.Now()
	conn, err := proxy.DialContext(ctx, metadata)
	if err != nil {
		return 0, err
	}
	defer conn.Close()
	client := mhttp.Client{
		Transport: &mhttp.Transport{
			DialContext:     func(context.Context, string, string) (net.Conn, error) { return conn, nil },
			TLSClientConfig: tlsConfig,
		},
		CheckRedirect: func(*mhttp.Request, []*mhttp.Request) error { return mhttp.ErrUseLastResponse },
	}
	defer client.CloseIdleConnections()
	if err := askHead(ctx, &client, target); err != nil {
		return 0, err
	}
	first := time.Since(started)
	againCtx, cancel := context.WithTimeout(ctx, repeatLimit)
	defer cancel()
	again := time.Now()
	if askHead(againCtx, &client, target) == nil {
		return millis(time.Since(again)), nil
	}
	return millis(first), nil
}

func testMetadata(target string) (*C.Metadata, error) {
	parsed, err := url.Parse(target)
	if err != nil {
		return nil, err
	}
	port := parsed.Port()
	if port == "" {
		switch parsed.Scheme {
		case "https":
			port = "443"
		case "http":
			port = "80"
		default:
			return nil, fmt.Errorf("unsupported test url %s", target)
		}
	}
	metadata := &C.Metadata{NetWork: C.TCP}
	return metadata, metadata.SetRemoteAddress(net.JoinHostPort(parsed.Hostname(), port))
}

func askHead(ctx context.Context, client *mhttp.Client, target string) error {
	request, err := mhttp.NewRequestWithContext(ctx, mhttp.MethodHead, target, nil)
	if err != nil {
		return err
	}
	response, err := client.Do(request)
	if err != nil {
		return err
	}
	return response.Body.Close()
}

func millis(spent time.Duration) uint16 {
	return uint16(max(1, min(spent.Milliseconds(), math.MaxUint16)))
}

func delayOf(delay uint16, err error) int32 {
	switch {
	case err == nil && delay > 0:
		return int32(delay)
	case err == nil:
		return delayFailed
	case strings.Contains(err.Error(), openVpnLoginRejected):
		return delayLoginRejected
	case errors.Is(err, syscall.EPERM):
		return delayAccessDenied
	case lookupFailed(err):
		return delayNoAddress
	case timedOut(err):
		return delayTimedOut
	case refused(err):
		return delayRefused
	case unreachable(err):
		return delayUnreachable
	case dropped(err):
		return delayDropped
	case handshakeFailed(err):
		return delayHandshakeFailed
	case serverFailed(err):
		return delayServerError
	}
	return delayFailed
}

func nameMissing(err error) bool {
	var dnsError *net.DNSError
	return (errors.As(err, &dnsError) && dnsError.IsNotFound) || errors.Is(err, resolver.ErrIPNotFound)
}

func lookupFailed(err error) bool {
	var dnsError *net.DNSError
	return errors.As(err, &dnsError) ||
		errors.Is(err, resolver.ErrIPNotFound) ||
		errors.Is(err, resolver.ErrIPVersion) ||
		errors.Is(err, resolver.ErrIPv6Disabled) ||
		mentions(err, "all DNS requests failed", resolver.ErrIPNotFound.Error())
}

func timedOut(err error) bool {
	var netError net.Error
	return errors.Is(err, context.DeadlineExceeded) ||
		errors.Is(err, context.Canceled) ||
		errors.Is(err, os.ErrDeadlineExceeded) ||
		(errors.As(err, &netError) && netError.Timeout()) ||
		mentions(err, context.DeadlineExceeded.Error(), context.Canceled.Error(), "i/o timeout")
}

func refused(err error) bool {
	return errors.Is(err, syscall.ECONNREFUSED) || mentions(err, syscall.ECONNREFUSED.Error())
}

func unreachable(err error) bool {
	return errors.Is(err, syscall.ENETUNREACH) ||
		errors.Is(err, syscall.EHOSTUNREACH) ||
		mentions(err, syscall.ENETUNREACH.Error(), syscall.EHOSTUNREACH.Error())
}

func dropped(err error) bool {
	return errors.Is(err, io.EOF) ||
		errors.Is(err, io.ErrUnexpectedEOF) ||
		errors.Is(err, syscall.ECONNRESET) ||
		errors.Is(err, syscall.EPIPE) ||
		strings.HasSuffix(err.Error(), io.EOF.Error()) ||
		mentions(err, syscall.ECONNRESET.Error(), syscall.EPIPE.Error(), "ws closed")
}

func serverFailed(err error) bool {
	return mentions(err, "bad status", "unexpected status")
}

func handshakeFailed(err error) bool {
	return mentions(err, "tls:", "x509:", "REALITY")
}

func mentions(err error, parts ...string) bool {
	message := err.Error()
	for _, part := range parts {
		if strings.Contains(message, part) {
			return true
		}
	}
	return false
}

func writeLog(path string) {
	file := openLogFile(path)
	for event := range log.Subscribe() {
		if event.LogLevel < log.Level() {
			continue
		}
		if file != nil {
			_, _ = file.WriteString(time.Now().Format("2006-01-02 15:04:05.000") + " " + event.LogLevel.String() + " " + event.Payload + "\n")
		}
		sinkMutex.RLock()
		sink := logSink
		sinkMutex.RUnlock()
		if sink != nil {
			sink.Write(event.LogLevel.String(), event.Payload)
		}
	}
}

func openLogFile(path string) *os.File {
	if path == "" {
		return nil
	}
	file, err := os.OpenFile(path, os.O_CREATE|os.O_WRONLY|os.O_APPEND, logFileMode)
	if err != nil {
		return nil
	}
	_ = file.Chmod(logFileMode)
	return file
}

func closeConnections() {
	statistic.DefaultManager.Range(func(c statistic.Tracker) bool {
		_ = c.Close()
		return true
	})
}
