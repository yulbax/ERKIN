package mihomocore

import (
	"context"
	"errors"
	"net/netip"
	"testing"
	"time"

	"github.com/metacubex/mihomo/component/resolver"
	"github.com/metacubex/mihomo/dns"
)

func TestTheFallbackResolversComeFromTheirOwnConfigKey(t *testing.T) {
	content := `{"mode":"rule","erkin-proxy-server-fallback":["system://","tls://dns.example","194.186.191.33","[2001:db8::1]:5353"]}`

	servers, err := serverNameFallbacks(content)
	if err != nil {
		t.Fatal(err)
	}
	want := []dns.NameServer{
		{Net: "system"},
		{Net: "tls", Addr: "dns.example:853"},
		{Addr: "194.186.191.33:53"},
		{Addr: "[2001:db8::1]:5353"},
	}
	if len(servers) != len(want) {
		t.Fatalf("got %v, want %v", servers, want)
	}
	for i := range want {
		if servers[i].Net != want[i].Net || servers[i].Addr != want[i].Addr {
			t.Fatalf("server %d: got %+v, want %+v", i, servers[i], want[i])
		}
	}
	if err := Validate(content, false); err != nil {
		t.Fatalf("the core rejects the config with the fallback key: %v", err)
	}
}

func TestAConfigWithoutTheKeyHasNoFallback(t *testing.T) {
	if servers, err := serverNameFallbacks(`{"mode":"rule"}`); err != nil || servers != nil {
		t.Fatalf("got %v (%v)", servers, err)
	}
}

type scriptedResolver struct {
	resolver.Resolver
	answer []netip.Addr
	err    error
	hang   bool
	asked  int
}

func (r *scriptedResolver) LookupIP(ctx context.Context, _ string) ([]netip.Addr, error) {
	r.asked++
	if r.hang {
		<-ctx.Done()
		return nil, ctx.Err()
	}
	return r.answer, r.err
}

var (
	publicAnswer = []netip.Addr{netip.MustParseAddr("192.0.2.1")}
	systemAnswer = []netip.Addr{netip.MustParseAddr("198.51.100.1")}
)

func TestTheSystemResolverIsNotAskedWhileThePublicOnesAnswer(t *testing.T) {
	system := &scriptedResolver{answer: systemAnswer}
	r := &fallbackResolver{Resolver: &scriptedResolver{answer: publicAnswer}, fallback: system, wait: time.Second}

	ips, err := r.LookupIP(context.Background(), "vpn.example")
	if err != nil || ips[0] != publicAnswer[0] || system.asked != 0 {
		t.Fatalf("got %v (%v), system asked %d times", ips, err, system.asked)
	}
}

func TestTheSystemResolverAnswersWhenThePublicOnesFail(t *testing.T) {
	r := &fallbackResolver{
		Resolver: &scriptedResolver{err: errors.New("dial udp 8.8.8.8:53: connect: network is unreachable")},
		fallback: &scriptedResolver{answer: systemAnswer},
		wait:     time.Second,
	}

	if ips, err := r.LookupIP(context.Background(), "vpn.example"); err != nil || ips[0] != systemAnswer[0] {
		t.Fatalf("got %v (%v)", ips, err)
	}
}

func TestSilentPublicResolversLeaveTimeForTheSystemOne(t *testing.T) {
	r := &fallbackResolver{Resolver: &scriptedResolver{hang: true}, fallback: &scriptedResolver{answer: systemAnswer}, wait: 100 * time.Millisecond}
	ctx, cancel := context.WithTimeout(context.Background(), time.Second)
	defer cancel()

	if ips, err := r.LookupIP(ctx, "vpn.example"); err != nil || ips[0] != systemAnswer[0] {
		t.Fatalf("got %v (%v)", ips, err)
	}
}
