#!/usr/bin/env python3
"""Signs the central settings (mobile/central.json -> mobile/central.signed) with Restalker's key.
usage: central_sign.py <private key .pem> [settings file] [signed file]
The apps take only a file signed by this key (android core/Central.kt); the key itself is never in the project."""
import base64, json, subprocess, sys, pathlib
key = sys.argv[1]
src = pathlib.Path(sys.argv[2] if len(sys.argv) > 2 else "mobile/central.json")
out = pathlib.Path(sys.argv[3] if len(sys.argv) > 3 else "mobile/central.signed")
text = src.read_text(encoding="utf-8")
d = json.loads(text)
assert d.get("v") == 1 and isinstance(d.get("n"), int) and d["n"] >= 0, "v must be 1 and n a whole number"
old = json.loads(json.loads(out.read_text())["d"])["n"] if out.exists() else -1
assert d["n"] >= old, f"n must not go back (the signed file has {old})"
allowed = {"v", "n", "num", "off", "stores", "trackers", "tracker_words", "master", "note"}
assert set(d) <= allowed, f"unknown keys: {set(d) - allowed}"
sig = subprocess.run(["openssl", "dgst", "-sha256", "-sign", key], input=text.encode("utf-8"), capture_output=True, check=True).stdout
out.write_text(json.dumps({"d": text, "s": base64.b64encode(sig).decode()}) + "\n", encoding="utf-8")
print(f"signed: number {d['n']}, {len(text)} letters -> {out}")
