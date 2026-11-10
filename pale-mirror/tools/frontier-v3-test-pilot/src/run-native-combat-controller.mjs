import { randomUUID } from 'node:crypto';
import { appendFile, mkdir } from 'node:fs/promises';
import { dirname } from 'node:path';
import { setTimeout as delay } from 'node:timers/promises';
import { canRefreshExpiredCombatInput, NativeCombatController } from './native-combat-controller.mjs';

const options = Object.fromEntries(process.argv.slice(2).map(arg => {
  const match = /^--([a-z-]+)=(.+)$/.exec(arg);
  if (!match) throw new Error('Arguments must use --name=value');
  return [match[1], match[2]];
}));
for (const name of ['player', 'target-uuid', 'output']) if (!options[name]) throw new Error(`Missing --${name}`);
const endpoint = process.env.VIBECRAFT_COMBAT_URL ?? 'ws://127.0.0.1:18766/vibecraft';
const url = new URL(endpoint);
if (url.protocol !== 'ws:' || !['127.0.0.1', 'localhost', '[::1]'].includes(url.hostname))
  throw new Error('Native combat diagnostics require a loopback bridge');
const token = process.env.VIBECRAFT_CLIENT_TOKEN;
if (!token) throw new Error('VIBECRAFT_CLIENT_TOKEN is required');
await mkdir(dirname(options.output), { recursive: true });
const runId = randomUUID();
const record = async (kind, value) => appendFile(options.output,
  JSON.stringify({ runId, at: new Date().toISOString(), kind, ...value }) + '\n');
let socket, session, controller, sequence = 0, stopping = false;
let ready = false;
let acceptedAttacks = 0, initialTargetHealth, minimumTargetHealth = Infinity;
const normalStops = new Set(['duration_complete', 'target_health_floor', 'player_health_floor']);
process.once('SIGTERM', () => { stopping = true; });
process.once('SIGINT', () => { stopping = true; });
await record('start', { player: options.player, targetUuid: options['target-uuid'], policy: 'mineflayer-pvp@1.3.2', movement: 'native-local-follow' });

async function connect() {
  const ws = new WebSocket(endpoint);
  await new Promise((resolve, reject) => {
    const timer = setTimeout(() => { ws.close(); reject(new Error('Bridge connect timed out')); }, 2000);
    ws.addEventListener('open', () => { clearTimeout(timer); resolve(); }, { once: true });
    ws.addEventListener('error', () => { clearTimeout(timer); reject(new Error('Bridge unavailable')); }, { once: true });
  });
  return ws;
}

async function rpc(type, payload = {}) {
  const id = randomUUID();
  return new Promise((resolve, reject) => {
    const timer = setTimeout(() => finish(new Error(`Bridge timed out: ${type}`)), 1500);
    const onClose = () => finish(new Error('Bridge disconnected'));
    const onMessage = event => {
      let result;
      try { result = JSON.parse(event.data); } catch { return; }
      if (result.id !== id) return;
      finish(result.ok ? null : new Error(result.error), result.result);
    };
    function finish(error, result) {
      clearTimeout(timer); socket.removeEventListener('message', onMessage); socket.removeEventListener('close', onClose);
      if (error) reject(error); else resolve(result);
    }
    socket.addEventListener('message', onMessage); socket.addEventListener('close', onClose);
    socket.send(JSON.stringify({ id, type, token, payload }));
  });
}

try {
  // Wait only for the declared pilot's fixture. Never reconnect or reacquire a combat session.
  const deadline = performance.now() + 100000;
  let initial;
  while (!stopping && performance.now() < deadline) {
    try {
      if (!socket || socket.readyState !== WebSocket.OPEN) socket = await connect();
      const hello = await rpc('hello');
      if (!hello.allow_combat_control) throw new Error('Combat opt-in is not enabled');
      initial = await rpc('combat.observe', { target_uuid: options['target-uuid'] });
      if (initial.player.name === options.player && initial.game_mode === 'survival' && initial.target) { ready = true; break; }
    } catch (error) { await record('fixture_wait', { reason: error.message }); }
    await delay(250);
  }
  if (!ready) throw new Error('Declared native combat fixture did not become ready');
  const traceStatus = await rpc('command.execute', { command: '/pale_mirror v3 combat_trace status' });
  await record('trace_status', { status: traceStatus });
  if (typeof traceStatus !== 'string' || !/^(RECORDING|STARTING) capture=/.test(traceStatus))
    throw new Error('No acknowledged active server combat trace; refusing to attack');
  initial = await rpc('combat.observe', { target_uuid: options['target-uuid'] });
  initialTargetHealth = initial.target.health;
  minimumTargetHealth = initialTargetHealth;
  const duration = Number(options['duration-ms'] ?? 18000);
  controller = new NativeCombatController({ playerUuid: initial.player.uuid, targetUuid: options['target-uuid'], dimension: initial.dimension });
  const start = await rpc('combat.begin', { player_uuid: initial.player.uuid, target_uuid: options['target-uuid'], dimension: initial.dimension, duration_ms: duration });
  session = start.session;
  await record('ready', { observation: initial, session });
  let lastTick = -1, consecutiveExpiries = 0;
  const end = performance.now() + duration + 1000;
  while (!stopping && performance.now() < end) {
    const observation = await rpc('combat.observe', { target_uuid: options['target-uuid'] });
    if (observation.target) minimumTargetHealth = Math.min(minimumTargetHealth, observation.target.health);
    if (!observation.active || observation.session !== session) {
      await record('native_stop', { observation });
      if (observation.active || !normalStops.has(observation.stop_reason))
        throw new Error(`Native control interrupted: ${observation.stop_reason}`);
      break;
    }
    if (observation.tick !== lastTick) {
      const input = await controller.decide(observation);
      let acknowledgement;
      try { acknowledgement = await rpc('combat.input', { ...input, session, sequence: sequence++ }); }
      catch (error) {
        const terminal = await rpc('combat.observe', { target_uuid: options['target-uuid'] });
        if (terminal.target) minimumTargetHealth = Math.min(minimumTargetHealth, terminal.target.health);
        if (canRefreshExpiredCombatInput(error, session, observation.tick, terminal, consecutiveExpiries)) {
          consecutiveExpiries++;
          lastTick = observation.tick;
          await record('input_expired', { rejectedTick: observation.tick, currentTick: terminal.tick, consecutiveExpiries });
          continue; // Read a new tick and recompute; never resend the rejected input.
        }
        await record('native_stop', { observation: terminal });
        if (terminal.active || !normalStops.has(terminal.stop_reason)) throw error;
        break;
      }
      consecutiveExpiries = 0;
      if (acknowledgement.attacked) acceptedAttacks++;
      await record('sample', { observation, input, acknowledgement });
      lastTick = observation.tick;
    }
    await delay(25);
  }
  await record('native_result', { acceptedAttacks, initialTargetHealth, minimumTargetHealth });
  if (acceptedAttacks === 0 || minimumTargetHealth >= initialTargetHealth)
    throw new Error('Controller did not observe damage to its declared native target');
  await record('finished', { ready });
} catch (error) {
  await record('failed', { reason: error.message, ready }); process.exitCode = 1;
} finally {
  controller?.stop();
  if (session && socket?.readyState === WebSocket.OPEN) {
    try { await record('cleanup', await rpc('combat.stop', { session })); }
    catch (error) { await record('cleanup_error', { reason: error.message }); }
  }
  socket?.close();
}
