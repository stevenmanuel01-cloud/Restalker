"""Can the PC program's alert browser get a browser-push sign-up at all - started exactly as the program starts it, on real Windows
with the real Chrome and Edge? And what do HotStock's and TrackaLacker's own pages do in it? Lines start with PUSH."""
import os, sys, json, time, subprocess, tempfile, threading, http.server, socketserver, zipfile, shutil, urllib.request
from playwright.sync_api import sync_playwright

ZIP = sys.argv[1]
prog = tempfile.mkdtemp(prefix="rkprog_")
zipfile.ZipFile(ZIP).extractall(prog)
progdir = next(os.path.join(prog, d) for d in os.listdir(prog) if os.path.isdir(os.path.join(prog, d)))
sys.path.insert(0, progdir); os.chdir(progdir); os.environ["RK_TEST_NOEXIT"] = "1"
import push_listener as pl

root = tempfile.mkdtemp(prefix="rksw_")
open(os.path.join(root, "index.html"), "w").write("<html><body>push probe</body></html>")
open(os.path.join(root, "sw.js"), "w").write("self.addEventListener('install', e => self.skipWaiting()); self.addEventListener('push', e => {});")


class H(http.server.SimpleHTTPRequestHandler):
    def __init__(self, *a, **k): super().__init__(*a, directory=root, **k)
    def log_message(self, *a): pass


srv = socketserver.TCPServer(("127.0.0.1", 0), H); sport = srv.server_address[1]
threading.Thread(target=srv.serve_forever, daemon=True).start()
OWN = f"http://127.0.0.1:{sport}"
KEY = "BEl62iUYgUivxIkv69yViEuiBIa-Ib9-SkvMeAtA3LFgDzkrxZJjSgSnfckjBJuBkr3qBUYIHBQFLXYp5Nksh8U"
SUB = """async (key) => { try {
  const pad = '='.repeat((4 - key.length % 4) % 4); const raw = atob((key + pad).replace(/-/g, '+').replace(/_/g, '/')); const k = Uint8Array.from([...raw].map(c => c.charCodeAt(0)));
  const reg = await navigator.serviceWorker.register('/sw.js'); await navigator.serviceWorker.ready;
  const t0 = Date.now(); const s = await Promise.race([reg.pushManager.subscribe({userVisibleOnly: true, applicationServerKey: k}), new Promise((_, rej) => setTimeout(() => rej(new Error('no answer in 40 s')), 40000))]);
  return {ok: true, ms: Date.now() - t0, endpoint: new URL(s.endpoint).host, perm: Notification.permission};
} catch (e) { return {ok: false, error: String(e && (e.name + ': ' + e.message)).slice(0, 220), perm: Notification.permission}; } }"""
STATE = """async () => { const regs = await navigator.serviceWorker.getRegistrations(); const out = [];
  for (const r of regs) { let sub = null; try { sub = await r.pushManager.getSubscription(); } catch (e) {} out.push({script: ((r.active || r.installing || r.waiting || {}).scriptURL || '').slice(0, 90), sub: sub ? new URL(sub.endpoint).host : null}); }
  return {perm: Notification.permission, workers: out, scripts: [...document.scripts].map(s => s.src).filter(s => /onesignal|push|firebase|sw|notif|pusher|webpush/i.test(s)).map(s => s.slice(0, 90)).slice(0, 10),
          onesignal: typeof window.OneSignal, title: document.title.slice(0, 60), manifest: (document.querySelector('link[rel=manifest]') || {}).href || null}; }"""


def exes():
    out = []
    for base in (os.environ.get(k) for k in ("ProgramFiles", "ProgramFiles(x86)", "LocalAppData")):
        if base:
            for rel in (("Google", "Chrome", "Application", "chrome.exe"), ("Microsoft", "Edge", "Application", "msedge.exe")):
                p = os.path.join(base, *rel)
                if os.path.exists(p) and p not in out:
                    out.append(p)
    return out


def run(exe, how, port):
    name = os.path.basename(exe)
    prof = tempfile.mkdtemp(prefix="rkprof_")
    hosts = ["127.0.0.1:%d" % sport, "www.hotstock.io", "hotstock.io", "www.trackalacker.com", "trackalacker.com"]
    pre = None
    if how == "as the program starts it":
        try:
            pre = pl.preallow_notifications(prof, hosts)
        except Exception as e:
            pre = "FAILED " + repr(e)[:120]
        args = [exe, f"--remote-debugging-port={port}", f"--user-data-dir={prof}", "--no-first-run", "--no-default-browser-check", "--window-position=-32000,-32000", "--window-size=1200,850",
                "--disable-session-crashed-bubble", "--hide-crash-restore-bubble", "--disable-renderer-backgrounding", "--disable-background-timer-throttling",
                "--disable-backgrounding-occluded-windows", "--rk-store=alerts", "--mute-audio", "--disable-back-forward-cache", "about:blank"]
    else:
        args = [exe, f"--remote-debugging-port={port}", f"--user-data-dir={prof}", "--no-first-run", "--no-default-browser-check", "about:blank"]
    proc = subprocess.Popen(args, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
    ok = False
    for _ in range(60):
        try:
            urllib.request.urlopen(f"http://127.0.0.1:{port}/json/version", timeout=1).read(); ok = True; break
        except Exception:
            time.sleep(0.5)
    res = {"browser": name, "how": how, "pre-allowed by the program": pre, "started": ok}
    if not ok:
        print("PUSH " + json.dumps(res), flush=True); proc.kill(); return
    try:
        with sync_playwright() as pw:
            br = pw.chromium.connect_over_cdp(f"http://127.0.0.1:{port}")
            res["version"] = br.version
            ctx = br.contexts[0]
            if how != "as the program starts it":
                try:
                    ctx.grant_permissions(["notifications"])
                except Exception as e:
                    res["grant"] = repr(e)[:100]
            pg = ctx.new_page(); cons = []
            pg.on("console", lambda m: cons.append(m.type + ": " + m.text[:160]) if m.type in ("error", "warning") and len(cons) < 12 else None)
            pg.goto(OWN + "/index.html")
            res["own page"] = pg.evaluate(SUB, KEY)
            print("PUSH " + json.dumps(res), flush=True)
            for site in ("https://www.hotstock.io/", "https://www.trackalacker.com/"):
                r = {"browser": name, "how": how, "site": site}
                try:
                    cons.clear(); reqs = []
                    pg.on("request", lambda q: reqs.append(q.method + " " + q.url.split("?")[0][:100]) if any(x in q.url.lower() for x in ("onesignal", "push", "fcm", "firebase", "subscri", "notif", "sw.js", "worker")) and len(reqs) < 40 else None)
                    pg.goto(site, wait_until="domcontentloaded", timeout=45000); time.sleep(12)
                    r["at first"] = pg.evaluate(STATE)
                    if r["at first"].get("onesignal") != "undefined":
                        r["asked OneSignal to sign up"] = pg.evaluate("""async () => { try { const O = window.OneSignal; const out = {};
                            if (O.registerForPushNotifications) { out.call = 'registerForPushNotifications'; await Promise.race([Promise.resolve(O.registerForPushNotifications()), new Promise(r => setTimeout(r, 20000))]); }
                            else if (O.Notifications && O.Notifications.requestPermission) { out.call = 'Notifications.requestPermission'; await Promise.race([O.Notifications.requestPermission(), new Promise(r => setTimeout(r, 20000))]); }
                            else if (O.push) { out.call = 'push'; O.push(function () { O.registerForPushNotifications && O.registerForPushNotifications(); }); await new Promise(r => setTimeout(r, 15000)); }
                            try { out.enabled = await Promise.race([O.isPushNotificationsEnabled ? O.isPushNotificationsEnabled() : (O.User && O.User.PushSubscription ? O.User.PushSubscription.optedIn : null), new Promise(r => setTimeout(() => r('no answer'), 8000))]); } catch (e) { out.enabledErr = String(e).slice(0, 120); }
                            return out; } catch (e) { return {error: String(e).slice(0, 200)}; } }""")
                        time.sleep(8)
                        r["afterwards"] = pg.evaluate(STATE)
                    r["console"] = cons[:8]; r["asked"] = reqs[:24]
                except Exception as e:
                    r["error"] = repr(e)[:200]
                print("PUSH " + json.dumps(r)[:3800], flush=True)
            br.close()
    except Exception as e:
        res["error"] = repr(e)[:300]
        print("PUSH " + json.dumps(res), flush=True)
    finally:
        try:
            subprocess.run(["taskkill", "/F", "/T", "/PID", str(proc.pid)], capture_output=True)
        except Exception:
            pass
        shutil.rmtree(prof, ignore_errors=True)


port = 9555
for exe in exes():
    for how in ("as the program starts it", "plain"):
        port += 1
        try:
            run(exe, how, port)
        except Exception as e:
            print("PUSH " + json.dumps({"browser": exe, "how": how, "error": repr(e)[:300]}), flush=True)
print("PUSH done", flush=True)
