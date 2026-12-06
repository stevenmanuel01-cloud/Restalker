"""v169 (PC): the net under Start again / an update (a watcher opens start_app.bat if the new copy does not come up), reports handed on
by the relay to this PC's own report channel, a phone may remove a linked device, new products of the central list are offered, a
search box above the product table, and the cart-quantity recording of v168 is gone.
usage: python3 pc_v169_test.py <program folder>"""
import sys, os, tempfile, time, json, re, subprocess
P = os.path.abspath(sys.argv[1]); sys.path.insert(0, P); os.chdir(tempfile.mkdtemp())
os.environ["RK_TEST_NOEXIT"] = "1"
out = []
def check(n, ok, more=""):
    out.append(bool(ok)); print(("PASS " if ok else "FAIL ") + n + (("  | " + str(more)[:600]) if (more and not ok) else ""))

import app, lifeline, phonelink, report, amazon_buy, updater, relay, matrix
app.log = lambda *a, **k: None
check("0 every file says the same version (v169 or later)", int(app.KIT_VERSION[1:]) >= 169 and all(getattr(m, "VERSION", app.KIT_VERSION) == app.KIT_VERSION for m in (lifeline, phonelink, report, amazon_buy, updater, relay)))

# ---------------------------------------------------------------- A: the net under Start again / an update
d = tempfile.mkdtemp()
st = lifeline.want_restart(d, start=False)
check("A1 'a new copy is wanted' is written down", st and lifeline._wanted(d) == st and os.path.exists(os.path.join(d, lifeline.RESTART_WANTED)))
slept = []
# the new copy comes up (it takes the note away after 20 s): the watcher does nothing
def sl1(x):
    slept.append(x)
    if sum(slept) >= 20: lifeline.restart_done(d)
started = []
r = lifeline.ensure(d, st, sleep=sl1, starting=lambda f: False, start=lambda f, why: (started.append(why), True)[1])
check("A2 the new copy came up: the watcher starts nothing", r == "came up" and not started and sum(slept) <= 25, (r, started, sum(slept)))
# THE NIGHT OF 2026-12-03: nothing comes up - after the wait, start_app.bat is opened, once, and it is written down
st = lifeline.want_restart(d, start=False); slept.clear()
r = lifeline.ensure(d, st, sleep=lambda x: slept.append(x), starting=lambda f: False, start=lambda f, why: (started.append(why), True)[1])
check("A3 THE FAULT: no new copy came up -> the watcher opens start_app.bat itself", r == "started" and len(started) == 1 and "did not open" in started[0], (r, started))
check("A4 ... not before the wait is over, and the note is gone afterwards (it starts once only)", lifeline.ENSURE_WAIT <= sum(slept) <= lifeline.ENSURE_WAIT + 10 and lifeline._wanted(d) is None, sum(slept))
# start_app.bat is still busy (an update installs its parts): the watcher waits for it instead of starting a second copy
st = lifeline.want_restart(d, start=False); slept.clear(); started.clear()
busy = {"n": 0}
def starting(f):
    busy["n"] += 1
    if busy["n"] == 30: lifeline.restart_done(d)          # (the program finally starts and takes the note away)
    return True
r = lifeline.ensure(d, st, sleep=lambda x: slept.append(x), starting=starting, start=lambda f, why: (started.append(why), True)[1])
check("A5 Restalker is still starting after the wait: no second copy is opened", r == "came up" and not started and sum(slept) > lifeline.ENSURE_WAIT, (r, started, sum(slept)))
st = lifeline.want_restart(d, start=False); slept.clear(); started.clear()
r = lifeline.ensure(d, st, sleep=lambda x: slept.append(x), starting=lambda f: True, start=lambda f, why: (started.append(why), True)[1])
check("A6 something hangs 'starting' for ever: after the longest wait the watcher starts it anyway", r == "started" and len(started) == 1 and sum(slept) >= lifeline.ENSURE_MAX - 10, (r, sum(slept)))
# never more than 3 starts by itself within the hour (the rule of v161 holds here too)
for i in range(5):
    st = lifeline.want_restart(d, start=False)
    last = lifeline.ensure(d, st, wait=0, sleep=lambda x: None, starting=lambda f: False, start=lambda f, why: True)
log = open(os.path.join(d, lifeline.RESTART_LOG), encoding="utf-8").read() if os.path.exists(os.path.join(d, lifeline.RESTART_LOG)) else ""
check("A7 at most 3 starts by itself within the hour - then it says so and stops", last == "not started" and "NOT started again" in log, (last, log[-200:]))
# a newer wish replaces an older one: the older watcher does nothing
d2 = tempfile.mkdtemp(); s1 = lifeline.want_restart(d2, start=False); time.sleep(0.01); s2 = lifeline.want_restart(d2, start=False); started.clear()
check("A8 an older watcher (its note was replaced by a newer one) starts nothing", s1 != s2 and lifeline.ensure(d2, s1, wait=0, sleep=lambda x: None, starting=lambda f: False, start=lambda f, why: (started.append(1), True)[1]) == "came up" and not started)
usrc = open(os.path.join(P, "updater.py"), encoding="utf-8").read(); asrc = open(os.path.join(P, "app.py"), encoding="utf-8").read()
check("A9 the note is written before this copy closes (v170: with this copy's number), and the new copy takes it away at its start", usrc.index("lifeline.want_restart(HERE, pid=os.getpid())") < usrc.index("if SHUTDOWN:")
      and asrc.index("lifeline.restart_done(") < asrc.index("lifeline.start_reaper("))
# the watcher process itself is never ended with the program
lifeline.KEEP_ALIVE.clear(); lifeline.KEEP_ALIVE.add("--ensure")
check("A10 the watcher is spared when the program ends everything it started", lifeline.spared(["pythonw.exe", r"C:\kit\lifeline.py", "--ensure", r"C:\kit", "1.0"]) and not lifeline.spared(["chrome.exe"]))
lifeline.KEEP_ALIVE.clear()
# a real watcher process, started the real way: it ends by itself when the note is gone
d3 = tempfile.mkdtemp(); s3 = lifeline.want_restart(d3, start=False)
pr = subprocess.Popen([sys.executable, os.path.join(P, "lifeline.py"), "--ensure", d3, s3]); time.sleep(1.0); lifeline.restart_done(d3)
try: rc = pr.wait(15)
except Exception: rc = None; pr.kill()
check("A11 the real watcher process ends by itself once the new copy is up", rc == 0, rc)

# ---------------------------------------------------------------- B: reports handed on by the relay
calls = []
def http(method, url, body=None, headers=None, timeout=None):
    calls.append((method, url, json.loads(body) if body else None)); return 200, json.dumps({"ok": True, "fwd": 200})
relay._call_real = relay._call
sent = []
relay._call = lambda m, path, body=None, timeout=10.0, http=None: (sent.append((m, path, body)), {"ok": True, "fwd": 200})[1]
ok = relay.report("[owner] test", "", "text", to="rkr-kfrtx589f55mwyhyvgut")
check("B1 the PC names its own report channel to the relay", ok and sent[-1][1] == "/v1/report" and sent[-1][2].get("to") == "rkr-kfrtx589f55mwyhyvgut" and relay.last_fwd() == 200)
relay.report("x", "", "t", to="https://evil.example/x"); a = sent[-1][2]
relay.report("x", "", "t", to="rkr-short"); b = sent[-1][2]
relay.report("x", "", "t"); c = sent[-1][2]
check("B2 anything that is not a report channel is never named (adversarial)", "to" not in a and "to" not in b and "to" not in c)
# (B3-B5 tested the way of v169: the message service first, and when it refused this home's address the relay handed the report on
#  to this PC's own channel there. v170 took the message service out of the way: the relay KEEPS the report and its receipt is the
#  delivery - pc_v170_test.py, section B. In its new form:)
report.direct = lambda: True
report.WAITING_FILE = os.path.join(tempfile.mkdtemp(), "report_waiting.json")
relay._call = lambda m, path, body=None, timeout=10.0, http=None, raw=None: (sent.append((m, path, body)), {"ok": True, "id": 9, "kept": True})[1]
ok, code = report.send("Restalker v170 - diagnostics\nline\n", "sent by you")
check("B3 THE FAULT (the message service refuses this home's address): the report goes to the relay, which keeps it - delivered with its receipt",
      ok and sent[-1][1] == "/v1/report" and sent[-1][2]["title"].startswith("[owner]") and report._st["via"] == "relay" and report._st["receipt"] == "9" and report._waiting() is None, (ok, report._st))
relay._call = lambda m, path, body=None, timeout=10.0, http=None, raw=None: {"ok": True}
logs = []; report.LOG = logs.append
ok, code = report.send("x\n", "sent by you")
check("B4 the relay answered but without a receipt: NOT delivered - said in plain words, and kept to be sent again", ok is False and any("NOT delivered yet" in l for l in logs) and report._waiting() is not None, logs[-1:])
report._waiting_save(None)
report.direct = lambda: False; sent.clear()
relay._call = lambda m, path, body=None, timeout=10.0, http=None, raw=None: (sent.append(body), {"ok": True, "id": 10, "kept": True})[1]
ok, who = report.send("x\n", "why")
check("B5 another user's PC: its report names no channel and no owner mark", ok and sent and "to" not in sent[-1] and not sent[-1]["title"].startswith("[owner]") and who == "the Restalker team")
relay._call = relay._call_real; report._later_box.update(body=None, tries=0, thread=None); report.LOG = None

# ---------------------------------------------------------------- C: a phone removes a linked device; the phones are told who was removed
s = phonelink._blank(); s["dev"] = "d-pc"
o = phonelink.post_obj(s, now=1000.0, amz=True)
check("C1 nobody removed: the post names none", "gone" not in o)
s["gone"] = {"d-old1": {"at": 1.0, "nm": "old phone"}, "d-old2": {"at": 2.0, "nm": "old tablet"}}
o = phonelink.post_obj(s, now=1000.0, amz=True)
check("C2 the post names the removed devices (the phones leave them out too)", o.get("gone") == ["d-old1", "d-old2"])
src = open(os.path.join(P, "phonelink.py"), encoding="utf-8").read()
i = src.index('if o.get("rmd"):'); blk = src[i:i + 700]
check("C3 a linked phone's 'remove this device' is taken on the sealed line - not from a device that was itself removed", 'not in (s.get("gone") or {})' in blk and "remove_device(t)" in blk
      and src.index('o = unseal(sec,') < i and src.index('o.get("r") != "phone"') < i)

# ---------------------------------------------------------------- D: new products of the central list are offered
f = os.path.join(os.getcwd(), "seen.json")
L1 = {"products": [{"a": "B0AAAAAAA1", "n": "Set One Collector Booster Box"}, {"a": "B0AAAAAAA2", "n": "Set One Bundle"}]}
app._central_new.update(items=[], at=0)
r1 = app._central_news(fetch=lambda: L1, path=f, have=set())
check("D1 the first reading only takes note (nothing is offered for what was already there)", r1 == [] and sorted(json.load(open(f))) == ["B0AAAAAAA1", "B0AAAAAAA2"])
L2 = {"products": L1["products"] + [{"a": "B0BBBBBBB1", "n": "Set Two Collector Booster Box"}, {"a": "B0BBBBBBB2", "n": "Set Two Gift Bundle"}, {"a": "bad", "n": "x"}, "junk"]}
r2 = app._central_news(fetch=lambda: L2, path=f, have={"B0BBBBBBB2"})
check("D2 the list grew: what is new - and not in your table - is offered", [p["a"] for p in r2] == ["B0BBBBBBB1"], r2)
r3 = app._central_news(fetch=lambda: L2, path=f, have=set())
check("D3 read again: the offer stays until you answer it, nothing is offered twice", [p["a"] for p in r3] == ["B0BBBBBBB1"], r3)
r4 = app._central_news(fetch=lambda: L2, path=f, have={"B0BBBBBBB1"})
check("D4 you added it yourself meanwhile: the offer is gone", r4 == [])
app._central_new["items"] = [{"a": "B0BBBBBBB1", "n": "Set Two Collector Booster Box"}]
c = app.app.test_client()
g = c.get("/api/newproducts").get_json()
check("D5 the page is told how many are on offer, with their names", g["n"] == 1 and g["items"][0]["n"].startswith("Set Two"))
c.post("/api/newproducts", json={"op": "dismiss"})
check("D6 'Not now' puts the offer away", c.get("/api/newproducts").get_json()["n"] == 0)
r5 = app._central_news(fetch=lambda: L2, path=f, have=set())
check("D7 ... and it does not come back for the same products", r5 == [])
check("D8 a list that cannot be read changes nothing (adversarial)", app._central_news(fetch=lambda: {"products": []}, path=f, have=set()) == [] and app._central_news(fetch=lambda: "junk", path=f, have=set()) == []
      and sorted(json.load(open(f))) == ["B0AAAAAAA1", "B0AAAAAAA2", "B0BBBBBBB1", "B0BBBBBBB2"])
i = asrc.index("def _add_central_list(fetch=None, only=None"); blk = asrc[i:i + 4000]
check("D9 only the offered ones are added, each without a cap (not watched, not bought until you type one)", "if only is not None and a not in only:" in blk and 't["needs_cap"] = True' in blk)
check("D10 the banner has the offer, hidden while there is none", 'id="newBtn"' in asrc and 'style="display:none' in asrc[asrc.index('id="newBtn"'):asrc.index('id="newBtn"') + 200] and "async function newProducts" in asrc)

# ---------------------------------------------------------------- E: the search box above the product table
import matrix_ui
html = matrix_ui.HTML if hasattr(matrix_ui, "HTML") else open(os.path.join(P, "matrix_ui.py"), encoding="utf-8").read()
check("E1 the search box is there, above the table", 'id="mxSearch"' in html and html.index('id="mxSearch"') < html.index('<div id="mx">'))
i = html.index("function mxFind("); j = html.index("function mxSearch(")
js = "const MX = {products: [" + ",".join(json.dumps(p) for p in [
    {"key": "hobbit|box", "title": "The Hobbit", "label": "Collector Booster Box", "group": "2026", "on": True},
    {"key": "hobbit|bundle", "title": "The Hobbit", "label": "Gift Bundle", "group": "2026", "on": False},
    {"key": "startrek|bundle", "title": "Star Trek", "label": "Beam Me Up Bundle", "group": "2026", "on": True},
    {"key": "neo|box", "title": "Kamigawa: Neon Dynasty", "label": "Collector Booster Box", "group": "2022", "on": False}]) + "]};\n" + html[i:j] + r'''
const k = (t, m) => mxFind(t, m).map(p => p.key);
console.log(JSON.stringify({a: k('hob'), b: k('bundle'), c: k('BOX hobbit'), d: k('2022'), e: k(''), f: k('   '), g: k('zzz'), h: k('kamigawa: neon'), i: k('b', 2), j: k("<script>'\"")}));'''
open("find.js", "w").write(js)
node = "/opt/node22/bin/node" if os.path.exists("/opt/node22/bin/node") else "node"
q = subprocess.run([node, "find.js"], capture_output=True, text=True)
try: R = json.loads(q.stdout.strip().split("\n")[-1])
except Exception: R = {"err": (q.stdout + q.stderr)[:400]}
check("E2 a part of a word finds the products; the one you watch comes first", R.get("a") == ["hobbit|box", "hobbit|bundle"], R)
check("E3 every word must fit, in any order, upper or lower case; a year finds its products", R.get("c") == ["hobbit|box"] and R.get("d") == ["neo|box"] and R.get("h") == ["neo|box"] and set(R.get("b") or []) == {"hobbit|bundle", "startrek|bundle"}, R)
check("E4 nothing typed, or nothing that fits: an empty list; never more than asked for; odd signs do no harm (adversarial)", R.get("e") == [] and R.get("f") == [] and R.get("g") == [] and len(R.get("i") or []) == 2 and R.get("j") == [], R)
check("E5 a pick opens the product's year and set and brings its row into view", "delete MXCOLL['Y:' + y]" in html and "scrollIntoView" in html and "mxEsc(p.title + ' ' + p.label)" in html)

# ---------------------------------------------------------------- F: the cart-quantity recording of v168 is gone
allsrc = "".join(open(os.path.join(dp, fn), encoding="utf-8", errors="replace").read() for dp, _, fns in os.walk(P) for fn in fns if fn.endswith((".py", ".js")) and "__pycache__" not in dp)
check("F1 nothing of it is left in the program", not re.search(r"qtyfacts|qtyFacts|cart_facts|bb_qty_facts", allsrc))
for fn in ("store_engine.js", "bb_engine.js"):
    es = open(os.path.join(P, "buyer_engine", fn), encoding="utf-8").read()
    check(f"F2 {fn}: one of a product per order, as always (exactly 1, or nothing is ordered)", "not 1'" in es and "qty1" in es and re.search(r"v1(69|[7-9]\d)", es))

# ---------------------------------------------------------------- G: the pages still parse
r = subprocess.run([sys.executable, os.path.join(os.path.dirname(os.path.abspath(__file__)), "pc_jscheck.py"), P], capture_output=True, text=True)
check("G1 every script on every page of the program still parses", r.returncode == 0 and "FAIL" not in r.stdout, (r.stdout + r.stderr)[-400:])

print(f"\n{sum(out)}/{len(out)} passed")
sys.exit(0 if all(out) else 1)
