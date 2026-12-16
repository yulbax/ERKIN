package mihomocore

import (
	"errors"
	"os"
	"path/filepath"
	"testing"

	"github.com/metacubex/mihomo/component/geodata"
	"github.com/metacubex/mihomo/component/geodata/router"
	C "github.com/metacubex/mihomo/constant"
	"google.golang.org/protobuf/proto"
)

func sites(t *testing.T, dir string, name string, entries map[string][]string) string {
	t.Helper()
	list := &router.GeoSiteList{}
	for code, domains := range entries {
		site := &router.GeoSite{CountryCode: code}
		for _, domain := range domains {
			site.Domain = append(site.Domain, &router.Domain{Type: router.Domain_Domain, Value: domain})
		}
		list.Entry = append(list.Entry, site)
	}
	return writeProto(t, dir, name, list)
}

func addresses(t *testing.T, dir string, name string, code string, ip []byte, prefix uint32) string {
	t.Helper()
	list := &router.GeoIPList{Entry: []*router.GeoIP{{CountryCode: code, Cidr: []*router.CIDR{{Ip: ip, Prefix: prefix}}}}}
	return writeProto(t, dir, name, list)
}

func writeProto(t *testing.T, dir string, name string, message proto.Message) string {
	t.Helper()
	data, err := proto.Marshal(message)
	if err != nil {
		t.Fatal(err)
	}
	path := filepath.Join(dir, name)
	if err := os.WriteFile(path, data, 0o644); err != nil {
		t.Fatal(err)
	}
	return path
}

func geoHome(t *testing.T) (home string, staging string) {
	t.Helper()
	home, staging = t.TempDir(), t.TempDir()
	C.SetHomeDir(home)
	return home, staging
}

func TestAGeoSiteDatabaseIsInstalledWithItsCodes(t *testing.T) {
	home, staging := geoHome(t)
	source := sites(t, staging, "geosite.download", map[string][]string{"RU": {"ya.ru"}, "category-ir": {"aparat.com"}, "cn": {"baidu.com"}})

	installed, err := InstallGeoData(source, GeoSiteBase)
	if err != nil {
		t.Fatal(err)
	}
	if installed.Codes != "category-ir\ncn\nru" || installed.Count != 3 {
		t.Fatalf("codes %q count %d", installed.Codes, installed.Count)
	}
	if _, err := os.Stat(filepath.Join(home, "GeoSite.dat")); err != nil {
		t.Fatal(err)
	}
}

func TestAGeoSiteDatabaseListsTheAttributesOfEachCode(t *testing.T) {
	_, staging := geoHome(t)
	ads := []*router.Domain_Attribute{{Key: "ads"}}
	list := &router.GeoSiteList{Entry: []*router.GeoSite{
		{CountryCode: "google", Domain: []*router.Domain{
			{Type: router.Domain_Domain, Value: "google.com"},
			{Type: router.Domain_Domain, Value: "googleadservices.com", Attribute: ads},
			{Type: router.Domain_Domain, Value: "doubleclick.net", Attribute: ads},
			{Type: router.Domain_Domain, Value: "google.cn", Attribute: []*router.Domain_Attribute{{Key: "!CN"}}},
		}},
		{CountryCode: "cn", Domain: []*router.Domain{{Type: router.Domain_Domain, Value: "baidu.com"}}},
	}}
	source := writeProto(t, staging, "geosite.download", list)

	installed, err := InstallGeoData(source, GeoSiteBase)
	if err != nil {
		t.Fatal(err)
	}
	if installed.Codes != "cn\ngoogle\ngoogle@!cn\ngoogle@ads" || installed.Count != 4 {
		t.Fatalf("codes %q count %d", installed.Codes, installed.Count)
	}
}

func TestADamagedDatabaseKeepsTheInstalledOne(t *testing.T) {
	home, staging := geoHome(t)
	good := sites(t, staging, "good", map[string][]string{"ru": {"ya.ru"}, "cn": {"baidu.com"}})
	if _, err := InstallGeoData(good, GeoSiteBase); err != nil {
		t.Fatal(err)
	}
	data, _ := os.ReadFile(good)
	damaged := filepath.Join(staging, "damaged")
	if err := os.WriteFile(damaged, data[:len(data)-3], 0o644); err != nil {
		t.Fatal(err)
	}

	if _, err := InstallGeoData(damaged, GeoSiteBase); !errors.Is(err, errGeoDataCorrupt) {
		t.Fatalf("got %v", err)
	}
	kept, _ := os.ReadFile(filepath.Join(home, "GeoSite.dat"))
	if string(kept) != string(data) {
		t.Fatal("the installed database was replaced by a damaged one")
	}
}

func TestAnAddressOfImpossibleLengthIsNotAGeoIPDatabase(t *testing.T) {
	_, staging := geoHome(t)
	source := addresses(t, staging, "geoip", "ru", []byte{10, 0, 0}, 8)

	if _, err := InstallGeoData(source, GeoIPBase); !errors.Is(err, errGeoDataWrongKind) {
		t.Fatalf("got %v", err)
	}
}

func TestAnEmptyFileIsNoDatabase(t *testing.T) {
	_, staging := geoHome(t)
	empty := filepath.Join(staging, "empty")
	if err := os.WriteFile(empty, nil, 0o644); err != nil {
		t.Fatal(err)
	}

	if _, err := InstallGeoData(empty, GeoIPBase); !errors.Is(err, errGeoDataEmpty) {
		t.Fatalf("got %v", err)
	}
}

func TestSomethingElseIsNoASNDatabase(t *testing.T) {
	_, staging := geoHome(t)
	source := addresses(t, staging, "asn", "ru", []byte{10, 0, 0, 0}, 8)

	if _, err := InstallGeoData(source, ASNBase); !errors.Is(err, errGeoDataCorrupt) {
		t.Fatalf("got %v", err)
	}
}

func TestADatabaseTheCoreWouldDeleteIsRefused(t *testing.T) {
	_, staging := geoHome(t)
	source := sites(t, staging, "geosite", map[string][]string{"ru": {"ya.ru"}})

	if _, err := InstallGeoData(source, GeoSiteBase); !errors.Is(err, errGeoDataWrongKind) {
		t.Fatalf("got %v", err)
	}
}

func TestAnUnknownBaseIsRefused(t *testing.T) {
	_, staging := geoHome(t)
	source := sites(t, staging, "geosite", map[string][]string{"ru": {"ya.ru"}})

	if _, err := InstallGeoData(source, "country"); !errors.Is(err, errGeoDataBase) {
		t.Fatalf("got %v", err)
	}
}

func TestAConfigNeedingAMissingDatabaseIsRefusedWithoutDownloading(t *testing.T) {
	home, _ := geoHome(t)
	config := `{"rules":["GEOSITE,ru,DIRECT","MATCH,DIRECT"]}`

	if err := Validate(config, false); err == nil {
		t.Fatal("a config with a geosite rule was accepted without the database")
	}
	entries, _ := os.ReadDir(home)
	for _, entry := range entries {
		if entry.Name() == "GeoSite.dat" {
			t.Fatal("the core fetched the database on its own")
		}
	}
}

func TestAReplacedDatabaseIsUsedWithoutReloadingTheConfig(t *testing.T) {
	_, staging := geoHome(t)
	first := sites(t, staging, "first", map[string][]string{"ru": {"old.ru"}, "cn": {"baidu.com"}})
	if _, err := InstallGeoData(first, GeoSiteBase); err != nil {
		t.Fatal(err)
	}
	if err := Validate(`{"rules":["GEOSITE,ru,DIRECT","MATCH,DIRECT"]}`, false); err != nil {
		t.Fatal(err)
	}
	second := sites(t, staging, "second", map[string][]string{"ru": {"new.ru"}, "cn": {"baidu.com"}})
	if _, err := InstallGeoData(second, GeoSiteBase); err != nil {
		t.Fatal(err)
	}

	matcher, err := geodata.LoadGeoSiteMatcher("ru")
	if err != nil {
		t.Fatal(err)
	}
	if !matcher.ApplyDomain("new.ru") || matcher.ApplyDomain("old.ru") {
		t.Fatal("the rule still matches the replaced database")
	}
}
