import test from 'node:test';
import assert from 'node:assert/strict';
import {readFile} from 'node:fs/promises';
import {validateScenario} from '../src/scenario.mjs';
import {bindCombatActor} from '../src/combat-subject.mjs';

test('death and property pickup bind one ready guard without imposing a reply attack or moving the roster witness',async()=>{
  const scenario=JSON.parse(await readFile(new URL('../scenarios/live-owned-guard-ranged-stock-death-pickup.json',import.meta.url),'utf8'));
  validateScenario(scenario);
  const bound=bindCombatActor(scenario,'resident:1-10');validateScenario(bound);
  assert.equal(bound.setup.find(a=>a.type==='bind_combat_actor').sourceActor,'resident:1-1');
  assert.equal(bound.actions[0].workerId,'resident:1-10');
  assert.equal(bound.actions.find(a=>a.type==='visit').position.diagnostic.id,'resident:1-10');
  const forged=structuredClone(scenario);forged.actions.find(a=>a.type==='attempt_player_drop').mode='unknown-source';
  assert.throws(()=>validateScenario(forged),/attempt_player_drop needs/);
  assert.equal(bound.rangedProgress,undefined);assert.equal(bound.combatProgress,undefined);
  assert.throws(()=>validateScenario({...scenario,setup:[...scenario.setup,scenario.setup.find(a=>a.type==='bind_combat_actor')]}),/one non-controller/);
});
