#!/usr/bin/env bash
# Usage:
#   firmware-publish.sh check   <merged.bin>   -> only verify the image
#   firmware-publish.sh publish <merged.bin>   -> verify, copy to docs/, rewrite docs/manifest.json
set -eu
MODE="${1:?mode: check|publish}"
BIN="${2:?path to merged .bin}"

python3 - "$BIN" <<'PY'
import sys, struct
d = open(sys.argv[1], 'rb').read()
err = []
if len(d) < 500_000:            err.append(f"image too small ({len(d)} bytes)")
if d[0] != 0xE9:                err.append("no ESP bootloader header (0xE9) at offset 0")
if d[0x8000:0x8002] != b'\xaa\x50': err.append("no partition table at 0x8000")
else:
    names = []
    for i in range(0x8000, 0x8000 + 0xC00, 32):
        e = d[i:i+32]
        if e[:2] != b'\xaa\x50': break
        names.append(e[12:28].split(b'\0')[0].decode())
    for need in ("app0", "spiffs"):
        if need not in names: err.append(f"partition '{need}' missing (found: {names})")
if d[0x10000] != 0xE9:          err.append("no application image at 0x10000")
if err:
    print("::error::Firmware check failed: " + "; ".join(err)); sys.exit(1)
print(f"Firmware image OK ({len(d)} bytes)")
PY

[ "$MODE" = "publish" ] || exit 0

mkdir -p docs
cp "$BIN" docs/KlicLink_C3_Full.bin
python3 - <<'PY'
import json, os, subprocess, datetime
path = "docs/manifest.json"
m = json.load(open(path)) if os.path.exists(path) else {}
sha = os.environ.get("GITHUB_SHA", "")[:7] or "local"
m.setdefault("name", "KlicLink ESP32-C3 Firmware Flasher")
m["version"] = datetime.date.today().isoformat() + "-" + sha
m["new_install_prompt_erase"] = False
# One merged image, written at flash offset 0 (that is what the web flasher needs)
m["builds"] = [{"chipFamily": "ESP32-C3",
                "parts": [{"path": "KlicLink_C3_Full.bin", "offset": 0}]}]
json.dump(m, open(path, "w"), indent=2, ensure_ascii=False)
open(path, "a").write("\n")
print("manifest.json rewritten, version", m["version"])
PY
