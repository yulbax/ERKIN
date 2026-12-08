package mihomocore

import (
	"context"
	"encoding/json"
	"errors"
	"fmt"
	"io"
	"net"
	"net/http"
	"net/http/httptest"
	"net/url"
	"os"
	"strconv"
	"strings"
	"sync/atomic"
	"syscall"
	"testing"
	"time"

	"github.com/metacubex/mihomo/adapter"
	"github.com/metacubex/mihomo/adapter/outbound"
	"github.com/metacubex/mihomo/component/resolver"
	C "github.com/metacubex/mihomo/constant"
	D "github.com/miekg/dns"
)

func TestResolverNameServerMapsTransportsAndPorts(t *testing.T) {
	cases := map[string]string{
		"tls://1.1.1.1:853":                  "tls 1.1.1.1:853",
		"udp://1.1.1.1:53":                   "udp 1.1.1.1:53",
		"tls://1.1.1.1":                      "tls 1.1.1.1:853",
		"udp://9.9.9.9":                      "udp 9.9.9.9:53",
		"tls://[2606:4700:4700::1111]":       "tls [2606:4700:4700::1111]:853",
		"udp://[2606:4700:4700::1111]:53":    "udp [2606:4700:4700::1111]:53",
		"tls://[2606:4700:4700::1111]:10853": "tls [2606:4700:4700::1111]:10853",
	}
	for address, want := range cases {
		server, err := resolverNameServer(address, "byedpi")
		if err != nil {
			t.Fatalf("%s: %v", address, err)
		}
		network := server.Net
		if network == "" {
			network = "udp"
		}
		if got := network + " " + server.Addr; got != want || server.ProxyName != "byedpi" {
			t.Fatalf("%s: got %q via %q, want %q", address, got, server.ProxyName, want)
		}
	}
}

func TestResolverNameServerRejectsHostNamesAndOtherProtocols(t *testing.T) {
	for _, address := range []string{"tls://dns.google", "https://1.1.1.1/dns-query", "quic://1.1.1.1", "1.1.1.1"} {
		if _, err := resolverNameServer(address, "byedpi"); err == nil {
			t.Fatalf("%s: expected an error", address)
		}
	}
}

func TestResolverNameServersReadEveryAddressSeparatedBySpaces(t *testing.T) {
	servers, err := resolverNameServers(" tls://1.1.1.1  udp://[2606:4700:4700::1111]\n", "byedpi")
	if err != nil {
		t.Fatal(err)
	}
	if len(servers) != 2 || servers[0].Addr != "1.1.1.1:853" || servers[1].Addr != "[2606:4700:4700::1111]:53" {
		t.Fatalf("got %+v", servers)
	}
	if servers, err := resolverNameServers("", "byedpi"); err != nil || len(servers) != 0 {
		t.Fatalf("empty: got %+v, %v", servers, err)
	}
	if _, err := resolverNameServers("tls://1.1.1.1 tls://dns.google", "byedpi"); err == nil {
		t.Fatal("expected an error for a host name")
	}
}

func TestByeDpiTrafficResolvesThroughItsOwnResolver(t *testing.T) {
	site := listenTCP(t)
	go http.Serve(site, http.HandlerFunc(func(w http.ResponseWriter, _ *http.Request) {
		w.WriteHeader(http.StatusNoContent)
	}))
	resolverPort := serveDNS(t, "probe.test.", net.ParseIP("127.0.0.1"))
	byeDpiPort, probePort := freePort(t), freePort(t)

	config := fmt.Sprintf(`
mode: rule
log-level: silent
ipv6: false
dns:
  enable: true
  ipv6: false
  enhanced-mode: fake-ip
  fake-ip-range: 198.18.0.1/16
  default-nameserver: ["udp://127.0.0.1:1"]
  nameserver: ["udp://127.0.0.1:1#DIRECT"]
listeners:
  - {name: fake-byedpi, type: socks, listen: 127.0.0.1, port: %d, udp: true}
  - {name: probe-in, type: socks, listen: 127.0.0.1, port: %d, udp: true}
proxies:
  - {name: byedpi, type: socks5, server: 127.0.0.1, port: %d, udp: true}
rules:
  - IN-NAME,fake-byedpi,DIRECT
  - IN-NAME,probe-in,byedpi
  - MATCH,REJECT
`, byeDpiPort, probePort, byeDpiPort)
	if err := Apply(config, false, "byedpi", fmt.Sprintf("udp://127.0.0.1:%d", resolverPort)); err != nil {
		t.Fatal(err)
	}
	defer Shutdown()

	client := http.Client{
		Timeout:   10 * time.Second,
		Transport: &http.Transport{Proxy: http.ProxyURL(&url.URL{Scheme: "socks5", Host: fmt.Sprintf("127.0.0.1:%d", probePort)})},
	}
	response, err := client.Get(fmt.Sprintf("http://probe.test:%d/", site.Addr().(*net.TCPAddr).Port))
	if err != nil {
		t.Fatal(err)
	}
	_, _ = io.Copy(io.Discard, response.Body)
	_ = response.Body.Close()
	if response.StatusCode != http.StatusNoContent {
		t.Fatalf("status %d", response.StatusCode)
	}
}

func TestSitesAreCheckedThroughTheGivenPortAndResolver(t *testing.T) {
	const declared = 64 << 10
	site := listenTCP(t)
	go http.Serve(site, http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		if r.URL.Path == "/chunked" {
			w.Write(make([]byte, 1024))
			return
		}
		w.Header().Set("Content-Length", strconv.Itoa(declared))
		if r.URL.Path == "/full" {
			w.Write(make([]byte, declared))
			return
		}
		w.Write(make([]byte, 16<<10))
		w.(http.Flusher).Flush()
		<-r.Context().Done()
	}))
	resolverPort := serveDNS(t, "probe.test.", net.ParseIP("127.0.0.1"))
	socksPort := freePort(t)
	config := fmt.Sprintf(`
mode: rule
log-level: silent
ipv6: false
dns:
  enable: true
  ipv6: false
  enhanced-mode: fake-ip
  fake-ip-range: 198.18.0.1/16
  default-nameserver: ["udp://127.0.0.1:1"]
  nameserver: ["udp://127.0.0.1:1#DIRECT"]
listeners:
  - {name: fake-byedpi, type: socks, listen: 127.0.0.1, port: %d, udp: true}
rules:
  - IN-NAME,fake-byedpi,DIRECT
  - MATCH,REJECT
`, socksPort)
	if err := Apply(config, false, "", ""); err != nil {
		t.Fatal(err)
	}
	defer Shutdown()

	port := site.Addr().(*net.TCPAddr).Port
	full := fmt.Sprintf("http://probe.test:%d/full", port)
	chunked := fmt.Sprintf("http://probe.test:%d/chunked", port)
	frozen := fmt.Sprintf("http://probe.test:%d/frozen", port)
	unknown := fmt.Sprintf("http://missing.test:%d/", port)
	sites := strings.Join([]string{full, chunked, frozen, unknown}, " ")
	encoded, err := TestSites(int32(socksPort), fmt.Sprintf("udp://127.0.0.1:%d udp://127.0.0.1:%d", freePort(t), resolverPort), sites, 1000, false)
	if err != nil {
		t.Fatal(err)
	}
	var results map[string]bool
	if err := json.Unmarshal([]byte(encoded), &results); err != nil {
		t.Fatal(err)
	}
	if !results[full] || !results[chunked] || results[frozen] || results[unknown] || len(results) != 4 {
		t.Fatalf("unexpected results %v", results)
	}
}

func TestAServerLoadedInTheTunnelIsMeasuredThroughItsRunningProxy(t *testing.T) {
	site := listenTCP(t)
	go http.Serve(site, http.HandlerFunc(func(w http.ResponseWriter, _ *http.Request) {
		w.WriteHeader(http.StatusNoContent)
	}))
	config := `
mode: rule
log-level: silent
ipv6: false
proxies:
  - {name: p1, type: direct}
rules:
  - MATCH,p1
`
	link := fmt.Sprintf("http://127.0.0.1:%d/", site.Addr().(*net.TCPAddr).Port)
	described := fmt.Sprintf(`[{"name":"p1","type":"socks5","server":"127.0.0.1","port":%d}]`, freePort(t))
	delayOf := func() int32 {
		encoded, err := TestProxies(described, link, 2000, false, false)
		if err != nil {
			t.Fatal(err)
		}
		var results map[string]int32
		if err := json.Unmarshal([]byte(encoded), &results); err != nil {
			t.Fatal(err)
		}
		return results["p1"]
	}

	if delay := delayOf(); delay != delayRefused {
		t.Fatalf("a server outside the tunnel must be measured as described, got %d", delay)
	}
	if err := Apply(config, false, "", ""); err != nil {
		t.Fatal(err)
	}
	if delay := delayOf(); delay <= 0 {
		t.Fatalf("a loaded server must be measured through the tunnel, got %d", delay)
	}
	Shutdown()
	if delay := delayOf(); delay != delayRefused {
		t.Fatalf("after shutdown the server must be measured as described again, got %d", delay)
	}
}

func listenTCP(t *testing.T) net.Listener {
	listener, err := net.Listen("tcp", "127.0.0.1:0")
	if err != nil {
		t.Fatal(err)
	}
	t.Cleanup(func() { _ = listener.Close() })
	return listener
}

func freePort(t *testing.T) int {
	listener := listenTCP(t)
	port := listener.Addr().(*net.TCPAddr).Port
	_ = listener.Close()
	return port
}

func serveDNS(t *testing.T, name string, ip net.IP) int {
	conn, err := net.ListenPacket("udp", "127.0.0.1:0")
	if err != nil {
		t.Fatal(err)
	}
	server := &D.Server{PacketConn: conn, Handler: D.HandlerFunc(func(w D.ResponseWriter, request *D.Msg) {
		reply := new(D.Msg)
		reply.SetReply(request)
		for _, question := range request.Question {
			if question.Name == name && question.Qtype == D.TypeA {
				reply.Answer = append(reply.Answer, &D.A{
					Hdr: D.RR_Header{Name: name, Rrtype: D.TypeA, Class: D.ClassINET, Ttl: 60},
					A:   ip,
				})
			}
		}
		_ = w.WriteMsg(reply)
	})}
	go func() { _ = server.ActivateAndServe() }()
	t.Cleanup(func() { _ = server.Shutdown() })
	return conn.LocalAddr().(*net.UDPAddr).Port
}

func TestRunningOnlyMeasuresNothingOutsideTheTunnel(t *testing.T) {
	site := listenTCP(t)
	go http.Serve(site, http.HandlerFunc(func(w http.ResponseWriter, _ *http.Request) {
		w.WriteHeader(http.StatusNoContent)
	}))
	link := fmt.Sprintf("http://127.0.0.1:%d/", site.Addr().(*net.TCPAddr).Port)
	described := `[{"name":"p1","type":"direct"}]`
	delayOf := func(runningOnly bool) int32 {
		encoded, err := TestProxies(described, link, 2000, false, runningOnly)
		if err != nil {
			t.Fatal(err)
		}
		var results map[string]int32
		if err := json.Unmarshal([]byte(encoded), &results); err != nil {
			t.Fatal(err)
		}
		return results["p1"]
	}

	if delay := delayOf(false); delay <= 0 {
		t.Fatalf("a described server must be measured, got %d", delay)
	}
	if delay := delayOf(true); delay != delayFailed {
		t.Fatalf("a server outside the tunnel must fail when only running proxies count, got %d", delay)
	}
}

func TestADialTheSystemRefusesIsToldApartFromASilentServer(t *testing.T) {
	refused := &net.OpError{Op: "write", Net: "udp", Err: os.NewSyscallError("sendmsg", syscall.EPERM)}

	if got := delayOf(0, fmt.Errorf("dial p1: %w", refused)); got != delayAccessDenied {
		t.Fatalf("refused dial: got %d, want %d", got, delayAccessDenied)
	}
	if got := delayOf(0, context.DeadlineExceeded); got != delayTimedOut {
		t.Fatalf("timeout: got %d, want %d", got, delayTimedOut)
	}
	if got := delayOf(42, nil); got != 42 {
		t.Fatalf("answer: got %d, want 42", got)
	}
}

type failingProxy struct {
	kind     C.AdapterType
	failure  error
	failures int
	calls    int
}

func (p *failingProxy) probe(context.Context) (uint16, error) {
	p.calls++
	if p.calls <= p.failures {
		return 0, p.failure
	}
	return 42, nil
}

func TestAWireGuardServerIsAskedAgainWhileItsTunnelWarmsUp(t *testing.T) {
	proxy := &failingProxy{kind: C.WireGuard, failure: io.EOF, failures: 3}
	if delay, _ := measure(proxy.kind, 5000, proxy.probe); delay != 42 {
		t.Fatalf("got %d after %d calls, want 42", delay, proxy.calls)
	}
}

func TestAWireGuardServerThatNeverAnswersFailsWhenTheTimeRunsOut(t *testing.T) {
	proxy := &failingProxy{kind: C.WireGuard, failure: io.EOF, failures: 1 << 30}
	started := time.Now()
	if delay, _ := measure(proxy.kind, 600, proxy.probe); delay != delayDropped {
		t.Fatalf("got %d, want %d", delay, delayDropped)
	}
	if spent := time.Since(started); spent > 600*time.Millisecond+retryPause {
		t.Fatalf("took %v", spent)
	}
}

func TestOtherServersAreAskedOnceMoreAfterAFailure(t *testing.T) {
	proxy := &failingProxy{kind: C.Vless, failure: io.EOF, failures: 1}
	if delay, _ := measure(proxy.kind, 5000, proxy.probe); delay != 42 || proxy.calls != 2 {
		t.Fatalf("got %d after %d calls, want 42 after 2", delay, proxy.calls)
	}
}

func TestOtherServersGiveUpAfterTheSecondFailure(t *testing.T) {
	proxy := &failingProxy{kind: C.Vless, failure: io.EOF, failures: 1 << 30}
	delay, err := measure(proxy.kind, 5000, proxy.probe)
	if delay != delayDropped || proxy.calls != 2 || !errors.Is(err, io.EOF) {
		t.Fatalf("got %d (%v) after %d calls, want %d after 2", delay, err, proxy.calls, delayDropped)
	}
}

type answeringProxy struct {
	failures []error
	calls    int
}

func (p *answeringProxy) probe(context.Context) (uint16, error) {
	p.calls++
	return 0, p.failures[p.calls-1]
}

func TestARetryThatRunsOutOfTimeKeepsTheReasonOfTheFirstFailure(t *testing.T) {
	proxy := &answeringProxy{failures: []error{errors.New("unexpected status: 503 Service Unavailable"), context.DeadlineExceeded}}
	delay, err := measure(C.Vless, 5000, proxy.probe)
	if delay != delayServerError || !mentions(err, "503") {
		t.Fatalf("got %d (%v), want %d", delay, err, delayServerError)
	}
}

func TestARetryThatFailsOtherwiseTellsItsOwnReason(t *testing.T) {
	proxy := &answeringProxy{failures: []error{context.DeadlineExceeded, io.EOF}}
	if delay, _ := measure(C.Vless, 5000, proxy.probe); delay != delayDropped {
		t.Fatalf("got %d, want %d", delay, delayDropped)
	}
}

func TestAWireGuardServerWhoseNameDoesNotResolveIsNotAskedAgain(t *testing.T) {
	failure := &net.DNSError{Err: "no such host", Name: "wg.example", IsNotFound: true}
	proxy := &failingProxy{kind: C.WireGuard, failure: fmt.Errorf("dns resolve failed: %w", failure), failures: 1 << 30}
	if delay, _ := measure(proxy.kind, 5000, proxy.probe); delay != delayNoAddress || proxy.calls != 1 {
		t.Fatalf("got %d after %d calls, want %d after 1", delay, proxy.calls, delayNoAddress)
	}
}

func TestAWireGuardServerWhoseLookupTimesOutIsAskedAgain(t *testing.T) {
	proxy := &failingProxy{kind: C.WireGuard, failure: errors.New("dns resolve failed: all DNS requests failed, first error: i/o timeout"), failures: 2}
	if delay, _ := measure(proxy.kind, 5000, proxy.probe); delay != 42 {
		t.Fatalf("got %d after %d calls, want 42", delay, proxy.calls)
	}
}

func TestARejectedLoginIsNotAskedAgain(t *testing.T) {
	proxy := &failingProxy{kind: C.OpenVPN, failure: errors.New(openVpnLoginRejected), failures: 1 << 30}
	if delay, _ := measure(proxy.kind, 5000, proxy.probe); delay != delayLoginRejected || proxy.calls != 1 {
		t.Fatalf("got %d after %d calls, want %d after 1", delay, proxy.calls, delayLoginRejected)
	}
}

func TestAFailedTestTellsWhereItFailed(t *testing.T) {
	request := func(err error) error { return &url.Error{Op: "Head", URL: "https://example.com", Err: err} }
	dial := func(err error) error {
		return &net.OpError{Op: "dial", Net: "tcp", Err: os.NewSyscallError("connect", err)}
	}
	cases := map[string]struct {
		err  error
		want int32
	}{
		"no address":      {fmt.Errorf("%w: example.com", resolver.ErrIPNotFound), delayNoAddress},
		"lookup":          {&net.DNSError{Err: "no such host", Name: "example.com"}, delayNoAddress},
		"dns servers":     {errors.New("all DNS requests failed, first error: i/o timeout"), delayNoAddress},
		"deadline":        {request(context.DeadlineExceeded), delayTimedOut},
		"refused":         {dial(syscall.ECONNREFUSED), delayRefused},
		"no route":        {dial(syscall.EHOSTUNREACH), delayUnreachable},
		"network down":    {dial(syscall.ENETUNREACH), delayUnreachable},
		"closed":          {request(io.EOF), delayDropped},
		"reset":           {request(dial(syscall.ECONNRESET)), delayDropped},
		"canceled":        {fmt.Errorf("p1 connect error: %w", context.Canceled), delayTimedOut},
		"deadline text":   {errors.New("1.2.3.4:443 connect error: context deadline exceeded"), delayTimedOut},
		"canceled text":   {errors.New("1.2.3.4:443 connect error: context canceled"), delayTimedOut},
		"eof text":        {errors.New("1.2.3.4:443 connect error: EOF"), delayDropped},
		"refused text":    {errors.New("dial tcp 1.2.3.4:443: connect: connection refused"), delayRefused},
		"no route text":   {errors.New("dial tcp 1.2.3.4:443: connect: no route to host"), delayUnreachable},
		"ws closed":       {errors.New("ws closed: 1000"), delayDropped},
		"bad status":      {errors.New("xhttp packet-up download bad status: 503 Service Unavailable"), delayServerError},
		"status":          {errors.New("p1 connect error: unexpected status: 503 Service Unavailable"), delayServerError},
		"tls":             {errors.New("tls: handshake failure"), delayHandshakeFailed},
		"reality":         {errors.New("REALITY authentication failed"), delayHandshakeFailed},
		"something else":  {errors.New("socks5 auth failed"), delayFailed},
		"no delay at all": {nil, delayFailed},
	}
	for name, c := range cases {
		if got := delayOf(0, c.err); got != c.want {
			t.Errorf("%s: got %d, want %d", name, got, c.want)
		}
	}
}

func serverAnsweringOnly(answered int32, firstPause time.Duration) *httptest.Server {
	var requests atomic.Int32
	return httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		switch n := requests.Add(1); {
		case n == 1:
			time.Sleep(firstPause)
		case n > answered:
			<-r.Context().Done()
			return
		}
		w.WriteHeader(http.StatusNoContent)
	}))
}

func TestTheDelayIsTheRepeatedRequestOverTheOpenConnection(t *testing.T) {
	server := serverAnsweringOnly(2, 300*time.Millisecond)
	defer server.Close()

	delay, err := delayThrough(context.Background(), adapter.NewProxy(outbound.NewDirect()), server.URL)
	if err != nil || delay == 0 || delay >= 300 {
		t.Fatalf("got %d (%v), want the quick second answer", delay, err)
	}
}

func TestAServerThatIgnoresTheRepeatedRequestGetsTheTimeOfItsFirstAnswer(t *testing.T) {
	server := serverAnsweringOnly(1, 300*time.Millisecond)
	defer server.Close()
	ctx, cancel := context.WithTimeout(context.Background(), 10*time.Second)
	defer cancel()

	started := time.Now()
	delay, err := delayThrough(ctx, adapter.NewProxy(outbound.NewDirect()), server.URL)
	if err != nil || delay < 300 || delay > 1000 {
		t.Fatalf("got %d (%v), want the first answer's time", delay, err)
	}
	if spent := time.Since(started); spent > repeatLimit+time.Second {
		t.Fatalf("took %v, the repeated request must give up after %v", spent, repeatLimit)
	}
}
