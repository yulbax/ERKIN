package mihomocore

import (
	"bufio"
	"encoding/binary"
	"errors"
	"io"
	"os"
	"path/filepath"
	"slices"
	"strings"
	"sync"

	"github.com/metacubex/mihomo/component/geodata"
	"github.com/metacubex/mihomo/component/geodata/router"
	"github.com/metacubex/mihomo/component/mmdb"
	"github.com/metacubex/mihomo/config"
	C "github.com/metacubex/mihomo/constant"
	"github.com/oschwald/maxminddb-golang"
	"google.golang.org/protobuf/proto"
)

const (
	GeoSiteBase     = "geosite"
	GeoIPBase       = "geoip"
	ASNBase         = "asn"
	geoDataLoader   = "memconservative"
	geoDataMaxBytes = 128 << 20
	geoDataFileMode = 0o644
	geoEntryTag     = 0x0a
	geoCodeLimit    = 256
	asnMarker       = "ASN"
	geoCodeJoint    = "\n"
	geoAttribute    = "@"
	verifiedCode    = "cn"
)

var (
	errGeoDataCorrupt   = errors.New("corrupt")
	errGeoDataEmpty     = errors.New("empty")
	errGeoDataTooLarge  = errors.New("too-large")
	errGeoDataWrongKind = errors.New("wrong-kind")
	errGeoDataNotAFile  = errors.New("not-a-list")
	errGeoDataBase      = errors.New("unknown geodata base")
	geoDataInstall      sync.Mutex
)

type GeoData struct {
	Codes string
	Count int64
}

type geoBase struct {
	path  func() string
	check func(path string) ([]string, error)
	swap  func(install func() error) error
}

var geoBases = map[string]geoBase{
	GeoSiteBase: {
		path:  func() string { return C.Path.GeoSite() },
		check: func(path string) ([]string, error) { return geoCodes(path, siteCode) },
		swap: func(install func() error) error {
			defer geodata.ClearGeoSiteCache()
			return install()
		},
	},
	GeoIPBase: {
		path:  func() string { return C.Path.GeoIP() },
		check: func(path string) ([]string, error) { return geoCodes(path, ipCode) },
		swap: func(install func() error) error {
			defer geodata.ClearGeoIPCache()
			return install()
		},
	},
	ASNBase: {
		path:  func() string { return C.Path.ASN() },
		check: checkASN,
		swap: func(install func() error) error {
			if geodata.ASNEnable() {
				_ = mmdb.ASNInstance().Reader.Close()
			}
			defer mmdb.ReloadASN()
			return install()
		},
	},
}

func InstallGeoData(source string, base string) (*GeoData, error) {
	kind, known := geoBases[base]
	if !known {
		return nil, errGeoDataBase
	}
	info, err := os.Stat(source)
	if err != nil {
		return nil, err
	}
	if !info.Mode().IsRegular() {
		return nil, errGeoDataNotAFile
	}
	if info.Size() > geoDataMaxBytes {
		return nil, errGeoDataTooLarge
	}
	codes, err := kind.check(source)
	if err != nil {
		return nil, err
	}
	if codes != nil && !slices.Contains(codes, verifiedCode) {
		return nil, errGeoDataWrongKind
	}
	geoDataInstall.Lock()
	defer geoDataInstall.Unlock()
	target := kind.path()
	temp := target + ".import"
	if err := copyFile(source, temp); err != nil {
		_ = os.Remove(temp)
		return nil, err
	}
	err = kind.swap(func() error { return os.Rename(temp, target) })
	if err != nil {
		_ = os.Remove(temp)
		return nil, err
	}
	return &GeoData{Codes: strings.Join(codes, geoCodeJoint), Count: int64(len(codes))}, nil
}

func pinGeoData(raw *config.RawConfig) {
	raw.GeodataMode = true
	raw.GeodataLoader = geoDataLoader
	raw.GeoAutoUpdate = false
	raw.GeoXUrl = config.RawGeoXUrl{}
	geodata.SetGeodataMode(true)
	geodata.SetLoader(geoDataLoader)
	geodata.SetGeoIpUrl("")
	geodata.SetGeoSiteUrl("")
	geodata.SetMmdbUrl("")
	geodata.SetASNUrl("")
}

func copyFile(source string, target string) error {
	if err := os.MkdirAll(filepath.Dir(target), ruleSetDirMode); err != nil {
		return err
	}
	input, err := os.Open(source)
	if err != nil {
		return err
	}
	defer input.Close()
	output, err := os.OpenFile(target, os.O_CREATE|os.O_WRONLY|os.O_TRUNC, geoDataFileMode)
	if err != nil {
		return err
	}
	if _, err := io.Copy(output, input); err != nil {
		_ = output.Close()
		return err
	}
	return output.Close()
}

func siteCode(entry []byte) ([]string, error) {
	var site router.GeoSite
	if err := proto.Unmarshal(entry, &site); err != nil {
		return nil, errGeoDataCorrupt
	}
	codes := []string{site.CountryCode}
	for _, domain := range site.Domain {
		for _, attribute := range domain.Attribute {
			key := strings.ToLower(strings.TrimSpace(attribute.GetKey()))
			if key != "" && !strings.Contains(key, geoAttribute) {
				codes = append(codes, site.CountryCode+geoAttribute+key)
			}
		}
	}
	return codes, nil
}

func ipCode(entry []byte) ([]string, error) {
	var ip router.GeoIP
	if err := proto.Unmarshal(entry, &ip); err != nil {
		return nil, errGeoDataCorrupt
	}
	for _, cidr := range ip.Cidr {
		if size := len(cidr.Ip); size != 4 && size != 16 {
			return nil, errGeoDataWrongKind
		}
	}
	return []string{ip.CountryCode}, nil
}

func geoCodes(path string, decode func([]byte) ([]string, error)) ([]string, error) {
	file, err := os.Open(path)
	if err != nil {
		return nil, err
	}
	defer file.Close()
	info, err := file.Stat()
	if err != nil {
		return nil, err
	}
	reader := bufio.NewReader(file)
	var codes []string
	for {
		tag, err := reader.ReadByte()
		if errors.Is(err, io.EOF) {
			break
		}
		if err != nil || tag != geoEntryTag {
			return nil, errGeoDataCorrupt
		}
		length, err := binary.ReadUvarint(reader)
		if err != nil || length > uint64(info.Size()) {
			return nil, errGeoDataCorrupt
		}
		entry := make([]byte, length)
		if _, err := io.ReadFull(reader, entry); err != nil {
			return nil, errGeoDataCorrupt
		}
		decoded, err := decode(entry)
		if err != nil {
			return nil, err
		}
		for _, code := range decoded {
			code = strings.ToLower(strings.TrimSpace(code))
			if code == "" || len(code) > geoCodeLimit || strings.ContainsAny(code, geoCodeJoint) {
				return nil, errGeoDataCorrupt
			}
			codes = append(codes, code)
		}
	}
	if len(codes) == 0 {
		return nil, errGeoDataEmpty
	}
	slices.Sort(codes)
	return slices.Compact(codes), nil
}

func checkASN(path string) ([]string, error) {
	reader, err := maxminddb.Open(path)
	if err != nil {
		return nil, errGeoDataCorrupt
	}
	defer reader.Close()
	if !strings.Contains(strings.ToUpper(reader.Metadata.DatabaseType), asnMarker) {
		return nil, errGeoDataWrongKind
	}
	if err := reader.Verify(); err != nil {
		return nil, errGeoDataCorrupt
	}
	return nil, nil
}
