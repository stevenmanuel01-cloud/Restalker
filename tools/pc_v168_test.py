"""v168 (PC): "Start again" really opens the next copy (the starter is never ended with the program), a stopped PC says so with every
post, reports the message service refuses are tried again and every report has a short readable summary, and each real checkout writes
down what the store's cart offers for the quantity (read only).
usage: python3 pc_v168_test.py <program folder>"""
import sys, os, tempfile, time, json, re, subprocess
P = os.path.abspath(sys.argv[1]); sys.path.insert(0, P); os.chdir(tempfile.mkdtemp())
os.environ["RK_TEST_NOEXIT"] = "1"
out = []
def check(n, ok, more=""):
    out.append(bool(ok)); print(("PASS " if ok else "FAIL ") + n + (("  | " + str(more)[:600]) if (more and not ok) else ""))

import app, lifeline, phonelink, report, amazon_buy, updater
import psutil
app.log = lambda *a, **k: None

# ---------------------------------------------------------------- A: Start again (the owner's PC, 2026-12-03 02:01)
check("A0 every file says v168", all(getattr(m, "VERSION", "v168") == "v168" for m in (app, lifeline, phonelink, report, amazon_buy, updater)) and app.KIT_VERSION == "v168",
      [getattr(m, "VERSION", None) for m in (app, lifeline, phonelink, report, amazon_buy, updater)])
lifeline.KEEP_ALIVE.clear()
check("A1 nothing is spared while no starter was started", not lifeline.spared(["cmd", "/c", "restart.bat"]))
lifeline.KEEP_ALIVE.add("restart.bat")
check("A2 the starter is recognised by its file, however it is written", lifeline.spared(["cmd.exe", "/c", r"C:\Users\x\Desktop\restock-kit\_update\RESTART.BAT"]) and lifeline.spared('cmd /c "C:\\a b\\_update\\restart.bat"')
      and not lifeline.spared(["chrome.exe", "--rk-store=walmart"]) and not lifeline.spared(None) and not lifeline.spared([]))
# the real thing: this test starts a "starter" (with a child of its own) and an ordinary child - the program's last step ends everything
# it started EXCEPT the starter and what the starter runs
d = tempfile.mkdtemp()
starter = os.path.join(d, "restart.bat")
open(starter, "w").write("#!/bin/sh\nsleep 60 &\nwait\n"); os.chmod(starter, 0o755)
ps = subprocess.Popen(["sh", starter]); po = subprocess.Popen(["sleep", "60"])
time.sleep(0.6)
kids_of_starter = psutil.Process(ps.pid).children(recursive=True)
n = lifeline.kill_children()
time.sleep(0.4)
def alive(pid):
    try:
        return psutil.Process(pid).status() != psutil.STATUS_ZOMBIE
    except Exception:
        return False
po.poll(); ps.poll()
check("A3 THE FAULT: the program's last step no longer ends the starter of the next copy (nor what it runs)", alive(ps.pid) and kids_of_starter and all(alive(k.pid) for k in kids_of_starter), (alive(ps.pid), kids_of_starter))
check("A4 ... and everything else it started is still ended", not alive(po.pid) and n == 1, (alive(po.pid), n))
# the same for Stop / Close's own sweep
po2 = subprocess.Popen(["sleep", "60"]); time.sleep(0.3)
app._kill_kit_processes(keep_drivers=False); time.sleep(0.4); po2.poll()
check("A5 the browser sweep spares the starter too, and ends the rest", alive(ps.pid) and all(alive(k.pid) for k in kids_of_starter) and not alive(po2.pid))
lifeline.KEEP_ALIVE.clear()
po3 = subprocess.Popen(["sleep", "60"]); time.sleep(0.2)
lifeline.kill_children(); time.sleep(0.4); ps.poll(); po3.poll()
check("A6 without a starter on its way everything is ended, as before (adversarial: the spare rule is not a hole)", not alive(ps.pid) and not alive(po3.pid))
for k in kids_of_starter:
    try: k.kill()
    except Exception: pass
# Windows' part, with the system calls replaced: the cmd in between is WAITED for before the program may close
calls = []
class FakeP:
    def __init__(self, a, **k): calls.append(("popen", a, k.get("creationflags")))
    def wait(self, t=None): calls.append(("wait", t)); return 0
real_name, real_popen = os.name, lifeline.subprocess.Popen
try:
    os.name = "nt"; lifeline.subprocess.Popen = FakeP
    ok = lifeline.start_outside(r"C:\kit\_update\restart.bat", r"C:\kit")
finally:
    os.name = real_name; lifeline.subprocess.Popen = real_popen
check("A7 the starter is started outside the program, the cmd in between is waited for, and the starter is marked 'never end'",
      ok and [c[0] for c in calls] == ["popen", "wait"] and calls[0][1][:3] == ["cmd", "/c", "start"] and (calls[0][2] & lifeline.CREATE_BREAKAWAY_FROM_JOB) and "restart.bat" in lifeline.KEEP_ALIVE, calls)
class SlowP(FakeP):
    def wait(self, t=None): calls.append(("wait", t)); raise subprocess.TimeoutExpired("cmd", t)
calls.clear(); lifeline.KEEP_ALIVE.clear()
try:
    os.name = "nt"; lifeline.subprocess.Popen = SlowP
    ok2 = lifeline.start_outside(r"C:\kit\_update\restart.bat", r"C:\kit")
finally:
    os.name = real_name; lifeline.subprocess.Popen = real_popen
check("A8 a cmd that does not end in time: still started, still marked (the mark alone protects it)", ok2 and "restart.bat" in lifeline.KEEP_ALIVE)
class NoP:
    def __init__(self, *a, **k): raise OSError("no cmd")
lifeline.KEEP_ALIVE.clear()
try:
    os.name = "nt"; lifeline.subprocess.Popen = NoP
    ok3 = lifeline.start_outside(r"C:\kit\_update\restart.bat", r"C:\kit")
finally:
    os.name = real_name; lifeline.subprocess.Popen = real_popen
check("A9 the starter could not be started: said so (the program then stays open and says what to do)", ok3 is False and not lifeline.KEEP_ALIVE)
src = open(os.path.join(P, "updater.py"), encoding="utf-8").read()
check("A10 the program closes only AFTER the starter was started (order kept)", src.index("lifeline.start_outside(rb, HERE)") < src.index("if SHUTDOWN:") and "could not start the new version by itself" in src)
lifeline.KEEP_ALIVE.clear()

# ---------------------------------------------------------------- B: a stopped PC says so with every post
s = phonelink._blank(); s["dev"] = "d-test"
phonelink.STOPPED = None
o = phonelink.post_obj(s, now=1000.0, amz=True)
check("B1 running: no goodbye, buying as it is", not o.get("bye") and o.get("amz") is True)
seen = []
real_seal = phonelink.seal
phonelink.seal = lambda sec, obj: (seen.append(obj), real_seal(sec, obj))[1]
src = open(os.path.join(P, "phonelink.py"), encoding="utf-8").read()
i = src.index("def _post("); body = src[i:i + 1800]
check("B2 every post asks 'stopped?' before it is sealed", "bye = bool(bye) or _stopped()" in body and body.index("_stopped()") < body.index("seal(sec, post_obj("))
phonelink.STOPPED = lambda: True
check("B3 stopped: the post carries the goodbye and never 'I buy'", phonelink._stopped() is True and phonelink.post_obj(s, now=1000.0, bye=phonelink._stopped(), amz=True).get("bye") is True
      and phonelink.post_obj(s, now=1000.0, bye=True, amz=True).get("amz") is False and phonelink.post_obj(s, now=1000.0, bye=True, amz=True).get("hand") is False)
phonelink.STOPPED = lambda: (_ for _ in ()).throw(RuntimeError("x"))
check("B4 a failing question counts as 'not stopped' (a running PC is never taken for a stopped one)", phonelink._stopped() is False)
app.STATE["stopped_all"] = True; app.STATE["running"] = False
asrc = open(os.path.join(P, "app.py"), encoding="utf-8").read()
check("B5 the program tells the link: stopped = Stop was pressed and it is not watching", 'phonelink.STOPPED = lambda: bool(STATE.get("stopped_all") and not STATE.get("running"))' in asrc)
phonelink.seal = real_seal; phonelink.STOPPED = None

# ---------------------------------------------------------------- C: reports - a readable summary, and refused ones are tried again
big = ("Restalker v168 - diagnostics\nGenerated: 2026-12-03T17:54:32+00:00\n--- this PC (v163) ---\nsystem: Windows 11\nSELF-CHECK: every part wrote its report\n" + "filler line\n" * 20
       + "--- recent log ---\n" + "".join(f"2026-12-03T09:{m:02d}:00+00:00 [cpu] {m} samples\n" for m in range(60))
       + "2026-12-03T10:00:53+00:00 [crowd] another Restalker saw it\n2026-12-03T10:01:58+00:00 Start again pressed - Restalker closes and opens afresh\n"
       + "2026-12-03T10:01:59+00:00 [update] the new version starts in a few seconds - this copy closes now.\n2026-12-03T10:01:59+00:00 Everything is closed. Goodbye.\n"
       + "2026-12-03T08:27:18+00:00 BOUGHT on Walmart - $84.94 - The Hobbit Gift Bundle - Order 200015948450933 - confirmed caf\u00e9\n"
       + "".join(f"2026-12-03T17:52:{x:02d}+00:00 NEW MENTION: trackalacker / amazon_hobbit price $455.88\n" for x in range(30)))
sm = report.summary(big, "sent by you")
check("C1 the summary is short, plain characters only", len(sm) <= report.SUMMARY_MAX and all(ord(c) < 128 for c in sm), len(sm))
check("C2 it has the head of the report and the newest lines that matter", sm.startswith("Restalker v168") and "Start again pressed" in sm and "Everything is closed" in sm and "BOUGHT on Walmart" in sm and "[cpu]" not in sm)
check("C3 the same line at another moment is in it once", sm.count("NEW MENTION") == 1, sm.count("NEW MENTION"))
check("C4 no order number in it", "200015948450933" not in sm)
check("C5 a huge report still gives a summary within the limit", len(report.summary(big + "FAILED x\n" * 50000)) <= report.SUMMARY_MAX and len(report.summary("")) < 80 and len(report.summary(b"bytes \xff FAILED\n" * 3)) > 0)
report.direct = lambda: True
report.RETRY_WAIT = 0
puts = []
def take(url, headers, body): puts.append((headers.get("Title"), headers.get("Filename"), body)); return 200
report._later_box.update(body=None, tries=0)
ok, code = report.send(big, "sent by you", put=take)
check("C6 a report that is taken: the file, then its summary as a plain message", ok and [p[0] for p in puts] == ["Restalker desktop report", "Restalker desktop report (summary)"] and puts[0][1] and not puts[1][1]
      and len(puts[1][2]) <= report.SUMMARY_MAX and report._later_box["body"] is None, [p[:2] for p in puts])
import relay
relayed = []
relay.report = lambda title, note, text: (relayed.append(title), True)[1]
started = []
real_thread = report.threading.Thread
class NoThread:
    def __init__(self, *a, **k): started.append(k.get("name"))
    def start(self): pass
    def is_alive(self): return True
report.threading.Thread = NoThread
def refuse(url, headers, body): return 429
ok, code = report.send(big, "sent by you", put=refuse)
report.threading.Thread = real_thread
check("C7 refused by the message service: through the relay as before - AND kept to be tried again", ok and relayed and report._later_box["body"] is not None and started == ["report-later"], (ok, relayed, started))
check("C8 the diagnostics say a report is waiting", "tried again every 15 minutes" in report.status())
check("C9 still refused: it stays kept", report.later_once(put=refuse) is False and report._later_box["body"] is not None and report._later_box["tries"] == 1)
puts.clear()
check("C10 taken at a later try: the file and its summary go out, nothing is kept any more", report.later_once(put=take) is True and report._later_box["body"] is None
      and [p[0] for p in puts] == ["Restalker desktop report", "Restalker desktop report (summary)"], [p[:2] for p in puts])
check("C11 nothing kept: a try does nothing", report.later_once(put=refuse) is True and "tried again every" not in report.status())
report._later_box.update(body=b"x", why="w", tries=report.LATER_TRIES - 1)
check("C12 after the last try it is given up (no endless tries)", report.later_once(put=refuse) is True and report._later_box["body"] is None)
report._later_box.update(body=b"old", why="w", tries=5)
report.threading.Thread = NoThread
report._later_box["thread"] = None
report._later(b"new", "newer")
report.threading.Thread = real_thread
check("C13 a newer refused report takes the place of the older one (only the newest is kept)", report._later_box["body"] == b"new" and report._later_box["tries"] == 0)
def boom(url, headers, body): raise OSError("net down")
check("C14 no internet at a later try: kept, no error", report.later_once(put=boom) is False and report._later_box["body"] == b"new")
report._later_box.update(body=None, tries=0, thread=None)
report.direct = lambda: False
puts.clear(); relayed.clear()
ok, who = report.send(big, "x", put=take)
check("C15 another user's PC: as before, only through the relay (no direct message, no summary there)", ok and not puts and relayed and report._later_box["body"] is None)

# ---------------------------------------------------------------- D: what a store's cart offers for the quantity
f = os.path.join(os.getcwd(), "cf.json")
evs = [{"type": "bb_step", "ts": 1}, {"type": "bb_qty_facts", "ts": 1764750000000, "key": "walmart_hobbit_bundle", "store": "walmart", "dryRun": False,
        "facts": {"ok": True, "qty": 1, "kind": "plus-minus", "buttons": [{"t": "increase quantity", "off": False}], "limitWords": ["Limit 3 per order"]}},
       {"type": "bb_qty_facts", "ts": 1764750100000, "key": "target_x", "store": "target", "facts": {"ok": True, "qty": 1, "kind": "list", "options": ["1", "2", "3"]}},
       {"type": "bb_qty_facts", "ts": 5, "key": "bad", "facts": "not a dict"}, {"type": "bb_qty_facts", "key": "no time", "facts": {}}]
check("D1 the facts of two real carts are kept", amazon_buy.cart_facts_keep(evs, f) == 2 and len(amazon_buy.cart_facts_load(f)) == 2)
check("D2 the same ones again: kept once", amazon_buy.cart_facts_keep(evs, f) == 0 and len(amazon_buy.cart_facts_load(f)) == 2)
tx = amazon_buy.cart_facts_text(f)
check("D3 the diagnostics list them by store with the store's own words", "walmart: 1 carts read" in tx and "plus-minus x1" in tx and "Limit 3 per order" in tx and "target: 1 carts read" in tx and '"options": ["1", "2", "3"]' in tx, tx)
many = [{"type": "bb_qty_facts", "ts": 2000000000000 + i, "key": "k%d" % i, "store": "walmart", "facts": {"kind": "none"}} for i in range(300)]
amazon_buy.cart_facts_keep(many, f)
check("D4 the file stays small (the newest 120)", len(amazon_buy.cart_facts_load(f)) == amazon_buy.CART_FACTS_MAX and amazon_buy.cart_facts_load(f)[-1]["key"] == "k299")
open(f, "w").write("{broken")
check("D5 a broken file: an empty list, and the next ones are kept again", amazon_buy.cart_facts_load(f) == [] and amazon_buy.cart_facts_keep(evs, f) == 2 and "none yet" in amazon_buy.cart_facts_text(os.path.join(os.getcwd(), "nofile.json")))
huge = [{"type": "bb_qty_facts", "ts": 9, "key": "h", "store": "walmart", "facts": {"limitWords": ["x" * 5000]}}]
amazon_buy.cart_facts_keep(huge, f)
check("D6 an overlong answer is not kept as it is", amazon_buy.cart_facts_load(f)[-1]["facts"] == {"too long": True})
# the page part itself, on cart pages drawn the three ways (a list, plus / minus, nothing) - in a real browser
js = r'''
const {chromium} = require('playwright');
const fs = require('fs');
const line = (inner) => `<html><body><h1>Cart</h1><div class="line"><a href="/ip/MTG-THE-HOBBIT-GIFT-BUNDLE/20455667791">Magic The Gathering The Hobbit Gift Bundle</a>
  <span>current price $84.94</span>${inner}<button>Remove</button></div></body></html>`;
const pages = {
  list: line('<select aria-label="Quantity"><option value="1" selected>1</option><option value="2">2</option><option value="3">3</option></select><p>Limit 3 per order</p>'),
  steps: line('<button aria-label="Decrease quantity The Hobbit, Current Quantity 2">-</button><span aria-label="Current quantity 2">2</span><button aria-label="Increase quantity The Hobbit, Current Quantity 2" disabled>+</button><p>Max 2 per customer.</p>'),
  none: line('<span>Qty: 1</span>'),
  number: line('<input type="number" aria-label="Quantity" min="1" max="4" value="1">'),
};
(async () => {
  const b = await chromium.launch(); const out = {};
  for (const file of process.argv.slice(2)) {
    const src = fs.readFileSync(file, 'utf8'); out[file.replace(/.*\//, '')] = {};
    for (const [name, html] of Object.entries(pages)) {
      const ctx = await b.newContext(); const p = await ctx.newPage();
      await p.route('**/*', r => r.fulfill({contentType: 'text/html', body: html}));
      await p.goto('https://www.walmart.com/cart');
      await p.evaluate(() => { window.__l = null; window.chrome = {runtime: {onMessage: {addListener: f => { window.__l = f; }}, sendMessage: () => {}}, storage: {local: {get: async () => ({}), set: async () => {}}}}; });
      const before = await p.content();
      await p.addScriptTag({content: src});
      const ask = m => p.evaluate(m => new Promise(res => { window.__l(m, {}, res); setTimeout(() => res({timeout: true}), 8000); }), m);
      const want = {sku: '20455667791', tokens: ['hobbit', 'gift|bundle']};
      const c = await ask({bb: 'cart', want, wait: 2000});
      const q = await ask({bb: 'qtyfacts', want});
      const other = await ask({bb: 'qtyfacts', want: {sku: '999', tokens: ['zzz']}});
      const after = await p.evaluate(() => ({sel: (document.querySelector('select') || {}).value, inp: (document.querySelector('input') || {}).value, n: document.querySelectorAll('.line').length}));
      out[file.replace(/.*\//, '')][name] = {cartQty: c.target && c.target.qty, count: c.count, qf: c.qf, q, other, after};
      await ctx.close();
    }
  }
  await b.close(); console.log(JSON.stringify(out));
})().catch(e => { console.log(JSON.stringify({error: String(e && e.stack || e).slice(0, 600)})); });
'''
open("qf.js", "w").write(js)
env = dict(os.environ, NODE_PATH="/opt/npm-tools/node_modules", PLAYWRIGHT_BROWSERS_PATH="/opt/pw-browsers")
node = "/opt/node22/bin/node" if os.path.exists("/opt/node22/bin/node") else "node"
q = subprocess.run([node, "qf.js", os.path.join(P, "buyer_engine", "store_content.js"), os.path.join(P, "buyer_engine", "bb_content.js")], capture_output=True, text=True, env=env, timeout=240)
try:
    R = json.loads(q.stdout.strip().split("\n")[-1])
except Exception:
    R = {"error": (q.stdout + q.stderr)[:600]}
S = R.get("store_content.js") or {}
check("D7 a cart with a quantity LIST: its choices and the store's limit words are read", (S.get("list") or {}).get("qf", {}).get("kind") == "list" and S["list"]["qf"].get("options") == ["1", "2", "3"]
      and any("Limit 3 per order" in w for w in S["list"]["qf"].get("limitWords", [])) and S["list"]["qf"].get("qty") == 1, R.get("error") or S.get("list"))
st = (S.get("steps") or {}).get("qf", {})
check("D8 a cart with PLUS / MINUS: the buttons, whether plus is switched off, the limit words, the quantity", st.get("kind") == "plus-minus" and st.get("qty") == 2 and any(b["off"] and "increase" in b["t"] for b in st.get("buttons", []))
      and any("per customer" in w.lower() for w in st.get("limitWords", [])), st)
check("D9 a cart with no quantity control, and one with a number field", (S.get("none") or {}).get("qf", {}).get("kind") == "none" and (S.get("number") or {}).get("qf", {}).get("kind") == "number"
      and S["number"]["qf"].get("input", {}).get("max") == "4", (S.get("none"), S.get("number")))
check("D10 the cart's own answer is as it was (the product, its quantity, one item)", all((S.get(k) or {}).get("count") == 1 for k in ("list", "steps", "none", "number")) and S.get("steps", {}).get("cartQty") == 2 and S.get("list", {}).get("cartQty") == 1)
check("D11 NOTHING was pressed or changed by reading (the quantity on the page is what it was)", S.get("list", {}).get("after") == {"sel": "1", "n": 1} and S.get("number", {}).get("after", {}).get("inp") == "1", (S.get("list", {}).get("after"), S.get("number", {}).get("after")))
check("D12 asked about a product that is not in the cart: said so", all((S.get(k) or {}).get("other", {}).get("ok") is False for k in ("list", "steps", "none")))
B = R.get("bb_content.js") or {}
check("D13 Best Buy's page part answers the same question", (B.get("list") or {}).get("q", {}).get("ok") in (True, False) and "timeout" not in json.dumps(B.get("list") or {"timeout": 1}), R.get("error") or B.get("list"))
for fn in ("store_engine.js", "bb_engine.js"):
    es = open(os.path.join(P, "buyer_engine", fn), encoding="utf-8").read()
    i = es.index("diag('bb_qty_facts'")
    check(f"D14 {fn}: written down from the cart's own answer, before delivery is chosen - no extra question, nothing waited for", "c.qf" in es[i - 60:i + 120] and i < es.index("{bb: 'ship', want, allowPickup", i) and "bb: 'qtyfacts'" not in es)
    check(f"D15 {fn}: the quantity rule itself is untouched (exactly 1, or nothing is ordered)", "not 1'" in es and "qty1" in es)

# ---------------------------------------------------------------- E: the pages still parse
r = subprocess.run([sys.executable, os.path.join(os.path.dirname(os.path.abspath(__file__)), "pc_jscheck.py"), P], capture_output=True, text=True)
check("E1 every script on every page of the program still parses", r.returncode == 0 and "FAIL" not in r.stdout, (r.stdout + r.stderr)[-400:])
d = app.build_diagnostics() if hasattr(app, "build_diagnostics") else ""
check("E2 the diagnostics have the new part", (not d) or "what each store's cart offers for the quantity" in d)

print(f"\n{sum(out)}/{len(out)} passed")
sys.exit(0 if all(out) else 1)
