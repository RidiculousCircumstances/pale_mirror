import { test } from 'node:test';
import assert from 'node:assert/strict';
import { reviewNativeRangedProgress } from '../src/review-native-ranged-progress.mjs';

const actor = 'resident:2-4';
const owner = 'guard-duty:resident-2-4';
function capture({ issuedAt = 101, epoch = 1, provider = 'GUARD_MISSION' } = {}) {
  const body = { actor, uuid: 'guard', bodyEpoch: 1, owner, x: 0, z: 0 };
  const move = { owner, provider, issuedAt, revision: 3, coldTravel: false };
  const rows = [
    { kind: 'capture_start', capture: 'one', player: 'player' },
    { kind: 'damage_applied', source: { uuid: 'player' }, target: body, simulationTick: 100, observedNanos: 1000, damage: 1 },
    { kind: 'position', observedNanos: 2000, body: { ...body, bodyEpoch: epoch, approachStatus: 'RESERVED', canonicalMovement: move } },
    { kind: 'position', observedNanos: 3000, body: { ...body, bodyEpoch: epoch, x: 2, approachStatus: 'RESERVED', canonicalMovement: move } },
    { kind: 'position', observedNanos: 4000, body: { ...body, bodyEpoch: epoch, x: 2, lastRangedEmissionAt: 105 } }
  ];
  rows.push({ kind: 'capture_end', complete: true, expectedEvents: rows.length - 1, writtenEvents: rows.length - 1 });
  return rows;
}

test('a later owned movement and one emission count; old patrol drift and knockback do not', () => {
  assert.equal(reviewNativeRangedProgress(capture(), { actor }).status, 'PASS');
  assert.equal(reviewNativeRangedProgress(capture({ issuedAt: 99 }), { actor }).status, 'FAIL');
  assert.equal(reviewNativeRangedProgress(capture({ provider: 'RESOURCE_SERVICE_EXIT' }), { actor }).status, 'FAIL');
  const knocked = capture();
  for (const row of knocked) if (row.body) delete row.body.canonicalMovement;
  assert.equal(reviewNativeRangedProgress(knocked, { actor }).status, 'FAIL');
});

test('another body incarnation or an already emitted shot cannot satisfy this response', () => {
  assert.equal(reviewNativeRangedProgress(capture({ epoch: 2 }), { actor }).status, 'FAIL');
  const prior = capture(); prior[4].body.lastRangedEmissionAt = 99;
  assert.equal(reviewNativeRangedProgress(prior, { actor }).status, 'FAIL');
  const changing = capture(); changing[3].body.canonicalMovement = { ...changing[3].body.canonicalMovement, revision: 4 };
  assert.equal(reviewNativeRangedProgress(changing, { actor }).status, 'FAIL', 'separate movement generations do not share a displacement anchor');
});

test('lost evidence and an attack on a different actor are rejected', () => {
  const lost = capture(); lost.at(-1).dataLoss = true;
  assert.throws(() => reviewNativeRangedProgress(lost, { actor }), /lossless/);
  const foreign = capture(); foreign[1].target = { ...foreign[1].target, actor: 'resident:2-22' };
  assert.throws(() => reviewNativeRangedProgress(foreign, { actor }), /ordinary player damage/);
});

test('independent owners use their declared world clock rather than an unrelated legacy simulation clock', () => {
  const rows = capture(); rows[1].simulationTick = 10000; rows[1].worldTick = 100;
  for (const row of rows) if (row.body) {
    row.body = { ...row.body, ownerModel: 'PEKKO_PERSISTENT', combatClock: 'WORLD' };
    if (row.body.canonicalMovement) row.body.canonicalMovement = { ...row.body.canonicalMovement, clock: 'WORLD' };
  }
  assert.equal(reviewNativeRangedProgress(rows, { actor }).status, 'PASS');
  rows[4].body.lastRangedEmissionAt = 99;
  assert.equal(reviewNativeRangedProgress(rows, { actor }).status, 'FAIL', 'a pre-assault shot stays old in the same clock');
});

test('short admitted legs contribute travel without counting the jump between generations', () => {
  const rows = capture(); rows[3].body.x = 0.6;
  const next = { ...rows[3].body.canonicalMovement, revision: 4 };
  rows.splice(4, 0,
    { kind: 'position', observedNanos: 3200, body: { ...rows[3].body, x: 20, canonicalMovement: next } },
    { kind: 'position', observedNanos: 3500, body: { ...rows[3].body, x: 20.6, canonicalMovement: next } });
  rows.at(-1).expectedEvents = rows.at(-1).writtenEvents = rows.length - 2;
  const review = reviewNativeRangedProgress(rows, { actor });
  assert.equal(review.status, 'PASS');
  assert.ok(Math.abs(review.ownedTravelBlocks - 1.2) < 1e-9);
  assert.ok(review.maximumOwnedDisplacementBlocks < 0.61);
  delete rows[5].body.canonicalMovement;
  assert.equal(reviewNativeRangedProgress(rows, { actor }).status, 'FAIL', 'unowned motion and the inter-generation gap add no travel');
});
