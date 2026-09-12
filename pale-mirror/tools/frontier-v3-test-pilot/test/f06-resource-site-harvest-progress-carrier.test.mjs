import assert from 'node:assert/strict';
import { readFile } from 'node:fs/promises';
import test from 'node:test';
import { assertF06ResourceSiteHarvestProgressCarrier, assertF06ResourceSiteHarvestProgressDeclaration } from '../src/f06-resource-site-harvest-progress-carrier.mjs';
import { buildF06ResourceSiteHarvestProgressReceipt, isolatedScenarioSupervisorInvocation, preflightF06ResourceSiteHarvestProgressCarrier } from '../src/run-f06-resource-site-harvest-progress-carrier.mjs';
import { validateScenario } from '../src/scenario.mjs';

const declaration = JSON.parse(await readFile(new URL('../scenarios/disposable-f06-resource-site-harvest-progress.json', import.meta.url)));
function observed(actionStep, value) { return { observed: { actionStep, value } }; }
function process({ lease, completed }) { return { kind: 'process', id: 'job:site-harvest-1-wheat-field-1', status: 'ok',
  identity: { job: 'job:site-harvest-1-wheat-field-1', worker: 'resident:1-3' }, claims: { intent: 'intent:site-harvest-1-wheat-field-1', lease },
  conservation: { completedCropSlots: completed, pendingCropSlot: -1 }, result: { sitePhase: 'HARVESTING', intentStatus: 'RUNNING', complete: false } }; }
function site() { return { kind: 'site', id: 'site:1-wheat-field', status: 'ok', phase: 'HARVESTING',
  activeWork: 'job:site-harvest-1-wheat-field-1', firstCrop: { x: -343, y: 64, z: -346 } }; }
function motion() { return { kind: 'pilot_motion', id: 'job:site-harvest-1-wheat-field-1', status: 'ok', entityType: 'minecraft:villager',
  sampleEveryTicks: 5, durationTicks: 1000, entityRuntimeId: 91, samples: Array.from({ length: 200 }, (_, index) => ({
    tick: 100 + index * 5, x: -343.5 + Math.floor(index / 40) + Math.min(index % 40, 20) / 20, y: 65, z: -346.5,
    workAnimation: false, workFacingStation: false, workBreakOverlay: index % 40 >= 20 })) }; }
function manifest() { return { status: 'ok', scenarioId: declaration.id, recovery: null, actions: declaration.actions.map(action => ({ action: structuredClone(action) })), diagnostics: [
  observed(2, process({ lease: { status: 'HOT', members: 1, body: { x: -343, y: 64, z: -346 } }, completed: 1 })),
  observed(3, motion()),
  observed(4, site()),
  observed(7, process({ lease: null, completed: 6 })),
  observed(9, process({ lease: { status: 'HOT', members: 1 }, completed: 6 }))
] }; }

test('F0.6 declaration binds ordinary farmer demand to the first retained crop, not a manufactured result', () => {
  validateScenario(declaration);
  assert.deepEqual(assertF06ResourceSiteHarvestProgressDeclaration(declaration).firstCropVisit, { x: -333, y: 65, z: -355 });
  const stale = structuredClone(declaration); stale.actions[0].position.z = -354;
  assert.throws(() => assertF06ResourceSiteHarvestProgressDeclaration(stale), /first-crop/);
});

test('F0.6 carrier requires physical first-crop progress and preserves exact farmer/job custody over departure and return', () => {
  assert.deepEqual(assertF06ResourceSiteHarvestProgressCarrier({ declaration, manifest: manifest() }), {
    job: 'job:site-harvest-1-wheat-field-1', worker: 'resident:1-3', firstCrop: 1, returnedCropFloor: 6,
    released: true, physicalCropEffect: true, fullDutyCycle: {
      samples: 200, cells: 6, netTravel: 5, totalTravel: 5, stationarySamples: 99,
      visibleStationWorkSamples: 95, maximumUnanimatedStationarySamples: 1
    }
  });
});

test('F0.6 carrier rejects a silent harvest phase, synthetic crop receipt, reset return, and duplicate receipt', () => {
  for (const mutate of [
    value => { value.diagnostics[0].observed.value.conservation.completedCropSlots = 0; },
    value => { value.diagnostics[1].observed.value.samples.splice(1); },
    value => { value.diagnostics[2].observed.value.firstCrop.x++; },
    value => { value.diagnostics[4].observed.value.conservation.completedCropSlots = 0; },
    value => { value.diagnostics.push(structuredClone(value.diagnostics[0])); },
    value => { value.recovery = { mode: 'graceful' }; },
    // Former two-support filler pacing crosses the same short edge repeatedly while awaiting
    // the canonical due turn.  Its nonzero samples must not be accepted as directed travel.
    value => { value.diagnostics[1].observed.value.samples.forEach((sample, index) => {
      sample.x = -343.5 + (index % 40) / 20; sample.z = -346.5 + Math.floor(index / 40);
      sample.workAnimation = false; sample.workFacingStation = false; sample.workBreakOverlay = false;
    }); },
    value => { value.diagnostics[1].observed.value.samples.forEach(sample => {
      sample.workAnimation = false; sample.workFacingStation = false; sample.workBreakOverlay = false;
    }); }
  ]) {
    const value = manifest(); mutate(value);
    assert.throws(() => assertF06ResourceSiteHarvestProgressCarrier({ declaration, manifest: value }), /F0\.6/);
  }
});

test('F0.6 native preflight binds the exact harvest declaration and private process custody', async () => {
  const source = await readFile(new URL('../scenarios/disposable-f06-resource-site-harvest-progress.json', import.meta.url));
  const terminal = Buffer.from(`${JSON.stringify(manifest())}\n`);
  const declarationSha256 = (await import('node:crypto')).createHash('sha256').update(source).digest('hex');
  const validated = preflightF06ResourceSiteHarvestProgressCarrier({ declarationSource: source, declarationSha256, manifestSource: terminal });
  assert.equal(buildF06ResourceSiteHarvestProgressReceipt(validated).finalManifest.sha256,
    (await import('node:crypto')).createHash('sha256').update(terminal).digest('hex'));
  const invocation = isolatedScenarioSupervisorInvocation({ scenarioPath: '/checkout/scenario.json', manifestPath: '/checkout/manifest.json',
    root: '/checkout/evidence', outerAttempt: '00000000-0000-0000-0000-000000000066' });
  assert.equal(invocation.options.env.FRONTIER_V3_NATIVE_PROCESS_ROOT, '/checkout/evidence/process');
});
