// The PC's port forwarding for mobile data (remote.cpp) against a fake router, on 127.0.0.1 only (Node 18+): the
// forwarding is kept up, put back when the router loses it, asked for again soon after a failure, renewed where the
// router answers 718, and each PC keeps its own outside port.
// Usage: node remotetest.mjs <path of DeskLinkHostTest.exe> <work folder>
// The PC runs with --remote-fast: 60 times as fast as DeskLink itself (it looks every 2 s instead of every 2 minutes),
// so a second here is a minute there. It uses ports 47910 (the PC) and 47999 (the router) on 127.0.0.1.
import http from 'node:http';
import fs from 'node:fs';
import path from 'node:path';
import { spawn, execFileSync } from 'node:child_process';

const [, , EXE, WORK] = process.argv;
if (!EXE || !WORK) {
  console.error('usage: node remotetest.mjs <DeskLinkHostTest.exe> <work folder>');
  process.exit(2);
}
const ROUTER_PORT = 47999, PORT = 47910, PUBLIC = '203.0.113.7';
const MORE = [1, 2, 3, 4, 5, 6, 7].map((i) => PORT + 1000 * i + 7);  // the other outside ports: 48917 ... 54917
let failures = 0;
const ok = (cond, what) => { console.log(`${cond ? 'PASS' : 'FAIL'}  ${what}`); if (!cond) failures++; return cond; };
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));
const secs = (ms) => (ms < 0 ? 'never' : `${(ms / 1000).toFixed(1)} s, ${(ms / 1000).toFixed(1)} min at DeskLink's own pace`);

// ---------------------------------------------------------------- the fake router (UPnP IGD, WANIPConnection only)
const router = {
  path: 'ctl1',       // where its UPnP control answers; a restart moves it, as the real one moved
  maps: new Map(),    // outside port -> { client, port, name, lease, at }
  refuse: false,      // AddPortMapping answers error 501
  sameAs718: false,   // AddPortMapping answers 718 even for a forwarding to the same PC, instead of renewing it
  calls: [],          // { t, action, ext }
};
const ENV = 'xmlns:s="http://schemas.xmlsoap.org/soap/envelope/" s:encodingStyle="http://schemas.xmlsoap.org/soap/encoding/"';
const SVC = 'urn:schemas-upnp-org:service:WANIPConnection:1';
const description = () => `<?xml version="1.0"?>
<root xmlns="urn:schemas-upnp-org:device-1-0"><specVersion><major>1</major><minor>0</minor></specVersion>
<device><deviceType>urn:schemas-upnp-org:device:InternetGatewayDevice:1</deviceType><friendlyName>Fake router</friendlyName>
<deviceList><device><deviceType>urn:schemas-upnp-org:device:WANDevice:1</deviceType>
<deviceList><device><deviceType>urn:schemas-upnp-org:device:WANConnectionDevice:1</deviceType>
<serviceList><service><serviceType>${SVC}</serviceType><serviceId>urn:upnp-org:serviceId:WANIPConn1</serviceId>
<controlURL>/${router.path}/WANIPConn1</controlURL><eventSubURL>/evt</eventSubURL><SCPDURL>/scpd.xml</SCPDURL></service>
</serviceList></device></deviceList></device></deviceList></device></root>`;
const reply = (action, inner = '') =>
  `<?xml version="1.0"?><s:Envelope ${ENV}><s:Body><u:${action}Response xmlns:u="${SVC}">${inner}</u:${action}Response></s:Body></s:Envelope>`;
const fault = (code, text) =>
  `<?xml version="1.0"?><s:Envelope ${ENV}><s:Body><s:Fault><faultcode>s:Client</faultcode><faultstring>UPnPError</faultstring>` +
  `<detail><UPnPError xmlns="urn:schemas-upnp-org:control-1-0"><errorCode>${code}</errorCode><errorDescription>${text}` +
  `</errorDescription></UPnPError></detail></s:Fault></s:Body></s:Envelope>`;
const arg = (xml, n) => (xml.match(new RegExp(`<${n}>([^<]*)</${n}>`)) || [])[1] ?? '';

function serve(req, res, body) {
  const send = (code, xml) => { res.writeHead(code, { 'Content-Type': 'text/xml; charset="utf-8"' }); res.end(xml); };
  if (req.method === 'GET' && req.url === '/rootDesc.xml') {
    router.calls.push({ t: Date.now(), action: 'describe' });
    return send(200, description());
  }
  if (req.method !== 'POST' || req.url !== `/${router.path}/WANIPConn1`) { res.writeHead(404); return res.end(); }
  const action = String(req.headers.soapaction || '').replace(/"/g, '').split('#')[1] || '';
  const ext = +arg(body, 'NewExternalPort');
  router.calls.push({ t: Date.now(), action, ext });
  if (action === 'GetExternalIPAddress') return send(200, reply(action, `<NewExternalIPAddress>${PUBLIC}</NewExternalIPAddress>`));
  if (action === 'AddPortMapping') {
    if (router.refuse) return send(500, fault(501, 'ActionFailed'));
    const m = { client: arg(body, 'NewInternalClient'), port: +arg(body, 'NewInternalPort'),
      name: arg(body, 'NewPortMappingDescription'), lease: +arg(body, 'NewLeaseDuration'), at: Date.now() };
    const had = router.maps.get(ext);
    if (had && (had.client !== m.client || had.port !== m.port || router.sameAs718)) return send(500, fault(718, 'ConflictInMappingEntry'));
    router.maps.set(ext, m);
    return send(200, reply(action));
  }
  if (action === 'GetSpecificPortMappingEntry') {
    const m = router.maps.get(ext);
    if (!m) return send(500, fault(714, 'NoSuchEntryInArray'));
    return send(200, reply(action, `<NewInternalPort>${m.port}</NewInternalPort><NewInternalClient>${m.client}</NewInternalClient>` +
      `<NewEnabled>1</NewEnabled><NewPortMappingDescription>${m.name}</NewPortMappingDescription><NewLeaseDuration>${m.lease}</NewLeaseDuration>`));
  }
  if (action === 'DeletePortMapping') return router.maps.delete(ext) ? send(200, reply(action)) : send(500, fault(714, 'NoSuchEntryInArray'));
  return send(500, fault(401, 'Invalid Action'));
}

let server = null;
const routerUp = () => new Promise((resolve, reject) => {
  server = http.createServer((req, res) => { let b = ''; req.on('data', (d) => (b += d)); req.on('end', () => serve(req, res, b)); });
  server.once('error', reject);
  server.listen(ROUTER_PORT, '127.0.0.1', resolve);
});
const routerDown = () => new Promise((resolve) => { server.close(() => resolve()); server.closeAllConnections(); });

// ---------------------------------------------------------------- the PC (a test build of DeskLink's PC app)
const DATA = path.join(WORK, 'pc');
const LOG = path.join(DATA, 'host.log'), CFG = path.join(DATA, 'config.txt');
const read = (f) => { try { return fs.readFileSync(f, 'utf8'); } catch { return ''; } };
let host = null;
function startHost(extra = []) {
  const p = spawn(EXE, ['--data', DATA, '--bind', '127.0.0.1', '--port', String(PORT), '--no-ui', '--remote-fast',
    '--upnp-url', `http://127.0.0.1:${ROUTER_PORT}/rootDesc.xml`, ...extra], { stdio: 'ignore' });
  p.exited = new Promise((r) => p.once('exit', r));
  return p;
}
async function killHost() {  // as a power cut would: DeskLink can't take anything off the router
  if (!host) return;
  try { execFileSync('taskkill', ['/F', '/PID', String(host.pid)], { stdio: 'ignore' }); } catch {}
  await host.exited;
  host = null;
}
process.on('exit', () => { if (host) try { execFileSync('taskkill', ['/F', '/PID', String(host.pid)], { stdio: 'ignore' }); } catch {} });
async function waitFor(cond, ms) {  // ms it took, or -1
  const t0 = Date.now();
  while (Date.now() - t0 < ms) {
    if (cond()) return Date.now() - t0;
    await sleep(25);
  }
  return cond() ? Date.now() - t0 : -1;
}
const mine = (ext) => { const m = router.maps.get(ext); return !!m && m.client === '127.0.0.1' && m.port === PORT; };
const logSince = (mark) => read(LOG).slice(mark);

fs.rmSync(DATA, { recursive: true, force: true });
fs.mkdirSync(DATA, { recursive: true });
await routerUp();

console.log('-- a PC with a new config, an empty router');
host = startHost();
let t = await waitFor(() => mine(PORT), 5000);
ok(t >= 0, `the router forwards ${PORT} to the PC (${t} ms after it started)`);
const id = (read(CFG).match(/^host_id=([0-9a-f]{32})/m) || [])[1] || '';
const NAME = `DeskLink ${id.slice(0, 8)}`;
ok(id && router.maps.get(PORT)?.name === NAME, `the forwarding carries the PC's name: '${router.maps.get(PORT)?.name}'`);
ok(await waitFor(() => /^remote_port=47910\r?$/m.test(read(CFG)), 2000) >= 0, 'the PC keeps its outside port in its config');
ok(await waitFor(() => /remote: flags 0x0[15] 203\.0\.113\.7\r?$/m.test(read(LOG)), 2000) >= 0, `it tells phones ${PUBLIC}`);

console.log('-- the router restarts: its forwardings gone, its UPnP at another address');
let mark = read(LOG).length;
router.maps.clear();
router.path = 'ctl2';
t = await waitFor(() => mine(PORT), 6000);
ok(t >= 0 && t <= 4000, `forwarded again after ${secs(t)}`);
ok(/didn't answer at http:\/\/127\.0\.0\.1:47999\/ctl1\/WANIPConn1 \(HTTP 404\): looking for it again/.test(logSince(mark)),
  'the log says the router moved');

console.log('-- the router forgets the forwarding');
mark = read(LOG).length;
router.maps.clear();
t = await waitFor(() => mine(PORT), 6000);
ok(t >= 0 && t <= 4000, `forwarded again after ${secs(t)}`);
ok(/the router no longer forwards port 47910: asking again/.test(logSince(mark)), 'the log says so');

// Windows takes about 2 s to give up on a refused connection (it tries again), and that doesn't go 60 times faster:
// the router stays away 9 s (9 minutes at DeskLink's pace), so that the PC sees it gone.
console.log("-- the router doesn't answer for 9 s (9 minutes at DeskLink's pace)");
mark = read(LOG).length;
await routerDown();
router.maps.clear();
await sleep(9000);
ok(/remote: flags 0x0[8c]/.test(logSince(mark)), 'meanwhile the PC tells phones it has no forwarding');
ok(/couldn't read the router's description at http:\/\/127\.0\.0\.1:47999\/rootDesc\.xml/.test(logSince(mark)), 'and the log says why');
await routerUp();
t = await waitFor(() => mine(PORT), 8000);
ok(t >= 0 && t <= 5000, `once the router answers again, forwarded within ${secs(t)}`);
await killHost();

console.log('-- another PC took 47910 while this one was off');
router.maps.set(PORT, { client: '192.168.0.132', port: PORT, name: 'DeskLink', lease: 3600, at: Date.now() });
mark = read(LOG).length;
host = startHost();
t = await waitFor(() => mine(MORE[0]), 5000);
ok(t >= 0, `the PC takes ${MORE[0]}`);
ok(router.maps.get(PORT)?.client === '192.168.0.132', "and leaves the other PC's 47910 alone");
ok(await waitFor(() => /^remote_port=48917\r?$/m.test(read(CFG)), 2000) >= 0, 'and keeps 48917 as its port');
ok(await waitFor(() => /remote: flags 0x0[15] 203\.0\.113\.7:48917/.test(logSince(mark)), 2000) >= 0, 'phones are told 203.0.113.7:48917');

console.log('-- the other PC goes, and the router restarts');
let since = Date.now();
router.maps.clear();
router.path = 'ctl3';
t = await waitFor(() => mine(MORE[0]), 6000);
ok(t >= 0 && t <= 4000, `the PC asks for its own 48917 again (${secs(t)})`);
ok(!router.calls.some((c) => c.t >= since && c.action === 'AddPortMapping' && c.ext === PORT), 'and never for the free 47910');

console.log('-- the router refuses the forwarding for 4 s');
mark = read(LOG).length;
since = Date.now();
router.refuse = true;
router.maps.clear();
await sleep(4000);
const refusals = (logSince(mark).match(/AddPortMapping 48917 refused \(HTTP 500, error 501\)/g) || []).length;
ok(refusals === 1, `the refusal is logged once, not at every try (${refusals} time(s))`);
const asks = router.calls.filter((c) => c.t >= since && c.action === 'AddPortMapping').length;
ok(asks >= 2, `the PC kept asking every few seconds (${asks} times in 4 s, 4 minutes at DeskLink's pace)`);
router.refuse = false;
t = await waitFor(() => mine(MORE[0]), 6000);
ok(t >= 0 && t <= 3000, `when the router takes it again: forwarded within ${secs(t)}`);

console.log('-- every outside port is taken by someone else');
mark = read(LOG).length;
for (const p of [PORT, ...MORE]) router.maps.set(p, { client: '192.168.0.50', port: PORT, name: 'Other', lease: 3600, at: Date.now() });
ok(await waitFor(() => /every outside port is taken: 48917 \(192\.168\.0\.50:47910 'Other'\), 47910/.test(logSince(mark)), 6000) >= 0,
  'the log says every port is taken, and by whom');
ok(/the router now forwards port 48917 to 192\.168\.0\.50 \('Other'\), not to this PC/.test(logSince(mark)),
  'and that its own port went to someone else');
for (const p of [PORT, ...MORE]) router.maps.delete(p);
t = await waitFor(() => mine(MORE[0]), 6000);
ok(t >= 0 && t <= 3000, `once they're free, it takes its own 48917 back (${secs(t)})`);
ok([PORT, ...MORE.slice(1)].every((p) => !router.maps.has(p)), 'and no other port');

console.log('-- a router that answers 718 instead of renewing a forwarding it has');
router.sameAs718 = true;
const before = router.maps.get(MORE[0])?.at ?? 0;
since = Date.now();
t = await waitFor(() => (router.maps.get(MORE[0])?.at ?? 0) > before, 40000);
ok(t >= 0, `at the renewal (every 30 minutes) the PC takes it down and adds it again (${secs(t)})`);
const seq = router.calls.filter((c) => c.t >= since && c.ext === MORE[0] && c.action !== 'GetSpecificPortMappingEntry').map((c) => c.action).join(' ');
ok(/AddPortMapping DeletePortMapping AddPortMapping/.test(seq), `the router saw: ${seq}`);
ok(mine(MORE[0]), 'the forwarding is there');
router.sameAs718 = false;
await killHost();

console.log("-- the PC's own forwarding from an address it had before");
router.maps.clear();
router.maps.set(MORE[0], { client: '192.168.0.99', port: PORT, name: NAME, lease: 3600, at: Date.now() });
mark = read(LOG).length;
const started = Date.now();
host = startHost(['--test-network-change', '2', '--exit-after', '7']);
t = await waitFor(() => mine(MORE[0]), 5000);
ok(t >= 0, `the PC takes it over (${t} ms after it started)`);
ok(/removed this PC's old forwarding of port 48917 \(to 192\.168\.0\.99\)/.test(logSince(mark)), 'and the log says so');

console.log('-- the network changes');
ok(await waitFor(() => /remote: the network changed: looking for the router again/.test(logSince(mark)), 5000) >= 0,
  'the PC looks for the router again');
ok(await waitFor(() => router.calls.some((c) => c.action === 'describe' && c.t >= started + 2000), 3000) >= 0,
  "and reads the router's description again");
await sleep(300);
ok(mine(MORE[0]), 'the forwarding is still there');

console.log('-- DeskLink exits');
const exited = await Promise.race([host.exited.then(() => true), sleep(15000).then(() => false)]);
if (!exited) await killHost();
host = null;
ok(exited, 'DeskLink exits by itself (--exit-after)');
ok(!router.maps.has(MORE[0]), 'its forwarding is taken off the router');

await routerDown();
console.log(failures ? `\n${failures} FAILURE(S)` : '\nALL PASSED');
process.exit(failures ? 1 : 0);
