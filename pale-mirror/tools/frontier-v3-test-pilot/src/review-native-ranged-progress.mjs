/** Read-only causal progress, not a latency or projectile-hit oracle. */
export function reviewNativeRangedProgress(rows, { actor, minimumEmissions = 1, minimumOwnedTravelBlocks = 1 }) {
  const first = rows[0], last = rows.at(-1);
  if (first?.kind !== 'capture_start' || last?.kind !== 'capture_end' || !last.complete || last.dataLoss || last.exportLimit
      || last.expectedEvents !== last.writtenEvents || rows.length - 2 !== last.writtenEvents)
    throw new Error('Complete lossless combat capture required');
  if (!/^resident:[a-z0-9_-]+$/.test(actor ?? '') || !Number.isInteger(minimumEmissions) || minimumEmissions < 1 || minimumEmissions > 32
      || !Number.isFinite(minimumOwnedTravelBlocks) || minimumOwnedTravelBlocks < 0.25 || minimumOwnedTravelBlocks > 128)
    throw new Error('Bounded exact ranged subject and owned movement required');
  const hit = rows.find(row => row.kind === 'damage_applied' && row.target?.actor === actor
    && row.source?.uuid === first.player && row.damage > 0);
  if (!hit || !hit.target.uuid || typeof hit.target.owner !== 'string' || !hit.target.owner
      || !Number.isInteger(hit.target.bodyEpoch) || hit.target.bodyEpoch < 1)
    throw new Error('Exact physical actor and ordinary player damage required');
  const samples = rows.filter(row => row.kind === 'position' && row.observedNanos > hit.observedNanos
    && row.body?.actor === actor && row.body.uuid === hit.target.uuid && row.body.bodyEpoch === hit.target.bodyEpoch);
  const emissions = new Set();
  let firstEmission, previous, anchor, maximum = 0, ownedSamples = 0, ownedTravel = 0, legMaximum = 0;
  for (const row of samples) {
    const body = row.body;
    const hitTick = body.combatClock === 'WORLD' ? hit.worldTick : hit.simulationTick;
    if (Number.isSafeInteger(hitTick) && Number.isSafeInteger(body.lastRangedEmissionAt) && body.lastRangedEmissionAt > hitTick) {
      emissions.add(body.lastRangedEmissionAt);
      firstEmission ??= row;
    }
    if (firstEmission) continue;
    const move = body.canonicalMovement;
    const owned = move?.provider === 'GUARD_MISSION' && move.owner === hit.target.owner && body.owner === hit.target.owner && move.coldTravel === false
      && Number.isSafeInteger(move.revision) && move.revision > 0 && Number.isSafeInteger(move.issuedAt)
      && move.issuedAt > (move.clock === 'WORLD' ? hit.worldTick : hit.simulationTick) && body.approachStatus === 'RESERVED';
    if (!owned || !Number.isFinite(body.x) || !Number.isFinite(body.z)) { previous = anchor = undefined; continue; }
    const key = JSON.stringify([move.owner, move.issuedAt, move.revision]);
    if (!previous || previous.key !== key) { anchor = { x: body.x, z: body.z }; legMaximum = 0; }
    ownedSamples++;
    const displacement = Math.hypot(body.x - anchor.x, body.z - anchor.z);
    ownedTravel += Math.max(0, displacement - legMaximum);
    legMaximum = Math.max(legMaximum, displacement);
    maximum = Math.max(maximum, displacement);
    previous = { key };
  }
  return { schema: 1, kind: 'native-ranged-owned-progress', capture: first.capture, actor,
    status: emissions.size >= minimumEmissions && ownedTravel >= minimumOwnedTravelBlocks ? 'PASS' : 'FAIL',
    emissions: emissions.size, minimumEmissions, ownedMovementSamples: ownedSamples,
    maximumOwnedDisplacementBlocks: maximum, ownedTravelBlocks: ownedTravel, minimumOwnedTravelBlocks,
    firstEmissionObservedMs: firstEmission ? (firstEmission.observedNanos - hit.observedNanos) / 1e6 : null,
    interpretation: 'Only post-hit owned combat movement before emission counts. Travel sums maximum displacement within each contiguous admitted movement generation; gaps and generation changes add no connecting jump. Latency and projectile hits remain separate.' };
}
