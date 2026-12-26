#!/bin/bash
# 4G VPN: builds V2rayNG/app/libs/libv2ray.aar from the AndroidLibXrayLite submodule, like that
# project's own workflow, with one change to Xray-core: VLESS without TLS is allowed on public
# servers (upstream refuses the whole configuration). Needs Go, ANDROID_HOME and the Android SDK.
set -euo pipefail

root="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)"
ndk=29.0.14206865 # NDK used by AndroidLibXrayLite/.github/workflows/main.yml
patched="$root/xray-patched"

yes | "$ANDROID_HOME/cmdline-tools/latest/bin/sdkmanager" --channel=0 --install "ndk;$ndk" > /dev/null || true
export ANDROID_NDK_HOME="$ANDROID_HOME/ndk/$ndk"
test -d "$ANDROID_NDK_HOME"

cd "$root/AndroidLibXrayLite"
xray_version="$(go list -m -f '{{.Version}}' github.com/xtls/xray-core)"
mobile_version="$(go list -m -f '{{.Version}}' golang.org/x/mobile)"
echo "Xray-core $xray_version, gomobile $mobile_version"

rm -rf -- "$patched"
cp -r "$(go mod download -json "github.com/xtls/xray-core@$xray_version" | jq -r .Dir)" "$patched"
chmod -R u+w "$patched"

check='if requiresTransportSecurity(&vlessCfg.Address) {'
file="$patched/infra/conf/xray.go"
if [[ "$(grep -cF "$check" "$file")" != 1 ]]; then
    echo "::error::Xray-core changed its VLESS transport security check; update build-libv2ray.sh"
    exit 1
fi
sed -i 's/if requiresTransportSecurity(&vlessCfg\.Address) {/if false \&\& requiresTransportSecurity(\&vlessCfg.Address) {/' "$file"
cp "$root/xray-patch/vless_plain_test.go" "$patched/infra/conf/"
(cd "$patched" && go test ./infra/conf -run '^TestVlessWithoutTLSIsAllowed$' -count=1 -v)

go install "golang.org/x/mobile/cmd/gomobile@$mobile_version" "golang.org/x/mobile/cmd/gobind@$mobile_version"
export PATH="$PATH:$(go env GOPATH)/bin"
go mod edit -replace "github.com/xtls/xray-core=$patched"
mkdir -p assets data
bash gen_assets.sh download
cp -v data/*.dat assets/
gomobile init
go mod tidy
gomobile bind -v -androidapi 24 -trimpath -ldflags='-s -w -buildid= -checklinkname=0' ./
mkdir -p "$root/V2rayNG/app/libs"
cp -v libv2ray.aar "$root/V2rayNG/app/libs/"
