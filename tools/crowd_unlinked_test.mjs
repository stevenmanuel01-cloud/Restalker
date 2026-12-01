// The whole way of ONE sighting: the PC program's own code tells the relay (the real relay code, run locally), and devices that are
// NOT linked to that PC - each with its own random device code, no link, nothing shared - must hear it: pushed down an open
// connection, and found by a device that asks later. The line they get is saved, so the phone app's own reader can be tried on it.
// usage: node tools/crowd_unlinked_test.mjs <PC program folder> <relay address, e.g. http://127.0.0.1:8799> [file to save the heard lines in]
import { spawnSync } from 'node:child_process';
import fs from 'node:fs';
const prog = process.argv[2], base = (process.argv[3] || '').replace(/\/$/, ''), save = process.argv[4] || '';
const out = [];
const say = (n, ok, more = '') => { out.push(!!ok); console.log((ok ? 'PASS ' : 'FAIL ') + n + (more ? '  | ' + String(more).slice(0, 300) : '')); };
const hex = n => Array.from({ length: n }, () => '0123456789abcdef'[Math.floor(Math.random() * 16)]).join('');
const sleep = ms => new Promise(r => setTimeout(r, ms));
const cat = JSON.parse(fs.readFileSync(new URL('../mobile/catalog.json', import.meta.url), 'utf8')).products;
const prod = cat.find(p => p.ms) || cat[0];                     // a product of the central list (with its regular price when it has one)
const price = prod.ms ? Number(prod.ms) : 49.99;
const PC = hex(12);                                             // the PC's own device code
function device(name) {
  const d = { name, code: hex(12), hello: false, got: [], t: 0 };
  d.ws = new WebSocket(base.replace('http', 'ws') + '/v1/ws?c=' + d.code);
  d.ws.onmessage = e => { const s = String(e.data); if (s.includes('"t":"hello"')) d.hello = true; else if (s.includes('"ch":"crowd"')) { d.got.push(s); d.t = Date.now(); } };
  d.ws.onerror = () => { d.err = true; };
  return d;
}
function pcShares(asin, store, pr) {
  // the PC program's own modules, unchanged: crowd.share -> relay.share -> the relay's /v1/s. Only the relay's address is the local one,
  // and the old ntfy channel is not posted to (nothing leaves this machine).
  const py = `
import sys, os, json, tempfile
sys.path.insert(0, ${JSON.stringify(prog)}); os.chdir(tempfile.mkdtemp())
if not ${JSON.stringify(base)}.startswith(("http://127.0.0.1", "http://localhost")): raise SystemExit("this test only talks to a relay run on this machine")
for k in ("https_proxy", "HTTPS_PROXY", "http_proxy", "HTTP_PROXY"): os.environ.pop(k, None)
import crowd, relay
relay.BASE = ${JSON.stringify(base)}
crowd.on = lambda: True
crowd.my_id = lambda: ${JSON.stringify(PC)}
posted = []
crowd._post = lambda o, http=None: posted.append(o)
ok = crowd.share(${JSON.stringify(asin)}, ${JSON.stringify(store)}, "in", ${pr}, catalog={${JSON.stringify(asin)}})
print(json.dumps({"ok": bool(ok), "relay_shared": crowd._stats.get("relay_shared"), "version": crowd.VERSION}))
`;
  const r = spawnSync('python3', ['-c', py], { encoding: 'utf8', timeout: 60000 });
  try { return JSON.parse((r.stdout || '').trim().split('\n').pop()); } catch { return { ok: false, err: (r.stderr || r.stdout || '').slice(-300) }; }
}
const st0 = await (await fetch(base + '/v1/stats')).json();
say('0 the relay (its real code, run here) answers', st0.ok === true, JSON.stringify(st0).slice(0, 120));
const a = device('phone A (not linked)'), b = device('tablet B (not linked)');
for (let i = 0; i < 50 && !(a.hello && b.hello); i++) await sleep(100);
say('1 two devices that are linked to nothing hold a connection to the relay, each under its own random code', a.hello && b.hello && a.code !== b.code && a.code !== PC);
const t0 = Date.now();
const r = pcShares(prod.a, 'Amazon', price);
say(`2 the PC program (${r.version || '?'}) saw ${prod.n} at Amazon for $${price} and told the relay with its own code - the relay took it`, r.ok === true && r.relay_shared === 1, JSON.stringify(r));
const has = d => d.got.some(s => s.includes(prod.a) && s.includes('Amazon') && s.includes(PC));
for (let i = 0; i < 80 && !(has(a) && has(b)); i++) await sleep(50);
say('3 BOTH unlinked devices heard that sighting, pushed down their open connection', has(a) && has(b), `A: ${a.got.length} line(s), B: ${b.got.length} line(s)`);
say('3b ... at once (the time below includes starting the PC program\'s own code for the test)', has(a) && has(b) && a.t - t0 < 6000 && b.t - t0 < 6000, `A ${a.t - t0} ms, B ${b.t - t0} ms after the PC part was started`);
const line = a.got.find(s => s.includes(prod.a) && s.includes(PC)) || '';
let ev = null; try { const m = JSON.parse(line); ev = (m.l || m.lines || [m.m || m])[0]; if (typeof ev === 'string') ev = JSON.parse(ev); if (ev && typeof ev.message === 'string') ev = JSON.parse(ev.message); } catch {}
say('4 what they heard is the PC\'s sighting itself: the product, the store, the price - and the PC\'s device code only (no name, no link)',
  !!ev && ev.a === prod.a && ev.s === 'Amazon' && Math.abs(Number(ev.p) - price) < 0.011 && ev.c === PC && ev.k === 's', line.slice(0, 260));
// a device that was not connected at that moment asks afterwards (the app's ordinary round with the relay)
const late = hex(12);
const sy = await (await fetch(base + '/v1/sync', { method: 'POST', headers: { 'content-type': 'application/json' }, body: JSON.stringify({ c: late, r: { crowd: '' } }) })).json().catch(e => ({ err: String(e) }));
const lateLines = JSON.stringify(sy);
say('5 a third unlinked device that was NOT connected at that moment finds the sighting when it asks the relay afterwards', lateLines.includes(prod.a) && lateLines.includes('Amazon'), lateLines.slice(0, 200));
// an offer far over the regular price is not passed on (the relay's rule against advertising resellers)
if (prod.ms) {
  const n0 = a.got.length;
  const r2 = pcShares(prod.a, 'Walmart', Math.round(prod.ms * 1.8 * 100) / 100);
  await sleep(1500);
  say('6 the same product at 1.8 x its regular price is NOT passed on to the devices', a.got.length === n0, JSON.stringify(r2) + ` lines ${a.got.length}`);
}
if (save) fs.writeFileSync(save, a.got.filter(s => s.includes(PC)).join('\n') + '\n');
try { a.ws.close(); b.ws.close(); } catch {}
console.log();
console.log(out.every(Boolean) ? 'ALL PASSED: ' + out.length : `SOME FAILED: ${out.filter(x => !x).length} of ${out.length}`);
process.exit(out.every(Boolean) ? 0 : 1);
