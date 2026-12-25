import test from 'node:test';
import assert from 'node:assert/strict';
import { canRefreshExpiredCombatInput, NativeCombatController } from '../src/native-combat-controller.mjs';

const identity = { playerUuid: 'player', targetUuid: 'guard', dimension: 'pale_mirror:frontier_graybox' };
const observation = tick => ({ tick, dimension: identity.dimension, game_mode: 'survival', cooldown: 1, line_of_sight: true,
  player: { uuid: 'player', alive: true, x: 0, y: 64, z: 0, health: 20, held_item: 'minecraft:air' },
  target: { uuid: 'guard', alive: true, type: 'minecraft:villager', x: 2, y: 64, z: 0, height: 1.95, health: 20 } });

test('ready policy attacks exact received target; native walls and cooldown can veto it', async () => {
  for (const blocked of ['line_of_sight', 'cooldown']) {
    const controller = new NativeCombatController(identity);
    const sample = observation(1); sample[blocked] = blocked === 'cooldown' ? 0 : false;
    assert.equal((await controller.decide(sample)).attack, false);
    controller.stop();
  }
  const controller = new NativeCombatController(identity);
  assert.equal((await controller.decide(observation(1))).attack, true);
  controller.stop();
});

test('a target replacement, dimension change, stale tick or invalid pose retires the decision', async () => {
  const controller = new NativeCombatController(identity);
  await controller.decide(observation(1));
  await assert.rejects(controller.decide(observation(1)), /Stale/);
  const wrong = observation(2); wrong.target.uuid = 'another-guard';
  await assert.rejects(controller.decide(wrong), /changed/);
  const changedWorld = observation(2); changedWorld.dimension = 'minecraft:overworld';
  await assert.rejects(controller.decide(changedWorld), /changed/);
  const invalid = observation(2); invalid.target.x = NaN;
  await assert.rejects(controller.decide(invalid), /Invalid/);
  controller.stop();
});

test('upstream follow goal requests ordinary forward input after native knockback', async () => {
  const controller = new NativeCombatController(identity);
  const sample = observation(1); sample.target.x = 5;
  const input = await controller.decide(sample);
  assert.equal(input.forward, true); assert.equal(input.look, true); assert.equal(input.attack, false);
  controller.stop();
});

test('only an explicitly expired observation on the same live session permits a fresh decision', () => {
  const expiry = new Error('Expired combat observation');
  const active = { active: true, session: 'test-session', tick: 35 };
  assert.equal(canRefreshExpiredCombatInput(expiry, active.session, 32, active, 1), true);
  assert.equal(canRefreshExpiredCombatInput(expiry, active.session, 33, active, 1), false);
  assert.equal(canRefreshExpiredCombatInput(expiry, active.session, 32, active, 2), false);
  assert.equal(canRefreshExpiredCombatInput(expiry, 'old-session', 32, active, 0), false);
  assert.equal(canRefreshExpiredCombatInput(expiry, active.session, 32, { ...active, active: false }, 0), false);
  for (const reason of ['Invalid combat sequence or future tick', 'Bridge timed out: combat.input']) {
    assert.equal(canRefreshExpiredCombatInput(new Error(reason), active.session, 32, active, 0), false);
  }
});
