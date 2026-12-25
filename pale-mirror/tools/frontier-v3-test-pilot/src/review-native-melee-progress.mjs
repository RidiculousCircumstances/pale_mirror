import { readFile, stat, writeFile } from 'node:fs/promises';
import { pathToFileURL } from 'node:url';

/** Read-only acceptance for an explicitly open combat fixture. A stop is not a CPU diagnosis. */
export function reviewNativeMeleeProgress(rows, { actor, minimumReplies = 2, maximumStopMs = 3000, contactGap = 3.7 }) {
  const first = rows[0], last = rows.at(-1);
  if (first?.kind !== 'capture_start' || last?.kind !== 'capture_end' || !last.complete || last.dataLoss || last.exportLimit
      || last.expectedEvents !== last.writtenEvents || rows.length - 2 !== last.writtenEvents)
    throw new Error('Complete lossless combat capture required');
  if (!actor || !Number.isInteger(minimumReplies) || minimumReplies < 1 || minimumReplies > 32
      || !Number.isFinite(maximumStopMs) || maximumStopMs < 100 || maximumStopMs > 30000)
    throw new Error('Bounded exact combat subject and progress limits required');
  const hit = rows.find(row => row.kind === 'damage_applied' && row.target?.actor === actor && row.source?.uuid === first.player);
  if (!hit) throw new Error('The exact actor did not receive the ordinary player attack');
  const replies = rows.filter(row => row.kind === 'damage_applied' && row.source?.actor === actor
    && row.target?.uuid === first.player && row.observedNanos > hit.observedNanos && row.damage > 0);
  const frames = new Map();
  for (const row of rows) {
    if (row.kind !== 'position' || row.observedNanos < hit.observedNanos) continue;
    const frame = frames.get(row.serverTick) ?? {};
    if (row.body?.actor === actor) frame.actor = row;
    if (row.body?.uuid === first.player) frame.player = row;
    frames.set(row.serverTick, frame);
  }
  let anchor, start, lastAt, pairedSamples = 0, maximum = 0;
  const stops = [];
  const finish = () => {
    if (start !== undefined) {
      const milliseconds = (lastAt - start) / 1e6;
      maximum = Math.max(maximum, milliseconds);
      if (milliseconds > maximumStopMs) stops.push({ fromNanos: start, toNanos: lastAt, milliseconds,
        approachStatus: anchor.approachStatus ?? null });
    }
    anchor = start = lastAt = undefined;
  };
  for (const frame of frames.values()) {
    if (!frame.actor || !frame.player) continue;
    pairedSamples++;
    const row = frame.actor, body = row.body, player = frame.player.body;
    const gap = Math.hypot(body.x - player.x, body.z - player.z);
    if (row.dimension !== frame.player.dimension
        || !body.alive || !player.alive || gap < contactGap) { finish(); continue; }
    if (!anchor || Math.hypot(body.x - anchor.x, body.z - anchor.z) > 0.08) {
      finish(); anchor = body; start = row.observedNanos;
    }
    lastAt = row.observedNanos;
  }
  finish();
  if (pairedSamples < 20) throw new Error('Insufficient paired actor/player movement evidence');
  return { schema: 1, kind: 'native-melee-open-ground-progress', capture: first.capture, actor,
    status: replies.length >= minimumReplies && stops.length === 0 ? 'PASS' : 'FAIL',
    exactActorReplies: replies.length, minimumReplies, pairedSamples, maximumOutsideContactStopMs: maximum,
    maximumStopMs, stops, interpretation: 'Open-fixture progress only; crowd/geometry waits need separate causal review.' };
}

if (import.meta.url === pathToFileURL(process.argv[1] ?? '').href) {
  const [capture, actor, output] = process.argv.slice(2);
  if (!capture || !actor || !output || (await stat(capture)).size > 128 * 1024 * 1024) throw new Error('Bounded capture, actor and output required');
  const rows = (await readFile(capture, 'utf8')).trimEnd().split('\n').map(line => JSON.parse(line));
  const result = reviewNativeMeleeProgress(rows, { actor });
  await writeFile(output, `${JSON.stringify(result, null, 2)}\n`);
  console.log(JSON.stringify(result));
  if (result.status !== 'PASS') process.exitCode = 1;
}
