"""v163 (PC): the self-check really runs; the hourly health check reports by itself; the report starts with this PC's own facts.
usage: python3 v163_test.py <program folder>"""
import sys, os, re, time, tempfile, threading
P = sys.argv[1]; sys.path.insert(0, P); os.chdir(tempfile.mkdtemp())
out = []
def say(n, ok, more=""):
    out.append(bool(ok)); print(("PASS " if ok else "FAIL ") + n + (("  | " + str(more)[:300]) if more else ""))
import report
src = open(os.path.join(P, "app.py"), encoding="utf-8").read()
say("1 the self-check is STARTED by the program (v162 had put it into a loop that is never started)", "report.start_selfcheck()" in src and "report.HEALTH = _health" in src
    and "report.start_periodic(" not in src and "check_once()" not in report.start_periodic.__code__.co_names)
started = []
real_thread = threading.Thread
class T:
    def __init__(s, target=None, daemon=None, name=None, args=()): started.append(name); s.t = target
    def start(s): pass
    def is_alive(s): return False
threading.Thread = T; report.start_selfcheck(); threading.Thread = real_thread
say("1b it has its own thread", started == ["self-check"], started)
report.LOG = lambda m: None; report.TELL = lambda *a: None; report.direct = lambda: True; report.auto_on = lambda: True; report.code = lambda: "rkr-test"
report.BUILD = lambda: "--- a ---\nall fine\n"
sent = []
# (v168: each report is followed by its short summary - a message of its own, not counted as a report here)
put = lambda url, headers, body: (None if str(headers.get("Title") or "").endswith("(summary)") else sent.append((headers.get("Message"), body.decode()[:200])), 200)[1]
# (v170: a report goes to the relay and counts with its receipt; the message service is only the reserve - what goes out is caught there)
report._kept = lambda title, small: (sent.append((str(title).replace("[owner] ", "", 1), small[:200])), str(len(sent)))[1]
report.WAITING_FILE = os.path.join(tempfile.mkdtemp(), "report_waiting.json")
faults = ["tracker alerts are not heard: the alert browser has not connected for 31 min", "the PC has only 0.6 GB of free memory left"]
report.HEALTH = lambda: list(faults)
t0 = 1_800_000_000.0
r = report.health_once(now=t0, put=put)
say("2 the hourly check found a fault: a report goes out by itself, named after the fault", r == faults and len(sent) == 1 and sent[0][0].startswith("automatic: self-check: tracker alerts are not heard"), sent)
say("2b the report begins with the note and the SELF-CHECK line", sent and sent[0][1].startswith("REPORT: automatic: self-check: tracker alerts") and "SELF-CHECK: every part wrote its report" in sent[0][1])
report.health_once(now=t0 + 3600, put=put)
say("2c the same fault an hour later: not reported again (once in 6 hours)", len(sent) == 1)
report.health_once(now=t0 + 6 * 3600 + 60, put=put)
say("2d still there after 6 hours: once more", len(sent) == 2)
say("2e the status line names the faults", "FAULTS: tracker alerts are not heard" in report.status() and "the PC has only 0.6 GB" in report.status(), report.status()[-260:])
report.HEALTH = lambda: []; n = len(sent)
say("3 healthy: nothing is sent, and the status says so", report.health_once(now=t0 + 9 * 3600, put=put) == [] and len(sent) == n and "health - nothing wrong found" in report.status())
report.HEALTH = lambda: 1 / 0
r = report.health_once(now=t0 + 20 * 3600, put=put)
say("4 the check itself breaks: that is a fault too (told, not swallowed)", r and "the health check itself failed" in r[0] and len(sent) == n + 1)
report.auto_on = lambda: False; report.HEALTH = lambda: ["x"]; n = len(sent)
report.health_once(now=t0 + 40 * 3600, put=put)
say("5 automatic reports switched off by you: nothing is sent", len(sent) == n)
say("6 the report puts this PC's own facts and the health first, and the raw parts are cut", "--- this PC (v163) ---" in src and "--- health (v163" in src and "recon.report(60_000)" in src and "rows[-20:]" in src
    and src.index("--- this PC (v163) ---") < src.index("--- file versions"))
print(f"\n{sum(out)} of {len(out)} passed"); sys.exit(0 if all(out) else 1)
