import test from 'node:test';
import assert from 'node:assert/strict';
import { validateTarget, bindCombatActor } from '../src/run-live-simulation-setup.mjs';
import { bindActorIdentity } from '../src/combat-subject.mjs';
import { validateScenario } from '../src/scenario.mjs';

test('an unbound runtime/prepared build cannot select a live server', () => {
  assert.throws(() => validateTarget({ schema: 1, runtime: '/test' }), /absolute/);
  assert.throws(() => validateTarget({ schema: 2, runtime: '/test', nativeProject: '/source',
    preparedBuild: '/identity', packRepository: '/pack', images: '/images' }), /schema/);
});

test('a combat setup must declare current duty/clinical expectations and finite duration', () => {
  const base = { schema: 1, id: 'fixture', server: { host: '127.0.0.1', port: 25565 }, pilot: { username: 'Pilot' },
    setup: [], actions: [], assertions: [], frames: [] };
  for (const nativeCombat of [
    { actorId: 'resident:2-4', durationMs: 4000, minimumHealthRaw: 18000000 },
    { actorId: 'resident:2-4', durationMs: Infinity, minimumHealthRaw: 18000000, expect: { activityKind: 'GUARD', clinical: { role: 'NONE' } } },
    { actorId: 'anything', durationMs: 4000, minimumHealthRaw: 18000000, expect: { activityKind: 'GUARD', clinical: { role: 'NONE' } } }
  ]) assert.throws(() => validateScenario({ ...base, nativeCombat }), /nativeCombat/);
});

test('fixture rebinding changes the exact actor and preserves a different witness and embedded text', () => {
  const template = { nativeCombat: { actorId: 'resident:2-4' }, setup: [{ id: 'resident:2-4' }],
    actions: [{ workerId: 'resident:2-4', witness: 'resident:2-16', note: 'old resident:2-4 text' }] };
  const rebound = bindCombatActor(template, 'resident:2-22');
  assert.equal(rebound.setup[0].id, 'resident:2-22');
  assert.equal(rebound.actions[0].workerId, 'resident:2-22');
  assert.equal(rebound.actions[0].witness, 'resident:2-16');
  assert.equal(rebound.actions[0].note, 'old resident:2-4 text');
  assert.equal(template.setup[0].id, 'resident:2-4');
  assert.throws(() => bindCombatActor(template, 'other:2-22'), /exact resident/);
});

test('open-fixture reply binding does not enable a combat controller or replace peer identities', () => {
  const template={combatProgress:{actorId:'resident:2-4',minimumReplies:2,maximumStopMs:3000},setup:[{id:'resident:2-4'}],actions:[{workerId:'resident:2-4',peer:'resident:2-22'}]};
  const rebound=bindCombatActor(template,'resident:2-8');
  assert.equal(rebound.nativeCombat,undefined);assert.equal(rebound.combatProgress.actorId,'resident:2-8');
  assert.equal(rebound.actions[0].workerId,'resident:2-8');assert.equal(rebound.actions[0].peer,'resident:2-22');
});

test('ranged progress binds one exact actor and rejects mixed or vacuous progress contracts', () => {
  const rangedProgress={actorId:'resident:2-4',minimumEmissions:1,minimumOwnedTravelBlocks:1};
  const template={schema:1,id:'ranged',server:{host:'127.0.0.1',port:25565},pilot:{username:'Pilot'},
    setup:[],actions:[],assertions:[],frames:[],rangedProgress};
  const rebound=bindCombatActor(template,'resident:2-8');
  assert.equal(rebound.rangedProgress.actorId,'resident:2-8');assert.equal(rebound.nativeCombat,undefined);
  assert.doesNotThrow(()=>validateScenario(rebound));
  assert.throws(()=>validateScenario({...template,combatProgress:{actorId:'resident:2-4',minimumReplies:1,maximumStopMs:3000}}),/rangedProgress/);
  assert.throws(()=>validateScenario({...template,rangedProgress:{...rangedProgress,minimumOwnedTravelBlocks:0}}),/rangedProgress/);
});

test('semantic binding rejects an unconnected declaration and evidence-time rebinding', () => {
  const base={schema:1,id:'binding',server:{host:'127.0.0.1',port:25589},pilot:{username:'Pilot'},
    setup:[],actions:[],assertions:[],frames:[],rangedProgress:{actorId:'resident:1-22',minimumEmissions:1,minimumOwnedTravelBlocks:1}};
  const binding={type:'bind_combat_actor',sourceActor:'resident:1-1',templateActor:'resident:1-22',
    expect:{guardMethod:'CROSSBOW',guardPhase:'ON_DUTY'},timeoutMs:120000};
  assert.doesNotThrow(()=>validateScenario({...base,setup:[binding]}));
  assert.throws(()=>validateScenario({...base,setup:[{...binding,templateActor:'resident:1-9'}]}),/bind_combat_actor/);
  assert.throws(()=>validateScenario({...base,setup:[binding,binding]}),/one non-controller/);
  assert.throws(()=>validateScenario({...base,actions:[binding]}),/unsupported|not allowed/);
});

test('recovery binds its retained subject without inventing a controller or an emission obligation', () => {
  const source={setup:[{checks:[{view:'actor',id:'resident:1-22',expect:{guardOwnedArrows:31}}]}],actions:[]};
  const result=bindActorIdentity(source,'resident:1-22','resident:1-10');
  assert.equal(result.setup[0].checks[0].id,'resident:1-10');
  assert.deepEqual(Object.keys(result),['setup','actions']);
  assert.throws(()=>bindActorIdentity(source,'job:foreign','resident:1-10'),/exact resident/);
});
