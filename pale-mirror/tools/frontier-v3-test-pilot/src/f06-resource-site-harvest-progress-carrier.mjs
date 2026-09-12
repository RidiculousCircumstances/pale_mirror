import { isDeepStrictEqual } from 'node:util';

const SCENARIO = 'disposable_f06_resource_site_harvest_progress';
const DIMENSION = 'pale_mirror:frontier_graybox';
const JOB = 'job:site-harvest-1-wheat-field-1';
const SITE = 'site:1-wheat-field';
const FIRST_CROP_VISIT = Object.freeze({ x: -333, y: 65, z: -355 });

/**
 * F0.6 harvest receipt: the ordinary demand path must create one exact HOT farmer lease,
 * commit one observed crop, release it when the visitor leaves, then retain the same job and
 * progress when that visitor returns.  It deliberately does not accept a generic HARVESTING
 * phase as evidence of field work.
 */
export function assertF06ResourceSiteHarvestProgressCarrier({ declaration, manifest }) {
  assertF06ResourceSiteHarvestProgressDeclaration(declaration);
  if (manifest?.status !== 'ok' || manifest.scenarioId !== SCENARIO || manifest.recovery != null
      || !Array.isArray(manifest.actions) || manifest.actions.length !== declaration.actions.length) {
    throw new Error('F0.6 resource-site harvest manifest lacks its declared ordinary lifecycle');
  }
  declaration.actions.forEach((action, index) => {
    if (!isDeepStrictEqual(manifest.actions[index]?.action, action)) throw new Error('F0.6 resource-site harvest manifest substituted an action');
  });
  const diagnostics = observed(manifest);
  const first = exactly(diagnostics, 2, 'process', JOB);
  const motion = exactly(diagnostics, 3, 'pilot_motion', JOB);
  const released = exactly(diagnostics, 7, 'process', JOB);
  const returned = exactly(diagnostics, 9, 'process', JOB);
  requireFirstCrop(first);
  const dutyCycle = requireFullDutyCycle(motion);
  if (released.claims?.lease !== null || completed(released) < completed(first) || released.result?.intentStatus !== 'RUNNING') {
    throw new Error('F0.6 resource-site harvest did not release the exact progressed job on departure');
  }
  if (returned.claims?.lease?.status !== 'HOT' || returned.claims.lease.members !== 1 || completed(returned) < completed(released)
      || returned.result?.intentStatus !== 'RUNNING' || returned.identity?.job !== first.identity?.job
      || returned.identity?.worker !== first.identity?.worker || returned.claims?.intent !== first.claims?.intent) {
    throw new Error('F0.6 resource-site harvest return reset, replayed, or replaced the exact farmer custody');
  }
  // A successful immutable wait_until_block action means the real client read minecraft:air.
  // Its diagnostic-position resolution is recorded as this site receipt, which also ties that
  // physical read to the exact leased worker rather than to an arbitrary world coordinate.
  const site = exactly(diagnostics, 4, 'site', SITE);
  if (site.phase !== 'HARVESTING' || site.activeWork !== JOB || !samePosition(site.firstCrop, first.claims?.lease?.body)) {
    throw new Error('F0.6 resource-site harvest lacks the exact first-crop world-effect binding');
  }
  return Object.freeze({ job: first.identity.job, worker: first.identity.worker, firstCrop: completed(first),
    returnedCropFloor: completed(returned), released: true, physicalCropEffect: true, fullDutyCycle: dutyCycle });
}

/** The literal visit is bound to the fixture's first crop, not a broad settlement demand radius. */
export function assertF06ResourceSiteHarvestProgressDeclaration(declaration) {
  const actions = declaration?.actions;
  if (declaration?.id !== SCENARIO || declaration?.isolation?.mode !== 'disposable_lite'
      || declaration?.server?.profile !== 'resource-site-harvest' || !Array.isArray(actions) || actions.length !== 9
      || actions[0]?.type !== 'visit' || actions[0].dimension !== DIMENSION || !isDeepStrictEqual(actions[0].position, FIRST_CROP_VISIT)
      || !processExpectation(actions[1], { lease: 'HOT', completed: 1 }) || !motionDeclaration(actions[2]) || actions[3]?.type !== 'wait_until_block'
      || actions[3].position?.diagnostic?.view !== 'site' || actions[3].position.diagnostic.id !== SITE
      || actions[3].position.diagnostic.field !== 'firstCrop' || actions[3].block !== 'minecraft:air'
      || actions[5]?.type !== 'visit' || actions[5].dimension !== 'minecraft:overworld' || !processExpectation(actions[6], { lease: null })
      || actions[7]?.type !== 'visit' || actions[7].dimension !== DIMENSION || !isDeepStrictEqual(actions[7].position, FIRST_CROP_VISIT)
      || !processExpectation(actions[8], { lease: 'HOT' })) {
    throw new Error('F0.6 resource-site harvest declaration lacks first-crop demand/effect/return continuity');
  }
  return Object.freeze({ scenario: SCENARIO, job: JOB, site: SITE, firstCropVisit: FIRST_CROP_VISIT });
}

function processExpectation(action, { lease, completed: cropCount = undefined }) {
  const expected = action?.expect;
  return action?.type === 'wait_until_diagnostic' && action.view === 'process' && action.id === JOB
    && (cropCount === undefined || expected?.conservation?.completedCropSlots === cropCount)
    && (lease === null ? expected?.claims?.lease === null : expected?.claims?.lease?.status === lease);
}
function requireFirstCrop(value) {
  if (value.claims?.lease?.status !== 'HOT' || value.claims.lease.members !== 1 || completed(value) !== 1
      || value.conservation?.pendingCropSlot !== -1 || value.result?.sitePhase !== 'HARVESTING'
      || value.result?.intentStatus !== 'RUNNING' || value.result?.complete !== false
      || value.identity?.job !== JOB || typeof value.identity?.worker !== 'string' || !value.identity.worker) {
    throw new Error('F0.6 resource-site harvest did not commit its first exact HOT crop boundary');
  }
}
function motionDeclaration(action) {
  return action?.type === 'observe_entity_motion' && action.id === JOB && action.entityType === 'minecraft:villager'
    && action.nameContains === undefined && action.maxDistance === 64
    && isDeepStrictEqual(action.anchor, { x: -343, y: 64, z: -346 })
    && action.durationTicks === 1000 && action.sampleEveryTicks === 5 && action.timeoutMs === 90000;
}
function requireFullDutyCycle(value) {
  const samples = value?.samples;
  if (value?.entityType !== 'minecraft:villager' || value.sampleEveryTicks !== 5 || value.durationTicks !== 1000
      || !Array.isArray(samples) || samples.length < 160 || samples.length > 201) {
    throw new Error('F0.6 resource-site harvest lacks its bounded client farmer pose series');
  }
  const ordered = [...samples].sort((left, right) => left.tick - right.tick);
  let travelled = 0; let stationary = 0; let maximumUnanimatedStationary = 0; let unanimatedStationary = 0;
  let visibleStationWork = 0; const cells = new Set(); const ticks = new Set();
  for (let index = 0; index < ordered.length; index++) {
    const sample = ordered[index];
    if (!Number.isInteger(sample?.tick) || !Number.isFinite(sample?.x) || !Number.isFinite(sample?.y) || !Number.isFinite(sample?.z)
        || typeof sample?.workAnimation !== 'boolean' || typeof sample?.workFacingStation !== 'boolean'
        || typeof sample?.workBreakOverlay !== 'boolean') {
      throw new Error('F0.6 resource-site harvest motion receipt is malformed');
    }
    ticks.add(sample.tick); cells.add(`${Math.floor(sample.x)},${Math.floor(sample.y)},${Math.floor(sample.z)}`);
    if (index > 0) {
      const distance = Math.hypot(sample.x - ordered[index - 1].x, sample.z - ordered[index - 1].z);
      travelled += distance;
      if (distance < 0.0001) {
        stationary++;
        // Each signal is actual client presentation state, not a copied server phase. The
        // tracked vanilla crop-break overlay is the required cue; normal animation/pose are
        // ancillary and cannot let a silent stationary actor pass alone.
        if (sample.workBreakOverlay) { visibleStationWork++; unanimatedStationary = 0; }
        else { unanimatedStationary++; maximumUnanimatedStationary = Math.max(maximumUnanimatedStationary, unanimatedStationary); }
      } else unanimatedStationary = 0;
    }
  }
  const net = Math.hypot(ordered.at(-1).x - ordered[0].x, ordered.at(-1).z - ordered[0].z);
  // The retained topology for this ordinary field episode is a straight row.  A body may stop
  // only while visibly working at its exact arrived station; repeated reversal over an already
  // consumed edge produces a large total/net ratio and is intentionally rejected.
  if (ticks.size !== samples.length || cells.size < 5 || stationary >= samples.length - 12 || visibleStationWork === 0
      || maximumUnanimatedStationary > 2 || net < 4.5 || travelled > net * 1.5 + 1.0) {
    throw new Error('F0.6 resource-site harvest motion receipt lacks sustained multi-cell HOT cadence');
  }
  return Object.freeze({ samples: ordered.length, cells: cells.size, netTravel: net, totalTravel: travelled,
    stationarySamples: stationary, visibleStationWorkSamples: visibleStationWork, maximumUnanimatedStationarySamples: maximumUnanimatedStationary });
}
function completed(value) { return value?.conservation?.completedCropSlots; }
function samePosition(left, right) {
  return left?.x === right?.x && left?.y === right?.y && left?.z === right?.z;
}
function exactly(diagnostics, actionStep, kind, id) {
  const values = diagnostics.filter(entry => entry.actionStep === actionStep && entry.value?.kind === kind && entry.value.id === id).map(entry => entry.value);
  if (values.length !== 1 || values[0].status !== 'ok') throw new Error(`F0.6 resource-site harvest lacks one ${kind}:${id} receipt at action ${actionStep}`);
  return values[0];
}
function observed(manifest) {
  const entries = manifest?.diagnostics ?? [];
  const asserted = entries.flatMap(entry => entry?.observed?.value ? [entry.observed] : []);
  const raw = entries.flatMap(entry => entry?.assertion === undefined && entry?.value ? [entry] : []);
  // The native appendix includes every polling sample as well as the final assertion-bound
  // sample.  A process receipt is a final semantic boundary, so retain its asserted sample
  // once; unasserted facts (the client-observed crop block) remain available to this carrier.
  return asserted.length === 0 ? raw : [...asserted, ...raw.filter(entry => !asserted.some(receipt => receipt.actionStep === entry.actionStep
    && receipt.value?.kind === entry.value?.kind && receipt.value?.id === entry.value?.id))];
}
