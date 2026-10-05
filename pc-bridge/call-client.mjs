import { execFile } from 'node:child_process';
import { promisify } from 'node:util';
import { existsSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { homedir } from 'node:os';
import { fileURLToPath } from 'node:url';
const exec = promisify(execFile);
const root = dirname(fileURLToPath(import.meta.url));
export async function bridgeRequest(path, body) {
  const bundled = join(homedir(), '.cache/codex-runtimes/codex-primary-runtime/dependencies/native/powershell/pwsh.exe');
  const shell = process.env.AGENTMESSENGER_POWERSHELL || (existsSync(bundled) ? bundled : 'powershell.exe');
  let record;
  try {
    const result = await exec(shell, ['-NoProfile', '-NonInteractive', '-ExecutionPolicy', 'Bypass', '-File', join(root, 'dpapi-store.ps1'), 'read', join(process.env.LOCALAPPDATA || homedir(), 'AgentMessenger/bridge-data.dpapi')], { windowsHide: true, timeout: 10000 });
    record = JSON.parse(result.stdout);
  } catch { throw new Error('The protected phone pairing could not be loaded.'); }
  if (!record.deviceToken) throw new Error('Pair the phone before using call tools.');
  const installed = join(process.env.ProgramFiles || 'C:\\Program Files', 'Tailscale/tailscale.exe');
  const address = await exec(existsSync(installed) ? installed : 'tailscale.exe', ['ip', '-4'], { windowsHide: true, timeout: 5000 });
  const host = address.stdout.trim().split(/\s+/)[0];
  if (!/^100\.(?:\d{1,3}\.){2}\d{1,3}$/.test(host)) throw new Error('PC Tailscale address is unavailable.');
  const response = await fetch(`http://${host}:8766${path}`, {
    method: body === undefined ? 'GET' : 'POST',
    headers: { 'content-type': 'application/json', authorization: `Bearer ${record.deviceToken}` },
    body: body === undefined ? undefined : JSON.stringify(body), signal: AbortSignal.timeout(30000),
  });
  const result = await response.json();
  if (!response.ok) throw new Error(result.error || 'Call request failed.');
  return result;
}
export function publicCall(call) {
  return call ? { call_id: call.id, state: call.state, thread_id: call.threadId,
    created_at: new Date(call.createdAt).toISOString(), expires_at: new Date(call.expiresAt).toISOString() } : { state: 'none' };
}
