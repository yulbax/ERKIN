package mihomocore

import (
	"context"
	"encoding/json"
	"fmt"
	"io"
	"net"
	"net/http"
	"net/url"
	"os"
	"strconv"
	"strings"
	"syscall"
	"testing"
	"time"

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

	if delay := delayOf(); delay != delayFailed {
		t.Fatalf("a server outside the tunnel must be measured as described, got %d", delay)
	}
	if err := Apply(config, false, "", ""); err != nil {
		t.Fatal(err)
	}
	if delay := delayOf(); delay <= 0 {
		t.Fatalf("a loaded server must be measured through the tunnel, got %d", delay)
	}
	Shutdown()
	if delay := delayOf(); delay != delayFailed {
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
	if got := delayOf(0, context.DeadlineExceeded); got != delayFailed {
		t.Fatalf("timeout: got %d, want %d", got, delayFailed)
	}
	if got := delayOf(42, nil); got != 42 {
		t.Fatalf("answer: got %d, want 42", got)
	}
}
