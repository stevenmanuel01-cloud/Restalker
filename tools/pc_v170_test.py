"""v170 (PC): Stop -> Start again comes back by three independent ways; a report counts as delivered only with the relay's receipt and
is kept and sent again until then; ntfy only while no linked Restalker app is heard; the sign-in marks are read from the store's own
account page; THE MEMORY GUARD (what each part has taken, not what is in use at the moment); a store checkout asks your devices'
shared lock too; an order is never placed on a record that could not be read; "Add all" / "Add newest" MTG products.
usage: python3 pc_v170_test.py <program folder>"""
import sys, os, tempfile, time, json, re, subprocess, types
P = os.path.abspath(sys.argv[1]); sys.path.insert(0, P); os.chdir(tempfile.mkdtemp())
os.environ["RK_TEST_NOEXIT"] = "1"
out = []
def check(n, ok, more=""):
    out.append(bool(ok)); print(("PASS " if ok else "FAIL ") + n + (("  | " + str(more)[:700]) if (more and not ok) else ""))
def src(name):
    return open(os.path.join(P, name), encoding="utf-8").read()

import app, lifeline, phonelink, report, amazon_buy, updater, relay, matrix, notify, multibuy, cpu_monitor, memguard, hygiene
app.log = lambda *a, **k: None
mods = (app, lifeline, phonelink, report, amazon_buy, updater, relay, notify, multibuy, cpu_monitor, memguard, hygiene)
NOW = app.KIT_VERSION            # (v171: these checks run against every later release too)
check("0 every file says the release's version", re.fullmatch(r"v\d{3}", NOW) is not None and int(NOW[1:]) >= 170 and all(getattr(m, "VERSION", NOW) == NOW for m in mods),
      [(m.__name__, getattr(m, "VERSION", None)) for m in mods if getattr(m, "VERSION", NOW) != NOW])
check("0b no word of the helper that wrote it is anywhere in the program", not re.search(r"claude|anthropic", "".join(
    open(os.path.join(dp, fn), encoding="utf-8", errors="replace").read() for dp, _, fns in os.walk(P) for fn in fns if fn.endswith((".py", ".js", ".json", ".bat", ".txt", ".html")) and "__pycache__" not in dp), re.I))

# ---------------------------------------------------------------- A: Stop -> Start again (the third report of it)
usrc, asrc, lsrc = src("updater.py"), src("app.py"), src("lifeline.py")
bat = updater.RESTART_BAT
check("A1 the starter lets only ONE of the three ways through, writes down every step, and closes an old copy that will not close",
      "starting.lock" in bat and "restalker_restart.log" in bat and "taskkill" in bat.lower() and "@PID@" in bat and "start_app.bat" in bat, bat[:300])
check("A2 three independent ways: Windows' Task Scheduler, a window of its own, the watcher - and this copy closes in every case",
      all(x in usrc for x in ("_task_start(rb)", 'lifeline.start_outside(rb, HERE, "window")', "lifeline.want_restart(HERE, pid=os.getpid())")) and
      usrc.index("lifeline.want_restart(HERE, pid=os.getpid())") < usrc.index("if SHUTDOWN:") and updater.TASK_NAME == "Restalker start again")
check("A3 the Task Scheduler way is a task of its own that runs the starter once, and it is tidied away at the next start",
      "schtasks" in usrc and "/create" in usrc and "/run" in usrc and hasattr(updater, "task_tidy") and "updater.task_tidy()" in asrc)
# the watcher: waits for the old copy, starts the new one itself when nothing came up, ends an old copy that hangs
d = tempfile.mkdtemp(); slept = []; started = []
st = lifeline.want_restart(d, start=False, pid=4242)
r = lifeline.ensure(d, st, sleep=lambda x: slept.append(x), starting=lambda f, *a: False, start=lambda f, why: (started.append(why), True)[1], old_pid=4242, alive=lambda pid: False, end=lambda pid: None)
check("A4 no new copy came up and the old one is gone: the watcher opens start_app.bat itself, after its wait", r == "started" and len(started) == 1 and lifeline.ENSURE_WAIT <= sum(slept) <= lifeline.ENSURE_WAIT + 10, (r, started, sum(slept)))
st = lifeline.want_restart(d, start=False, pid=4242); slept.clear(); started.clear(); ended = []
alive_n = {"n": 0}
def alive(pid):
    alive_n["n"] += 1
    return not ended
r = lifeline.ensure(d, st, sleep=lambda x: slept.append(x), starting=lambda f, *a: False, start=lambda f, why: (started.append(why), True)[1], old_pid=4242, alive=alive, end=lambda pid: ended.append(pid))
check("A5 THE FAULT (the old copy never closes, so nothing could start): the watcher ends it and starts the new one", r == "started" and ended == [4242] and len(started) == 1, (r, ended, started, sum(slept)))
check("A6 the wait is 45 s, the longest 5 minutes; app.py has no line that sends Windows' 'py' to another Python", lifeline.ENSURE_WAIT == 45 and lifeline.ENSURE_MAX == 300 and not asrc.startswith("#!"))
check("A7 after Stop the big button is Start again, with a turning circle while Restalker opens afresh", "startAgain" in asrc and "sb.onclick = startAgain" in asrc and "rk-spin" in asrc and "Start again" in asrc)

# ---------------------------------------------------------------- B: a report is delivered only with the relay's receipt
tmpw = os.path.join(tempfile.mkdtemp(), "report_waiting.json"); report.WAITING_FILE = tmpw
logs = []; report.LOG = lambda m: logs.append(m)
report._st.update(sent=0, error="", receipt="", via="")
big = "Restalker v170 - diagnostics\n--- this PC ---\nx\n--- targets.yaml ---\n" + "secret product list\n" * 50 + "--- the log ---\norder 112-1234567-1234567 placed\nlast line\n"
got = []
ok, where = report.send(big, "test one", kept=lambda title, small: (got.append((title, small)), "77")[1])
check("B1 the relay took it: delivered, with its receipt - and nothing waits", ok and report._st["receipt"] == "77" and report._st["via"] == "relay" and not os.path.exists(tmpw) or (ok and report._waiting() in ({}, None)), (ok, report._st, logs[-1:]))
check("B2 what goes out: order numbers taken out, the long lists left out", got and "112-1234567-1234567" not in got[0][1] and "secret product list" not in got[0][1] and "last line" in got[0][1], got[0][1][:200] if got else "")
check("B3 the log says delivered and names the receipt", any("delivered" in m and "receipt 77" in m for m in logs), logs)
logs.clear()
ok2, _ = report.send(big, "test two", kept=lambda title, small: None)
w = report._waiting()
check("B4 THE FAULT (the report did not arrive, and that was all): not taken -> NOT delivered, written down in the program's folder", ok2 is False and isinstance(w, dict) and w.get("text") and "test two" in json.dumps(w) and any("NOT delivered yet" in m and "sent again by itself" in m for m in logs), (ok2, str(w)[:200], logs))
check("B5 it is sent again by itself: after 30 s, 2 min, 10 min, then every 30 min, for two days", report.LATER_WAITS == (30.0, 120.0, 600.0) and report.LATER_EVERY == 1800.0 and report.LATER_KEEP == 48 * 3600.0 and
      [report.later_wait(i) for i in (1, 2, 3, 4, 9)] == [30.0, 120.0, 600.0, 1800.0, 1800.0] and (report._waiting() or {}).get("tries") == 1, [report.later_wait(i) for i in (1, 2, 3, 4, 9)])
t0 = time.time()
r1 = report.later_once(kept=lambda title, small: None, now=t0 + 5)                # not due yet
r2 = report.later_once(kept=lambda title, small: None, now=t0 + 31)               # due: tried, still not taken
w2 = report._waiting()
r3 = report.later_once(kept=lambda title, small: "78", now=t0 + 31 + 121)         # due again: taken
check("B6 ... not before its time; a second refusal keeps it; the receipt ends it", r1 in (None, False, "not due") and (w2 or {}).get("tries", 0) >= 1 and report._waiting() in ({}, None) and report._st["receipt"] == "78", (r1, r2, r3, str(w2)[:160], report._st))
ok3, _ = report.send(big, "test three", kept=lambda title, small: None)
report._waiting_save(dict(report._waiting(), at=time.time() - report.LATER_KEEP - 60))
report.later_once(kept=lambda title, small: None)
check("B7 after two days it is dropped (never sent again for ever)", report._waiting() in ({}, None))
check("B8 the waiting report is sent again after the program was closed and opened (resume at the start)", "_rep170.resume()" in asrc or "report.resume()" in asrc)
check("B9 the status says what is waiting", isinstance(report.waiting_text(), str))
# the relay call itself: only the relay's own receipt counts
calls = []
k1 = relay.report_kept("the title", "", "the text", http=lambda method, path, body: (calls.append((method, path, body)), {"ok": True, "id": 41, "kept": True})[1])
k2 = relay.report_kept("t", "", "x", http=lambda method, path, body: {"ok": True, "id": 42})                       # taken, but no word that it is kept
k3 = relay.report_kept("t", "", "x", http=lambda method, path, body: {"ok": False, "error": "too many"})
k4 = relay.report_kept("t", "", "x", http=lambda method, path, body: None)
check("B10 relay.report_kept: only the relay's own receipt counts (its number, with 'kept') - anything else is 'not delivered'",
      k1 == "41" and k2 is None and k3 is None and k4 is None and calls and calls[0][0] == "POST" and calls[0][1] == "/v1/report" and calls[0][2]["app"] == "pc" and calls[0][2]["title"] == "the title"
      and "to" not in calls[0][2], (k1, k2, k3, k4, str(calls)[:200]))

# ---------------------------------------------------------------- C: ntfy only while no linked Restalker app is heard
notify._app_gap.update(told=0.0, since=0.0)
notify.APP_STATE = lambda: (True, True)
a1 = notify._ntfy_wanted(lambda m: None)
notify.APP_STATE = lambda: (False, True)
said = []
a2 = notify._ntfy_wanted(lambda m: said.append(m))
a2b = notify._ntfy_wanted(lambda m: said.append(m))
notify.APP_STATE = lambda: (False, False)
a3 = notify._ntfy_wanted(lambda m: None)
notify.APP_STATE = None
a4 = notify._ntfy_wanted(lambda m: None)
check("C1 THE FAULT (ntfy messages although the app is linked): a linked app that is running -> ntfy is NOT used", a1[0] is False and "app" in a1[1])
check("C2 the linked app is not heard (phone off): ntfy is the way again, said once in the log", a2[0] is True and a2b[0] is True and len(said) == 1, said)
check("C3 no app linked at all (a PC-only user): ntfy as always", a3[0] is True and a4[0] is True)
check("C4 the program hands the app's state to the message part; the phone's QR for the app stands above ntfy's", "notify.APP_STATE = phonelink.app_state" in asrc and "/api/app-qr.svg" in asrc and "Best: the Restalker app" in asrc
      and asrc.index("Best: the Restalker app") < asrc.index("ntfy", asrc.index("Best: the Restalker app")))
s0 = phonelink.app_state()
check("C5 phonelink.app_state: (running, linked) - (False, False) on a PC without a link", s0 == (False, False), s0)
dv = lambda ver, running=True: {"version": ver, "running": running}
check("C6 the days between this PC's update and the phone's: a running linked app OLDER than 1.1.15 stays quiet when ntfy is installed - so ntfy stays in use for it (nothing falls between the two)",
      phonelink.app_state(devs=[dv("1.1.14")]) == (False, True) and phonelink.app_state(devs=[dv("1.1.15")]) == (True, True) and phonelink.app_state(devs=[dv("1.2.0")]) == (True, True)
      and phonelink.app_state(devs=[dv("")]) == (False, True) and phonelink.app_state(devs=[dv("1.1.15b")]) == (True, True))
check("C7 two phones, one of them still on the older app: ntfy stays in use; a phone that is not running does not count either way",
      phonelink.app_state(devs=[dv("1.1.15"), dv("1.1.14")]) == (False, True) and phonelink.app_state(devs=[dv("1.1.15"), dv("1.1.14", False)]) == (True, True)
      and phonelink.app_state(devs=[dv("1.1.15", False)]) == (False, True) and phonelink.app_state(devs=[]) == (False, False))

# ---------------------------------------------------------------- D: the sign-in marks come from the store's own account page
V = multibuy.account_page_verdict
check("D1 THE FAULT (signed in everywhere, every mark said 'sign in!'): the account page opened with 'Sign out' / 'Order history' -> signed in",
      V("gamestop", "https://www.gamestop.com/account/", "Hello Steven. Account overview. Order History. Payment methods. Sign Out. " * 2)[0] is True and
      V("walmart", "https://www.walmart.com/account", "Welcome back! Purchase history. Manage account. Sign out of your account " * 2)[0] is True)
check("D2 the page asks to sign in -> not signed in", V("gamestop", "https://www.gamestop.com/login/", "Sign in or create an account. Returning customers. Forgot your password? " * 2)[0] is False and
      V("walmart", "https://www.walmart.com/account/login", "Sign in or create account. Enter your email. Forgot password " * 2)[0] is False)
rb = V("gamestop", "https://www.gamestop.com/account/", "Robot or human? Press and hold the button to verify you are a human " * 3)
check("D3 a robot check or an empty page is 'could not check' with its reason - never 'sign in!'", rb[0] is None and "robot" in rb[1] and V("walmart", "https://www.walmart.com/blocked", "x" * 100)[0] is None and V("gamestop", "u", "short")[0] is None, rb)
multibuy._SIGNED_FILE = os.path.join(tempfile.mkdtemp(), "browser_signed.json")
now = time.time()
multibuy._signed_note("chrome", "gamestop", True, now=now - 3600)
seen1 = multibuy._signed_seen("chrome", "gamestop", now=now); seen2 = multibuy._signed_seen("chrome", "walmart", now=now)
multibuy._signed_note("chrome", "gamestop", False, now=now)
check("D4 a browser seen signed in is remembered for 14 days (a page that cannot be checked does not turn the mark red); a real sign-out clears it",
      seen1 > 0 and seen2 == 0 and multibuy._signed_seen("chrome", "gamestop", now=now) == 0 and multibuy._SIGNED_KEEP == 14 * 86400.0 and
      multibuy._ago(now - 600, now) == "10 min ago", (seen1, seen2))
ms = src("matrix_ui.py")
check("D5 the table shows three states: a tick, 'sign in!', and 'could not check' with its reason", "could not check" in ms and "sign in!" in ms and "signed_why" in ms)

# ---------------------------------------------------------------- E: THE MEMORY GUARD
class MI:
    def __init__(self, rss, private=None):
        self.rss = int(rss * 1048576)
        if private is not None: self.private = int(private * 1048576)
class FP:
    def __init__(self, pid, ppid, ct, cmd=(), rss=10, private=None):
        self.pid, self._ppid, self._ct, self._cmd, self._mi = pid, ppid, ct, list(cmd), MI(rss, private)
        self.info = {"pid": pid, "ppid": ppid, "create_time": ct}
    def cmdline(self): return self._cmd
    def memory_info(self): return self._mi
class FakePs:
    def __init__(self, procs): self.procs = procs
    def process_iter(self, attrs=None): return list(self.procs)
me = FP(100, 1, 1000.0, ["python", "app.py"], rss=300, private=900)
procs = [me,
    FP(200, 100, 1010.0, ["chrome.exe", "--rk-store=amazon"], rss=50, private=400),              # a reader this program started
    FP(201, 200, 1011.0, ["chrome.exe", "--type=renderer"], rss=20, private=3000),               # its page: 3 GB TAKEN, 20 MB in use (the leak nobody saw)
    FP(300, 100, 1012.0, ["node", "driver"], rss=80, private=200),                               # an automation helper
    FP(400, 9999, 1020.0, ["chrome.exe", "--rk-store=alerts", "--remote-debugging-port=9333"], rss=40, private=600),   # its starter has ended: not a child any more
    FP(401, 400, 1021.0, ["chrome.exe", "--type=renderer"], rss=30, private=5000),
    FP(500, 1, 900.0, ["game.exe"], rss=9000, private=20000),                                    # somebody else's program
    FP(501, 201, 500.0, ["old.exe"], rss=5, private=7000),                                       # a parent NUMBER handed on: older than its "parent" - not ours
    FP(600, 100, 1030.0, ["msedge.exe", "--rk-store=buy-edge"], rss=10, private=100),
]
cpu_monitor._MARKS.clear()
c = cpu_monitor.census(FakePs(procs), me)
check("E1 THE FAULT: what a part has TAKEN is counted (3 GB in a page that has 20 MB in use), not what is in use at the moment",
      abs(c["parts"].get("amazon", 0) - 3400) < 1 and c["py"] == 900, c)
check("E2 a browser of this program whose starter has ended is found by its mark and counted (it was invisible)", abs(c["parts"].get("alerts", 0) - 5600) < 1 and c["strays"] == 1 and c["browsers"].get("alerts") == 1, c)
check("E3 somebody else's program is never counted - also not when Windows handed it a parent number of ours", "game.exe" not in str(c) and abs(c["total"] - (900 + 3400 + 200 + 5600 + 100)) < 1 and c["parts"].get("helpers") == 200, c)
check("E4 without Windows' own figure (another system) the nearest there is is used, and a process that cannot be read is skipped",
      cpu_monitor._priv_mb(FP(1, 0, 1.0, rss=64)) == 64 and cpu_monitor._priv_mb(FP(1, 0, 1.0, rss=64, private=512)) == 512)
with cpu_monitor._LOCK:
    cpu_monitor._STATE["priv"] = c; cpu_monitor._STATE["priv_hist"] = [c["total"]]
pt = cpu_monitor.priv_text()
check("E5 the diagnostics (and the first lines of every report) name each part and what it has taken", "MEMORY TAKEN" in pt and "alerts 5.5 GB" in pt and "amazon 3.3 GB" in pt and "not this program's own children: 1" in pt and "cpu_monitor.priv_text()" in asrc, pt)

D = memguard.decide
GB = 64.0
T0 = 1_800_000_000.0          # (the clock is the real one: seconds since 1970)
def fresh(): return {}
check("E6 plenty of free memory, every part small: nothing is done", D(T0, GB, 20.0, {"amazon": 3.4, "alerts": 5.6, "buyer": 4.0}, 0.9, fresh()) is None)
a = D(T0, GB, 0.8, {"amazon": 3.4, "alerts": 5.6, "buyer": 4.0, "helpers": 9.0}, 0.9, fresh())
check("E7 THE NIGHT OF 2026-12-06 (0.8 GB free): the part that holds the most is started fresh - at once, never the helpers", a and a[0] == "restart" and a[1] == "alerts" and "0.8 GB of free memory" in a[2] and a[3] is False, a)
stt = fresh(); a1 = D(T0, GB, 0.8, {"amazon": 3.4, "alerts": 5.6}, 0.9, stt); stt["last_act"] = T0; stt.setdefault("part_at", {})["alerts"] = T0
a2 = D(T0 + 60, GB, 0.8, {"amazon": 3.4, "alerts": 5.6}, 0.9, stt)
a3 = D(T0 + memguard.ACT_EVERY, GB, 0.8, {"amazon": 3.4, "alerts": 5.6}, 0.9, stt)
check("E8 one part at a time (3 minutes apart), and the same part not again within 20 minutes - then the next biggest", a2 is None and a3 and a3[1] == "amazon", (a2, a3))
check("E9 never while something is being bought", D(T0, GB, 0.5, {"buyer": 30.0}, 0.9, fresh(), busy=True) is None)
stt = fresh()
b1 = D(T0, GB, 30.0, {"amazon": 20.0}, 0.9, stt); b2 = D(T0 + memguard.OVER_FOR + 1, GB, 30.0, {"amazon": 20.0}, 0.9, stt)
check("E10 a single part over its ceiling (19 GB on this PC) for 5 minutes is started fresh although the PC has plenty free: a leak is cut off early",
      b1 is None and b2 and b2[0] == "restart" and b2[1] == "amazon" and "limit" in b2[2], (b1, b2))
stt = fresh(); seq = []
parts8 = {"amazon": 2.4, "walmart": 2.6, "buyer": 2.8, "gamestop": 2.0, "alerts": 1.6}      # (v171: all under a window's own 3 GB limit - this is the "PC is short" rule alone)
for i in range(8):                                    # (the PC stays short although parts are started fresh: something else holds the memory)
    tnow = T0 + i * memguard.ACT_EVERY
    a_ = D(tnow, GB, 0.8, parts8, 0.9, stt)
    if a_ and a_[0] == "restart":
        seq.append(a_[1]); stt["last_act"] = tnow; stt.setdefault("part_at", {})[a_[1]] = tnow
later = D(T0 + memguard.LOW_SPAN + 8 * memguard.ACT_EVERY, GB, 0.8, parts8, 0.9, stt)
c1 = D(T0, GB, 30.0, {"amazon": 2.5, "walmart": 2.8, "buyer": 2.9, "gamestop": 2.2}, 0.9, fresh())
check("E11 the PC stays short although three parts were started fresh: it stops there (the memory is somebody else's - no endless restarts); half an hour later it looks again. A big but healthy program alone is no reason to act",
      seq == ["buyer", "walmart", "amazon"] and later and later[0] == "restart" and c1 is None, (seq, later, c1))
stt = fresh()
e1 = D(T0, GB, 30.0, {"amazon": 1.0}, 7.0, stt); e2 = D(T0 + memguard.PY_FOR + 1, GB, 30.0, {"amazon": 1.0}, 7.0, stt)
stt["self_at"] = T0 + 700; e3 = D(T0 + 700 + 3600, GB, 30.0, {"amazon": 1.0}, 7.0, stt)
check("E12 the program itself (not a browser) over its ceiling for 10 minutes: it closes and opens again by itself - at most once in 6 hours", e1 is None and e2 and e2[0] == "self" and e3 is None, (e1, e2, e3))
stt = fresh()
f1 = D(T0, GB, 0.2, {"amazon": 0.5, "alerts": 0.4}, 0.6, stt); f2 = D(T0 + memguard.TELL_AFTER + 1, GB, 0.2, {"amazon": 0.5, "alerts": 0.4}, 0.6, stt)
stt["told"] = T0 + 301; f3 = D(T0 + 301 + 3600, GB, 0.2, {"amazon": 0.5}, 0.6, stt)
check("E13 the PC is out of memory and it is NOT this program (its parts are small): nothing of it is closed - you are told, once in 6 hours", f1 is None and f2 == ("tell",) and f3 is None, (f1, f2, f3))
tt = memguard.tell_text(64.0, 0.2, 1.5, False); tt2 = memguard.tell_text(64.0, 0.2, 40.0, True)
check("E14 the message says how much is Restalker's and what to do - and names no other program", "1.5 GB" in tt and "other programs or Windows" in tt and "restart the PC" in tt and "too much" in tt2 and "Start again" in tt2 and ".exe" not in tt + tt2)
stt = fresh(); stt["asked"] = {"amazon": (T0, 18.0)}
g1 = D(T0 + memguard.ASK_WAIT + 1, GB, 0.8, {"amazon": 18.0}, 0.9, stt)
stt = fresh(); stt["asked"] = {"amazon": (T0, 18.0)}
g2 = D(T0 + memguard.ASK_WAIT + 1, GB, 0.8, {"amazon": 2.0}, 0.9, stt)
check("E15 a reader that was asked to start fresh at a quiet moment and is still as big 5 minutes later is closed outright; one that shrank is left alone", g1 and g1[0] == "restart" and g1[3] is True and (g2 is None or g2[1] != "amazon" or g2[3] is False), (g1, g2))
junk = [D(T0, GB, None, {}, 0.0, fresh()), D(T0, 0.0, 0.0, {}, 0.0, fresh()), D(T0, GB, -5.0, {"x": float("1e9")}, 0.0, fresh(), busy=True)]
check("E16 odd input does no harm (adversarial: nothing measured, a PC without memory figure, absurd sizes while buying)", junk[0] is None and junk[2] is None, junk)
# step(): the right hook for each part
calls = []
import ground_truth_poller as g
real = (g.kill_store_browsers, amazon_buy.memory_restart, multibuy.memory_restart, cpu_monitor.priv_now, cpu_monitor.ram_gb, cpu_monitor.pc_free_gb)
g.kill_store_browsers = lambda part: (calls.append(("kill", part)), 2)[1]
amazon_buy.memory_restart = lambda why: (calls.append(("buyer", why)), True)[1]
multibuy.memory_restart = lambda kind, why="": (calls.append(("buy", kind)), True)[1]
cpu_monitor.ram_gb = lambda: 64.0; cpu_monitor.pc_free_gb = lambda minutes=2: 0.8
told = []; memguard.TELL = lambda t, m, k: told.append((t, m, k)); memguard.BUSY = lambda: ""; memguard.LOG = lambda m: calls.append(("log", m)); memguard.SELF = None
def run(parts, py=900.0, t=1_800_000_000.0):
    memguard._S["state"] = {}; calls.clear()
    cpu_monitor.priv_now = lambda max_age=180.0: {"at": time.time(), "parts": dict(parts), "n": {}, "py": py, "total": py + sum(parts.values()), "browsers": {}, "strays": 0}
    return memguard.step(now=t)
r1 = run({"alerts": 5600.0, "amazon": 900.0}); k1 = [x for x in calls if x[0] != "log"]
r2 = run({"buyer": 9000.0}); k2 = [x for x in calls if x[0] != "log"]
r3 = run({"buy-edge": 8000.0}); k3 = [x for x in calls if x[0] != "log"]
g._WD["walmart"] = {"persist": {"owner": 1}}
r4 = run({"walmart": 7000.0}); k4 = [x for x in calls if x[0] != "log"]; asked = g._WD["walmart"].get("recycle_now") is True and "walmart" in memguard._S["state"].get("asked", {})
g._WD.pop("walmart", None)
check("E17 each part is started fresh its own way: the alert browser is closed (it comes back by itself), the buying browser by its own restart, another buying browser by its own, a store's reader is asked for its quiet restart",
      k1 == [("kill", "alerts")] and k2 and k2[0][0] == "buyer" and k3 == [("buy", "edge")] and k4 == [] and asked, (k1, k2, k3, k4, asked))
check("E18 every step is written into the log and kept for the diagnostics", any(x[0] == "log" and "[memory]" in x[1] for x in calls) and "started fresh" in memguard.text() or "asked to start fresh" in memguard.text(), memguard.text()[-300:])
memguard._S["state"] = {"over": {"pc": 1_800_000_000.0 - 400}}; calls.clear()
cpu_monitor.pc_free_gb = lambda minutes=2: 0.3
cpu_monitor.priv_now = lambda max_age=180.0: {"at": time.time(), "parts": {"amazon": 500.0}, "n": {}, "py": 600.0, "total": 1100.0, "browsers": {}, "strays": 0}
r5 = memguard.step(now=1_800_000_000.0)
check("E19 out of memory and not this program's doing: ONE message to you (PC + phone), nothing of the program is closed", r5 == ("tell",) and len(told) == 1 and told[0][0] == "PROBLEM - the PC is out of memory" and not [x for x in calls if x[0] in ("kill", "buyer", "buy")], (r5, told, calls))
(g.kill_store_browsers, amazon_buy.memory_restart, multibuy.memory_restart, cpu_monitor.priv_now, cpu_monitor.ram_gb, cpu_monitor.pc_free_gb) = real
check("E20 the guard is started with the program, never acts during a checkout (the update's own rule), and can start the program again the way an update does",
      "memguard.start(log, busy=_update_busy" in asrc and "self_restart=lambda: lifeline.run_limited(updater._restart, 20)" in asrc and "memguard.text()" in asrc)
check("E21 the buying browsers' own memory restarts refuse during a checkout, a sign-in window or a check", "def memory_restart(why)" in src("amazon_buy.py") and "checkout_busy()" in src("amazon_buy.py").split("def memory_restart(why)")[1][:900]
      and "w.busy or w.visible_for or w.view_on or busy()" in src("multibuy.py"))
check("E22 the self-check's 'out of memory' line says how much is this program's", "this program's own parts hold" in asrc)

# ---------------------------------------------------------------- F: one order - the shared lock for store checkouts, and never on an unreadable record
keep = (multibuy.STILL, multibuy._HOLD["on"]); multibuy._HOLD["on"] = False
multibuy.STILL = lambda key: {"wanted": True}
s1 = multibuy._still_sure({"key": "k"})
multibuy.STILL = lambda key: {"wanted": True, "attempted": True}
s2 = multibuy._still_sure({"key": "k"})
multibuy.STILL = lambda key: {"wanted": False}
s3 = multibuy._still_sure({"key": "k"})
n = {"n": 0}
def bad(key):
    n["n"] += 1; raise RuntimeError("the buying engine did not answer")
multibuy.STILL = bad
t0 = time.time(); s4 = multibuy._still_sure({"key": "k"}, wait=0.01); dt = time.time() - t0
def flaky(key):
    n["n"] += 1
    if n["n"] < 3: raise RuntimeError("x")
    return {"wanted": True}
n["n"] = 0; multibuy.STILL = flaky
s5 = multibuy._still_sure({"key": "k"}, wait=0.01)
multibuy.STILL = lambda key: {"wanted": True, "submissionPending": True}
s6 = multibuy._still_sure({"key": "k"}); s7 = multibuy._still_sure({"key": "k"}, pending_ok=True)
old_sw = multibuy._still_wanted({"key": "k"})
check("F1 THE REVIEW'S PC-03: the product's record cannot be read right before Place order -> nothing is ordered (until v169: 'yes, go on')",
      s4[0] is None and "could not be read" in s4[1] and n["n"] >= 1 and dt < 2.0, (s4, dt))
check("F2 ... it is read again at once first (a hiccup does not cost the order)", s5 == (True, ""), s5)
check("F3 wanted -> go; ordered by another browser / switched off -> not ordered, with the reason", s1 == (True, "") and s2[0] is False and "ordered" in s2[1] and s3[0] is False and "switched off" in s3[1], (s1, s2, s3))
check("F4 the Amazon way keeps its own rule (this browser holds the turn); a checkout still on its way is not ended by a hiccup", s6[0] is False and s7 == (True, "") and old_sw is True)
multibuy.STILL, multibuy._HOLD["on"] = keep
msrc = src("multibuy.py")
check("F5 both places that press Place order use the sure look", msrc.count("sure, why_not = _still_sure(job") == 2)
# the shared lock for a store checkout
multibuy.GROUP_ASIN = lambda gk: {"hobbit|box": "B0HOBBIT01", "bb-link-7": "B0HOBBIT01"}.get(gk)
la = multibuy._lock_asin({"group": "hobbit|box", "key": "bb-link-7"}); lb = multibuy._lock_asin({"group": "none", "key": "nope"})
multibuy.GROUP_ASIN = None; lc = multibuy._lock_asin({"group": "hobbit|box"})
check("F6 THE REVIEW'S PC-02: a store checkout asks your devices' shared lock under the product's own Amazon number (the one the phones ask with)", la == "B0HOBBIT01" and lb is None and lc is None, (la, lb, lc))
rel = []
class FR:
    @staticmethod
    def holds(a): return True
    @staticmethod
    def release(a, result, **k): rel.append((a, result)); return True
sys.modules["relay_real"] = sys.modules["relay"]; sys.modules["relay"] = FR
multibuy._claimed.clear(); multibuy._claimed["hobbit|box"] = ("bought", time.time())
j1 = {"group": "hobbit|box", "key": "bb-link-7", "_lock_asin": "B0HOBBIT01"}; multibuy._relay_release_job(j1)
multibuy._claimed.clear()
j2 = {"group": "hobbit|box", "key": "bb-link-7", "_lock_asin": "B0HOBBIT01"}; multibuy._relay_release_job(j2)
j3 = {"group": "hobbit|box", "key": "bb-link-7"}; multibuy._relay_release_job(j3)
sys.modules["relay"] = sys.modules.pop("relay_real")
check("F7 ... and gives it back when it ends: bought keeps your other devices out, anything else frees the product at once; a job that never held it does nothing",
      rel == [("B0HOBBIT01", "bought"), ("B0HOBBIT01", "failed")] and "_lock_asin" not in j1, rel)
check("F8 the lock is asked at the Place-order turn of every store, and released in the checkout's own 'finally'", "a = job[\"key\"] if \":amz:\" in owner else _lock_asin(job)" in msrc and "_relay_release_job(job)" in msrc
      and "multibuy.GROUP_ASIN = _group_asin" in src("amazon_buy.py"))
check("F9 a product without an Amazon listing has no lock number: its store checkout goes on as before (never locked out)", amazon_buy._group_asin("") is None and amazon_buy._group_asin("no such product") is None)

# ---------------------------------------------------------------- G: Add all / Add newest MTG products
data = {"products": [{"a": "B0OLD00001", "n": "Throne of Eldraine Collector Booster Box", "k": "box", "gy": "2019"}, {"a": "B0NEW00001", "n": "The Hobbit Collector Booster Box", "k": "box", "gy": "2026"},
                     {"a": "B0NEW00002", "n": "Next Year Bundle", "k": "bundle", "gy": "2027"}, {"a": "B0FLAG0001", "n": "Flagged Box", "k": "box", "gy": "2021", "new": True}, {"a": "bad", "gy": "2026"}, "junk"]}
dec = time.mktime((2026, 12, 6, 12, 0, 0, 0, 0, -1)); feb = time.mktime((2027, 2, 1, 12, 0, 0, 0, 0, -1)); aug = time.mktime((2027, 8, 15, 12, 0, 0, 0, 0, -1))
app._central_new["items"] = [{"a": "B0GAIN0001", "n": "Gained since the last reading"}]
nd = app._central_newest(data, now=dec); nf = app._central_newest(data, now=feb); na = app._central_newest(data, now=aug)
app._central_new["items"] = []
check("G1 the newest: this year's sets and later, what the list marks as new, what it gained since this PC last read it", nd == {"B0NEW00001", "B0NEW00002", "B0FLAG0001", "B0GAIN0001"}, nd)
check("G2 no gap on the first of January: in February last autumn's sets still count; from the summer on, the new year's", "B0NEW00001" in nf and "B0NEW00001" not in na and "B0NEW00002" in na, (nf, na))
check("G3 odd list entries do no harm (adversarial)", app._central_newest({}, now=dec) == set() and app._central_newest({"products": "x"}, now=dec) == set() and app._central_newest(None, now=dec) == set())
check("G4 the page has both buttons - 'Add all MTG products' and 'Add newest MTG products' - and the old name is gone", ">Add all MTG products</button>" in asrc and ">Add newest MTG products</button>" in asrc and ">Add preloaded products</button>" not in asrc
      and "addPreloaded(this, true)" in asrc and "JSON.stringify(newest ? {newest: true} : {})" in asrc)
r_all = app._add_central_list(lambda: {"products": []})
check("G5 an empty list changes nothing; 'newest' with nothing new says so", r_all[0] is False and "Nothing new - you have the newest products already." in asrc)

# ---------------------------------------------------------------- H: the store page part is the same file the phone app carries
pc_part = src(os.path.join("buyer_engine", "store_content.js"))
check("H1 the store page part knows a page its store says does not exist, waits for a price that is drawn late, and reads a cart line's name from more than its link",
      "goneWords" in pc_part and "priceWait" in pc_part and "pdpSkuAlt" in pc_part)
man = json.load(open(os.path.join(P, "buyer_engine", "manifest.json")))
check("H2 the buying engine's version went up with it", str(man.get("version", "")).startswith("3.23.") and int(str(man["version"]).split(".")[-1]) >= 94 and NOW in src(os.path.join("buyer_engine", "bb_engine.js")), man.get("version"))

# (found while preparing this release: the buying browser tells the program which code it runs - the bridge's mark, the Best Buy
#  engine's and the stores' engine's - and the program takes anything that is not exactly its own version for an OLD engine: it
#  restarts the buying browser and refuses its commands. Every mark must say this version.)
eng = lambda f: src(os.path.join("buyer_engine", f))
bridge = re.search(r"const CODE = '(v\d+)'", eng("detector_bridge.js")).group(1)
bbc = re.search(r'RestalkerBestBuy = \{CODE: "(v\d+)"', eng("bb_engine.js")).group(1)
shops = re.findall(r"return \{CODE: '(v\d+)'", eng("store_engine.js"))
others = re.findall(r"\{CODE: '(v\d+)'", eng("rk_reader.js") + eng("rk_windows.js"))
rd = re.findall(r"CODE(?: =|:) '(v\d+)'", src(os.path.join("reader_engine", "background.js")) + src(os.path.join("reader_engine", "rk_reader.js")))
code = f"{bridge}/{bbc}" + ("" if shops and all(x == bbc for x in shops) else "+shops" + "".join(shops))
amazon_buy._engine.update(stale_restarts=0, restart_now=False); lg = []; keep_log = amazon_buy._log; amazon_buy._log = lambda m: lg.append(m)
amazon_buy._engine_version_check(man.get("name"), code)
fresh_ok = not amazon_buy._engine.get("restart_now") and not lg
amazon_buy._engine_version_check(man.get("name"), "v169/v170+shopsv169")
stale = bool(amazon_buy._engine.get("restart_now")) and lg
amazon_buy._engine.update(stale_restarts=0, restart_now=False); amazon_buy._log = keep_log
check("H3 every mark of the buying engine says this version: the program takes the engine's files for its own (and an engine with an older mark for an old one)",
      code == f"{app.KIT_VERSION}/{app.KIT_VERSION}" and app.KIT_VERSION in man.get("name", "") and app.KIT_VERSION in (man.get("action") or {}).get("default_title", app.KIT_VERSION) and len(shops) == 2
      and all(x == app.KIT_VERSION for x in others) and len(others) == 2 and len(rd) == 2 and all(x == app.KIT_VERSION for x in rd) and fresh_ok and stale, (code, man.get("name", "")[:40], others, rd, fresh_ok, bool(stale)))

# ---------------------------------------------------------------- I: the pages still parse
r = subprocess.run([sys.executable, os.path.join(os.path.dirname(os.path.abspath(__file__)), "pc_jscheck.py"), P], capture_output=True, text=True)
check("I1 every script on every page of the program still parses", r.returncode == 0 and "FAIL" not in r.stdout, (r.stdout + r.stderr)[-400:])

print(f"\n{sum(out)}/{len(out)} passed")
sys.exit(0 if all(out) else 1)
