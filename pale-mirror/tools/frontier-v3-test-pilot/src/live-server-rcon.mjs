import { readFile } from 'node:fs/promises';
import { createConnection } from 'node:net';
import { resolve } from 'node:path';
import { fileURLToPath } from 'node:url';
import { encodeRconFrame, decodeRconFrames } from './rcon.mjs';

/** One exact compact diagnostic; unrelated console acknowledgements are not JSON. */
export function parseServerDiagnostic(response, kind, id = '') {
  const candidates = response.split(/\r?\n/).filter(line => line.includes('PMV3_DIAG '))
    .map(line => JSON.parse(line.slice(line.indexOf('PMV3_DIAG ') + 10)))
    .filter(value => value.kind === kind && value.id === id);
  const distinct = new Map(candidates.map(value => [JSON.stringify(value), value]));
  if (distinct.size !== 1) throw new Error('Missing or ambiguous exact server diagnostic');
  return distinct.values().next().value;
}

/** Server operations adapter. Credentials never appear in argv, receipts or errors. */
export async function serverCommand(propertiesPath, command, options = {}) {
  const lines = (await readFile(propertiesPath, 'utf8')).split(/\r?\n/);
  const properties = Object.fromEntries(lines.filter(l => l && !l.startsWith('#') && l.includes('='))
    .map(l => { const i = l.indexOf('='); return [l.slice(0, i), l.slice(i + 1)]; }));
  return queryServer({ port: Number(properties['rcon.port']), password: properties['rcon.password'], command, ...options });
}

export function queryServer({ port, password, command, timeoutMs = 20000, allowStopDisconnect = false }) {
  if (!Number.isInteger(port) || port < 1024 || port > 65535 || typeof password !== 'string' || !password
      || typeof command !== 'string' || command.length < 1 || command.length > 4096 || /[\r\n\0]/.test(command)
      || !Number.isInteger(timeoutMs) || timeoutMs < 1 || timeoutMs > 120000
      || allowStopDisconnect && command !== 'stop') throw new Error('Invalid server operation');
  return new Promise((resolveReply, reject) => {
    let bytes = Buffer.alloc(0), reply = '', sent = false, received = false, finished = false;
    const socket = createConnection({ host: '127.0.0.1', port });
    const timer = setTimeout(() => finish(new Error('Server command response timed out')), timeoutMs);
    function finish(error) {
      if (finished) return;
      finished = true; clearTimeout(timer); socket.destroy();
      if (error) reject(error); else resolveReply(reply);
    }
    socket.on('connect', () => socket.write(encodeRconFrame(71001, 3, password)));
    socket.on('error', () => finish(new Error('Server operation connection failed')));
    socket.on('data', chunk => {
      try {
        bytes = Buffer.concat([bytes, chunk]);
        if (bytes.length > 1048576) throw new Error('Server response exceeds the transport bound');
        const decoded = decodeRconFrames(bytes); bytes = decoded.tail;
        for (const frame of decoded.frames) {
          if (frame.id === -1) throw new Error('Server operation authentication rejected');
          if (!sent && frame.id === 71001 && frame.type === 2) {
            sent = true;
            // Minecraft processes commands serially on this connection. A separate
            // read-only `list` reply fences every chunk of the preceding reply.
            // Empty commands close native RCON connections without a reply.
            socket.write(encodeRconFrame(71002, 2, command));
          } else if (sent && frame.id === 71002) {
            if (frame.type !== 0) throw new Error('Unexpected server response kind');
            if (allowStopDisconnect) {
              // The server may leave its task loop as soon as stop is accepted.
              // A subsequent list can deadlock RconClient.executeBlocking against
              // the server thread joining that client during shutdown.
              reply += frame.payload; finish(); return;
            }
            if (!received) socket.write(encodeRconFrame(71003, 2, 'list'));
            received = true; reply += frame.payload;
            if (Buffer.byteLength(reply) > 1048576) throw new Error('Server response exceeds the transport bound');
          } else if (sent && frame.id === 71003) {
            if (frame.type !== 0 || !received) throw new Error('Server response fence preceded its command');
            finish();
          } else if (frame.id !== 71001) throw new Error('Unexpected server response identity');
        }
      } catch (error) { finish(error); }
    });
    socket.on('close', () => {
      if (finished) return;
      if (allowStopDisconnect && sent) finish(); // Only handoff; caller must prove native save/exit.
      else finish(new Error('Server closed before completing the response'));
    });
  });
}

if (process.argv[1] && resolve(process.argv[1]) === fileURLToPath(import.meta.url)) {
  const [properties, command, mode] = process.argv.slice(2);
  try { console.log(await serverCommand(properties, command, { allowStopDisconnect: mode === '--stop-handoff' })); }
  catch (error) { console.error(error.message); process.exitCode = 1; }
}
