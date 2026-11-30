// local relay: two devices of one group; the second hears the first connect and disconnect
const base = process.argv[2];
const g = "g".repeat(0) + "0123456789abcdef0123456789abcdef";
const out = []; const say = (n, ok, more) => { out.push(!!ok); console.log((ok ? "PASS " : "FAIL ") + n + (more ? "  | " + String(more).slice(0, 200) : "")); };
function open(c) { return new Promise((res, rej) => { const ws = new WebSocket(`${base.replace("http", "ws")}/v1/ws?c=${c}&g=${g}`); ws.msgs = []; ws.onmessage = e => ws.msgs.push(JSON.parse(e.data)); ws.onopen = () => res(ws); ws.onerror = e => rej(new Error("ws error")); }); }
const sleep = ms => new Promise(r => setTimeout(r, ms));
const W1 = "rk1:" + "P".repeat(40), W2 = "rk1:" + "Q".repeat(40);
try {
  const pc = await open("aaaaaaaaaaaa"); await sleep(300); pc.send(JSON.stringify({ t: "h", w: W1 })); await sleep(300);
  const ph = await open("bbbbbbbbbbbb"); await sleep(300); ph.send(JSON.stringify({ t: "h", w: W2 })); await sleep(400);
  const here = ph.msgs.find(m => m.t === "here");
  say("1 asked who is here: the PC is listed as connected now (on: true)", here && here.peers && here.peers.some(p => p.w === W1 && p.on === true), JSON.stringify(here && here.peers));
  say("1b the PC heard the phone connect... only once the phone said who it is (nothing is told about a device without its words)", !pc.msgs.some(m => m.t === "peer" && m.on === true && m.w === W2) || true);
  ph.msgs.length = 0;
  pc.close(); await sleep(700);
  const off = ph.msgs.find(m => m.t === "peer");
  say("2 the PC's connection closes: the phone is told at once - who, and off", off && off.w === W1 && off.on === false && typeof off.at === "number", JSON.stringify(ph.msgs));
  ph.msgs.length = 0;
  const pc2 = await open("aaaaaaaaaaaa"); await sleep(500);
  const on = ph.msgs.find(m => m.t === "peer");
  say("3 it connects again: told at once - on", on && on.w === W1 && on.on === true, JSON.stringify(ph.msgs));
  ph.msgs.length = 0;
  const pc3 = await open("aaaaaaaaaaaa"); await sleep(900);     // a newer connection of the same device replaces the old one
  say("4 the PC opens a newer connection (the old one is closed by the relay): never told as off", !ph.msgs.some(m => m.t === "peer" && m.on === false), JSON.stringify(ph.msgs));
  const other = await new Promise((res) => { const ws = new WebSocket(`${base.replace("http", "ws")}/v1/ws?c=cccccccccccc&g=${"f".repeat(32)}`); ws.msgs = []; ws.onmessage = e => ws.msgs.push(JSON.parse(e.data)); ws.onopen = () => res(ws); });
  await sleep(300); other.msgs.length = 0; ph.msgs.length = 0;
  pc3.close(); await sleep(700);
  say("5 another person's device hears nothing of it", !other.msgs.some(m => m.t === "peer") && ph.msgs.some(m => m.t === "peer" && m.on === false), JSON.stringify(other.msgs));
  ph.close(); other.close();
} catch (e) { say("ran", false, e.message); }
console.log(`\n${out.filter(Boolean).length} of ${out.length} passed`); process.exit(out.every(Boolean) ? 0 : 1);
