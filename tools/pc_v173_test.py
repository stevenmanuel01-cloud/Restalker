"""v173 checks (run from the program folder copy): the project's new home - every file the program reads from it has two
addresses, and the second (Restalker's own permanent address) is used when the first does not answer."""
import os, sys, json, tempfile, re, glob
PC = sys.argv[1] if len(sys.argv) > 1 else os.environ.get("RK_PC", "/home/claude/work/pc")
sys.path.insert(0, PC)
work = tempfile.mkdtemp(prefix="v173_")
os.chdir(work)
os.environ["RK_TEST_NOEXIT"] = "1"
N = [0, 0]


def ok(name, cond, extra=""):
    N[0 if cond else 1] += 1
    print(("PASS " if cond else "FAIL ") + name + ((" - " + str(extra)[:300]) if (extra and not cond) else ""))


import home
w = home.ways("mobile/catalog.json")
ok("H1 two addresses, the home first, then the permanent one", len(w) == 2 and w[0] == home.RAW + "mobile/catalog.json" and w[1] == home.FORWARD + "mobile/catalog.json" and all(u.startswith("https://") for u in w), w)
ok("H2 they are on different hosts", w[0].split("/")[2] != w[1].split("/")[2], w)
asked = []


def g1(u): asked.append(u); return '{"products": []}'
ok("H3 the home answers: the second address is not asked", home.fetch("mobile/catalog.json", g1) == '{"products": []}' and len(asked) == 1, asked)
asked.clear()


def g2(u):
    asked.append(u)
    if u.startswith(home.RAW): raise OSError("HTTP 404")
    return '{"ok": 1}'
ok("H4 the home does not answer: the permanent address is used", home.fetch("mobile/catalog.json", g2) == '{"ok": 1}' and len(asked) == 2, asked)
ok("H5 an error page that says 200 is not the file", home.fetch("mobile/catalog.json", lambda u: "<html>404</html>" if u.startswith(home.RAW) else '{"ok": 2}') == '{"ok": 2}')
try:
    home.fetch("mobile/catalog.json", lambda u: (_ for _ in ()).throw(OSError("no internet"))); r = False
except OSError:
    r = True
ok("H6 both fail: the failure is raised (as one read did)", r)
ok("H7 the second address of a home file", home.other_way(home.RAW + "notices.json?t=5") == home.FORWARD + "notices.json?t=5" and home.other_way("https://example.com/x.json") is None)

# every place the program names its home uses the new one - nothing names the old home any more
old = []
for f in glob.glob(os.path.join(PC, "*.py")) + glob.glob(os.path.join(PC, "*", "*.js")) + glob.glob(os.path.join(PC, "*", "*.json")) + glob.glob(os.path.join(PC, "*.bat")) + glob.glob(os.path.join(PC, "*.txt")):
    if "stevenmanuel01" in open(f, encoding="utf-8", errors="replace").read(): old.append(os.path.basename(f))
ok("A1 no file names the old home", not old, old)
import updater, mobile_news, crowd, app
ok("A2 the update notes: the new home, with the permanent address behind each", updater.UPDATE_URL == home.RAW + "latest.json" and updater.BETA_URL == home.RAW + "beta.json"
   and updater.RELAY_NOTE[updater.UPDATE_URL].endswith("/dl/pc/latest.json") and updater.RELAY_NOTE[updater.BETA_URL].endswith("/dl/pc/beta.json"))
ok("A3 the app's news and the notices: the new home", mobile_news.URL == home.RAW + "mobile/latest.json" and mobile_news.NOTICES_URL == home.RAW + "notices.json" and mobile_news.LINK_OK.startswith(home.RELEASES))
ok("A4 help and share links: the new home", app.HELP_URL.startswith(home.SITE) and app.SHARE_URL.startswith(home.SITE))

# the update note: the home first, the permanent address when it fails (the program's own reader, stubbed)
calls = []


def fake(url, limit, timeout):
    calls.append(url)
    if url.startswith(home.RAW): raise OSError("HTTP 404")
    return json.dumps({"version": "v999", "url": "https://example.com/x.zip", "sha256": "a" * 64}).encode()
keep = updater.FETCH; updater.FETCH = fake
try:
    b = updater._note(updater.UPDATE_URL + "?t=1")
    ok("U1 the update note comes by the permanent address when the home fails", json.loads(b)["version"] == "v999" and len(calls) == 2 and calls[1].startswith("https://restalker-relay.") and calls[1].endswith("/dl/pc/latest.json?t=1"), calls)
finally:
    updater.FETCH = keep

# the app's news (mobile_news._fetch): same rule
import urllib.request
seen = []


class R:
    def __init__(s, b): s.b = b
    def read(s, *a): return s.b
    def __enter__(s): return s
    def __exit__(s, *a): return False


def fake_open(req, timeout=0):
    u = req.full_url; seen.append(u)
    if u.startswith(home.RAW): raise OSError("HTTP 404")
    return R(json.dumps({"code": 57, "version": "1.1.20"}).encode())
keep = urllib.request.urlopen; urllib.request.urlopen = fake_open
try:
    d = mobile_news._fetch()
    ok("M1 the app's release note comes by the permanent address when the home fails", d.get("code") == 57 and len(seen) == 2 and seen[1].startswith(home.FORWARD + "mobile/latest.json?t="), seen)
    seen.clear()
    d = mobile_news._fetch(mobile_news.NOTICES_URL)
    ok("M2 ... and the notices", len(seen) == 2 and seen[1].startswith(home.FORWARD + "notices.json?t="), seen)
    seen.clear()
    cat = app._fetch_central_list.__wrapped__() if hasattr(app._fetch_central_list, "__wrapped__") else None
finally:
    urllib.request.urlopen = keep

# the central list (the PC's "Add preloaded products" and the shared-products list)
keep = home._get
home._get = lambda u, timeout=25: (_ for _ in ()).throw(OSError("HTTP 404")) if u.startswith(home.RAW) else json.dumps({"products": [{"a": "B0TEST0001", "n": "Box", "k": "box", "sx": []}]})
try:
    data = app._fetch_central_list()
    ok("C1 the central list comes by the permanent address when the home fails", any(p.get("a") == "B0TEST0001" for p in data.get("products") or []), str(data)[:200])
finally:
    home._get = keep
crowd._cat["at"] = 0; crowd._cat["asins"] = set()
a = crowd._catalog(http=lambda u, timeout=25: (_ for _ in ()).throw(OSError("404")) if u.startswith(home.RAW) else json.dumps({"products": [{"a": "B0TEST0002"}]}))
ok("C2 ... and the shared-products list", "B0TEST0002" in (a or set()), a)

# the app's release note must name a file of the project itself (any project name under Restalker's organisation)
src = open(os.path.join(PC, "mobile_news.py"), encoding="utf-8").read()
m = re.search(r're\.fullmatch\(r"(https://github\\\.com/Restalker-app/[^"]+)", apk\)', src)
rx = m.group(1) if m else None
good = ["https://github.com/Restalker-app/app/releases/download/mobile-v1.1.20/restalker-mobile-1.1.20.apk", "https://github.com/Restalker-app/Restalker/releases/download/mobile-v1.2/restalker-mobile-1.2.apk"]
bad = ["https://github.com/someone/app/releases/download/mobile-v1.1.20/restalker-mobile-1.1.20.apk", "https://github.com/Restalker-app.evil.example/app/releases/download/mobile-v1.1.20/restalker-mobile-1.1.20.apk",
       "https://github.com/Restalker-app/app/releases/download/mobile-v1.1.20/x.exe", "http://github.com/Restalker-app/app/releases/download/mobile-v1.1.20/restalker-mobile-1.1.20.apk",
       "https://github.com/stevenmanuel01-cloud/Restalker/releases/download/mobile-v1.1.20/restalker-mobile-1.1.20.apk"]
ok("N1 only a release of the project itself is named to the user", bool(rx) and all(re.fullmatch(rx, g) for g in good) and not any(re.fullmatch(rx, b) for b in bad), rx)

# versions: every program file says v173
ok("V1 every file is v173", app.KIT_VERSION == "v173" and home.VERSION == "v173" and all(v == "v173" for v in app.file_versions().values()), {k: v for k, v in app.file_versions().items() if v != "v173"})
print(f"\n{N[0]} passed, {N[1]} failed")
sys.exit(1 if N[1] else 0)
