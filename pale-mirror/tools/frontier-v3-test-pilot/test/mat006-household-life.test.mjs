import assert from 'node:assert/strict';
import { readFile } from 'node:fs/promises';
import test from 'node:test';
import { restartSegments, validateScenario } from '../src/scenario.mjs';

const declaration = JSON.parse(await readFile(new URL('../scenarios/disposable-settlement-household-life.json', import.meta.url)));

test('MAT-006 ordinary household declaration carries independent food, birth, restart and player-frame boundaries', () => {
  validateScenario(declaration);
  assert.equal(declaration.server.profile, 'settlement-household-life');
  assert.deepEqual(restartSegments(declaration).before.actions.map(action => action.type), ['wait_until_diagnostic']);
  assert.equal(declaration.frames.length, 3);
  assert.equal(declaration.actions.filter(action => action.view === 'birth').length, 3);
  const serving = declaration.actions.find(action => action.view === 'provision' && action.type === 'wait_until_diagnostic');
  assert.deepEqual(serving.expect.scene, { status: 'HOT', bodies: 'CURRENT' });
});
