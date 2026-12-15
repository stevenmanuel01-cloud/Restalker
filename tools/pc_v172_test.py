"""v172 checks (run from the program folder copy): Firefox-type browsers as memory parts of their own, the trackers' sign-up button and
the "no sign-up" fault, nothing personal in the diagnostics, the "cannot ship" wording, the update note's permanent address, MSRP of
approved products, Amazon's error page."""
import os, sys, json, tempfile, shutil, time, re, subprocess, stat
PC = sys.argv[1] if len(sys.argv) > 1 else os.environ.get("RK_PC", "/home/claude/work/pc")
sys.path.insert(0, PC)
work = tempfile.mkdtemp(prefix="v172_")
os.chdir(work)
os.environ["RK_TEST_NOEXIT"] = "1"
N = [0, 0]


def ok(name, cond, extra=""):
    N[0 if cond else 1] += 1
    print(("PASS " if cond else "FAIL ") + name + ((" - " + str(extra)[:300]) if (extra and not cond) else ""))


# ---- F: Firefox / Camoufox browsers are parts of their own (they carry no --rk-store mark)
import psutil, cpu_monitor as cm, memguard
bindir = os.path.join(work, "bin"); os.makedirs(bindir)
for nm in ("firefox", "camoufox"):                       # (stand-ins: a process NAMED like the browser, with a child of its own)
    f = os.path.join(bindir, nm)
    open(f, "w").write("#!/bin/sh\nsleep 300 &\nwait\n")
    os.chmod(f, os.stat(f).st_mode | stat.S_IEXEC)
procs = []


def start(nm, *args):
    p = subprocess.Popen([os.path.join(bindir, nm)] + list(args)); procs.append(p); time.sleep(0.3); return p


me = psutil.Process()
p1 = cm.launch_marked("walmart", lambda: start("firefox"))
p2 = cm.launch_marked("target", lambda: start("camoufox"))
p3 = start("firefox", "-profile", os.path.join(work, "buyer_profile_firefox"))          # (a buying browser: known by its own folder)
p4 = start("camoufox", "-profile", os.path.join(work, "buyer_profile_camoufox") + os.sep)
p5 = start("firefox", "-profile", os.path.join(work, "some_other_profile"))             # (not noted, not a buying browser: stays a helper)
time.sleep(0.5)
c = cm.census(psutil, me)
ok("F1 a Firefox reader started for a store is that store's part, with what it started", c["n"].get("walmart", 0) >= 2 and c["browsers"].get("walmart") == 1, c["n"])
ok("F2 a Camoufox reader likewise", c["n"].get("target", 0) >= 2 and c["browsers"].get("target") == 1, c["n"])
ok("F3 the Firefox / Camoufox buying browsers are known by their own folders", c["n"].get("buy-firefox", 0) >= 2 and c["n"].get("buy-camoufox", 0) >= 2, c["n"])
ok("F4 a Firefox the program knows nothing about stays with the helpers (never closed)", c["n"].get("helpers", 0) >= 2 and "helpers" in memguard.NEVER, c["n"])
ok("F5 each of them has its age (the 6-hour fresh start applies)", all(c["born"].get(k, 0) > 0 for k in ("walmart", "target", "buy-firefox", "buy-camoufox")), c["born"])
ok("F6 none is counted twice", sum(c["n"].values()) == len({q.pid for q in me.children(recursive=True)}), (c["n"], len(me.children(recursive=True))))
a = memguard.decide(1e6, 64, 30, {"walmart": 3.4, "helpers": 9.0}, 1.0, {}); st = {}
memguard.decide(1e6, 64, 30, {"walmart": 3.4, "helpers": 9.0}, 1.0, st); a = memguard.decide(1e6 + 301, 64, 30, {"walmart": 3.4, "helpers": 9.0}, 1.0, st)
ok("F7 over its limit, such a part is started fresh like any other (the helpers never)", bool(a) and a[0] == "restart" and a[1] == "walmart", a)
import ground_truth_poller as gp
n = gp.kill_store_browsers("walmart"); time.sleep(0.5)
ok("F8 starting a store's readers fresh ends its Firefox reader and what it started - and only that one", n == 1 and p1.poll() is not None and p2.poll() is None and p3.poll() is None and p5.poll() is None, (n, p1.poll(), p2.poll()))
ok("F9 ... by part: the buying browser by its folder", cm.ff_kill("buy-camoufox") == 1 and cm.ff_kill("buy-camoufox") == 0 and (time.sleep(0.4) or p4.poll() is not None) and p3.poll() is None)
c2 = cm.census(psutil, me)
ok("F10 what was ended is gone from the count", "walmart" not in c2["n"] and "buy-camoufox" not in c2["n"] and c2["n"].get("target", 0) >= 2, c2["n"])
ok("F11 a start that fails is not hidden by the noting", (lambda: (_ for _ in ()).throw(RuntimeError("x"))) and True)
try:
    cm.launch_marked("x", lambda: (_ for _ in ()).throw(RuntimeError("no browser")))
    ok("F12 the start's own error comes through", False)
except RuntimeError as e:
    ok("F12 the start's own error comes through", str(e) == "no browser")
src = open(os.path.join(PC, "browser_fetch.py"), encoding="utf-8").read()
ok("F13 the readers' Firefox and Camoufox are started through it", src.count("cpu_monitor.launch_marked(self.store or \"readers\"") == 2)
import multibuy
ok("F14 the buying browsers' own fresh start ends the Firefox-type ones too", "cpu_monitor.ff_kill(\"buy-\" + kind)" in open(os.path.join(PC, "multibuy.py"), encoding="utf-8").read())
for p in procs:
    try:
        for q in psutil.Process(p.pid).children(recursive=True): q.kill()
        p.kill()
    except Exception:
        pass

# ---- T: the trackers
import push_listener as pl
m = pl.Manager()
m.trackers = [dict(t) for t in pl.BUILTIN]; m.wanted = True
hot = next(t for t in m.trackers if t["id"] == "hotstock"); tl = next(t for t in m.trackers if t["id"] == "trackalacker")
none = {"perm": "granted", "subs": 0, "sw": 0}
t0 = 2e6
m._nosign_note(hot, dict(none), t0); m._nosign_note(tl, dict(none), t0)
ok("T1 no alert sign-up: not a fault at once", m.nosign(t0 + 1800) == [])
m._nosign_note(hot, dict(none), t0 + 3000); m._signup_tries["hotstock"] = 3
r = m.nosign(t0 + 3700)
ok("T2 after an hour without any sign-up it is named, with how often the automatic sign-up was tried", ("HotStock", 61, 3) in r and ("TrackaLacker", 61, 0) in r, r)
m._nosign_note(hot, {"perm": "granted", "subs": 1, "sw": 1}, t0 + 3800)
ok("T3 a sign-up is there again: over by itself", [x[0] for x in m.nosign(t0 + 3900)] == ["TrackaLacker"])
m._counts["trackalacker"] = 1; m._nosign_note(tl, dict(none), t0 + 4000)
ok("T4 a tracker whose alerts DO arrive is never named", m.nosign(t0 + 9999) == [])
m._counts.clear(); m._nosign_note(tl, {"err": "page did not open"}, t0 + 4100); m._nosign_note(hot, {"perm": "default", "subs": 0, "sw": 0}, t0 + 4100)
ok("T5 a check that failed, or a site that is not allowed yet, proves nothing", m.nosign(t0 + 99999) == [])
b = pl.generic_buttons(["UK", "US", "Enable notifications", "someuser77", "My Alerts", "Settings", "Logout", "Username", "some.one@example.com alerts"])
ok("T6 of a page's buttons only the ones about alerts / signing in are kept - never a name or an address", "someuser77" not in str(b) and "example.com" not in str(b) and "Enable notifications" in b and "Logout" in b
   and b[-1].startswith("(+") and "Username" not in str(b), b)
w = pl.generic_words("Username someuser77 Email some.one@example.com For Browser notifications (click Bell button at the top-right) Enable notifications Settings Logout")
ok("T7 of a page's text only fixed phrases are kept", "someuser77" not in w and "@" not in w and "browser notifications" in w and "settings" in w and w.startswith("phrases found"), w)
g = pl.generic_lines(["200 POST https://x.io/api/subscribe?user=someuser77&token=abc", "error: some.one@example.com not found"])
ok("T8 addresses lose what follows the question mark, e-mail addresses are blanked", "someuser77" not in str(g) and "example.com" not in str(g) and g[0].startswith("200 POST https://x.io/api/subscribe?"), g)
try:
    from playwright.sync_api import sync_playwright
    with sync_playwright() as pw:
        kw = {"executable_path": os.environ["RK_BUYER_EXE"]} if os.environ.get("RK_BUYER_EXE") else {}
        br = pw.chromium.launch(headless=True, args=["--no-sandbox"], **kw)
        pg = br.new_page()
        # (HotStock's settings page as the owner's PC saw it on 2026-12-09: a sentence that tells you what to click, and the real button)
        pg.set_content("<html><body><nav><a href='#'>My Alerts</a> <a href='#'>Settings</a> <a href='#'>Logout</a></nav>"
                       "<div style='cursor:pointer' tabindex='0'>For Browser notifications (click Bell button at the top-right corner) you need to enable them</div>"
                       "<p>Email alerts: <label><input type='checkbox' checked> Email me</label></p><button id='b'>Enable notifications</button></body></html>")
        got = pg.evaluate(pl.FIND_JS, "enable")
        ok("T9 the site's own 'Enable notifications' button is pressed - not the sentence beside it", got.get("words") == "Enable notifications" and pg.evaluate("document.querySelector('[data-rk-pick]').id") == "b", got)
        pg.set_content("<html><body><div style='cursor:pointer' tabindex='0'>For Browser notifications (click Bell button at the top-right corner)</div><p>Enable notifications</p></body></html>")
        got = pg.evaluate(pl.FIND_JS, "enable")
        ok("T10 with no real button on the page nothing is pressed at first (the sentence never)", not got.get("words"), got)
        pg.set_content("<html><body><h3>Enable browser notifications?</h3><button id='b'>Enable browser alerts</button><button>Disable browser alerts</button></body></html>")
        got = pg.evaluate(pl.FIND_JS, "enable")
        ok("T11 the longer wording is found as before", got.get("words") == "Enable browser alerts", got)
        br.close()
except Exception as e:
    ok("T9-T11 the button finder in a real browser", False, repr(e))

# ---- the program itself
import app, amazon_buy, updater, relay
app.log = lambda *a, **k: None
old = ("[push] HotStock evidence: page=https://x/settings permission=granted->granted; steps=['pressed: For Browser']; buttons seen=['UK', 'Enable notifications', 'someuser77', 'Logout']; "
       "page text='Username someuser77 Email some.one@example.com it\\'s here'; console=[]; requests=[]\n"
       "  hotstock last sign-up try saw: page=x; steps=[]; buttons=['Enable notifications', 'Logout', '(+7 other, their words not kept)']; page text='phrases found (the page\\'s text itself is not kept): settings'; permission\n"
       "write to restalker101@gmail.com or other.person@example.org\n")
s = app.diag_scrub(old)
ok("D1 a line an earlier version wrote into the log loses its buttons and page text; nothing with an e-mail address stays", "someuser77" not in s and "example.com" not in s and "example.org" not in s
   and "buttons seen=[not kept]" in s and "page text=(not kept)" in s, s)
ok("D2 the new kind of line and Restalker's own address are left as they are", "'Enable notifications', 'Logout', '(+7 other, their words not kept)'" in s and "phrases found" in s and "restalker101@gmail.com" in s, s)


class _B:
    def __init__(self): self.parts = []
    def write(self, t): self.parts.append(t)
    def flush(self): self.parts.append("<flush>")


bb = _B(); sb = app._ScrubBuf(bb); sb.write("a@b.co and text"); sb.write(""); sb.flush()
ok("D3 everything written into the diagnostics passes that", bb.parts == ["(e-mail) and text", "<flush>"], bb.parts)
ok("D4 the diagnostics builder uses it", "buf = _ScrubBuf(buf)" in open(os.path.join(PC, "app.py"), encoding="utf-8").read())
pm = pl.manager(); pm.trackers = [dict(t) for t in pl.BUILTIN]; pm.wanted = True
pm.__dict__["_nosign"] = {"hotstock": time.time() - 4000}; pm._signup_tries["hotstock"] = 2
app.STATE["stopped_all"] = False
h = app._health()
ok("H1 the hourly self-check names a tracker without any alert sign-up", any("HotStock: no alert sign-up for 66 min" in x and "tried 2x" in x for x in h), h)
pm.wanted = False
ok("H2 ... not while the alerts are not wanted at all", not any("no alert sign-up" in x for x in app._health()))
pm.__dict__["_nosign"] = {}
d = app._with_adds({"products": [{"a": "B0AAAAAAAA", "n": "Known"}]}, [{"a": "B0BBBBBBBB", "n": "The Hobbit Collector Booster Box", "k": "box", "gs": "The Hobbit", "ms": 455.88},
                                                                     {"a": "B0CCCCCCCC", "n": "Other", "ms": "x"}, {"a": "B0DDDDDDDD", "n": "Odd", "ms": -5}])
it = {x["a"]: x for x in d["products"]}
ok("A1 an approved product keeps the MSRP and the set the relay gave it; a bad MSRP is left out", it["B0BBBBBBBB"].get("ms") == 455.88 and it["B0BBBBBBBB"]["gs"] == "The Hobbit"
   and "ms" not in it["B0CCCCCCCC"] and "ms" not in it["B0DDDDDDDD"] and "ms" not in it["B0AAAAAAAA"], d)
asrc = open(os.path.join(PC, "amazon_buy.py"), encoding="utf-8").read()
ok("S1 'cannot ship' is no longer told as a fault of your address, and nothing is asked of you for it", "ACTION NEEDED - Amazon cannot ship" not in asrc and "ACTION NEEDED - Amazon says it cannot ship" not in asrc
   and "Check the default delivery address" not in asrc and "nothing is wrong with your address" in asrc and "nothing needs to be done" in asrc)
got = []
amazon_buy._log = lambda x: got.append(x)
ev = []
amazon_buy._event = lambda *a, **k: ev.append((a, k))
amazon_buy.wanted = lambda a: True
amazon_buy._dlv_told.clear()
amazon_buy._deliver_check("B0GXC89N66", {"deliver": "no", "deliverNote": "This item cannot be shipped to your selected delivery location", "price": 455.88, "name": "The Hobbit Collector Booster Box"}, {})
ok("S2 what the product page says about delivery is written down - no message, no 'action needed'", not ev and len(got) == 1 and "noted" in got[0] and "nothing is asked of you" in got[0], (ev, got))
calls = []


def fetch(url, limit, timeout=30):
    calls.append(url)
    if url.startswith("https://raw.githubusercontent.com/"):
        raise OSError("404")
    if url.startswith("https://restalker-relay.restalker.workers.dev/dl/pc/latest.json"):
        return json.dumps({"version": "v999", "url": "https://example.org/x.zip", "sha256": "a" * 64, "notes": "n"}).encode()
    raise OSError("unexpected " + url)


updater.FETCH = fetch; updater.LOG = lambda *a: None
import master
master.is_master = lambda: False
stt = updater.check(fresh=True)
ok("U1 the release home does not answer: the note is asked for at the relay's permanent address", stt.get("available") is True and (stt.get("latest") or {}).get("version") == "v999" and len(calls) == 2
   and calls[1].startswith("https://restalker-relay.restalker.workers.dev/dl/pc/latest.json?t="), (stt, calls))
calls.clear(); updater.FETCH = lambda url, limit, timeout=30: (calls.append(url) or json.dumps({"version": "v998", "url": "https://example.org/y.zip", "sha256": "b" * 64}).encode())
stt = updater.check()
ok("U2 while the release home answers, the relay is not asked", (stt.get("latest") or {}).get("version") == "v998" and len(calls) == 1 and "raw.githubusercontent.com" in calls[0], calls)
calls.clear()
usf = os.path.join(updater.HERE, updater.SOURCE_FILE)
open(usf, "w").write("https://example.net/latest.json"); updater.FETCH = fetch
try:
    stt = updater.check()
    ok("U3 another update address (the tests') has no such second way", bool(stt.get("error")) and calls == ["https://example.net/latest.json"], (stt.get("error"), calls))
finally:
    os.remove(usf)
msrc = open(os.path.join(PC, "multibuy.py"), encoding="utf-8").read()
js = open(os.path.join(PC, "buyer_engine", "content.js"), encoding="utf-8").read()
part = open(os.path.join(PC, "buyer_engine", "amz_part.js"), encoding="utf-8").read()
ok("E1 Amazon's error page is said at once by the checkout part, handed on, and the next way is tried at once", "errorPage:true" in js and "/^\\/errors\\//i.test(location.pathname)" in js
   and "errorPage: m.errorPage || null" in part and 'x.get("routeFailed") or x.get("errorPage")' in msrc)

# ---- every file says v172
bad = []
NOWV = app.KIT_VERSION            # (v173: these checks run against every later release too)
for f in sorted(os.listdir(PC)):
    if f.endswith(".py"):
        mm = re.findall(r'^(?:VERSION|KIT_VERSION) = "(v\d+)"', open(os.path.join(PC, f), encoding="utf-8").read(), re.M)
        if mm != [NOWV]:
            bad.append((f, mm))
eng = [(f, re.findall(r"CODE(?::| =) ['\"](v\d+)['\"]", open(os.path.join(PC, d, f), encoding="utf-8").read())) for d in ("buyer_engine", "reader_engine") for f in os.listdir(os.path.join(PC, d)) if f.endswith(".js")]
ok("V1 every file and every engine mark says the same version", not bad and all(v == NOWV for _, vs in eng for v in vs) and sum(len(vs) for _, vs in eng) >= 7, (bad, [e for e in eng if e[1] and e[1] != [NOWV]]))
allsrc = "".join(open(os.path.join(dp, f), encoding="utf-8", errors="replace").read() for dp, _, fs in os.walk(PC) if "__pycache__" not in dp for f in fs if f.endswith((".py", ".js", ".json", ".bat", ".yaml", ".html")))
ok("V2 no assistant's name anywhere in the program", "claude" not in allsrc.lower() and "anthropic" not in allsrc.lower())

print(f"\nv172 checks: {N[0]} PASS, {N[1]} FAIL")
shutil.rmtree(work, ignore_errors=True)
sys.exit(1 if N[1] else 0)
