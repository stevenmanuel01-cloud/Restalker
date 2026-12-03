"""Renders the program's pages and checks every <script> with node. usage: python3 jscheck.py <program folder>"""
import sys, os, tempfile, re, subprocess, shutil
P = os.path.abspath(sys.argv[1]); T = tempfile.mkdtemp(); shutil.copytree(P, T + "/p", ignore=shutil.ignore_patterns("__pycache__", "buyer_profile*"))
sys.path.insert(0, T + "/p"); os.chdir(T + "/p"); os.environ["RK_TEST_NOEXIT"] = "1"
import app
c = app.app.test_client(); bad = 0
for path in ("/", "/trackers", "/products", "/activity"):
    try:
        r = c.get(path)
    except Exception as e:
        print(path, "ERROR", type(e).__name__, e); bad += 1; continue
    if r.status_code != 200:
        print(path, "status", r.status_code); continue
    h = r.get_data(as_text=True)
    for i, m in enumerate(re.finditer(r"<script(?![^>]*src=)[^>]*>(.*?)</script>", h, re.S)):
        js = m.group(1)
        if not js.strip() or "application/json" in m.group(0)[:80]: continue
        f = f"{T}/s{i}.js"; open(f, "w", encoding="utf-8").write(js)
        q = subprocess.run(["node", "--check", f], capture_output=True, text=True)
        if q.returncode: bad += 1; print(path, "script", i, "SYNTAX ERROR:", q.stderr[:600])
    print(path, "ok,", len(h), "chars")
print("JS", "FAIL" if bad else "PASS")
