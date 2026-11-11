import { createHash, randomUUID } from 'node:crypto';
import { spawn, execFile } from 'node:child_process';
import { promisify } from 'node:util';
import { mkdir, readdir, readFile, writeFile, stat, rm } from 'node:fs/promises';
import { dirname, join, resolve, relative } from 'node:path';
import { fileURLToPath } from 'node:url';
import { loadScenario, scenarioDeadlineMs } from './scenario.mjs';
import { serverCommand, parseServerDiagnostic } from './live-server-rcon.mjs';
import { matches } from './diagnostic-matcher.mjs';
import { reviewNativeMeleeProgress } from './review-native-melee-progress.mjs';
import { reviewNativeRangedProgress } from './review-native-ranged-progress.mjs';

const exec = promisify(execFile);
const project = resolve(dirname(fileURLToPath(import.meta.url)), '../../..');

export function validateTarget(target) {
  for (const key of ['runtime', 'nativeProject', 'preparedBuild', 'packRepository', 'images'])
    if (typeof target?.[key] !== 'string' || !target[key].startsWith('/')) throw new Error(`Target needs absolute ${key}`);
  if (target.schema !== 1) throw new Error('Unsupported simulation target schema');
  if (target.displayNamespacePort !== undefined && (!Number.isInteger(target.displayNamespacePort)
      || target.displayNamespacePort < 25000 || target.displayNamespacePort > 65000)) throw new Error('Invalid private display namespace');
  return target;
}

/** Explicit fixture identity binding, never substring replacement or NPC state mutation. */
export function bindCombatActor(template, actorId) {
  if (!(template.nativeCombat || template.combatProgress || template.rangedProgress) || !/^resident:[a-z0-9_-]+$/.test(actorId))
    throw new Error('Combat binding needs a declared combat template and an exact resident id');
  const previous = (template.nativeCombat ?? template.combatProgress ?? template.rangedProgress).actorId;
  function bind(value) {
    if (typeof value === 'string') return value === previous ? actorId : value;
    if (Array.isArray(value)) return value.map(bind);
    if (value && typeof value === 'object') return Object.fromEntries(Object.entries(value).map(([key, item]) => [key, bind(item)]));
    return value;
  }
  return bind(template);
}

async function diagnostic(runtime, view, id = '') {
  const response = await serverCommand(join(runtime, 'server.properties'), `pale_mirror v3 inspect ${view}${id ? ' ' + id : ''}`);
  const value = parseServerDiagnostic(response, view, id);
  if (value.status !== 'ok') throw new Error(`Fixture diagnostic is unavailable: ${view}/${id}: ${value.status}`);
  return value;
}

async function child(command, args, { cwd = project, env = process.env, log, timeoutMs, signal }) {
  const proc = spawn(command, args, { cwd, env, detached: true, stdio: ['ignore', 'pipe', 'pipe'] });
  const chunks = [];
  let exited = false, bytes = 0, interrupted = false, kill;
  for (const stream of [proc.stdout, proc.stderr]) stream.on('data', chunk => {
    chunks.push(chunk); bytes += chunk.length;
    while (bytes > 8 * 1024 * 1024 && chunks.length > 1) bytes -= chunks.shift().length;
  });
  const stop = () => {
    interrupted = true;
    if (!exited) {
      try { process.kill(-proc.pid, 'SIGTERM'); } catch {}
      kill ??= setTimeout(() => { if (!exited) { try { process.kill(-proc.pid, 'SIGKILL'); } catch {} } }, 10000);
    }
  };
  const timer = setTimeout(stop, timeoutMs);
  process.once('SIGINT', stop); process.once('SIGTERM', stop);
  signal?.addEventListener('abort', stop, { once: true });
  try {
    const code = await new Promise((resolveExit, rejectExit) => {
      proc.once('error', rejectExit); proc.once('exit', (value, signal) => { exited = true; resolveExit(value ?? (signal ? 128 : 1)); });
    });
    return interrupted ? 128 : code;
  } finally {
    clearTimeout(timer); clearTimeout(kill); process.removeListener('SIGINT', stop); process.removeListener('SIGTERM', stop);
    signal?.removeEventListener('abort', stop);
    await writeFile(log, Buffer.concat(chunks));
  }
}

export async function main(argv = process.argv.slice(2)) {
  const options = Object.fromEntries(argv.map(value => {
    const match = /^--([a-z-]+)=(.+)$/.exec(value); if (!match) throw new Error('Use --name=value arguments');
    return [match[1], match[2]];
  }));
  for (const key of ['target', 'scenario', 'output']) if (!options[key]) throw new Error(`Missing --${key}`);
  if (options.capture && !/^[a-z0-9][a-z0-9_-]{0,63}$/.test(options.capture)) throw new Error('Invalid baseline name');
  const target = validateTarget(JSON.parse(await readFile(resolve(options.target), 'utf8')));
  const original = await loadScenario(resolve(options.scenario));
  if (original.scenario.isolation || original.scenario.server.profile && original.scenario.server.profile !== 'world')
    throw new Error('Live setup uses ordinary player preparation, not a bootstrap fixture profile');
  const output = resolve(options.output);
  const outputRelative = relative(join(project, 'build'), output);
  if (!outputRelative || outputRelative.startsWith('..') || outputRelative.startsWith('/'))
    throw new Error('Live simulation evidence must remain under the source build directory');
  await mkdir(dirname(output), { recursive: true }); await mkdir(output); // Never reuse a previous run's evidence.
  const receipt = { schema: 1, kind: 'frontier-v3-live-simulation-setup', runId: randomUUID(),
    status: 'FAILED', scenarioSha256: original.sha256, runtime: target.runtime, startedAt: new Date().toISOString() };
  const identity = JSON.parse(await readFile(target.preparedBuild, 'utf8'));
  const backend = join(target.runtime, 'mods/pale_mirror-hosted.jar');
  const installedSha = createHash('sha256').update(await readFile(backend)).digest('hex');
  if (installedSha !== identity.preparedArtifact?.sha256) throw new Error('Prepared client and installed server artifacts differ');
  receipt.backendSha256 = installedSha; receipt.nativeBuild = identity.sourceCommit;
  if (options.capture) {
    try { await stat(join(target.images, options.capture)); throw new Error('Baseline already exists'); }
    catch (error) { if (error.code !== 'ENOENT') throw error; }
  }
  const username = 'pmset' + receipt.runId.replaceAll('-', '').slice(0, 10);
  const scenario = options['combat-actor'] ? bindCombatActor(original.scenario, options['combat-actor']) : structuredClone(original.scenario);
  scenario.pilot.username = username;
  const propertiesFile = join(target.runtime, 'server.properties');
  const properties = Object.fromEntries((await readFile(propertiesFile, 'utf8')).split(/\r?\n/)
    .filter(line => line && !line.startsWith('#') && line.includes('='))
    .map(line => { const at = line.indexOf('='); return [line.slice(0, at), line.slice(at + 1)]; }));
  if (properties['online-mode'] !== 'false' || scenario.server.host !== '127.0.0.1'
      || scenario.server.port !== Number(properties['server-port'])) throw new Error('Scenario does not select this offline-mode loopback test server');
  const opsPath = join(target.runtime, 'ops.json');
  if (JSON.parse(await readFile(opsPath, 'utf8')).some(op => op.name === username)) throw new Error('Fresh pilot already has permissions');
  await writeFile(join(output, 'scenario.json'), JSON.stringify(scenario, null, 2) + '\n');
  await mkdir(join(output, 'process'));
  const launch = JSON.parse(await readFile(resolve(target.nativeProject, identity.launchManifest.path), 'utf8'));
  const gameDirectory = resolve(target.nativeProject, launch.client.gameDirectory);
  const env = { ...process.env, FRONTIER_V3_PREPARED_BUILD_IDENTITY: target.preparedBuild,
    FRONTIER_V3_NATIVE_PACK_CLIENT_DIRECTORY: gameDirectory, FRONTIER_V3_NATIVE_PACK_SERVER_DIRECTORY: target.runtime,
    FRONTIER_V3_NATIVE_PACK_JAVA: launch.java, FRONTIER_V3_NATIVE_PROCESS_ROOT: join(output, 'process'),
    FRONTIER_V3_PILOT_PORT: String(target.displayNamespacePort ?? 25599) };
  const lock = join(target.runtime, '.frontier-v3-simulation-operation');
  await mkdir(lock);
  await writeFile(join(lock, 'owner.json'), JSON.stringify({ pid: process.pid, runId: receipt.runId, owner: 'native-scenario' }));
  let controller, controllerResult;
  const controllerAbort = new AbortController();
  try {
    if (scenario.combatProgress || scenario.rangedProgress) {
      const directory = join(target.runtime, 'debug/pale-mirror/combat');
      const entries = await readdir(directory).catch(error => {
        if (error.code === 'ENOENT') return [];
        throw error;
      });
      if (entries.filter(name => /^combat-[0-9a-f-]{36}\.jsonl$/.test(name)).length >= 16)
        throw new Error(`Combat trace retention is full; archive completed captures from ${directory} before launching a combat scenario`);
    }
    receipt.before = await diagnostic(target.runtime, 'status');
    await serverCommand(propertiesFile, 'op ' + username);
    const ops = JSON.parse(await readFile(opsPath, 'utf8'));
    if (!ops.some(op => op.name === username && op.level === 4)) throw new Error('Temporary operator grant not confirmed');
    if (scenario.nativeCombat) {
      const actor = await diagnostic(target.runtime, 'actor', scenario.nativeCombat.actorId);
      if (!actor.physicalAdmission?.entityUuid || !matches(actor, scenario.nativeCombat.expect))
        throw new Error('Combat actor does not satisfy the declared current activity/clinical fixture');
      if (actor.healthRaw < scenario.nativeCombat.minimumHealthRaw) throw new Error('Combat actor is already wounded');
      receipt.combatActor = actor;
      const bridge = JSON.parse(await readFile(join(gameDirectory, 'config/vibecraft-client.json'), 'utf8'));
      if (!bridge.allowAiControl || !bridge.allowCombatControl || !bridge.token) throw new Error('Native combat bridge is not opted in');
      env.VIBECRAFT_CLIENT_TOKEN = bridge.token;
      env.VIBECRAFT_COMBAT_URL = `ws://${bridge.host}:${bridge.port}${bridge.path}`;
      controller = child(process.execPath, ['--max-old-space-size=384', join(project, 'tools/frontier-v3-test-pilot/src/run-native-combat-controller.mjs'),
        '--player=' + username, '--target-uuid=' + actor.physicalAdmission.entityUuid,
        '--duration-ms=' + scenario.nativeCombat.durationMs, '--output=' + join(output, 'controller.jsonl')],
      { env, log: join(output, 'controller.log'), timeoutMs: scenarioDeadlineMs(scenario), signal: controllerAbort.signal });
    }
    receipt.clientExit = await child(join(target.nativeProject, 'scripts/with-private-xvfb.sh'),
      [process.execPath, 'tools/frontier-v3-test-pilot/src/run-scenario.mjs', join(output, 'scenario.json'), join(output, 'manifest.json')],
      { cwd: target.nativeProject, env, log: join(output, 'client.log'), timeoutMs: scenarioDeadlineMs(scenario) });
    if (receipt.clientExit !== 0) controllerAbort.abort();
    controllerResult = controller ? await controller : undefined;
    receipt.controllerExit = controllerResult;
    if (receipt.clientExit !== 0 || controllerResult !== undefined && controllerResult !== 0)
      throw new Error('Native preparation/action or its combat controller failed; inspect retained evidence');
    const manifest = JSON.parse(await readFile(join(output, 'manifest.json'), 'utf8'));
    if (manifest.status !== 'ok') throw new Error('Native manifest is not complete');
    receipt.nativeRunId = manifest.runId;
    receipt.after = await diagnostic(target.runtime, 'status');
    if (createHash('sha256').update(await readFile(backend)).digest('hex') !== installedSha)
      throw new Error('Server artifact changed during the scenario');
    if (scenario.combatProgress || scenario.rangedProgress) {
      let capture;
      for (let attempt = 0; attempt < 10 && !capture; attempt++) {
        const status = await serverCommand(propertiesFile, 'pale_mirror v3 combat_trace status');
        capture = /^SAVED capture=[a-f0-9-]+ events=\d+ json=(debug\/pale-mirror\/combat\/combat-[a-f0-9-]+\.jsonl)\s*$/.exec(status)?.[1];
        if (!capture) await new Promise(resolveWait => setTimeout(resolveWait, 250));
      }
      if (!capture) throw new Error('The ordinary combat capture did not finish exporting');
      const capturePath = join(target.runtime, capture);
      if ((await stat(capturePath)).size > 128 * 1024 * 1024) throw new Error('Combat capture exceeds review bound');
      const rows = (await readFile(capturePath, 'utf8')).trimEnd().split('\n').map(line => JSON.parse(line));
      if (rows[0]?.playerName !== username) throw new Error('Combat capture belongs to another player/run');
      await writeFile(join(output, 'combat.jsonl'), rows.map(row => JSON.stringify(row)).join('\n') + '\n');
      receipt.combatProgress = scenario.rangedProgress
        ? reviewNativeRangedProgress(rows, { actor: scenario.rangedProgress.actorId,
          minimumEmissions: scenario.rangedProgress.minimumEmissions, minimumOwnedTravelBlocks: scenario.rangedProgress.minimumOwnedTravelBlocks })
        : reviewNativeMeleeProgress(rows, { actor: scenario.combatProgress.actorId,
          minimumReplies: scenario.combatProgress.minimumReplies, maximumStopMs: scenario.combatProgress.maximumStopMs });
      await writeFile(join(output, 'combat-progress.json'), JSON.stringify(receipt.combatProgress, null, 2) + '\n');
      if (receipt.combatProgress.status !== 'PASS') throw new Error('Exact combat subject failed its declared progress obligation');
    }
    receipt.status = 'PASS';
  } catch (error) {
    receipt.error = error.message; throw error;
  } finally {
    controllerAbort.abort();
    if (controller) await controller;
    let cleanupError;
    try {
      await serverCommand(propertiesFile, 'deop ' + username);
      if (JSON.parse(await readFile(opsPath, 'utf8')).some(op => op.name === username))
        throw new Error('Temporary operator was not removed');
    } catch (error) { cleanupError = error; receipt.status = 'FAILED'; receipt.cleanupError = error.message; }
    finally {
      receipt.finishedAt = new Date().toISOString();
      await writeFile(join(output, 'setup-receipt.json'), JSON.stringify(receipt, null, 2) + '\n');
      await rm(lock, { recursive: true });
    }
    if (cleanupError) throw cleanupError;
  }
  if (options.capture) {
    try {
      await exec('python3', [join(target.packRepository, 'scripts/frontier-v3-simulation-baseline.py'), 'capture',
        '--runtime', target.runtime, '--source', project, '--images', target.images, '--name', options.capture,
        '--report', join(output, 'baseline-capture.json')], { timeout: 240000 });
    } catch (error) {
      receipt.status = 'FAILED'; receipt.failedPhase = 'baseline_capture'; receipt.error = error.message;
      await writeFile(join(output, 'setup-receipt.json'), JSON.stringify(receipt, null, 2) + '\n');
      throw error;
    }
    receipt.baseline = options.capture;
    await writeFile(join(output, 'setup-receipt.json'), JSON.stringify(receipt, null, 2) + '\n');
  }
  console.log(JSON.stringify({ status: receipt.status, output, baseline: receipt.baseline, nativeRunId: receipt.nativeRunId }));
}

if (process.argv[1] && resolve(process.argv[1]) === fileURLToPath(import.meta.url))
  main().catch(error => { console.error(error.message); process.exitCode = 1; });
