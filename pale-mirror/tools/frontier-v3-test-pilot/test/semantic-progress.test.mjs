import assert from 'node:assert/strict';
import test from 'node:test';
import { SemanticProgressMonitor } from '../src/semantic-progress.mjs';
const value = (instant, overrides = {}) => ({ id: 'shipment:one', instant, progressObligation: {
  schema: 1, rule: 'frontier.shipment.progress.v1', subject: 'shipment:one', worker: 'resident:one',
  generation: 1, revision: 1, fingerprint: 'load', budgetTicks: 100, disposition: 'ELIGIBLE', next: 'LOAD', ...overrides } });
test('owner-declared progress uses canonical time and rejects silent eligible non-progress', () => {
  const monitor = new SemanticProgressMonitor(); monitor.observe(value(10)); monitor.observe(value(110));
  assert.throws(() => monitor.observe(value(111)), /deadline violated/);
  assert.equal(monitor.receipts()[0].verdict, 'PENDING');
});
test('recovery/holds never become terminal proof and exact worker survives a newer execution generation', () => {
  const monitor = new SemanticProgressMonitor(); monitor.observe(value(10));
  monitor.observe(value(200, { disposition: 'HIGHER_PRIORITY_ACTIVITY' }));
  monitor.observe(value(210, { disposition: 'RECOVERY_UNKNOWN' }));
  assert.equal(monitor.receipts()[0].verdict, 'INCONCLUSIVE');
  monitor.observe(value(220, { generation: 2, revision: 2, fingerprint: 'unload', next: 'UNLOAD' }));
  assert.throws(() => monitor.observe(value(221, { worker: 'resident:other' })), /regressed/);
  monitor.observe(value(230, { generation: 2, revision: 3, fingerprint: 'closed', next: 'CLOSED', disposition: 'TERMINAL' }));
  assert.equal(monitor.receipts()[0].verdict, 'SATISFIED');
});
test('independent owner obligations on one resident cannot hide each others stall or recovery', () => {
  const monitor = new SemanticProgressMonitor();
  const sample = (instant, meal = {}) => ({ ...value(instant, { disposition: 'TERMINAL', next: 'CLOSED' }),
    progressObligations: [{ ...value(instant).progressObligation, rule: 'frontier.resident-meal.progress.v1', ...meal }] });
  monitor.observe(sample(10)); monitor.observe(sample(110));
  assert.throws(() => monitor.observe(sample(111)), /deadline violated/);
  assert.equal(monitor.receipts().length, 2);
  const recovery = new SemanticProgressMonitor(); recovery.observe(sample(10));
  recovery.observe(sample(20, { disposition: 'RECOVERY_UNKNOWN' }));
  assert.equal(recovery.receipts().find(o => o.rule.includes('meal')).verdict, 'INCONCLUSIVE');
  assert.throws(() => recovery.observe({ ...sample(21), progressObligations: Array(17).fill({}) }), /bounded/);
  const duplicate = sample(21); duplicate.progressObligations[0].rule = duplicate.progressObligation.rule;
  assert.throws(() => recovery.observe(duplicate), /duplicate/);
});
test('manifest coordination remains pending under the shipment owners declared hold', () => {
  const monitor = new SemanticProgressMonitor();
  monitor.observe(value(10, { disposition: 'MANIFEST_COORDINATION' }));
  monitor.observe(value(500, { disposition: 'MANIFEST_COORDINATION' }));
  assert.equal(monitor.receipts()[0].verdict, 'PENDING');
  monitor.observe(value(501, { disposition: 'ELIGIBLE' }));
  assert.throws(() => monitor.observe(value(602)), /deadline violated/);
  assert.throws(() => new SemanticProgressMonitor().observe(value(1, { disposition: 'UNKNOWN_HOLD' })), /invalid/);
});
