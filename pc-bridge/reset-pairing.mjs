import { execFileSync } from 'node:child_process';
import { join, dirname } from 'node:path';
import { homedir } from 'node:os';
import { fileURLToPath } from 'node:url';

const root = dirname(fileURLToPath(import.meta.url));
const dataDirectory = join(process.env.LOCALAPPDATA || homedir(), 'AgentMessenger');
const storePath = join(dataDirectory, 'bridge-data.dpapi');
const scriptPath = join(root, 'dpapi-store.ps1');
const powershellExe = process.env.AGENTMESSENGER_POWERSHELL || 'pwsh.exe';
const powershell = [
  '-NoProfile', '-NonInteractive', '-ExecutionPolicy', 'Bypass', '-File', scriptPath,
];

let saved;
try {
  const raw = execFileSync(powershellExe, [...powershell, 'read', storePath], {
    encoding: 'utf8', windowsHide: true, maxBuffer: 1024 * 1024,
  });
  saved = JSON.parse(raw);
} catch {
  console.error('Could not read the protected AgentMessenger bridge record.');
  process.exit(1);
}

delete saved.deviceToken;
try {
  execFileSync(powershellExe, [...powershell, 'write', storePath], {
    input: JSON.stringify(saved), encoding: 'utf8', windowsHide: true, maxBuffer: 1024 * 1024,
  });
} catch {
  console.error('Could not update the protected AgentMessenger bridge record.');
  process.exit(1);
}

console.log('The saved phone pairing token was invalidated. Other saved bridge settings were left in place.');
