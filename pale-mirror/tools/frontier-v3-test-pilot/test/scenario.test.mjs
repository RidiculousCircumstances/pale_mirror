import assert from 'node:assert/strict';
import test from 'node:test';
import { readdir, readFile } from 'node:fs/promises';
import { createServer } from 'node:net';
import { correlation, diagnosticForAssertion, diagnosticFromPilotLine, hasDiagnosticResponses, jfrCaptureRequest, logOffsetAfterMarker, newManifest, pilotCrashBoundary, pilotDiagnosticActionStep, pilotFailureFromLine, pilotServerPid, pilotServerQuarantineFailure, pilotServerReady, restartSegments, scenarioDeadlineMs, selectMutterXauthority, traceRecord, validateScenario } from '../src/scenario.mjs';
import { decodeRconFrames, encodeRconFrame, requestRconAdvance, requestRconQuery } from '../src/rcon.mjs';

const scenario = {
  schema: 1,
  id: 'field_player_break',
  server: { host: '127.0.0.1', port: 25565 },
  pilot: { username: 'PMTestPilot' },
  setup: [{ type: 'command', command: '/say setup' }, { type: 'observe', viewer: 'PMAudit' }],
  actions: [{ type: 'walk', position: { x: 1, y: 64, z: 2 } }, { type: 'break', position: { x: 1, y: 64, z: 2 } }],
  assertions: [{ after: 2, view: 'site', id: 'site:1-wheat-field', expect: { status: 'ok' } }],
  frames: [{ after: 2, name: 'after-break' }]
};

test('new combat damage needs a distinct packet baseline and a bounded wait', async () => {
  const value=JSON.parse(await readFile(new URL('../scenarios/live-pekko-guard-response.json',import.meta.url),'utf8'));
  assert.doesNotThrow(()=>validateScenario(value));
  const hit=value.actions.find(action=>action.belowFrom!==undefined);
  for(const invalid of [{belowFrom:''},{belowFrom:42},{minimumFrom:hit.belowFrom},{timeoutMs:120001}]) {
    const changed=structuredClone(value);
    Object.assign(changed.actions.find(action=>action.belowFrom!==undefined),invalid);
    assert.throws(()=>validateScenario(changed),/player_health/);
  }
});

test('natural town carrier admits published overview anchors before launching a client', async () => {
  const declaration = await readFile(new URL('../scenarios/live-natural-world-layout.json', import.meta.url), 'utf8');
  assert.doesNotThrow(() => validateScenario(JSON.parse(declaration)));
  assert.throws(() => validateScenario(JSON.parse(declaration.replaceAll('layout.overviewView', 'layout.unpublishedView'))), /visit needs/);
});

test('scenario separates setup from evidence-bearing actions', () => {
  assert.doesNotThrow(() => validateScenario(scenario));
  assert.throws(() => validateScenario({ ...scenario, actions: [{ type: 'command', command: '/kill @s' }] }), /unsupported actions action/);
  assert.doesNotThrow(() => validateScenario({ ...scenario, actions: [{ type: 'command', command: '/pale_mirror v3 building preview layout' }], assertions: [], frames: [] }));
  assert.throws(() => validateScenario({ ...scenario, actions: [{ type: 'command', command: '/pale_mirror v3 building paste layout' }] }), /unsupported actions action/);
  assert.doesNotThrow(() => validateScenario({ ...scenario, actions: [{ type: 'command', command: '/pale_mirror v3 building layout preview draft structure:1-housing-1' }], assertions: [], frames: [] }));
  assert.throws(() => validateScenario({ ...scenario, actions: [{ type: 'command', command: '/pale_mirror v3 building layout paste draft' }] }), /unsupported actions action/);
  assert.throws(() => validateScenario({ ...scenario, setup: [{ type: 'break', position: { x: 1, y: 2, z: 3 } }] }), /unsupported setup action/);
});

test('declared native player prerequisites cannot carry canonical mutations or item metadata', () => {
  const probe = command => ({...scenario, actions:[{type:'command',nativeInput:true,command}],assertions:[],frames:[]});
  for(const command of ['/gamemode spectator','/give @s minecraft:cobblestone 2240','/item replace entity @s weapon.mainhand with minecraft:cobblestone 64'])
    assert.doesNotThrow(()=>validateScenario(probe(command)));
  for(const command of ['/kill @s','/give @p minecraft:cobblestone 64','/give @s minecraft:iron_sword[minecraft:custom_data={owner:1}] 1','/pale_mirror v3 building paste draft'])
    assert.throws(()=>validateScenario(probe(command)));
  assert.throws(()=>validateScenario({...scenario,actions:[{type:'command',command:'/gamemode spectator'}],assertions:[],frames:[]}));
});

test('terminal assertions cannot await a different view from their exact diagnostic action', () => {
  const value = { ...scenario, actions: [{ type: 'inspect', view: 'resource', id: 'custody:receiver' }],
    assertions: [{ after: 1, view: 'process', id: 'shipment:goods', expect: { status: 'ok' } }], frames: [] };
  assert.throws(() => validateScenario(value), /must match its declared diagnostic action/);
  assert.doesNotThrow(() => validateScenario({ ...value,
    assertions: [{ after: 1, view: 'resource', id: 'custody:receiver', expect: { status: 'ok' } }] }));
});

test('persistent-pilot lifecycle failures are machine-readable control-plane evidence', () => {
  assert.equal(pilotFailureFromLine('[Render thread/ERROR] PMV3_PILOT_FATAL boundary=normal_disconnect reason=java.io.IOException: unavailable'),
    'boundary=normal_disconnect reason=java.io.IOException: unavailable');
  assert.equal(pilotFailureFromLine('PMV3_PILOT_FATAL '), 'unstructured fatal lifecycle error');
  assert.equal(pilotFailureFromLine('ordinary renderer warning'), null);
});

test('disposable RCON uses bounded little-endian authenticated frames and retains partial TCP data', () => {
  const auth = encodeRconFrame(71_001, 3, 'one-time-secret');
  const decoded = decodeRconFrames(Buffer.concat([auth, auth.subarray(0, 5)]));
  assert.deepEqual(decoded.frames, [{ id: 71_001, type: 3, payload: 'one-time-secret' }]);
  assert.equal(decoded.tail.length, 5);
  assert.throws(() => decodeRconFrames(Buffer.from([1, 0, 0, 0, 0])), /invalid RCON frame length/);
});

test('disposable RCON query retains all split command response frames through bounded PMV3 JSON', async () => {
  const server = createServer(socket => {
    let bytes = Buffer.alloc(0);
    socket.on('data', chunk => {
      bytes = Buffer.concat([bytes, chunk]);
      const decoded = decodeRconFrames(bytes); bytes = decoded.tail;
      for (const frame of decoded.frames) {
        if (frame.id === 71_001) socket.write(encodeRconFrame(71_001, 2, ''));
        if (frame.id === 71_002) {
          assert.equal(frame.payload, 'pale_mirror v3 inspect performance');
          socket.write(Buffer.concat([
            encodeRconFrame(71_002, 0, 'PMV3_DIAG {"kind":'),
            encodeRconFrame(71_002, 0, '"performance"}')
          ]));
        }
      }
    });
  });
  await new Promise((resolve, reject) => server.listen(0, '127.0.0.1', error => error ? reject(error) : resolve()));
  try {
    const response = await requestRconQuery({ port: server.address().port, password: 'one-time-secret',
      command: 'pale_mirror v3 inspect performance' });
    assert.equal(response, 'PMV3_DIAG {"kind":"performance"}');
  } finally {
    await new Promise((resolve, reject) => server.close(error => error ? reject(error) : resolve()));
  }
});

test('summary diagnostics need no object identity while object diagnostics do', () => {
  const inspection = { ...scenario, actions: [{ type: 'inspect', view: 'summary', id: '' }], assertions: [], frames: [] };
  assert.doesNotThrow(() => validateScenario(inspection));
  assert.throws(() => validateScenario({ ...inspection, actions: [{ type: 'inspect', view: 'site', id: '' }] }), /inspect needs a read-only v3 view and id/);
  assert.doesNotThrow(() => validateScenario({ ...inspection, actions: [{ type: 'inspect', view: 'performance', id: '' }] }));
  assert.doesNotThrow(() => validateScenario({ ...inspection, actions: [{ type: 'inspect', view: 'resource', id: 'custody:container-1-depot' }] }));
  assert.doesNotThrow(() => validateScenario({ ...inspection, actions: [{ type: 'inspect', view: 'recovery', id: 'recovery:body_resident_1-16' }] }));
  assert.doesNotThrow(() => validateScenario({ ...scenario, assertions: [{ after: 0, view: 'summary', id: '', expect: { status: 'ok' } }] }));
  assert.doesNotThrow(() => validateScenario({ ...scenario, assertions: [{ after: 0, view: 'recovery', id: 'recovery:body_resident_1-16', expect: { status: 'ok' } }] }));
  assert.throws(() => validateScenario({ ...scenario, assertions: [{ after: 0, view: 'site', id: '', expect: { status: 'ok' } }] }), /invalid diagnostic assertion/);
});

test('native pilot may await a bounded fresh read-only diagnostic predicate', () => {
  const diagnosticWait = { ...scenario, actions: [{ type: 'wait_until_diagnostic', view: 'site', id: 'site:1-wheat-field',
    expect: { status: 'ok', growthStage: 7 }, timeoutMs: 180_000 }], assertions: [], frames: [] };
  assert.doesNotThrow(() => validateScenario(diagnosticWait));
  assert.throws(() => validateScenario({ ...diagnosticWait, actions: [{ ...diagnosticWait.actions[0], expect: [] }] }), /wait_until_diagnostic/);
  assert.throws(() => validateScenario({ ...diagnosticWait, actions: [{ ...diagnosticWait.actions[0], timeoutMs: 300_001 }] }), /wait_until_diagnostic/);
  assert.doesNotThrow(() => validateScenario({ ...diagnosticWait, actions: [{ ...diagnosticWait.actions[0],
    expect: { phase: 'HARVESTING', growthEpoch: 1 }, requireIncreaseAt: 'growthStage', timeoutMs: 600_000 }] }));
  assert.throws(() => validateScenario({ ...diagnosticWait, actions: [{ ...diagnosticWait.actions[0],
    expect: { phase: 'HARVESTING', growthEpoch: 1 }, timeoutMs: 600_000 }] }), /wait_until_diagnostic/);
  assert.throws(() => validateScenario({ ...diagnosticWait, actions: [{ ...diagnosticWait.actions[0],
    expect: { phase: 'HARVESTING', growthEpoch: 1 }, requireIncreaseAt: 'growthStage', timeoutMs: 600_001 }] }), /wait_until_diagnostic/);
  assert.doesNotThrow(() => validateScenario({ ...diagnosticWait, actions: [{ ...diagnosticWait.actions[0], requireIncreaseAt: 'cursor.index' }] }));
  assert.throws(() => validateScenario({ ...diagnosticWait, actions: [{ ...diagnosticWait.actions[0], requireIncreaseAt: 'cursor index' }] }), /wait_until_diagnostic/);
  assert.doesNotThrow(() => validateScenario({ ...diagnosticWait, actions: [{ ...diagnosticWait.actions[0], pollIntervalMs: 50 }] }));
  assert.throws(() => validateScenario({ ...diagnosticWait, actions: [{ ...diagnosticWait.actions[0], pollIntervalMs: 49 }] }), /wait_until_diagnostic/);
});

test('graphical harvest oracle binds only the current named site and a bounded canonical window', () => {
  const oracle = { ...scenario, assertions: [], frames: [], actions: [{ type: 'observe_harvest_semantics', siteId: 'site:1-wheat-field', durationTicks: 600, sampleEveryTicks: 5, maxCanonicalStallTicks: 300, timeoutMs: 60_000 }] };
  assert.doesNotThrow(() => validateScenario(oracle));
  assert.doesNotThrow(() => validateScenario({ ...oracle, actions: [{ ...oracle.actions[0], timeoutMs: 600_000 }] }));
  assert.throws(() => validateScenario({ ...oracle, actions: [{ ...oracle.actions[0], maxCanonicalStallTicks: 19 }] }), /observe_harvest_semantics/);
  assert.throws(() => validateScenario({ ...oracle, actions: [{ ...oracle.actions[0], timeoutMs: 600_001 }] }), /observe_harvest_semantics/);
});

test('native pilot recognizes the distinct read-only route construction and maintenance views', () => {
  const routeConstruction = { ...scenario, actions: [{ type: 'wait_until_diagnostic', view: 'route_construction', id: 'settlement:1',
    expect: { status: 'ok', phase: 'BUILDING' }, timeoutMs: 30_000 }], assertions: [], frames: [] };
  assert.doesNotThrow(() => validateScenario(routeConstruction));
  assert.throws(() => validateScenario({ ...routeConstruction, actions: [{ ...routeConstruction.actions[0], id: '' }] }), /wait_until_diagnostic/);
  const routeMaintenance = { ...routeConstruction, actions: [{ ...routeConstruction.actions[0], view: 'route_maintenance' }] };
  assert.doesNotThrow(() => validateScenario(routeMaintenance));
});

test('native pilot recognizes the bounded declared-route diagnostic view', () => {
  const routeTopology = { ...scenario, actions: [{ type: 'wait_until_diagnostic', view: 'route_topology', id: 'settlement:1',
    expect: { status: 'ok', gradedEdges: 4, maximumGrade: 1 }, timeoutMs: 30_000 }], assertions: [], frames: [] };
  assert.doesNotThrow(() => validateScenario(routeTopology));
  assert.throws(() => validateScenario({ ...routeTopology, actions: [{ ...routeTopology.actions[0], id: '' }] }), /wait_until_diagnostic/);
});

test('native pilot has one domain wait for a confirmed exact harvest, not READY', () => {
  const harvest = { ...scenario, actions: [{ type: 'wait_until_harvest_result', siteId: 'site:1-wheat-field',
    intentId: 'intent:site-harvest-1-wheat-field-1', itemId: 'item:site-harvest-1-wheat-field-1-wheat', timeoutMs: 180_000 }], assertions: [], frames: [] };
  assert.doesNotThrow(() => validateScenario(harvest));
  assert.throws(() => validateScenario({ ...harvest, actions: [{ ...harvest.actions[0], itemId: 'wheat' }] }), /wait_until_harvest_result/);
});

test('native pilot moves an exact real player stack into a container before accepting ingress', () => {
  const ingress = { ...scenario, actions: [
    { type: 'open_container', position: { x: 1, y: 64, z: 2 }, timeoutMs: 10_000 },
    { type: 'quick_move_from_inventory', item: 'minecraft:glowstone_dust', count: 1, timeoutMs: 10_000 },
    { type: 'quick_move_from_container', item: 'minecraft:wheat', count: 64, timeoutMs: 10_000 },
    { type: 'wait_until_container_item', containerId: 'container:4-depot', item: 'minecraft:glowstone_dust', count: 1, slot: 0, timeoutMs: 30_000 }
  ], assertions: [], frames: [] };
  assert.doesNotThrow(() => validateScenario(ingress));
  assert.throws(() => validateScenario({ ...ingress, actions: [{ ...ingress.actions[1], count: 65 }] }), /quick_move_from_inventory/);
  assert.throws(() => validateScenario({ ...ingress, actions: [{ ...ingress.actions[3], containerId: 'depot:4' }] }), /wait_until_container_item/);
  assert.throws(() => validateScenario({ ...ingress, actions: [{ ...ingress.actions[2], count: 0 }] }), /quick_move_from_container/);
});

test('native pilot permits only a bounded ordinary proper container-stack split', () => {
  const split = { ...scenario, actions: [{ type: 'split_move_from_container', item: 'minecraft:wheat', sourceCount: 64, movedCount: 32,
    timeoutMs: 10_000 }], assertions: [], frames: [] };
  assert.doesNotThrow(() => validateScenario(split));
  assert.throws(() => validateScenario({ ...split, actions: [{ ...split.actions[0], movedCount: 64 }] }), /split_move_from_container/);
  assert.throws(() => validateScenario({ ...split, actions: [{ ...split.actions[0], movedCount: 0 }] }), /split_move_from_container/);
});

test('native pilot reorders only one exact stack into a bounded chest slot', () => {
  const reorder = { ...scenario, actions: [{ type: 'move_within_container', item: 'minecraft:wheat', count: 64,
    destinationSlot: 6, timeoutMs: 10_000 }], assertions: [], frames: [] };
  assert.doesNotThrow(() => validateScenario(reorder));
  assert.throws(() => validateScenario({ ...reorder, actions: [{ ...reorder.actions[0], destinationSlot: 27 }] }), /move_within_container/);
  assert.throws(() => validateScenario({ ...reorder, actions: [{ ...reorder.actions[0], count: 0 }] }), /move_within_container/);
});

test('an isolated scenario has an explicit deterministic disposable-world seed', () => {
  const isolated = { ...scenario, isolation: { mode: 'disposable_lite', seed: 41 } };
  assert.doesNotThrow(() => validateScenario(isolated));
  assert.doesNotThrow(() => validateScenario({ ...isolated, isolation: { mode: 'disposable_lite', seed: 20_260_918_065 } }));
  for (const seed of [Number.MAX_SAFE_INTEGER + 1, 1.5, NaN])
    assert.throws(() => validateScenario({ ...isolated, isolation: { mode: 'disposable_lite', seed } }), /isolation/);
  assert.throws(() => validateScenario({ ...isolated, isolation: { mode: 'shared', seed: 41 } }), /isolation/);
});

test('fungible native recovery declares the all-holder graceful-stop boundary', () => {
  assert.doesNotThrow(() => validateScenario({ ...scenario, recoveryStop: 'natural_demand' }));
  assert.throws(() => validateScenario({ ...scenario, recoveryStop: 'direct_rcon' }), /recoveryStop/);
});

test('a canonical startup quarantine fails a nonce-owned disposable server immediately', () => {
  assert.equal(pilotServerQuarantineFailure('[Server thread/ERROR]: Frontier v3 development runtime quarantined at startup: IllegalArgumentException: foreign snapshot'),
    'IllegalArgumentException: foreign snapshot');
  assert.equal(pilotServerQuarantineFailure('Frontier v3 runtime started for a normal world'), undefined);
});

test('chunk visits are ordinary-player travel and may be causal evidence actions', () => {
  const visit = { ...scenario, setup: [{ type: 'visit', dimension: 'pale_mirror:frontier_graybox', position: { x: 1, y: 65, z: 2 }, settleMs: 1000 }] };
  assert.doesNotThrow(() => validateScenario(visit));
  assert.throws(() => validateScenario({ ...visit, setup: [{ ...visit.setup[0], dimension: 'frontier_graybox' }] }), /visit needs/);
  assert.doesNotThrow(() => validateScenario({ ...visit, actions: [{ ...visit.setup[0] }], assertions: [], frames: [] }));
  const retainedProcessCursor = { diagnostic: { view: 'process', id: 'job:site-harvest-1-wheat-field-1', field: 'cursor.retainedBody' } };
  assert.doesNotThrow(() => validateScenario({ ...visit, setup: [{ ...visit.setup[0], position: retainedProcessCursor }] }));
  assert.throws(() => validateScenario({ ...visit, setup: [{ ...visit.setup[0], position: { diagnostic: { ...retainedProcessCursor.diagnostic, field: 'cursor.actorBody' } } }] }), /visit needs/);
});

test('a demand-bound visit has no client-local settle completion and names its exact scene', () => {
  const visit = { ...scenario, actions: [{ type: 'visit', dimension: 'pale_mirror:frontier_graybox',
    position: { x: -360, y: 65, z: -352 }, settleMs: 0,
    demandHandshake: { request: 'settlement-assault-visit', assault: 'assault:development-settlement-assault', handoff: { x: -360, y: 64, z: -340 } } }], assertions: [], frames: [] };
  assert.doesNotThrow(() => validateScenario(visit));
  assert.throws(() => validateScenario({ ...visit, actions: [{ ...visit.actions[0], settleMs: 1_000 }] }), /visit needs/);
  assert.throws(() => validateScenario({ ...visit, actions: [{ ...visit.actions[0], demandHandshake: { request: 'Foreign', assault: 'assault:foreign' } }] }), /visit needs/);
});

test('native pilot permits only named isolated development profiles', () => {
  assert.doesNotThrow(() => validateScenario({ ...scenario, server: { ...scenario.server, profile: 'settlement-assault' } }));
  assert.doesNotThrow(() => validateScenario({ ...scenario, server: { ...scenario.server, profile: 'hive-nutrient-transfer' } }));
  assert.doesNotThrow(() => validateScenario({ ...scenario, server: { ...scenario.server, profile: 'hot-scout-patrol-recovery' } }));
  assert.doesNotThrow(() => validateScenario({ ...scenario, server: { ...scenario.server, profile: 'hive-mobilization' } }));
  assert.doesNotThrow(() => validateScenario({ ...scenario, server: { ...scenario.server, profile: 'expedition-provisioning' } }));
  assert.throws(() => validateScenario({ ...scenario, server: { ...scenario.server, profile: 'settlement-provision' } }), /profile/);
  assert.doesNotThrow(() => validateScenario({ ...scenario, server: { ...scenario.server, profile: 'health-quarantine' } }));
  assert.doesNotThrow(() => validateScenario({ ...scenario, server: { ...scenario.server, profile: 'medical-treatment' } }));
  assert.doesNotThrow(() => validateScenario({ ...scenario, server: { ...scenario.server, profile: 'resident-transit' } }));
  assert.doesNotThrow(() => validateScenario({ ...scenario, server: { ...scenario.server, profile: 'production-worker-death' } }));
  assert.doesNotThrow(() => validateScenario({ ...scenario, server: { ...scenario.server, profile: 'stepped-route' } }));
  assert.throws(() => validateScenario({ ...scenario, server: { ...scenario.server, profile: 'arbitrary-fixture' } }), /profile/);
});

test('retired hive-supply profiles and operation actions are rejected', () => {
  for (const profile of ['uncontested-supply', 'autonomous-supply-interception', 'hot-scene-strike',
    'scene-return', 'hot-scout-sighting', 'hot-scout-intercept', 'operation-assembly']) {
    assert.throws(() => validateScenario({ ...scenario, server: { ...scenario.server, profile } }), /profile/);
  }
  for (const type of ['visit_operation', 'look_operation']) {
    assert.throws(() => validateScenario({ ...scenario, actions: [{ type, operation: 'operation:retired' }] }), /action/);
  }
});

test('native pilot permits one ordinary bounded block placement as causal evidence', () => {
  const placement = { ...scenario, actions: [{ type: 'place', item: 'minecraft:stone', position: { x: 1, y: 65, z: 2 }, timeoutMs: 10_000 }], assertions: [], frames: [] };
  assert.doesNotThrow(() => validateScenario(placement));
  for (const field of ['firstCrop', 'lastCrop']) {
    const position = { diagnostic: { view: 'site', id: 'site:1-wheat-field', field } };
    assert.doesNotThrow(() => validateScenario({ ...placement, actions: [{ ...placement.actions[0], position }] }));
  }
  assert.throws(() => validateScenario({ ...placement, actions: [{ ...placement.actions[0],
    position: { diagnostic: { view: 'site', id: 'site:1-wheat-field', field: 'cropSlots' } } }] }), /position/);
  assert.throws(() => validateScenario({ ...placement, actions: [{ ...placement.actions[0], item: 'stone' }] }), /place needs/);
  assert.throws(() => validateScenario({ ...placement, actions: [{ ...placement.actions[0], timeoutMs: 120_001 }] }), /place needs/);
});

test('isolated server view distance is bounded and explicit when a scenario needs a COLD chunk', () => {
  assert.doesNotThrow(() => validateScenario({ ...scenario, server: { ...scenario.server, viewDistance: 4 } }));
  assert.throws(() => validateScenario({ ...scenario, server: { ...scenario.server, viewDistance: 1 } }), /viewDistance/);
  assert.throws(() => validateScenario({ ...scenario, server: { ...scenario.server, viewDistance: 33 } }), /viewDistance/);
});

test('semantic visible checks are bounded evidence actions, not world mutations', () => {
  const visible = { ...scenario, setup: [], actions: [
    { type: 'assert_visible_block', position: { x: 1, y: 64, z: 2 }, timeoutMs: 10_000 },
    { type: 'assert_visible_board', text: 'WHEAT FIELD', position: { x: 4, y: 67, z: 5 }, radius: 3, maxDistance: 64, maxAngleDeg: 50, timeoutMs: 30_000 }
  ], assertions: [], frames: [{ after: 2, name: 'semantic-frame' }] };
  assert.doesNotThrow(() => validateScenario(visible));
  assert.throws(() => validateScenario({ ...visible, actions: [{ ...visible.actions[1], maxDistance: 129 }] }), /assert_visible_board/);
  assert.throws(() => validateScenario({ ...visible, setup: [visible.actions[0]] }), /unsupported setup action/);
});

test('semantic board checks may use only the current site board-plan anchor', () => {
  const board = { diagnostic: { view: 'site', id: 'site:1-wheat-field', field: 'boardPosition' } };
  assert.doesNotThrow(() => validateScenario({ ...scenario, setup: [], actions: [
    { type: 'look', at: board }, { type: 'assert_visible_board', text: 'WHEAT FIELD', position: board, timeoutMs: 10_000 }
  ], assertions: [], frames: [] }));
  assert.throws(() => validateScenario({ ...scenario, setup: [], actions: [
    { type: 'assert_visible_board', text: 'WHEAT FIELD', position: { diagnostic: { view: 'site', id: 'site:1-wheat-field', field: 'unpublished' } }, timeoutMs: 10_000 }
  ], assertions: [], frames: [] }), /assert_visible_board/);
});

test('materialization may follow only named immutable diagnostic anchors', () => {
  const crop = { diagnostic: { view: 'site', id: 'site:1-wheat-field', field: 'firstCrop' } };
  const depot = { diagnostic: { view: 'container', id: 'container:1-depot', field: 'position' } };
  const anchored = { ...scenario, setup: [], actions: [
    { type: 'wait_until_block', position: crop, block: 'minecraft:wheat', timeoutMs: 30_000 },
    { type: 'look', at: crop },
    { type: 'assert_visible_block', position: crop, timeoutMs: 10_000 },
    { type: 'open_container', position: depot, timeoutMs: 10_000 },
    { type: 'look', at: { diagnostic: { view: 'scene', id: 'job:example', field: 'productionCurrent' } } }
  ], assertions: [], frames: [] };
  assert.doesNotThrow(() => validateScenario(anchored));
  assert.doesNotThrow(() => validateScenario({ ...anchored, actions: [{ type: 'place', position: { diagnostic: { view: 'scene', id: 'job:example', field: 'productionFutureBody' } }, item: 'minecraft:gray_concrete', timeoutMs: 10_000 }] }));
  assert.throws(() => validateScenario({ ...anchored, actions: [{ type: 'place', position: { diagnostic: { view: 'scene', id: 'job:example', field: 'productionNextBody' } }, item: 'minecraft:gray_concrete', timeoutMs: 10_000 }] }), /position/);
  assert.throws(() => validateScenario({ ...anchored, actions: [{ ...anchored.actions[0], position: { diagnostic: { view: 'site', id: 'site:1-wheat-field', field: 'cropSlots' } } }] }), /position/);
  // A named crop anchor is an ordinary player target: F0.V intervention must not obtain a
  // server mutation escape hatch merely because the position originated in a read-only view.
  assert.doesNotThrow(() => validateScenario({ ...anchored, actions: [{ type: 'break', position: crop, timeoutMs: 10_000 }] }));
  assert.throws(() => validateScenario({ ...anchored, actions: [{ type: 'break', position: { diagnostic: { view: 'site', id: 'site:1-wheat-field', field: 'cropSlots' } } }] }), /position/);
  assert.throws(() => validateScenario({ ...anchored, actions: [{ type: 'open_container', position: { diagnostic: { view: 'container', id: 'container:1-depot', field: 'slots' } }, timeoutMs: 10_000 }] }), /position/);
});

test('native pilot may right-click one visible v3 board and await only its local card receipt', () => {
  const interaction = { ...scenario, setup: [], actions: [
    { type: 'interact_board', text: 'WHEAT FIELD', title: 'Northwatch', position: { x: 4, y: 67, z: 5 }, radius: 3, maxDistance: 64, maxAngleDeg: 50, timeoutMs: 30_000 }
  ], assertions: [], frames: [{ after: 1, name: 'object-card', presentation: 'player' }] };
  assert.doesNotThrow(() => validateScenario(interaction));
  assert.throws(() => validateScenario({ ...interaction, actions: [{ ...interaction.actions[0], title: '' }] }), /interact_board/);
  assert.throws(() => validateScenario({ ...interaction, actions: [{ ...interaction.actions[0], maxDistance: 129 }] }), /interact_board/);
  const resident = { ...interaction, actions: [{ type: 'look_nearest_entity', entityType: 'minecraft:villager',
    nameContains: { diagnostic: { view: 'actor', id: 'resident:1-15', field: 'name' } }, timeoutMs: 30000 }] };
  assert.doesNotThrow(() => validateScenario(resident));
  assert.throws(() => validateScenario({ ...resident, actions: [{ ...resident.actions[0],
    nameContains: { diagnostic: { view: 'actor', id: 'resident:1-15', field: 'role' } } }] }), /look_nearest_entity/);
});

test('restart runner slices action-relative assertions without a second scenario language', () => {
  const recoverable = { ...scenario, setup: [{ type: 'command', command: '/time set day' }], actions: [
    { type: 'wait', ms: 10 }, { type: 'inspect', view: 'summary', id: '' }, { type: 'wait', ms: 10 }
  ], assertions: [
    { after: 1, view: 'summary', id: '', expect: { status: 'ok' } },
    { after: 2, view: 'summary', id: '', expect: { status: 'ok' } }
  ], frames: [{ after: 1, name: 'before-restart' }, { after: 3, name: 'after-restart' }],
  restart: { mode: 'abrupt', afterAction: 1, resumeSetup: [{ type: 'visit', dimension: 'pale_mirror:frontier_graybox', position: { x: 1, y: 65, z: 2 }, settleMs: 0 }] } };
  assert.doesNotThrow(() => validateScenario(recoverable));
  const segments = restartSegments(recoverable);
  assert.equal(segments.mode, 'abrupt');
  assert.equal(segments.before.actions.length, 1);
  assert.equal(segments.after.actions.length, 2);
  assert.equal(segments.after.setup[0].type, 'visit');
  assert.deepEqual(segments.after.assertions.map((value) => value.after), [1]);
  assert.deepEqual(segments.after.frames.map((value) => value.after), [2]);
  assert.throws(() => validateScenario({ ...recoverable, restart: { mode: 'graceful', afterAction: 3 } }), /restart needs/);
});

test('declared two-boundary recovery keeps each ordinary COLD interval and action range distinct', () => {
  const recoverable = { ...scenario, setup: [], actions: [
    { type: 'wait', ms: 10 }, { type: 'wait', ms: 10 }, { type: 'wait', ms: 10 }, { type: 'wait', ms: 10 }, { type: 'wait', ms: 10 }
  ], assertions: [{ after: 2, view: 'summary', id: '', expect: { status: 'ok' } }, { after: 4, view: 'summary', id: '', expect: { status: 'ok' } }], frames: [],
  restart: { mode: 'graceful', afterAction: 1, zeroPlayerAdvanceTicks: 1, zeroPlayerTimeoutMs: 1_000,
    secondary: { afterAction: 3, zeroPlayerAdvanceTicks: 1, zeroPlayerTimeoutMs: 1_000 } } };
  assert.doesNotThrow(() => validateScenario(recoverable));
  const segments = restartSegments(recoverable);
  assert.equal(segments.before.actions.length, 1);
  assert.equal(segments.middle.actions.length, 2);
  assert.equal(segments.after.actions.length, 2);
  assert.deepEqual(segments.middle.assertions.map(value => value.after), [1]);
  assert.deepEqual(segments.after.assertions.map(value => value.after), [1]);
  assert.throws(() => validateScenario({ ...recoverable, restart: { ...recoverable.restart, mode: 'abrupt' } }), /restart needs/);
});

test('post-restart zero-player observation is finite and does not declare canonical fast-forward', () => {
  const recoverable = { ...scenario, setup: [], actions: [{ type: 'wait', ms: 10 }, { type: 'wait', ms: 10 }],
    assertions: [], frames: [], restart: { mode: 'graceful', afterAction: 1,
      postRestartZeroPlayerSettleMs: 20_000 } };
  assert.doesNotThrow(() => validateScenario(recoverable));
  assert.throws(() => validateScenario({ ...recoverable, restart: { ...recoverable.restart,
    postRestartZeroPlayerSettleMs: 120_001 } }), /restart needs/);
  assert.throws(() => validateScenario({ ...recoverable, restart: { ...recoverable.restart,
    postRestartZeroPlayerSettleMs: -1 } }), /restart needs/);
});

test('an armed crash names one exact durable boundary and cannot broaden an abrupt scenario', () => {
  const recoverable = { ...scenario, actions: [{ type: 'wait', ms: 10 }, { type: 'wait', ms: 10 }], assertions: [], frames: [],
    restart: { mode: 'abrupt', afterAction: 1 }, crash: { phase: 'before_restart', boundary: 'hot_checkpoint_durable_before_drain_release',
      owner: 'site:4-wheat-field', payloadType: 'frontier.resource_site_harvest_hot_traversal_advanced', expectedRevision: 17 } };
  assert.doesNotThrow(() => validateScenario(recoverable));
  assert.throws(() => validateScenario({ ...recoverable, crash: { ...recoverable.crash, owner: '' } }), /crash needs/);
  assert.throws(() => validateScenario({ ...recoverable, restart: { ...recoverable.restart, mode: 'graceful' } }), /crash needs/);
  assert.deepEqual(pilotCrashBoundary('PMV3_CRASH_BOUNDARY runId=00000000-0000-0000-0000-000000000017 boundary=hot_checkpoint_durable_before_drain_release owner=site:4-wheat-field revision=17 payload=frontier.resource_site_harvest_hot_traversal_advanced',
    '00000000-0000-0000-0000-000000000017'), { runId: '00000000-0000-0000-0000-000000000017', boundary: 'hot_checkpoint_durable_before_drain_release',
    owner: 'site:4-wheat-field', revision: 17, payloadType: 'frontier.resource_site_harvest_hot_traversal_advanced' });
  assert.deepEqual(pilotCrashBoundary('PMV3_CRASH_BOUNDARY runId=00000000-0000-0000-0000-000000000017 boundary=release_durable_before_cold_resumption owner=job:site-harvest-4-wheat-field-1 revision=19 payload=frontier.scene_lease_released_v2',
    '00000000-0000-0000-0000-000000000017'), { runId: '00000000-0000-0000-0000-000000000017', boundary: 'release_durable_before_cold_resumption',
    owner: 'job:site-harvest-4-wheat-field-1', revision: 19, payloadType: 'frontier.scene_lease_released_v2' });
});

test('restart split keeps the crash authority only at its outer exact JVM boundary', () => {
  const recoverable = { ...scenario, actions: [{ type: 'wait', ms: 10 }, { type: 'wait', ms: 10 }], assertions: [], frames: [],
    restart: { mode: 'abrupt', afterAction: 1 }, crash: { phase: 'before_restart', boundary: 'hot_checkpoint_durable_before_drain_release',
      owner: 'site:4-wheat-field', payloadType: 'frontier.resource_site_harvest_hot_traversal_advanced', expectedRevision: 17 } };
  assert.doesNotThrow(() => validateScenario(recoverable));
  const segments = restartSegments(recoverable);
  assert.equal(Object.hasOwn(segments.before, 'crash'), false);
  assert.equal(Object.hasOwn(segments.after, 'crash'), false);
  assert.doesNotThrow(() => validateScenario(segments.before));
  assert.doesNotThrow(() => validateScenario(segments.after));
});

test('stepped-route recovery binds each physical-loss assertion to its producing diagnostic action', async () => {
  const steppedRoute = JSON.parse(await readFile(new URL('../scenarios/disposable-stepped-route-restart.json', import.meta.url), 'utf8'));
  const foundation = steppedRoute.assertions.find((value) => value.view === 'physical_delta' && value.id === '-372,65,-343');
  const deck = steppedRoute.assertions.find((value) => value.view === 'physical_delta' && value.id === '-372,66,-343');
  assert.equal(steppedRoute.actions[foundation.after - 1].type, 'wait_until_diagnostic');
  assert.equal(steppedRoute.actions[foundation.after - 1].id, foundation.id);
  assert.equal(steppedRoute.actions[deck.after - 1].type, 'wait_until_diagnostic');
  assert.equal(steppedRoute.actions[deck.after - 1].id, deck.id);
  const segments = restartSegments(steppedRoute);
  assert.equal(segments.before.assertions.length, 2);
  assert.equal(segments.after.assertions.filter((value) => value.view === 'physical_delta').length, 2);
  assert.equal(segments.after.assertions.find((value) => value.view === 'route_topology').after, 1);
});

test('hive assembly recovery requests its terminal mobilisation evidence again after restart', async () => {
  const hiveAssembly = JSON.parse(await readFile(new URL('../scenarios/disposable-hive-mobilization-release-restart.json', import.meta.url), 'utf8'));
  const segments = restartSegments(hiveAssembly);
  const terminal = segments.after.assertions.find((value) => value.view === 'hive_mobilization');
  assert.equal(terminal.after, 1);
  assert.equal(segments.after.actions[terminal.after - 1].type, 'wait_until_diagnostic');
  assert.equal(segments.after.actions[terminal.after - 1].view, terminal.view);
  assert.equal(segments.after.actions[terminal.after - 1].id, terminal.id);
});

test('native pilot may advance only the bounded canonical v3 clock with an explicit wall-time budget', () => {
  const advance = { ...scenario, actions: [{ type: 'fast_forward', ticks: 24_000, timeoutMs: 180_000 }], assertions: [], frames: [] };
  assert.doesNotThrow(() => validateScenario(advance));
  assert.throws(() => validateScenario({ ...advance, actions: [{ type: 'fast_forward', ticks: 24_001 }] }), /fast_forward/);
  assert.throws(() => validateScenario({ ...advance, actions: [{ type: 'fast_forward', ticks: 1.5 }] }), /fast_forward/);
  assert.throws(() => validateScenario({ ...advance, actions: [{ type: 'fast_forward', ticks: 24_000 }] }), /fast_forward/);
  assert.throws(() => validateScenario({ ...advance, actions: [{ type: 'fast_forward', ticks: 24_000, timeoutMs: 180_001 }] }), /fast_forward/);
});

test('runner reserves each declared action window and rejects aggregate overflow instead of truncating a later action', () => {
  const bounded = { ...scenario, setup: [], actions: [
    { type: 'fast_forward', ticks: 24_000, timeoutMs: 180_000 },
    { type: 'visit', dimension: 'pale_mirror:frontier_graybox', position: { x: 1, y: 65, z: 2 }, settleMs: 1_000 },
    { type: 'wait_until_diagnostic', view: 'site', id: 'site:1-wheat-field', expect: { status: 'ok' }, timeoutMs: 90_000 },
    { type: 'inspect', view: 'site', id: 'site:1-wheat-field' }
  ], assertions: [], frames: [] };
  assert.doesNotThrow(() => validateScenario(bounded));
  assert.equal(scenarioDeadlineMs(bounded), 450_000,
    '180s fast-forward + 120s visit + 90s diagnostic + 30s inspection + 30s terminal grace');
  const overflow = { ...bounded, actions: Array.from({ length: 20 }, () => ({ type: 'fast_forward', ticks: 24_000, timeoutMs: 180_000 })) };
  assert.throws(() => validateScenario(overflow), /wall-time budget exceeds/);
});

test('manifest records stable action correlations', () => {
  const manifest = newManifest({ scenario, sha256: 'abc', runId: 'run-1' });
  assert.equal(correlation(manifest.runId, 2), 'scenario:run-1:2');
  assert.equal(manifest.scenarioId, 'field_player_break');
});

test('PMV3 JSONL records retain a run and action correlation without modpack logs', () => {
  const record = traceRecord({ runId: 'run-1', kind: 'action_completed', correlation: correlation('run-1', 2), step: 2 });
  assert.deepEqual({ source: record.source, runId: record.runId, kind: record.kind, correlation: record.correlation, step: record.step },
    { source: 'PMV3', runId: 'run-1', kind: 'action_completed', correlation: 'scenario:run-1:2', step: 2 });
});

test('runner waits for every requested asynchronous diagnostic response', () => {
  const assertions = [
    { view: 'site', id: 'site:1-wheat-field' },
    { view: 'trace', id: 'player:pilot' }
  ];
  const site = { value: { kind: 'site', id: 'site:1-wheat-field' } };
  const trace = { value: { kind: 'trace', id: 'player:pilot' } };
  assert.equal(hasDiagnosticResponses([site], assertions), false);
  assert.equal(hasDiagnosticResponses([site, trace], assertions), true);
});

test('runner does not let an earlier matching diagnostic satisfy a later action-bound assertion', () => {
  const assertion = { after: 6, view: 'process', id: 'job:site-harvest-4-wheat-field-1' };
  const stale = { actionStep: 3, value: { kind: 'process', id: 'job:site-harvest-4-wheat-field-1' } };
  const fresh = { actionStep: 6, value: { kind: 'process', id: 'job:site-harvest-4-wheat-field-1' } };
  assert.equal(hasDiagnosticResponses([stale], [assertion]), false);
  assert.equal(hasDiagnosticResponses([stale, fresh], [assertion]), true);
});

test('an action-bound assertion retains its own diagnostic when a later action reads the same object', () => {
  const assertion = { after: 4, view: 'process', id: 'job:site-harvest-1-wheat-field-1' };
  const cold = { actionStep: 4, value: { kind: 'process', id: 'job:site-harvest-1-wheat-field-1', status: 'COLD' } };
  const hot = { actionStep: 6, value: { kind: 'process', id: 'job:site-harvest-1-wheat-field-1', status: 'HOT' } };
  assert.equal(diagnosticForAssertion([cold, hot], assertion), cold);
});

test('native pilot diagnostics use the quiet structured marker before legacy chat', () => {
  const quiet = diagnosticFromPilotLine('[Render thread] PMV3_PILOT_DIAGNOSTIC {"kind":"settlement","id":"settlement:1"}');
  assert.deepEqual(quiet.value, { kind: 'settlement', id: 'settlement:1' });
  const legacy = diagnosticFromPilotLine('PMV3_DIAG {"kind":"summary","id":""}');
  assert.deepEqual(legacy.value, { kind: 'summary', id: '' });
  assert.equal(diagnosticFromPilotLine('ordinary log line'), null);
});

test('pilot diagnostic action identity survives interleaved Gradle output', () => {
  assert.equal(pilotDiagnosticActionStep({ pilotActionStep: 3 }, 1), 3);
  assert.equal(pilotDiagnosticActionStep({ pilotActionStep: 0 }, 2), 2);
  assert.equal(pilotDiagnosticActionStep({}, 2), 2);
});

test('recovery log boundary follows the unique current server marker, not stale log size', () => {
  const marker = 'PMV3_PILOT_SERVER runId=current';
  const log = `old data\nPMV3_PILOT_SERVER runId=foreign pid=1\n${marker} pid=2\nnew data\n`;
  assert.equal(logOffsetAfterMarker(log, marker), log.indexOf('new data'));
  assert.equal(logOffsetAfterMarker(log, 'absent'), undefined);
});

test('visual frames use a unique clean capture barrier unless player UI is explicit', () => {
  assert.doesNotThrow(() => validateScenario({ ...scenario, frames: [{ after: 1, name: 'clean' }, { after: 2, name: 'player', presentation: 'player' }] }));
  assert.throws(() => validateScenario({ ...scenario, frames: [{ after: 1, name: 'one' }, { after: 1, name: 'two' }] }), /invalid frame declaration/);
  assert.throws(() => validateScenario({ ...scenario, frames: [{ after: 0, name: 'zero' }] }), /invalid frame declaration/);
  assert.throws(() => validateScenario({ ...scenario, frames: [{ after: 1, name: 'bad', presentation: 'cinematic' }] }), /invalid frame declaration/);
  assert.throws(() => validateScenario({ ...scenario, actions: [{ type: 'hud', visible: false }], frames: [] }), /unsupported actions action/);
});

test('visible audit resolves only one unambiguous Wayland Xauthority file', () => {
  assert.equal(selectMutterXauthority(['.mutter-Xwaylandauth.AZ4VT3', 'wayland-0']), '.mutter-Xwaylandauth.AZ4VT3');
  assert.equal(selectMutterXauthority(['.mutter-Xwaylandauth.first', '.mutter-Xwaylandauth.second']), undefined);
  assert.equal(selectMutterXauthority(['.Xauthority']), undefined);
});

test('abrupt recovery resolves only the JVM that echoed its exact disposable nonce', () => {
  const runId = '05e2ad0c-69d1-45af-8d3c-4d7908a4a63d';
  assert.equal(pilotServerPid(`other output\nPMV3_PILOT_SERVER runId=${runId} pid=12345\n`, runId), 12345);
  assert.equal(pilotServerPid('PMV3_PILOT_SERVER runId=foreign pid=98765', runId), undefined);
});

test('isolated runner waits for its exact server marker rather than generic startup output', () => {
  const runId = '9f4809f5-16e2-43f6-a4f5-fc0404a4e0dd';
  assert.equal(pilotServerReady('Done\nFrontier v3 runtime started', runId), false);
  assert.equal(pilotServerReady(`Done\nFrontier v3 runtime started\nPMV3_PILOT_SERVER runId=${runId} pid=12345`, runId), true);
});

test('JFR evidence is opt-in, bounded and confined to the disposable build profile directory', () => {
  assert.equal(jfrCaptureRequest({}, '/tmp/frontier-v3'), undefined);
  assert.deepEqual(jfrCaptureRequest({ FRONTIER_V3_JFR_OUTPUT: 'build/profiles/scale-41.jfr', FRONTIER_V3_JFR_DURATION: '120s' }, '/tmp/frontier-v3'),
    { output: '/tmp/frontier-v3/build/profiles/scale-41.jfr', duration: '120s' });
  assert.throws(() => jfrCaptureRequest({ FRONTIER_V3_JFR_OUTPUT: '../outside.jfr' }, '/tmp/frontier-v3'), /build\/profiles/);
  assert.throws(() => jfrCaptureRequest({ FRONTIER_V3_JFR_OUTPUT: 'build/profiles/scale-41.jfr', FRONTIER_V3_JFR_DURATION: 'forever' }, '/tmp/frontier-v3'), /JFR_DURATION/);
});

test('pilot module loads its pinned CommonJS pathfinder dependency', async () => {
  const pilot = await import('../src/pilot.mjs');
  assert.equal(typeof pilot.connectPilot, 'function');
  assert.equal(typeof pilot.perform, 'function');
});

test('checked-in scenarios parse through the declared runner boundary', async () => {
  const scenarios = await readdir(new URL('../scenarios/', import.meta.url));
  for (const name of scenarios.filter((value) => value.endsWith('.json'))) {
    const source = await readFile(new URL(`../scenarios/${name}`, import.meta.url), 'utf8');
    assert.doesNotThrow(() => validateScenario(JSON.parse(source)), name);
  }
});

test('scale pressure retains its exact HOT union at five 30-second JFR boundaries', async () => {
  const source = await readFile(new URL('../scenarios/disposable-settlement-assault-scale-jfr.json', import.meta.url), 'utf8');
  const pressure = JSON.parse(source);
  assert.doesNotThrow(() => validateScenario(pressure));
  assert.equal(pressure.actions[0].view, 'scene');
  assert.equal(pressure.actions[1].view, 'process');
  assert.deepEqual(pressure.actions[2], { type: 'wait_until_diagnostic', view: 'performance', id: '', expect: {
    status: 'ok', frontier: { hotSceneLeases: 2, sceneActorBindings: 29, managedActorBindings: 42 }
  }, timeoutMs: 30000 });
  assert.deepEqual(pressure.actions.slice(3).map(action => action.type), ['wait', 'wait_until_diagnostic', 'wait', 'wait_until_diagnostic', 'wait', 'wait_until_diagnostic', 'wait', 'wait_until_diagnostic']);
  assert.deepEqual(pressure.actions.filter(action => action.type === 'wait').map(action => action.ms), [30000, 30000, 30000, 30000]);
  assert.deepEqual(pressure.assertions.map(assertion => assertion.after), [3, 5, 7, 9, 11]);
});

test('F0.3 abrupt player recovery re-enters ordinary source demand before custody inspection', async () => {
  const source = await readFile(new URL('../scenarios/disposable-f03-fungible-player-abrupt.json', import.meta.url), 'utf8');
  const abrupt = JSON.parse(source);
  assert.doesNotThrow(() => validateScenario(abrupt));
  const segments = restartSegments(abrupt);
  assert.deepEqual(segments.after.setup, [{ type: 'visit', dimension: 'pale_mirror:frontier_graybox',
    position: { x: -340, y: 65, z: -329 }, settleMs: 1000 }]);
  assert.equal(segments.after.actions[0].type, 'wait_until_diagnostic');
});


test('zero-player advance retains the connection until server admission, not transport handoff', async () => {
  const sockets = new Set();
  const server = createServer(socket => {
    sockets.add(socket); socket.on('close', () => sockets.delete(socket));
    let bytes = Buffer.alloc(0);
    socket.on('data', chunk => {
      bytes = Buffer.concat([bytes, chunk]);
      const decoded = decodeRconFrames(bytes); bytes = decoded.tail;
      for (const frame of decoded.frames) {
        if (frame.id === 71_001) socket.write(encodeRconFrame(71_001, 2, ''));
        if (frame.id === 71_002) {
          assert.equal(frame.payload, 'pale_mirror v3 advance 24000');
          setImmediate(() => socket.write(encodeRconFrame(71_002, 0,
            'Queued Frontier v3 fast-forward request=7 RELATIVE status=QUEUED requestedTicks=24000 target=24001')));
        }
      }
    });
  });
  await new Promise(resolve => server.listen(0, '127.0.0.1', resolve));
  try {
    const reply = await requestRconAdvance({ port: server.address().port, password: 'test-only',
      command: 'pale_mirror v3 advance 24000' });
    assert.match(reply, /request=7 RELATIVE status=QUEUED/);
    await assert.rejects(requestRconAdvance({ port: server.address().port, password: 'test-only', command: 'stop' }), /invalid disposable advance/);
  } finally {
    for (const socket of sockets) socket.destroy();
    await new Promise(resolve => server.close(resolve));
  }
});


test('persistent client deadline includes the declared disconnected COLD and restart interval', () => {
  const value = { ...scenario, restart: { mode: 'graceful', afterAction: 1,
    zeroPlayerAdvanceTicks: 6000, zeroPlayerTimeoutMs: 900000, zeroPlayerSettleMs: 35000 } };
  assert.doesNotThrow(() => validateScenario(value));
  assert.ok(scenarioDeadlineMs(value) >= scenarioDeadlineMs(scenario) + 935_000,
    'the complete declared COLD wait and demand-release interval must fit');
});


test('player-only camera rendezvous stays bounded before and between semantic observations', () => {
  const camera={...scenario,assertions:[],frames:[]};
  const action={type:'visit_nearest_entity',entityType:'minecraft:villager',nameContains:'Guard',maxDistance:64,timeoutMs:30000};
  assert.doesNotThrow(()=>validateScenario({...camera,setup:[action]}));
  assert.doesNotThrow(()=>validateScenario({...camera,actions:[action]}));
  assert.throws(()=>validateScenario({...camera,setup:[{...action,maxDistance:129}]}));
  assert.doesNotThrow(()=>validateScenario({...camera,actions:[{...action,standOff:8}]}));
  assert.throws(()=>validateScenario({...camera,actions:[{...action,standOff:16.1}]}));
  assert.throws(()=>validateScenario({...camera,actions:[{...action,workerId:'container:foreign'}]}));
});

test('station work facing carrier requires actual work and a resolvable declared target', async () => {
  const value=JSON.parse(await readFile(new URL('../scenarios/disposable-station-work-facing.json', import.meta.url),'utf8'));
  assert.doesNotThrow(()=>validateScenario(value));
  const missingWork=structuredClone(value);delete missingWork.actions[9].requiredWorkGestures;
  assert.throws(()=>validateScenario(missingWork));
  const foreign=structuredClone(value);foreign.actions[9].workFacingTarget.diagnostic.field='foreignTarget';
  assert.throws(()=>validateScenario(foreign));
});

test('routine camera travel reads its retained typed goal without granting resident mutation', () => {
  const visit = { type: 'visit', dimension: 'pale_mirror:frontier_graybox', position: {
    diagnostic: { view: 'resident_life', id: 'resident:1-12', field: 'routineGoal' }
  }, settleMs: 0 };
  const value = { ...scenario, actions: [visit], assertions: [], frames: [] };
  assert.doesNotThrow(() => validateScenario(value));
  for (const reference of [{ view: 'resident_life', id: 'site:1', field: 'routineGoal' },
    { view: 'resident_life', id: 'resident:1-12', field: 'undeclaredGoal' }]) {
    assert.throws(() => validateScenario({ ...value, actions: [{ ...visit, position: { diagnostic: reference } }] }), /visit needs/);
  }
});

test('bench intervention addresses only its exact declared read-only seat contact', () => {
  const reference = { view: 'resident_life', id: 'resident:1-12', field: 'routineSeat' };
  const value = { ...scenario, actions: [{ type: 'break', position: { diagnostic: reference }, timeoutMs: 10000 }], assertions: [], frames: [] };
  assert.doesNotThrow(() => validateScenario(value));
  assert.throws(() => validateScenario({ ...value, actions: [{ type: 'break', position: {
    diagnostic: { ...reference, id: 'job:foreign' }
  } }] }), /block position/);
});

test('ordinary actor-adjacent placement admits only bounded declared anchor translations', () => {
  const position = { diagnostic: { view: 'actor', id: 'resident:1-22', field: 'position' }, offset: { x: 1, y: 0, z: 0 } };
  const value = { ...scenario, actions: [{ type: 'place', position, item: 'minecraft:oak_door', timeoutMs: 3000 }], assertions: [], frames: [] };
  assert.doesNotThrow(() => validateScenario(value));
  for (const delta of [{ x: 33, y: 0, z: 0 }, { x: 1, y: 9, z: 0 }, { x: 0.5, y: 0, z: 0 }, { x: 0, y: 0, z: 0 }]) {
    assert.throws(() => validateScenario({ ...value, actions: [{ ...value.actions[0], position: { ...position, offset: delta } }] }), /position/);
  }
  assert.throws(() => validateScenario({ ...value, actions: [{ ...value.actions[0], position: { ...position,
    diagnostic: { ...position.diagnostic, id: 'job:foreign' } } }] }), /position/);
  assert.throws(() => validateScenario({ ...value, actions: [{ ...value.actions[0],
    position: { x: 1, y: 64, z: 1, offset: { x: 1, y: 0, z: 0 } } }] }), /position/);
});
