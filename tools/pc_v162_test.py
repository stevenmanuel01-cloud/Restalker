"""v162 (PC): the close watch looks at Amazon's own-offer page by itself; tracker alerts are pooled; a phone's sighting starts the
close watch; the alert browser repairs itself; the program checks its own report.   usage: python3 v162_test.py <program folder>"""
import sys, os, re, json, time, tempfile
P = sys.argv[1]; sys.path.insert(0, P); os.chdir(tempfile.mkdtemp())
out = []
def say(n, ok, more=""):
    out.append(bool(ok)); print(("PASS " if ok else "FAIL ") + n + (("  | " + str(more)[:300]) if more else ""))
import amazon_buy as ab
A = "B0GXC89N66"
class Eng:
    def __init__(s): s.catalog = {A: {"name": "The Hobbit Collector Booster Box", "status": "OVER CAP — $698.00"}}; s.sent = []
    def send(s, o): s.sent.append(o); return True
eng = Eng()
ab._engine_client = lambda: eng
ab.enabled = lambda: True; ab.wanted = lambda a: True; ab._phone_buys = lambda: False; ab._resting = lambda a: False
ab.limit_hold = lambda a: False; ab._multi_go_amazon = lambda *a, **k: None; ab.DESCRIBE = lambda tid: {"url": "https://www.amazon.com/dp/" + A, "product": "The Hobbit Collector Booster Box", "cap": 485.0}
looks = []
def fake_signal(rec):
    pinned = ab._pins.get(A, 0) > time.time()
    looks.append("amazon" if pinned else "page"); return True
ab._send_signal = fake_signal
ab._log = lambda m: logs.append(m); logs = []
b = {"tid": "amazon_hobbit", "since": 1000.0, "until": 1e12, "n": 0, "ok": 0, "busy": 0, "others": 0, "others_at": 1e12, "source": "tracker:trackalacker"}
ab._burst[A] = b
t = time.time()
for i in range(8):
    ab._last_sent.pop(A, None)
    eng.catalog[A]["status"] = "OVER CAP — $698.00" if looks[-1:] != ["amazon"] else "WAITING — exact price/purchase control unavailable"
    ab._burst_step(A, b, t + i * 5)
say("1 watching closely: every second look is at the page with Amazon chosen as the seller - without the sweeper (the owner's 13 Hobbit alerts: 38 looks each, all at the reseller's page)",
    looks == ["page", "amazon"] * 4, looks)
pins = [m for m in eng.sent if m.get("type") == "pin"]
say("1b the buying browser is told each time: pin for the Amazon look, pin ended for the ordinary look", len(pins) >= 7 and any(m["untilMs"] == 0 for m in pins) and any(m["untilMs"] > time.time() * 1000 for m in pins), len(pins))
saw = b.get("saw") or {}
say("1c what each kind of look found is counted", sum(saw.get("the page", {}).values()) >= 3 and sum(saw.get("the page with Amazon as the seller", {}).values()) >= 3, saw)
# the sweeper saw the offer on that page itself: every look stays there
ab.pin(A, 150, by="sweeper"); looks.clear()
for i in range(4):
    ab._last_sent.pop(A, None); ab._burst_step(A, b, t + 100 + i * 5)
say("2 the sweeper read that page and saw the offer: every look stays on it (v152, unchanged)", looks == ["amazon"] * 4, looks)
ab._pins[A] = 0; ab._pins_by.pop(A, None)
ab.pin(A, 10, by="watch"); ab._burst_end(A, b, "no new sign of the restock")
say("3 the watch ends: the pin it set itself ends too, and the record says what was found", A not in ab._pins and "What it found there" in logs[-1] and "the page with Amazon as the seller" in logs[-1], logs[-1][-220:])
ab.pin(A, 150, by="sweeper"); ab._burst[A] = dict(b, saw={}); ab._burst_end(A, ab._burst[A], "bought")
say("3b ... the sweeper's own pin is left alone", ab._pins.get(A, 0) > time.time())
# checkout running: nothing is asked, nothing is switched
eng.catalog[A]["inProgress"] = True; n0 = len(eng.sent); b2 = dict(b, n=3, busy=0); ab._burst[A] = b2; ab._last_sent.pop(A, None)
ab._burst_step(A, b2, t + 300)
say("4 a checkout is running: the browser is left alone (no look, no switch of page)", b2["busy"] == 1 and len(eng.sent) == n0)
eng.catalog[A]["inProgress"] = False
# ---- pooled trackers
import crowd, relay
crowd.on = lambda: True; relay.device = lambda: "0123456789ab"
posted = []
r = ab.pool_tracker("amazon_hobbit", "trackalacker", 455.88, post=lambda body: (posted.append(body), {"ok": True, "hint": True})[1])
say("5 a tracker alert this PC received is handed to the relay: product number, tracker name, price - nothing else", r is True and posted == [{"c": "0123456789ab", "a": A, "src": "TrackaLacker", "p": 455.88}], posted)
r2 = ab.pool_tracker("amazon_hobbit", "trackalacker", 455.88, post=lambda body: posted.append(body))
say("5b the same product again within a minute: not sent again", r2 is False and len(posted) == 1)
crowd.on = lambda: False; ab._pooled["at"].clear()
say("5c sharing with the crowd is off: nothing is sent", ab.pool_tracker("amazon_hobbit", "trackalacker", 455.88, post=lambda body: posted.append(body)) is False and len(posted) == 1)
crowd.on = lambda: True; ab.DESCRIBE = lambda tid: {"url": "https://www.walmart.com/ip/123"}
say("5d not an Amazon listing: nothing is sent", ab.pool_tracker("walmart_hobbit", "trackalacker", 399.0, post=lambda body: posted.append(body)) is False and len(posted) == 1)
say("5e the diagnostics count it", "handed to the Restalker relay 1, of them handed on to the other Restalkers 1" in ab.pool_text(), ab.pool_text())
# ---- a linked phone's sighting
import phonelink as pl
sig = []
ab.signal = lambda tid, source, price=None, detected=None: sig.append((tid, source, price))
ab.ROWS = lambda: [{"id": "amazon_hobbit", "url": "https://www.amazon.com/dp/" + A, "active": True}, {"id": "amazon_x", "url": "https://www.amazon.com/dp/B0AAAAAAAA", "active": True}]
code = pl.make_code(); ch, sec = pl.parse_code(code); s = {"dev": "d-pc", "phones": {}}
m = {"message": pl.seal(sec, {"v": 1, "d": "p-7ae0", "r": "phone", "at": time.time(), "go": {"a": A, "pr": 455.88}}), "time": time.time()}
pl._take_go(s, m, sec)
say("6 one of your own phones saw it (sealed line between your devices): this PC watches the listing closely at once", sig == [("amazon_hobbit", "tracker:your phone", 455.88)], sig)
pl._take_go(s, m, sec)
say("6b the same again within 15 s: once", len(sig) == 1)
m2 = {"message": pl.seal(sec, {"v": 1, "d": "d-pc", "r": "phone", "go": {"a": "B0AAAAAAAA"}}), "time": time.time()}
pl._take_go(s, m2, sec)
m3 = {"message": pl.seal(pl.parse_code(pl.make_code())[1], {"v": 1, "d": "p-x", "r": "phone", "go": {"a": "B0AAAAAAAA"}}), "time": time.time()}
pl._take_go(s, m3, sec)
say("6c its own echo, or a line sealed with another key: ignored", len(sig) == 1)
# ---- the alert browser repairs itself
import push_listener as plis
mg = plis.Manager(); mg.wanted = True; mg._log = lambda m: hlog.append(m); hlog = []; told = []
killed = []
class FakeP:
    def kill(s): killed.append(1)
mg._alert_browsers = lambda: [FakeP(), FakeP()]
tell = lambda t, m, k: told.append((t, k))
r1 = mg._heal(False, now=1000.0, tell=tell); r2 = mg._heal(False, now=1240.0, tell=tell)
say("7 the alert browser did not respond twice in a row: it is closed and started again (the owner's PC tried the same dead browser for two days)", r1 == "waiting" and r2 == "restarted" and len(killed) == 2 and "closed and is started again" in hlog[-1], (r1, r2, killed))
say("7b not told yet (4 minutes)", told == [])
mg._heal(False, now=1000.0 + 901, tell=tell); mg._heal(False, now=1000.0 + 2000, tell=tell)
say("7c not connected for 15 minutes while watching: ONE message on the phone", [k for _, k in told] == ["alerts-deaf"], told)
mg._heal(True, now=1000.0 + 2400, tell=tell)
say("7d connected again: one message that it is back, and the count starts anew", [k for _, k in told] == ["alerts-deaf", "alerts-back"] and mg._healing["fails"] == 0 and mg._healing["restarts"] == 2, mg._healing)
mg2 = plis.Manager(); mg2.wanted = False; mg2._log = lambda m: None; mg2._alert_browsers = lambda: []; t2 = []
for i in range(6): mg2._heal(False, now=1000.0 + i * 400, tell=lambda *a: t2.append(a))
say("7e not watching: no message", t2 == [])
say("7f the diagnostics say it", "started again by the program 2x" in mg.heal_text() and "no failed connection right now" in mg.heal_text(), mg.heal_text())
# ---- the program checks its own report
import report
bad = report.self_check("x\n(sweeper section failed: 'Pace' object has no attribute 'per_minute')\ny\n  (alert browser repair section failed: boom)\n")
say("8 the self-check finds the parts whose own report failed (v159/v160: 'sweeper section failed' stood in the diagnostics for three days)", bad == ["sweeper", "alert browser repair"], bad)
say("8b a clean report: nothing", report.self_check("all is well\n--- end of diagnostics ---") == [])
report.BUILD = lambda: "--- a ---\n(sweeper section failed: boom)\n"; report.LOG = lambda m: None; tl = []; report.TELL = lambda t, m, k: tl.append(k)
report.direct = lambda: True; report.auto_on = lambda: True; report.code = lambda: "rkr-test"; sent = []
# (v168: each report is followed by its short summary - a message of its own, not counted as a report here)
put = lambda url, headers, body: (None if str(headers.get("Title") or "").endswith("(summary)") else sent.append((headers.get("Message"), body.decode()[:120])), 200)[1]
# (v170: a report goes to the relay and counts with its receipt - what goes out is caught there)
report._kept = lambda title, small: (sent.append((str(title).replace("[owner] ", "", 1), small[:120])), str(len(sent)))[1]
report.WAITING_FILE = os.path.join(tempfile.mkdtemp(), "report_waiting.json")
got = report.check_once(put)
say("8c after a start a failed part is reported by itself, the report begins with the SELF-CHECK line, and you are told once", got == ["sweeper"] and len(sent) == 1 and "SELF-CHECK: 1 PART(S) FAILED: sweeper" in sent[0][1] and tl == ["self-check"], sent)
report.check_once(put)
say("8d told once per start (the report may be sent again)", tl == ["self-check"])
report.BUILD = lambda: "--- a ---\nall fine\n"; n = len(sent)
say("8e every part fine: nothing is sent for the check, and the status says so", report.check_once(put) == [] and len(sent) == n and "every part wrote its report" in report.status(), report.status()[-80:])
print(f"\n{sum(out)} of {len(out)} passed"); sys.exit(0 if all(out) else 1)
