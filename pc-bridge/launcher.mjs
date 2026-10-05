import { createServer, request } from 'node:http';
import { fork, execFile } from 'node:child_process';
import { promisify } from 'node:util';
import { existsSync } from 'node:fs';
import { mkdir, appendFile, readFile } from 'node:fs/promises';
import { createHash } from 'node:crypto';
import { dirname, join } from 'node:path';
import { homedir } from 'node:os';
import { fileURLToPath } from 'node:url';
import { createInterface } from 'node:readline';

const root = dirname(fileURLToPath(import.meta.url));
const publicPort = Number(process.env.AGENTMESSENGER_LAUNCHER_PORT || 8766);
const internalPort = Number(process.env.AGENTMESSENGER_INTERNAL_PORT || 8767);
if (![publicPort, internalPort].every(port => Number.isInteger(port) && port > 0 && port <= 65535) || publicPort === internalPort) throw new Error('Launcher ports must be distinct valid TCP ports.');
const logDirectory = join(process.env.LOCALAPPDATA || homedir(), 'AgentMessenger');
await mkdir(logDirectory, { recursive: true });
const logFile = join(logDirectory, 'launcher.log');
const execFileAsync = promisify(execFile);
const installedTailscale = join(process.env.ProgramFiles || 'C:\\Program Files', 'Tailscale', 'tailscale.exe');
const tailscale = existsSync(installedTailscale) ? installedTailscale : 'tailscale.exe';
let bridge;
let starting;
let listener;
let binding = false;
let loadedFingerprint;
let activeRequests = 0;
let admission = Promise.resolve();

async function fingerprint() {
  const hash = createHash('sha256');
  for (const file of ['server.mjs', 'dpapi-store.ps1', 'call-registry.mjs', 'attachments.mjs', 'agent-call-tool.mjs']) {
    hash.update(file);
    hash.update(await readFile(join(root, file)));
  }
  return hash.digest('hex');
}

function stopForUpdate() {
  const child = bridge;
  if (!child || child.exitCode !== null) return Promise.resolve(true);
  return new Promise((resolve, reject) => {
    const cleanup = () => { clearTimeout(timer); child.off('message', onMessage); child.off('exit', onExit); };
    const onExit = () => { cleanup(); resolve(true); };
    const onMessage = message => { if (message?.type === 'bridge-busy') { cleanup(); resolve(false); } };
    const timer = setTimeout(() => { cleanup(); reject(new Error('Bridge update is waiting for a safe restart. Please retry.')); }, 10000);
    child.on('message', onMessage);
    child.once('exit', onExit);
    child.send({ type: 'bridge-reload' }, error => { if (error) { cleanup(); reject(error); } });
  });
}

function acquireBridge() {
  const job = admission.then(async () => {
    const revision = await fingerprint();
    if (!activeRequests && bridge && loadedFingerprint !== revision) {
      if (await stopForUpdate()) log('Bridge files changed; loading updated version.');
    }
    await startBridge(revision);
    activeRequests++;
  });
  admission = job.catch(() => {});
  return job;
}

function log(message) {
  const safe = String(message).replace(/One-time phone pairing code:[^\r\n]*/g, 'Phone pairing code omitted from background log.');
  appendFile(logFile, `${new Date().toISOString()} ${safe.trim()}\n`).catch(() => {});
}

function startBridge(revision) {
  if (starting) return starting;
  if (bridge && bridge.exitCode === null && !bridge.killed) return Promise.resolve();
  starting = new Promise((resolve, reject) => {
    const child = fork(join(root, 'server.mjs'), [], {
      cwd: root, windowsHide: true,
      env: { ...process.env, AGENTMESSENGER_PORT: String(internalPort), AGENTMESSENGER_PUBLIC_PORT: String(publicPort), AGENTMESSENGER_BIND_ADDRESS: '127.0.0.1' },
      stdio: ['ignore', 'pipe', 'pipe', 'ipc'],
    });
    bridge = child;
    let settled = false;
    const timer = setTimeout(() => {
      if (!settled) { settled = true; child.kill(); reject(new Error('PC bridge startup timed out.')); }
    }, 25000);
    createInterface({ input: child.stdout }).on('line', log);
    createInterface({ input: child.stderr }).on('line', log);
    child.on('message', message => {
      if (message?.type === 'bridge-ready' && !settled) {
        settled = true; clearTimeout(timer); loadedFingerprint = revision; log('Bridge started on demand.'); resolve();
      }
    });
    child.on('error', error => {
      log(`Bridge process error: ${error.code || 'unknown'}`);
      if (!settled) { settled = true; clearTimeout(timer); reject(new Error('PC bridge could not start.')); }
    });
    child.on('exit', (code, signal) => {
      log(`Bridge exited (${code ?? signal}).`);
      if (bridge === child) bridge = undefined;
      if (!settled) { settled = true; clearTimeout(timer); reject(new Error('PC bridge exited during startup. See launcher.log on the PC.')); }
    });
  }).finally(() => { starting = undefined; });
  return starting;
}

function fail(res, message) {
  if (res.headersSent) { res.destroy(); return; }
  res.writeHead(503, { 'content-type': 'application/json; charset=utf-8', 'cache-control': 'no-store' });
  res.end(JSON.stringify({ error: message }));
}

async function forward(req, res) {
  if (!(req.url === '/health' || req.url?.startsWith('/api/'))) return fail(res, 'Unknown bridge route.');
  try {
    await acquireBridge();
    let released = false;
    const release = () => { if (!released) { released = true; activeRequests--; } };
    res.once('finish', release);
    res.once('close', release);
    if (req.destroyed || res.destroyed) { release(); return; }
    const upstream = request({ hostname: '127.0.0.1', port: internalPort, method: req.method, path: req.url,
      headers: { ...req.headers, host: `127.0.0.1:${internalPort}` } }, reply => {
      res.writeHead(reply.statusCode || 502, reply.headers);
      reply.on('error', () => res.destroy());
      reply.pipe(res);
    });
    upstream.setTimeout(360000, () => upstream.destroy(new Error('timeout')));
    upstream.on('error', () => fail(res, 'PC bridge connection ended. Please retry.'));
    req.on('aborted', () => upstream.destroy());
    res.on('close', () => { if (!res.writableEnded) upstream.destroy(); });
    req.pipe(upstream);
  } catch (error) { fail(res, error.message); }
}

async function bindTailscale() {
  if (binding || listener?.listening) return;
  binding = true;
  try {
    const { stdout } = await execFileAsync(tailscale, ['ip', '-4'], { windowsHide: true, timeout: 5000 });
    const host = stdout.trim().split(/\s+/)[0];
    const octets = host.split('.').map(Number);
    if (octets.length !== 4 || octets.some(value => !Number.isInteger(value) || value < 0 || value > 255) || octets[0] !== 100 || octets[1] < 64 || octets[1] > 127) return;
    const server = createServer(forward);
    server.on('error', error => { log(`Launcher listener error: ${error.code}`); if (listener === server) listener = undefined; });
    listener = server;
    server.listen(publicPort, host, () => log(`Launcher listening at http://${host}:${publicPort}. Bridge will start on first app request.`));
  } catch { /* Tailscale may not be ready yet at Windows login; retry below. */ }
  finally { binding = false; }
}

await bindTailscale();
setInterval(bindTailscale, 10000);
process.on('SIGINT', () => { bridge?.kill(); listener?.close(); process.exit(0); });
process.on('SIGTERM', () => { bridge?.kill(); listener?.close(); process.exit(0); });
