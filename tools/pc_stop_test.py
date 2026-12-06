"""v164: Stop and Start again - the page says Stopped (not "Actively watching"), has a Start again button, and a stopped program stays
quiet (the alert browser is not started again, no fault report). The page is tried in a real browser.
usage: python3 pc_stop_test.py <program folder>"""
import sys, os, time, threading, tempfile, socket
P = os.path.abspath(sys.argv[1]); sys.path.insert(0, P); os.chdir(tempfile.mkdtemp())
os.environ["RK_TEST_NOEXIT"] = "1"
for k in ("https_proxy", "HTTPS_PROXY", "http_proxy", "HTTP_PROXY"): os.environ.pop(k, None)
out = []
def say(n, ok, more=""):
    out.append(bool(ok)); print(("PASS " if ok else "FAIL ") + n + (("  | " + str(more)[:300]) if more else ""))
import app, push_listener, updater, lifeline
logs = []; app.log = lambda m, *a, **k: logs.append(str(m))
c = app.app.test_client()

# ---------------------------------------------------------------- A. the program
d = c.get("/api/status").get_json()
say("A1 the status tells the page which start of the program it is, and that it is not stopped", bool(d.get("boot")) and d.get("stopped") is False, (d.get("boot"), d.get("stopped")))
m = push_listener.manager()
m.wanted = True; m.recording = True
m.__dict__["_healing"] = {"fails": 6, "since": time.time() - 1600, "told": False, "restarts": 3, "last": ""}
say("A2 while watching, an alert browser that has not connected for 26 minutes IS a fault", any("tracker alerts are not heard" in x for x in app._health()), app._health())
app.STATE["running"] = False; app.STATE["stopped_all"] = True
say("A3 after Stop the same thing is no fault: the hourly check reports nothing for a program you stopped (until v163: a fault report 27 minutes after Stop)", app._health() == [], app._health())
told = []
m.park()
say("A4 Stop parks the alert browser: it is no longer wanted, so it is not started again and again (until v163 it was, and Stop's own sweep closed it each time)",
    m.wanted is False and m.recording is False and m._healing["since"] == 0.0 and m._healing["fails"] == 0)
m._heal(False, now=time.time() + 5000, tell=lambda *a: told.append(a))
say("A5 ... and the phone is not told 'tracker alerts are NOT being heard' for a stopped program", told == [])
m.set_recording(True)
say("A6 starting to watch wants it again", m.wanted is True)
m.park()
calls = []
updater._restart = lambda: calls.append(time.time())
app.STATE["running"] = True; app.STATE["stopped_all"] = False
r = c.post("/api/start_again").get_json()
say("A7 Start again while watching is refused (Stop first)", r.get("ok") is False and not calls, r)
app.STATE["running"] = False; app.STATE["stopped_all"] = True
r = c.post("/api/start_again").get_json(); time.sleep(1.0)
say("A8 Start again after Stop: the program starts itself afresh with the starter the updates use - once", r.get("ok") is True and len(calls) == 1 and any("Start again pressed" in x for x in logs), (r, len(calls)))
d = c.get("/api/status").get_json()
say("A9 the status says 'stopped' while it is", d.get("stopped") is True and d.get("running") is False)

# ---------------------------------------------------------------- B. the page, in a real browser
app._shutdown_everything = lambda *a, **k: None
app._kill_kit_processes = lambda *a, **k: None
app._stopped_browser_sweep = lambda *a, **k: None
app.amazon_buy.halt_now = lambda *a, **k: None
app.amazon_buy._multi_hold = lambda *a, **k: None
try:
    import phonelink; phonelink.goodbye = lambda *a, **k: None
except Exception:
    pass
app.STATE["running"] = True; app.STATE["stopped_all"] = False; app.STATE["stop_at"] = 0; calls.clear()
s = socket.socket(); s.bind(("127.0.0.1", 0)); PORT = s.getsockname()[1]; s.close()
from werkzeug.serving import make_server
srv = make_server("127.0.0.1", PORT, app.app, threaded=True)
threading.Thread(target=srv.serve_forever, daemon=True).start()
from playwright.sync_api import sync_playwright
with sync_playwright() as pw:
    br = pw.chromium.launch(executable_path="/opt/pw-browsers/chromium-1243/chrome-linux64/chrome", args=["--no-proxy-server"])
    page = br.new_page()
    errs = []; page.on("pageerror", lambda e: errs.append(str(e)[:200]))
    page.goto(f"http://127.0.0.1:{PORT}/", wait_until="domcontentloaded")
    page.wait_for_function("document.getElementById('startBtn') && document.getElementById('startBtn').innerText === 'Actively watching'", timeout=15000)
    say("B1 while watching the big button says 'Actively watching'", page.inner_text("#startBtn") == "Actively watching")
    page.click("#stopBtn")
    page.wait_for_function("document.getElementById('statusText').innerText.includes('STOPPED')", timeout=15000)
    time.sleep(2.0)                                 # (a few more status answers arrive: they must not turn it back)
    # (v170, owner 2026-12-05: "the pc version still doesn't restart when I click the start button (after stopping it)" - the big button
    #  was greyed out ("Stopped"); it IS the Start again button now)
    say("B2 after Stop the big button says 'Start again' and can be pressed - not 'Actively watching', not greyed out (the owner's reports)", page.inner_text("#startBtn") == "Start again" and not page.is_disabled("#startBtn"), page.inner_text("#startBtn"))
    st = page.inner_text("#statusText")
    say("B3 next to STOPPED there is a 'Start again' button, and no instruction to go to the folder and open start_app.bat by hand",
        page.locator("#startAgainBtn").count() == 1 and "Start again" in st and "start_app.bat" not in st, st[:200])
    say("B4 the diagnostics and 'Report problem' are still there after Stop", "Download diagnostics" in st and "Report problem" in st)
    page.reload(wait_until="domcontentloaded")
    page.wait_for_function("document.getElementById('statusText').innerText.includes('STOPPED')", timeout=15000)
    say("B5 the page opened or reloaded while the program is stopped shows the same: Start again on the big button and next to STOPPED", page.inner_text("#startBtn") == "Start again" and not page.is_disabled("#startBtn") and page.locator("#startAgainBtn").count() == 1)
    page.click("#startBtn")                          # (v170: the BIG button - the one the owner pressed)
    page.wait_for_function("document.getElementById('statusText').innerText.includes('STARTING AGAIN')", timeout=8000)
    spin = page.locator("#startBtn .rk-spin").count() == 1 and page.is_disabled("#startBtn")
    page.evaluate("startAgain()")                    # (pressed again while it starts: still one start)
    time.sleep(1.2)
    say("B6 the big button asks the program to start itself afresh (once, also when pressed twice), shows a turning circle, and the page says so", len(calls) == 1 and spin and "STARTING AGAIN" in page.inner_text("#statusText"), (len(calls), spin, page.inner_text("#statusText")[:80]))
    # the fresh copy of the program answers
    app.BOOT_ID = "fresh-copy-1"; app.STATE["stopped_all"] = False; app.STATE["running"] = True
    try:
        page.wait_for_function("document.getElementById('startBtn') && document.getElementById('startBtn').innerText === 'Actively watching'", timeout=20000)
    except Exception:
        print("DEBUG B7:", page.inner_text("#startBtn"), "|", page.inner_text("#statusText")[:120], "| boot on page:", page.evaluate("PAGE_BOOT"), "| restarting:", page.evaluate("RESTARTING"), "| errs:", errs[:2])
    say("B7 when the fresh copy answers the page loads again by itself and shows 'Actively watching' - no hand needed", page.inner_text("#startBtn") == "Actively watching" and "STARTING" not in page.inner_text("#statusText"),
        page.inner_text("#statusText")[:60])
    say("B8 the page had no script error", not errs, errs[:2])
    br.close()
print()
print("ALL PASSED: " + str(len(out)) if all(out) else f"SOME FAILED: {out.count(False)} of {len(out)}")
os._exit(0 if all(out) else 1)
