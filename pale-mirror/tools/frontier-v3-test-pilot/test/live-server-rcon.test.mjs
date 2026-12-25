import test from 'node:test';
import assert from 'node:assert/strict';
import { createServer } from 'node:net';
import { once } from 'node:events';
import { queryServer, parseServerDiagnostic } from '../src/live-server-rcon.mjs';
import { encodeRconFrame, decodeRconFrames } from '../src/rcon.mjs';

async function endpoint(t, handle) {
  const server = createServer(socket => {
    let bytes = Buffer.alloc(0);
    socket.on('data', chunk => {
      bytes = Buffer.concat([bytes, chunk]); const parsed = decodeRconFrames(bytes); bytes = parsed.tail;
      for (const frame of parsed.frames) handle(socket, frame);
    });
  });
  server.listen(0, '127.0.0.1'); await once(server, 'listening'); t.after(() => { server.closeAllConnections?.(); server.close(); });
  return { port: server.address().port, password: 'private', command: 'list', timeoutMs: 1000 };
}

test('console acknowledgement cannot corrupt or impersonate an exact diagnostic', () => {
  const status = { kind: 'status', id: '', status: 'ok', revision: 12 };
  assert.deepEqual(parseServerDiagnostic('PMV3_DIAG ' + JSON.stringify(status) + '\nThere are 0 players online:\n', 'status'), status);
  assert.throws(() => parseServerDiagnostic('PMV3_DIAG ' + JSON.stringify(status), 'actor', 'resident:2-4'), /Missing/);
  assert.throws(() => parseServerDiagnostic('PMV3_DIAG ' + JSON.stringify(status) + '\nPMV3_DIAG '
    + JSON.stringify({ ...status, revision: 13 }), 'status'), /ambiguous/);
});

test('auth body is not authentication; fragmented command chunks require exact end fence', async t => {
  let authorized = false;
  const options = await endpoint(t, (socket, frame) => {
    if (frame.type === 3) {
      socket.write(encodeRconFrame(71001, 0, ''));
      setTimeout(() => { authorized = true; socket.write(encodeRconFrame(71001, 2, '')); }, 5);
    } else if (frame.id === 71002) {
      assert.equal(authorized, true);
      const reply = Buffer.concat([encodeRconFrame(71002, 0, 'one'), encodeRconFrame(71002, 0, 'two')]);
      socket.write(reply.subarray(0, 7)); socket.write(reply.subarray(7));
    } else socket.write(encodeRconFrame(71003, 0, ''));
  });
  assert.equal(await queryServer(options), 'onetwo');
});

test('foreign reply kind and premature fence fail instead of accepting partial evidence', async t => {
  for (const kind of ['wrong-kind', 'early-fence']) {
    const options = await endpoint(t, (socket, frame) => {
      if (frame.type === 3) socket.write(encodeRconFrame(71001, 2, ''));
      else if (frame.id === 71002) socket.write(kind === 'wrong-kind' ? encodeRconFrame(71002, 2, 'bad') : encodeRconFrame(71003, 0, ''));
    });
    await assert.rejects(queryServer(options), /Unexpected|preceded/);
  }
});

test('disconnect is not evidence of completed query or durable save', async t => {
  const options = await endpoint(t, (socket, frame) => {
    if (frame.type === 3) socket.write(encodeRconFrame(71001, 2, ''));
    else socket.end();
  });
  await assert.rejects(queryServer(options), /closed before/);
  assert.equal(await queryServer({ ...options, command: 'stop', allowStopDisconnect: true }), '');
  assert.throws(() => queryServer({ ...options, allowStopDisconnect: true }), /Invalid/);
});

test('stop handoff never queues a fence behind the terminated server task loop', async t => {
  const commands = [];
  let peerClosed;
  const closed = new Promise(resolve => { peerClosed = resolve; });
  const options = await endpoint(t, (socket, frame) => {
    if (frame.type === 3) {
      socket.once('close', peerClosed);
      socket.write(encodeRconFrame(71001, 2, ''));
    } else {
      commands.push(frame.payload);
      if (frame.id === 71002) socket.write(encodeRconFrame(71002, 0, 'Stopping the server'));
      else socket.end(); // A real server can wait forever for this post-stop command.
    }
  });
  assert.equal(await queryServer({ ...options, command: 'stop', allowStopDisconnect: true }), 'Stopping the server');
  await closed;
  assert.deepEqual(commands, ['stop']);
});
