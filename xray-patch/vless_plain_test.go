package conf_test

import (
	"encoding/json"
	"strings"
	"testing"

	. "github.com/xtls/xray-core/infra/conf"
)

// 4G VPN: build-libv2ray.sh copies this file into the patched Xray-core and runs it before building.
func TestVlessWithoutTLSIsAllowed(t *testing.T) {
	const header = `,"tcpSettings":{"header":{"type":"http","request":{"path":["/"],"headers":{"Host":["example.com"]}}}}`
	build := func(protocol, address, settings, transport string) error {
		config := new(OutboundDetourConfig)
		raw := `{"protocol":"` + protocol + `","settings":{"address":"` + address + `","port":80,` + settings +
			`},"streamSettings":{"network":"tcp","security":"none"` + transport + `}}`
		if err := json.Unmarshal([]byte(raw), config); err != nil {
			t.Fatal(err)
		}
		_, err := config.Build()
		return err
	}
	const vless = `"id":"27848739-7e62-4138-9fd3-098a63964b6b","encryption":"none"`
	for _, address := range []string{"203.0.113.10", "vpn.example.com"} {
		for _, transport := range []string{"", header} {
			if err := build("vless", address, vless, transport); err != nil {
				t.Errorf("VLESS without TLS to %s refused: %v", address, err)
			}
		}
	}
	// Only the VLESS check is switched off.
	if err := build("trojan", "203.0.113.10", `"password":"x"`, ""); err == nil || !strings.Contains(err.Error(), "without TLS") {
		t.Errorf("Trojan without TLS must still be refused, got: %v", err)
	}
}
