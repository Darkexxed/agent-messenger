import { mkdir, readFile, writeFile, rename, stat, realpath, copyFile } from 'node:fs/promises';
import { join, basename, isAbsolute, relative } from 'node:path';
import { randomUUID } from 'node:crypto';
const MAX = 20 * 1024 * 1024;
export class Attachments {
  constructor(directory) { this.directory = directory; this.rows = []; this.queue = Promise.resolve(); }
  async load() {
    await mkdir(this.directory, { recursive: true });
    try { this.rows = JSON.parse(await readFile(join(this.directory, 'index.json'), 'utf8')); }
    catch (error) { if (error.code !== 'ENOENT') throw error; }
  }
  list(threadId) { return this.rows.filter(row => row.threadId === threadId).map(({ path, ...row }) => row); }
  get(id) { return this.rows.find(row => row.id === id); }
  async moveThread(from, to) {
    const operation = this.queue.then(async () => {
      const next = this.rows.map(row => row.threadId === from ? {...row, threadId: to} : row);
      const temporary = join(this.directory, 'index.tmp');
      await writeFile(temporary, JSON.stringify(next)); await rename(temporary, join(this.directory, 'index.json')); this.rows = next;
    });
    this.queue = operation.catch(() => {}); await operation;
  }
  async save(threadId, name, mime, role, source, bytes) {
    if (!/^[a-zA-Z0-9_-]{1,128}$/.test(threadId || '')) throw new Error('A conversation ID is required.');
    name = basename(String(name || 'file')).replace(/[<>:"/\\|?*\x00-\x1f]/g, '_').slice(0, 180) || 'file';
    if (bytes && bytes.length > MAX) throw new Error('Files must be 20 MB or smaller.');
    if (source) {
      if (!isAbsolute(source)) throw new Error('Provide an absolute local file path.');
      source = await realpath(source);
      const normalized = source.replaceAll('\\', '/').toLowerCase();
      if (normalized.endsWith('/agentmessenger/bridge-data.dpapi') || normalized.endsWith('/.codex/auth.json')) throw new Error('Authentication credentials cannot be shared.');
      const info = await stat(source);
      if (!info.isFile() || info.size > MAX) throw new Error('Provide a regular file of 20 MB or smaller.');
    }
    const id = randomUUID(), path = join(this.directory, `${id}-${name}`);
    if (source) await copyFile(source, path); else await writeFile(path, bytes);
    const size = (await stat(path)).size;
    if (size > MAX) throw new Error('File exceeded the size limit while copying.');
    const row = { id, threadId, name, mime: /^[\w.+-]+\/[\w.+-]+$/.test(mime || '') ? mime : 'application/octet-stream', role, size, timestamp: Date.now(), path };
    const operation = this.queue.then(async () => {
      const next = [...this.rows, row];
      const temporary = join(this.directory, 'index.tmp');
      await writeFile(temporary, JSON.stringify(next)); await rename(temporary, join(this.directory, 'index.json')); this.rows = next;
    });
    this.queue = operation.catch(() => {}); await operation;
    return row;
  }
}
export async function readUpload(req) {
  const chunks = []; let size = 0;
  for await (const chunk of req) { size += chunk.length; if (size > MAX) throw new Error('Files must be 20 MB or smaller.'); chunks.push(chunk); }
  return Buffer.concat(chunks);
}
