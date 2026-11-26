import { createHash } from 'node:crypto';
import { mkdir, readFile, writeFile } from 'node:fs/promises';
import { readFileSync } from 'node:fs';
import { dirname, relative, resolve } from 'node:path';
import { CRASH_BOUNDARIES } from './crash-controller.mjs';

const SCHEMA = 1;
const MAX_FAST_FORWARD_TIMEOUT_MS = 180_000;
// One hour is an explicit fail-closed ceiling for a declared full recovery scenario. It covers
// the longest checked-in route-repair proof (3.1m) without truncating any of its action bounds.
const MAX_SCENARIO_WALL_BUDGET_MS = 3_600_000;
const SCENARIO_STARTUP_FLOOR_MS = 120_000;
const SCENARIO_TERMINAL_GRACE_MS = 30_000;
const SCENARIO_FRAME_CAPTURE_BUDGET_MS = 30_000;
// These are client-side protocol bounds, not coordination sleeps. They mirror the
// pilot's existing bounds so an outer watchdog cannot consume a later declared
// action window while an earlier action is still legitimately pending.
const VISIT_TIMEOUT_MS = 120_000;
const INSPECT_TIMEOUT_MS = 30_000;
const PILOT_CATALOG = resolve(dirname(new URL(import.meta.url).pathname), '../../../pale-mirror-frontier/src/testFixtures/resources/io/farfrontier/palemirror/frontier/v3/model/frontier-v3-pilot-profiles.properties');
const { profiles: PILOT_PROFILES, defaultProfile: PILOT_DEFAULT_PROFILE } = loadPilotProfiles(PILOT_CATALOG);
const EVIDENCE_ACTIONS = new Set(['assert_fixture', 'destroy_equipment_carrier', 'attempt_player_drop', 'exercise_ranged_cover', 'walk', 'look', 'look_nearest_entity', 'break', 'place', 'use_item_on', 'open_container', 'click_menu_button', 'close_container', 'quick_move_from_inventory', 'quick_move_from_container', 'split_move_from_container', 'move_within_container', 'wait_until_container_item', 'wait', 'wait_until_block', 'wait_until_player_health', 'wait_until_diagnostic', 'wait_until_harvest_result', 'observe_harvest_semantics', 'assert_complete_resource_site', 'fast_forward', 'fast_forward_to_instant', 'release_fast_forward_hold', 'inspect', 'inspect_client_chunks', 'assert_visible_block', 'assert_visible_board', 'assert_visible_entity', 'observe_entity_motion', 'observe_settlement_population', 'interact_board', 'interact_nearest_entity', 'attack_nearest_entity', 'visit', 'visit_nearest_entity']);
const SETUP_ACTIONS = new Set(['bind_combat_actor', 'command', 'observe', 'assert_fixture', 'visit', 'visit_nearest_entity']);

/** Resolves only the unambiguous Xwayland session cookie name; it never reads the secret. */
export function selectMutterXauthority(entries) {
  const candidates = entries.filter((entry) => /^\.mutter-Xwaylandauth\.[A-Za-z0-9]+$/.test(entry));
  return candidates.length === 1 ? candidates[0] : undefined;
}

export function defaultPilotProfile() { return PILOT_DEFAULT_PROFILE; }

/**
 * Resolves an explicitly requested disposable-server JFR capture.  The runner accepts only a
 * bounded duration and a build-local evidence path, so an audit invocation cannot overwrite a
 * source artifact or escape the disposable test workspace.
 */
export function jfrCaptureRequest(environment, project) {
  const requested = environment.FRONTIER_V3_JFR_OUTPUT;
  if (requested === undefined || requested === '') return undefined;
  const duration = environment.FRONTIER_V3_JFR_DURATION ?? '120s';
  if (!/^[1-9][0-9]*[smh]$/.test(duration)) throw new Error('FRONTIER_V3_JFR_DURATION must look like 120s, 5m or 1h');
  const root = resolve(project, 'build/profiles');
  const output = resolve(project, requested);
  const pathFromProfiles = relative(root, output);
  if (pathFromProfiles === '' || pathFromProfiles.startsWith('..') || pathFromProfiles.includes('/..') || !output.endsWith('.jfr')) {
    throw new Error('FRONTIER_V3_JFR_OUTPUT must be a .jfr file under build/profiles');
  }
  return Object.freeze({ duration, output });
}

/** Resolves the JVM identity announced by the exact nonce passed to a disposable server. */
export function pilotServerPid(output, runId) {
  const match = new RegExp(`PMV3_PILOT_SERVER runId=${escapeRegExp(runId)} pid=([1-9][0-9]*)`).exec(output);
  return match === null ? undefined : Number(match[1]);
}

/** Parses only the exact durable crash rendezvous emitted by one disposable server nonce. */
export function pilotCrashBoundary(output, runId) {
  const expression = new RegExp(`PMV3_CRASH_BOUNDARY runId=${escapeRegExp(runId)} boundary=([^\\s]+) owner=([^\\s]+) revision=([0-9]+) payload=([^\\s]+)`);
  const match = expression.exec(output);
  return match === null ? undefined : Object.freeze({ runId, boundary: match[1], owner: match[2], revision: Number(match[3]), payloadType: match[4] });
}

/**
 * A disposable server is usable only after its own exact JVM marker is visible.
 * `Done` plus the generic v3 startup line can arrive one stdout chunk earlier.
 */
export function pilotServerReady(output, runId) {
  return output.includes('Done') && output.includes('Frontier v3') && Number.isInteger(pilotServerPid(output, runId));
}

/**
 * Startup quarantine is a terminal canonical condition, not an absence of output to wait out.
 * Keep the diagnostic narrow so normal warnings and a stale unrelated log line cannot abort the
 * nonce-owned server lifecycle.
 */
export function pilotServerQuarantineFailure(output) {
  const match = /Frontier v3 development runtime quarantined(?: at startup)?: ([^\r\n]+)/.exec(output);
  return match === null ? undefined : match[1];
}

export async function loadScenario(path) {
  const source = await readFile(path, 'utf8');
  const scenario = JSON.parse(source);
  validateScenario(scenario);
  return { scenario, sha256: createHash('sha256').update(source).digest('hex') };
}

/** Historical declarations remain readable by offline evidence tools. */
export function requireCurrentScenario(scenario) {
  const retiredActions = new Set(['fast_forward', 'fast_forward_to_instant', 'release_fast_forward_hold']);
  if (scenario.zeroPlayerPrelude !== undefined || scenario.restart?.zeroPlayerAdvanceTicks !== undefined
      || scenario.restart?.secondary !== undefined
      || [...(scenario.setup ?? []), ...(scenario.actions ?? []), ...(scenario.restart?.resumeSetup ?? [])]
        .some(action => retiredActions.has(action.type))) {
    throw new Error(`Scenario ${scenario.id} requires the retired Frontier advance commands`);
  }
}

export function validateScenario(scenario) {
  if (!scenario || scenario.schema !== SCHEMA || typeof scenario.id !== 'string' || !scenario.id) {
    throw new Error(`scenario must contain schema=${SCHEMA} and nonempty id`);
  }
  if (scenario.combatProgress !== undefined) {
    const progress = scenario.combatProgress;
    if (!progress || !/^resident:[a-z0-9_-]+$/.test(progress.actorId ?? '')
        || !Number.isInteger(progress.minimumReplies) || progress.minimumReplies < 1 || progress.minimumReplies > 32
        || !Number.isInteger(progress.maximumStopMs) || progress.maximumStopMs < 100 || progress.maximumStopMs > 30000)
      throw new Error('combatProgress needs one exact actor and bounded reply/stop obligations');
  }
  if (scenario.rangedProgress !== undefined) {
    const progress = scenario.rangedProgress;
    if (!progress || scenario.combatProgress !== undefined || !/^resident:[a-z0-9_-]+$/.test(progress.actorId ?? '')
        || !Number.isInteger(progress.minimumEmissions) || progress.minimumEmissions < 1 || progress.minimumEmissions > 32
        || !Number.isFinite(progress.minimumOwnedTravelBlocks) || progress.minimumOwnedTravelBlocks < 0.25 || progress.minimumOwnedTravelBlocks > 128)
      throw new Error('rangedProgress needs one exact actor, bounded emission and owned movement obligations');
  }
  if (scenario.nativeCombat !== undefined) {
    const combat = scenario.nativeCombat;
    if (!combat || !/^resident:[a-z0-9_-]+$/.test(combat.actorId ?? '')
        || !Number.isInteger(combat.durationMs) || combat.durationMs < 1000 || combat.durationMs > 30000
        || !Number.isInteger(combat.minimumHealthRaw) || combat.minimumHealthRaw < 1
        || !combat.expect || typeof combat.expect !== 'object' || Array.isArray(combat.expect)
        || typeof combat.expect.activityKind !== 'string' || !combat.expect.clinical)
      throw new Error('nativeCombat needs one declared actor, activity/clinical fixture, health floor and bounded duration');
  }
  if (!scenario.server || typeof scenario.server.host !== 'string' || !Number.isInteger(scenario.server.port)) {
    throw new Error('scenario server must contain host and integer port');
  }
  if (scenario.server.profile !== undefined && !PILOT_PROFILES.includes(scenario.server.profile)) {
    throw new Error(`scenario server profile must be one of the test-only catalog entries: ${PILOT_PROFILES.join(', ')}`);
  }
  if (!scenario.pilot || typeof scenario.pilot.username !== 'string' || !scenario.pilot.username) {
    throw new Error('scenario pilot must contain username');
  }
  // This opt-in is deliberately a native player-path assertion, not a synthetic
  // throughput budget. The isolated runner binds it to the exact normal-client
  // connection interval in the nonce-owned server log.
  if (scenario.assertNoServerTickStallDuringIngress !== undefined
      && scenario.assertNoServerTickStallDuringIngress !== true) {
    throw new Error('assertNoServerTickStallDuringIngress must be true when declared');
  }
  if (scenario.isolation !== undefined && (!scenario.isolation || scenario.isolation.mode !== 'disposable_lite'
      || !Number.isSafeInteger(scenario.isolation.seed))) {
    throw new Error('isolation must declare disposable_lite with an exactly represented integer seed');
  }
  if (scenario.server?.viewDistance !== undefined && (!Number.isInteger(scenario.server.viewDistance)
      || scenario.server.viewDistance < 2 || scenario.server.viewDistance > 32)) {
    throw new Error('server.viewDistance must be an integer 2..32');
  }
  if (scenario.zeroPlayerPrelude !== undefined && (!scenario.zeroPlayerPrelude
      || !Number.isInteger(scenario.zeroPlayerPrelude.timeoutMs)
      // COLD duty cycles can span several work shifts. Keep an explicit finite carrier
      // deadline without imposing the shorter interactive-action window on simulation.
      || scenario.zeroPlayerPrelude.timeoutMs < 1_000 || scenario.zeroPlayerPrelude.timeoutMs > MAX_SCENARIO_WALL_BUDGET_MS
      || (scenario.zeroPlayerPrelude.kind !== undefined && scenario.zeroPlayerPrelude.kind !== 'cold_duty_cycle')
      || (scenario.zeroPlayerPrelude.targetInstant === undefined && (!Number.isInteger(scenario.zeroPlayerPrelude.advanceTicks)
          || scenario.zeroPlayerPrelude.advanceTicks < (scenario.zeroPlayerPrelude.kind === 'cold_duty_cycle' ? 1 : 24_000)
          || scenario.zeroPlayerPrelude.advanceTicks > 24_000))
      || (scenario.zeroPlayerPrelude.targetInstant !== undefined && (!Number.isSafeInteger(scenario.zeroPlayerPrelude.targetInstant)
          || scenario.zeroPlayerPrelude.targetInstant < 1 || scenario.zeroPlayerPrelude.advanceTicks !== undefined
          || scenario.zeroPlayerPrelude.holdAtTarget !== true))
      || (scenario.zeroPlayerPrelude.expectTerminalStatus !== undefined
          && !['COMPLETED', 'REJECTED'].includes(scenario.zeroPlayerPrelude.expectTerminalStatus))
      || (scenario.zeroPlayerPrelude.expectReasonContains !== undefined
          && (typeof scenario.zeroPlayerPrelude.expectReasonContains !== 'string' || !scenario.zeroPlayerPrelude.expectReasonContains
              || scenario.zeroPlayerPrelude.expectTerminalStatus !== 'REJECTED')))) {
    throw new Error('zeroPlayerPrelude needs one bounded relative advance or one held absolute canonical target before any client is launched');
  }
  if (scenario.restart !== undefined && (!scenario.restart || !Number.isInteger(scenario.restart.afterAction)
      || scenario.restart.afterAction < 1 || scenario.restart.afterAction >= (scenario.actions ?? []).length
      || !['graceful', 'abrupt'].includes(scenario.restart.mode)
      || (scenario.restart.preStopSaveAllFlush !== undefined
          && (scenario.restart.mode !== 'abrupt' || scenario.restart.preStopSaveAllFlush !== true))
      || (scenario.restart.resumeSetup !== undefined && !Array.isArray(scenario.restart.resumeSetup))
      || (scenario.restart.postRestartZeroPlayerSettleMs !== undefined
          && (!Number.isInteger(scenario.restart.postRestartZeroPlayerSettleMs)
              || scenario.restart.postRestartZeroPlayerSettleMs < 0
              || scenario.restart.postRestartZeroPlayerSettleMs > 120_000))
      // A declared COLD interlude is an ordinary no-player interval between the client
      // disconnect and the durable restart.  It is deliberately opt-in: recovery carriers
      // which certify an immediate save retain their original boundary.
      || (scenario.restart.zeroPlayerAdvanceTicks !== undefined
          && (!Number.isInteger(scenario.restart.zeroPlayerAdvanceTicks) || scenario.restart.zeroPlayerAdvanceTicks < 1
              || scenario.restart.zeroPlayerAdvanceTicks > 24_000
              || !Number.isInteger(scenario.restart.zeroPlayerTimeoutMs) || scenario.restart.zeroPlayerTimeoutMs < 1_000
              || scenario.restart.zeroPlayerTimeoutMs > MAX_SCENARIO_WALL_BUDGET_MS
              || (scenario.restart.zeroPlayerSettleMs !== undefined
                  && (!Number.isInteger(scenario.restart.zeroPlayerSettleMs) || scenario.restart.zeroPlayerSettleMs < 0
                      || scenario.restart.zeroPlayerSettleMs > 120_000))))
      || (scenario.restart.secondary !== undefined && (!scenario.restart.secondary
          || scenario.restart.mode !== 'graceful' || scenario.crash !== undefined
          || !Number.isInteger(scenario.restart.secondary.afterAction)
          || scenario.restart.secondary.afterAction <= scenario.restart.afterAction
          || scenario.restart.secondary.afterAction >= (scenario.actions ?? []).length
          || !Number.isInteger(scenario.restart.secondary.zeroPlayerAdvanceTicks)
          || scenario.restart.secondary.zeroPlayerAdvanceTicks < 1 || scenario.restart.secondary.zeroPlayerAdvanceTicks > 24_000
          || !Number.isInteger(scenario.restart.secondary.zeroPlayerTimeoutMs)
          || scenario.restart.secondary.zeroPlayerTimeoutMs < 1_000 || scenario.restart.secondary.zeroPlayerTimeoutMs > 300_000
          || (scenario.restart.secondary.zeroPlayerSettleMs !== undefined
              && (!Number.isInteger(scenario.restart.secondary.zeroPlayerSettleMs)
                  || scenario.restart.secondary.zeroPlayerSettleMs < 0 || scenario.restart.secondary.zeroPlayerSettleMs > 120_000)))))) {
    throw new Error('restart needs mode graceful|abrupt and afterAction strictly inside the evidence action range');
  }
  if (scenario.recoveryStop !== undefined && scenario.recoveryStop !== 'natural_demand') {
    throw new Error('recoveryStop must be the declared natural_demand pilot boundary');
  }
  if (scenario.crash !== undefined && (!scenario.crash || scenario.restart?.mode !== 'abrupt'
      || !['before_restart', 'after_restart'].includes(scenario.crash.phase)
      || !CRASH_BOUNDARIES.has(scenario.crash.boundary) || !stableToken(scenario.crash.owner)
      || !stableToken(scenario.crash.payloadType) || !validCrashRevision(scenario.crash.expectedRevision)
      || (scenario.crash.expectedAuthorityEpoch !== undefined && (!Number.isSafeInteger(scenario.crash.expectedAuthorityEpoch)
        || scenario.crash.expectedAuthorityEpoch < 0)))) {
    throw new Error('crash needs an abrupt restart plus one exact phase/boundary/owner/revision/payload');
  }
  if (scenario.crash?.playerSave !== undefined && (!validPlayerSaveSnapshot(scenario.crash.playerSave)
      || !['frontier.fungible_resource_handoff_observed', 'frontier.ground_resource_player_withdrawal',
        'frontier.container_player_edit_observed'].includes(scenario.crash.payloadType)
      || !['physical_effect_visible_before_typed_observation', 'typed_observation_durable_before_next_process_checkpoint'].includes(scenario.crash.boundary))) {
    throw new Error('player-save crash evidence needs one exact fungible physical or canonical boundary');
  }
  const bindings = (scenario.setup ?? []).filter(action => action.type === 'bind_combat_actor');
  if (bindings.length > 1 || bindings.length && (scenario.nativeCombat || scenario.restart))
    throw new Error('bind_combat_actor requires one non-controller, non-restart combat subject');
  const causalMilestones = new Set();
  for (const [phase, allowed] of [['setup', SETUP_ACTIONS], ['actions', EVIDENCE_ACTIONS]]) {
    const actions = scenario[phase] ?? [];
    if (!Array.isArray(actions)) throw new Error(`scenario ${phase} must be an array`);
    for (const action of actions) {
      // Developer authoring touches bounded draft files/client presentation only; arbitrary
      // administrative world mutations still cannot masquerade as evidence-bearing actions.
      const authoring = phase === 'actions' && action?.type === 'command'
        && typeof action.command === 'string' && action.command.length <= 8192
        && /^\/pale_mirror v3 building ((export|set|point|equipment|validate|preview|overlay)|layout (export|move|street|connect|validate|overview|overlay|preview)) [^\r\n]+$/.test(action.command);
      if (!action || !allowed.has(action.type) && !authoring && !nativePlayerInput(action)) throw new Error(`unsupported ${phase} action: ${action?.type}`);
      if (action.causalMilestone !== undefined && (typeof action.causalMilestone !== 'string' || !/^[a-z][a-z0-9_]{0,63}$/.test(action.causalMilestone))) {
        throw new Error('causalMilestone needs a stable bounded identifier');
      }
      if (action.causalMilestone !== undefined && causalMilestones.has(action.causalMilestone)) throw new Error('causalMilestone must be unique');
      if (action.causalMilestone !== undefined) causalMilestones.add(action.causalMilestone);
      if (action.nativeInput !== undefined && !nativePlayerInput(action)) throw new Error('nativeInput needs a declared plain player preparation command');
      if (action.type === 'command' && !String(action.command).startsWith('/')) throw new Error('setup command must start with /');
      if (action.type === 'visit' && (!validDimension(action.dimension) || !validResolvablePosition(action.position)
          || (action.offset !== undefined && (!validPosition(action.offset) || Math.abs(action.offset.x) > 32 || Math.abs(action.offset.y) > 8 || Math.abs(action.offset.z) > 32))
          || !Number.isInteger(action.settleMs) || action.settleMs < 0 || action.settleMs > 120_000
          || !validDemandHandshake(action.demandHandshake) || (action.demandHandshake !== undefined && action.settleMs !== 0))) {
        throw new Error('visit needs a namespaced dimension, block position and settleMs 0..120000');
      }
      if (action.type === 'exercise_ranged_cover' && (!requiredId(action.workerId, 'resident:')
          || !Number.isInteger(action.timeoutMs) || action.timeoutMs < 1 || action.timeoutMs > 60000))
        throw new Error('exercise_ranged_cover needs one exact worker and a finite intervention bound');
      if (action.type === 'bind_combat_actor' && (!requiredId(action.sourceActor, 'resident:')
          || !requiredId(action.templateActor, 'resident:')
          || ((scenario.combatProgress ?? scenario.rangedProgress) && action.templateActor !== (scenario.combatProgress ?? scenario.rangedProgress).actorId)
          || !action.expect || typeof action.expect !== 'object' || Array.isArray(action.expect)
          || !['MELEE', 'CROSSBOW'].includes(action.expect.guardMethod) || action.expect.guardPhase !== 'ON_DUTY'
          || !Number.isInteger(action.timeoutMs) || action.timeoutMs < 1 || action.timeoutMs > 120000))
        throw new Error('bind_combat_actor needs a declared combat subject, roster source, duty/method and finite readiness bound');
      if (action.type === 'assert_fixture' && (!Array.isArray(action.checks) || action.checks.length < 1 || action.checks.length > 16
          || !Number.isInteger(action.timeoutMs) || action.timeoutMs < 0 || action.timeoutMs > 120_000
          || action.checks.some((check) => !validDiagnosticIdentity(check) || !check.expect || typeof check.expect !== 'object' || Array.isArray(check.expect)))) {
        throw new Error('assert_fixture needs 1..16 read-only diagnostic checks and timeoutMs 0..120000');
      }
      if (action.type === 'walk') {
        validatePosition(action.position ?? action.at);
        if (action.jump !== undefined && typeof action.jump !== 'boolean') throw new Error('walk jump must be boolean');
      }
      if (action.type === 'break' && !validResolvablePosition(action.position)) validatePosition(action.position);
      if (action.type === 'break' && action.holdTicks !== undefined
          && (!Number.isInteger(action.holdTicks) || action.holdTicks < 1 || action.holdTicks > 5)) {
        throw new Error('aborted break holdTicks must be 1..5 ordinary player ticks');
      }
      if (action.type === 'place' && !validPlacePosition(action.position)) validatePosition(action.position);
      if (action.type === 'open_container' && !validResolvablePosition(action.position)) validatePosition(action.position);
      if (action.type === 'click_menu_button' && (!Number.isInteger(action.button) || action.button < 0 || action.button > 255)) {
        throw new Error('click_menu_button needs a normal menu button 0..255');
      }
      if (action.type === 'close_container' && Object.keys(action).some(key => !['type', 'causalMilestone'].includes(key))) {
        throw new Error('close_container accepts no target or simulation command');
      }
      if (action.type === 'look' && !validResolvablePosition(action.at ?? action.position)) validatePosition(action.at ?? action.position);
      if (action.type === 'wait_until_block' && !validResolvablePosition(action.position)) validatePosition(action.position);
      if (action.type === 'wait_until_block' && action.properties !== undefined && (!action.properties
          || Array.isArray(action.properties) || typeof action.properties !== 'object' || Object.keys(action.properties).length > 16
          || Object.entries(action.properties).some(([key, value]) => !/^[a-z_]{1,64}$/.test(key)
              || typeof value !== 'string' || !/^[a-z0-9_]{1,64}$/.test(value)))) {
        throw new Error('wait_until_block properties must be bounded native state names/values');
      }
      if (action.type === 'use_item_on' && (action.observeProperty !== undefined || action.observeTicks !== undefined || action.expectedValues !== undefined)
          && (action.uses !== 1 || typeof action.observeProperty !== 'string' || !/^[a-z0-9_]{1,32}$/.test(action.observeProperty)
            || !Number.isInteger(action.observeTicks) || action.observeTicks < 1 || action.observeTicks > 100
            || !Array.isArray(action.expectedValues) || action.expectedValues.length < 2 || action.expectedValues.length > 8
            || action.expectedValues.some(v => typeof v !== 'string' || !/^[a-z0-9_]{1,32}$/.test(v)))) {
        throw new Error('observed ordinary use needs one click, bounded property values and acknowledged observation window');
      }
      if (action.type === 'use_item_on' && (!validResolvablePosition(action.position) || !validItemKind(action.item)
          || !Number.isInteger(action.uses) || action.uses < 1 || action.uses > 32
          || !Number.isInteger(action.timeoutMs) || action.timeoutMs < 0 || action.timeoutMs > 120000)) {
        throw new Error('use_item_on needs a declared target/item, 1..32 ordinary uses and bounded timeoutMs');
      }
      if (action.type === 'place' && (!validItemKind(action.item) || !Number.isInteger(action.timeoutMs) || action.timeoutMs < 0 || action.timeoutMs > 120_000)) {
        throw new Error('place needs a known item, block position and timeoutMs 0..120000');
      }
      if (action.type === 'open_container' && (!Number.isInteger(action.timeoutMs) || action.timeoutMs < 0 || action.timeoutMs > 120_000)) {
        throw new Error('open_container needs timeoutMs 0..120000');
      }
      if (action.type === 'destroy_equipment_carrier' && (!requiredId(action.workerId, 'resident:')
          || (action.crossChunk !== undefined && typeof action.crossChunk !== 'boolean')))
        throw new Error('destroy_equipment_carrier needs an exact observed resident and an optional native crossChunk condition');
      if (action.type === 'attempt_player_drop' && (!validItemKind(action.item) || !validStackCount(action.count)
          || !['hotbar', 'slot', 'cursor'].includes(action.mode))) {
        throw new Error('attempt_player_drop needs an exact item/count and hotbar, slot or cursor source');
      }
      if (['quick_move_from_inventory', 'quick_move_from_container'].includes(action.type) && (!validItemKind(action.item) || !validStackCount(action.count)
          || !Number.isInteger(action.timeoutMs) || action.timeoutMs < 0 || action.timeoutMs > 120_000)) {
        throw new Error(`${action.type} needs exact item/count and timeoutMs 0..120000`);
      }
      if (action.type === 'split_move_from_container' && (!validItemKind(action.item) || !validStackCount(action.sourceCount)
          || !validStackCount(action.movedCount) || action.movedCount >= action.sourceCount
          || !Number.isInteger(action.timeoutMs) || action.timeoutMs < 0 || action.timeoutMs > 120_000)) {
        throw new Error('split_move_from_container needs an exact source, a positive proper moved portion and timeoutMs 0..120000');
      }
      if (action.type === 'move_within_container' && (!validItemKind(action.item) || !validStackCount(action.count)
          || !Number.isInteger(action.destinationSlot) || action.destinationSlot < 0 || action.destinationSlot > 26
          || !Number.isInteger(action.timeoutMs) || action.timeoutMs < 0 || action.timeoutMs > 120_000)) {
        throw new Error('move_within_container needs an exact stack, destination slot and timeoutMs 0..120000');
      }
      if (action.type === 'wait_until_player_health' && (!Number.isInteger(action.timeoutMs) || action.timeoutMs < 0 || action.timeoutMs > 120000
          || (action.minimum === undefined && action.maximum === undefined && action.minimumFrom === undefined && action.belowFrom === undefined)
          || ['captureAs','minimumFrom','belowFrom'].some(key => action[key] !== undefined && (typeof action[key] !== 'string' || !/^[a-zA-Z][a-zA-Z0-9_-]{0,63}$/.test(action[key])))
          || (action.minimumFrom !== undefined && action.minimumFrom === action.belowFrom)
          || ['minimum','maximum'].some(key => action[key] !== undefined && (!Number.isFinite(action[key]) || action[key] < 0 || action[key] > 1024))
          || (action.minimum !== undefined && action.maximum !== undefined && action.minimum > action.maximum))) {
        throw new Error('wait_until_player_health needs a finite health range and timeoutMs 0..120000');
      }
      if (action.type === 'wait_until_container_item' && (!requiredId(action.containerId, 'container:') || !validItemKind(action.item)
          || !validStackCount(action.count) || (action.slot !== undefined && (!Number.isInteger(action.slot) || action.slot < 0 || action.slot > 26))
          || !Number.isInteger(action.timeoutMs) || action.timeoutMs < 0 || action.timeoutMs > 300_000)) {
        throw new Error('wait_until_container_item needs a container, exact item/count and timeoutMs 0..300000');
      }
      if (action.type === 'assert_visible_block' && (!validResolvablePosition(action.position) || !Number.isInteger(action.timeoutMs)
          || action.timeoutMs < 0 || action.timeoutMs > 120_000)) {
        throw new Error('assert_visible_block needs position and timeoutMs 0..120000');
      }
      if (action.type === 'inspect_client_chunks' && (!Number.isInteger(action.radius) || action.radius < 0 || action.radius > 7
          || typeof action.id !== 'string' || !/^[a-zA-Z0-9_-]{1,64}$/.test(action.id))) {
        throw new Error('inspect_client_chunks needs id and radius 0..7');
      }
      if (action.type === 'assert_visible_board' && (typeof action.text !== 'string' || !action.text
          || !validResolvablePosition(action.position) || !Number.isInteger(action.timeoutMs) || action.timeoutMs < 0 || action.timeoutMs > 120_000
          || (action.radius !== undefined && (!Number.isFinite(action.radius) || action.radius < 0 || action.radius > 16))
          || (action.maxDistance !== undefined && (!Number.isFinite(action.maxDistance) || action.maxDistance < 1 || action.maxDistance > 128))
          || (action.maxAngleDeg !== undefined && (!Number.isFinite(action.maxAngleDeg) || action.maxAngleDeg < 1 || action.maxAngleDeg > 90)))) {
        throw new Error('assert_visible_board needs text, position and bounded visibility limits');
      }
      if (action.type === 'assert_visible_entity' && ((action.routineKind !== undefined && !['STROLL','LOOK_AROUND','GREET','STRETCH'].includes(action.routineKind)) || (action.vehicleType !== undefined && !validItemKind(action.vehicleType))
          || (action.mealItem !== undefined && !validItemKind(action.mealItem)) || (action.pose !== undefined && !['STANDING','SLEEPING'].includes(action.pose)) || !validItemKind(action.entityType) || !validEntityName(action.nameContains)
          || !Number.isInteger(action.timeoutMs) || action.timeoutMs < 0 || action.timeoutMs > 120_000
          || (action.maxDistance !== undefined && (!Number.isFinite(action.maxDistance) || action.maxDistance < 1 || action.maxDistance > 128))
          || (action.maxAngleDeg !== undefined && (!Number.isFinite(action.maxAngleDeg) || action.maxAngleDeg < 1 || action.maxAngleDeg > 90)))) {
        throw new Error('assert_visible_entity needs a bounded locally rendered entity presentation');
      }
      if (action.observerCircuit !== undefined && (action.type !== 'observe_entity_motion'
        || !Array.isArray(action.observerCircuit) || action.observerCircuit.length !== 4
        || action.observerCircuit.some(p => !p || !Number.isFinite(p.x) || !Number.isFinite(p.z) || Math.abs(p.x) > 8 || Math.abs(p.z) > 8))) {
        throw new Error('observerCircuit requires four bounded ordinary movement waypoints during combat observation');
      }
      if (action.type === 'observe_entity_motion' && (typeof action.id !== 'string' || !action.id || !validItemKind(action.entityType)
          || !Number.isInteger(action.durationTicks) || action.durationTicks < 1 || action.durationTicks > 12_000
          || !Number.isInteger(action.sampleEveryTicks) || action.sampleEveryTicks < 1 || action.sampleEveryTicks > 20
          || !Number.isInteger(action.timeoutMs) || action.timeoutMs < 0 || action.timeoutMs > 180_000
          || (action.nameContains !== undefined && !validEntityName(action.nameContains))
          || (action.workerId !== undefined && !requiredId(action.workerId, 'resident:') && !requiredId(action.workerId, 'actor:'))
          || (action.maxDistance !== undefined && (!Number.isFinite(action.maxDistance) || action.maxDistance < 1 || action.maxDistance > 128))
          || (action.anchor !== undefined && !validPosition(action.anchor))
          || (action.minimumAngularTravelDeg !== undefined && (!Number.isFinite(action.minimumAngularTravelDeg) || action.minimumAngularTravelDeg<0 || action.minimumAngularTravelDeg>360))
          || (action.minimumTravelBlocks !== undefined && (!Number.isFinite(action.minimumTravelBlocks) || action.minimumTravelBlocks<0 || action.minimumTravelBlocks>128))
          || (action.requiredModelRig !== undefined && !['human_era', 'vanilla_articulated'].includes(action.requiredModelRig))
          || (action.workFacingTarget !== undefined && (action.requiredWorkGestures === undefined || !validResolvablePosition(action.workFacingTarget)))
          || (action.requiredWorkGestures !== undefined && (!Array.isArray(action.requiredWorkGestures)
            || action.requiredWorkGestures.length < 1 || action.requiredWorkGestures.length > 3
            || new Set(action.requiredWorkGestures).size !== action.requiredWorkGestures.length
            || action.requiredWorkGestures.some(value => !['STRIKE', 'CULTIVATE', 'HANDLE'].includes(value))))
          || (action.requiredCombatAttacks !== undefined && (!Array.isArray(action.requiredCombatAttacks)
            || action.requiredCombatAttacks.length < 1 || action.requiredCombatAttacks.length > 4
            || new Set(action.requiredCombatAttacks).size !== action.requiredCombatAttacks.length
            || action.requiredCombatAttacks.some(value => !['QUICK', 'LUNGE', 'BURST', 'BACKSTEP'].includes(value))))
          || (action.requireManeuverMotion !== undefined && (typeof action.requireManeuverMotion !== 'boolean' || action.requiredCombatAttacks === undefined))
        || (action.requireWindupMotion !== undefined && (typeof action.requireWindupMotion !== 'boolean' || action.requiredCombatAttacks === undefined)))) {
        throw new Error('observe_entity_motion needs one bounded locally rendered entity and exact sampling window');
      }
      if (action.type === 'observe_settlement_population' && (!requiredId(action.settlementId, 'settlement:')
          || !Number.isInteger(action.durationTicks) || action.durationTicks < 1 || action.durationTicks > 200
          || !Number.isInteger(action.timeoutMs) || action.timeoutMs < 0 || action.timeoutMs > 60_000
          || (action.maxDistance !== undefined && (!Number.isFinite(action.maxDistance) || action.maxDistance < 1 || action.maxDistance > 128)))) {
        throw new Error('observe_settlement_population needs one settlement and bounded first-ingress sampling');
      }
      if (action.standOff !== undefined && (action.type !== 'visit_nearest_entity' || !Number.isFinite(action.standOff) || action.standOff < 0 || action.standOff > 16)) throw new Error('standOff requires a bounded player contact or open waypoint');
      if ((action.type === 'look_nearest_entity' || action.type === 'visit_nearest_entity') && (!validItemKind(action.entityType) || !validEntityName(action.nameContains)
          || !Number.isInteger(action.timeoutMs) || action.timeoutMs < 0 || action.timeoutMs > 120_000
          || (action.maxDistance !== undefined && (!Number.isFinite(action.maxDistance) || action.maxDistance < 1 || action.maxDistance > 128)))) {
        throw new Error('look_nearest_entity needs one bounded locally rendered named entity');
      }
      if (action.type === 'interact_board' && (typeof action.text !== 'string' || !action.text || typeof action.title !== 'string' || !action.title
          || (action.blockPosition !== undefined && !validPosition(action.blockPosition))
          || action.title.length > 72 || !validPosition(action.position) || !Number.isInteger(action.timeoutMs)
          || action.timeoutMs < 0 || action.timeoutMs > 120_000
          || (action.radius !== undefined && (!Number.isFinite(action.radius) || action.radius < 0 || action.radius > 16))
          || (action.maxDistance !== undefined && (!Number.isFinite(action.maxDistance) || action.maxDistance < 1 || action.maxDistance > 128))
          || (action.maxAngleDeg !== undefined && (!Number.isFinite(action.maxAngleDeg) || action.maxAngleDeg < 1 || action.maxAngleDeg > 90)))) {
        throw new Error('interact_board needs a bounded visible board target and expected contextual title');
      }
      if (action.type === 'interact_nearest_entity' && (!validItemKind(action.entityType) || !Number.isInteger(action.timeoutMs)
          || action.timeoutMs < 0 || action.timeoutMs > 120_000
          || (action.expectContextCard !== undefined && typeof action.expectContextCard !== 'boolean')
          || (action.secondaryUse !== undefined && typeof action.secondaryUse !== 'boolean')
          || (action.maxDistance !== undefined && (!Number.isFinite(action.maxDistance) || action.maxDistance < 1 || action.maxDistance > 64)))) {
        throw new Error('interact_nearest_entity needs a namespaced entity type and bounded local range');
      }
      if (action.type === 'attack_nearest_entity' && (!validItemKind(action.entityType) || !Number.isInteger(action.timeoutMs)
          || action.timeoutMs < 0 || action.timeoutMs > 120_000 || !Number.isInteger(action.maxAttacks)
          || action.maxAttacks < 1 || action.maxAttacks > 40
          || (action.requireRemoval !== undefined && typeof action.requireRemoval !== 'boolean')
          || (action.requireDamage !== undefined && (typeof action.requireDamage !== 'boolean' || action.requireDamage && action.requireRemoval === true))
          || (action.nameContains !== undefined && !validEntityName(action.nameContains))
          || (action.maxDistance !== undefined && (!Number.isFinite(action.maxDistance) || action.maxDistance < 1 || action.maxDistance > 64)))) {
        throw new Error('attack_nearest_entity needs a namespaced entity type, bounded local range and 1..40 attacks');
      }
      if (['attack_nearest_entity','look_nearest_entity','visit_nearest_entity','interact_nearest_entity'].includes(action.type) && action.workerId !== undefined
          && !requiredId(action.workerId,'resident:') && !requiredId(action.workerId,'actor:')) throw new Error('invalid exact actor selector');
      if (action.type === 'wait' && (!Number.isInteger(action.ms) || action.ms < 0 || action.ms > 120_000)) {
        throw new Error('wait duration must be 0..120000 milliseconds');
      }
      if (action.type === 'wait_until_block' && (typeof action.block !== 'string' || !action.block || !Number.isInteger(action.timeoutMs)
          || action.timeoutMs < 0 || action.timeoutMs > 120_000)) {
        throw new Error('wait_until_block needs block and timeoutMs 0..120000');
      }
      if (action.type === 'assert_complete_resource_site' && (!requiredId(action.siteId, 'site:') || !/^site:[1-9][0-9]*-wheat-field$/.test(action.siteId)
          || !Number.isInteger(action.completedCropSlots) || action.completedCropSlots < 0 || action.completedCropSlots > 64
          || !Number.isInteger(action.timeoutMs) || action.timeoutMs < 0 || action.timeoutMs > 120_000)) {
        throw new Error('assert_complete_resource_site needs an exact wheat site, COLD cursor and timeoutMs 0..120000');
      }
      if (action.type === 'inspect' && !validDiagnosticIdentity(action)) throw new Error('inspect needs a read-only v3 view and id');
      if (action.type === 'fast_forward' && (!Number.isInteger(action.ticks) || action.ticks < 1 || action.ticks > 24_000
          || !Number.isInteger(action.timeoutMs) || action.timeoutMs < 1 || action.timeoutMs > MAX_FAST_FORWARD_TIMEOUT_MS
          || (action.expectTerminalStatus !== undefined && !['COMPLETED', 'REJECTED'].includes(action.expectTerminalStatus))
          || (action.expectReasonContains !== undefined && (typeof action.expectReasonContains !== 'string' || !action.expectReasonContains
              || action.expectTerminalStatus !== 'REJECTED')))) {
        throw new Error(`fast_forward needs ticks 1..24000 and timeoutMs 1..${MAX_FAST_FORWARD_TIMEOUT_MS}`);
      }
      if (action.type === 'fast_forward_to_instant' && (!Number.isSafeInteger(action.targetInstant) || action.targetInstant < 1
          || !Number.isInteger(action.timeoutMs) || action.timeoutMs < 1 || action.timeoutMs > MAX_FAST_FORWARD_TIMEOUT_MS)) {
        throw new Error(`fast_forward_to_instant needs targetInstant >=1 and timeoutMs 1..${MAX_FAST_FORWARD_TIMEOUT_MS}`);
      }
      if (action.type === 'release_fast_forward_hold' && Object.keys(action).some(key => key !== 'type')) {
        throw new Error('release_fast_forward_hold accepts no parameters');
      }
      if (action.type === 'wait_until_diagnostic' && (!validDiagnosticIdentity(action) || !action.expect || typeof action.expect !== 'object'
          || Array.isArray(action.expect) || !Number.isInteger(action.timeoutMs) || action.timeoutMs < 0
          || (!matureFieldAdmissionWait(action) && action.timeoutMs > 300_000)
          || (action.requireIncreaseAt !== undefined && action.requireChangeAt !== undefined)
          || (action.requireIncreaseAt !== undefined && !validDiagnosticPath(action.requireIncreaseAt))
          || (action.requireChangeAt !== undefined && !validDiagnosticPath(action.requireChangeAt))
          || (action.pollIntervalMs !== undefined && (!Number.isInteger(action.pollIntervalMs) || action.pollIntervalMs < 50 || action.pollIntervalMs > 1_000)))) {
        throw new Error('wait_until_diagnostic needs a read-only predicate, a 300000ms bound, or one progressing field-admission bound');
      }
      if (action.type === 'wait_until_harvest_result' && (!requiredId(action.siteId, 'site:') || !requiredId(action.intentId, 'intent:')
          || !requiredId(action.itemId, 'item:') || (action.settlementId !== undefined && !requiredId(action.settlementId, 'settlement:'))
          || (action.workerId !== undefined && !requiredId(action.workerId, 'resident:'))
          || !Number.isInteger(action.timeoutMs) || action.timeoutMs < 0 || action.timeoutMs > 300_000)) {
        throw new Error('wait_until_harvest_result needs exact site, intent, item identities and timeoutMs 0..300000');
      }
      if (action.type === 'observe_harvest_semantics' && (!requiredId(action.siteId, 'site:')
          || (action.jobId !== undefined && !requiredId(action.jobId, 'job:'))
          || !Number.isInteger(action.durationTicks) || action.durationTicks < 1 || action.durationTicks > 12_000
          || !Number.isInteger(action.sampleEveryTicks) || action.sampleEveryTicks < 1 || action.sampleEveryTicks > 20
          || !Number.isInteger(action.maxCanonicalStallTicks) || action.maxCanonicalStallTicks < 20 || action.maxCanonicalStallTicks > 12_000
          || !Number.isInteger(action.timeoutMs) || action.timeoutMs < 0 || action.timeoutMs > 600_000)) {
        throw new Error('observe_harvest_semantics needs one site and bounded canonical progress observation');
      }
    }
  }
  const assertions = scenario.assertions ?? [];
  if (!Array.isArray(assertions)) throw new Error('scenario assertions must be an array');
  for (const assertion of assertions) {
    if (!assertion || !Number.isInteger(assertion.after) || assertion.after < 0 || assertion.after > (scenario.actions ?? []).length
        || !validDiagnosticIdentity(assertion) || !assertion.expect || typeof assertion.expect !== 'object') {
      throw new Error('invalid diagnostic assertion');
    }
    const source = (scenario.actions ?? [])[assertion.after - 1];
    if (source && ['inspect', 'wait_until_diagnostic'].includes(source.type)
        && (source.view !== assertion.view || source.id !== assertion.id)) {
      throw new Error('diagnostic assertion must match its declared diagnostic action');
    }
  }
  const frames = scenario.frames ?? [];
  if (!Array.isArray(frames)) throw new Error('scenario frames must be an array');
  const frameAfter = new Set(); const frameNames = new Set();
  for (const frame of frames) {
    const presentation = frame?.presentation ?? 'clean';
    if (!frame || !Number.isInteger(frame.after) || frame.after < 1 || frame.after > (scenario.actions ?? []).length
        || typeof frame.name !== 'string' || !/^[a-z0-9][a-z0-9_-]*$/.test(frame.name)
        || !['clean', 'player'].includes(presentation) || frameAfter.has(frame.after) || frameNames.has(frame.name)) {
      throw new Error('invalid frame declaration');
    }
    frameAfter.add(frame.after); frameNames.add(frame.name);
  }
  if (scenario.restart?.resumeSetup) {
    for (const action of scenario.restart.resumeSetup) {
      // Reuse the public setup boundary rather than creating a second, less
      // strict restart-only action language.
      validateScenario({ ...scenario, restart: undefined, crash: undefined, setup: [action] });
    }
  }
  scenarioDeadlineMs(scenario);
}

function validDemandHandshake(value) {
  return value === undefined || value !== null && typeof value === 'object' && !Array.isArray(value)
    && Object.keys(value).length === 3 && typeof value.request === 'string' && /^[a-z][a-z0-9_-]{0,63}$/.test(value.request)
    && typeof value.assault === 'string' && /^assault:[a-z0-9][a-z0-9_-]{0,95}$/.test(value.assault) && validPosition(value.handoff);
}

/**
 * Gives every declared action its complete bounded wall-time window. This is deliberately
 * not a best-effort performance cap: an aggregate that exceeds the runner's safe bound is
 * rejected during composition, rather than silently shortening an action's own timeout.
 */
export function scenarioDeadlineMs(scenario) {
  const actions = [...(scenario.setup ?? []), ...(scenario.actions ?? [])];
  const actionBudget = actions.reduce((total, action) => total + actionBudgetMs(action), 0);
  const captureBudget = (scenario.frames ?? []).length * SCENARIO_FRAME_CAPTURE_BUDGET_MS;
  // A persistent graphical client waits disconnected while its owning carrier performs
  // a declared COLD interval and restarts Minecraft. That interval is not an action.
  const restarts = [scenario.restart, scenario.restart?.secondary]
    .filter(restart => restart?.zeroPlayerAdvanceTicks !== undefined);
  const recoveryBudget = restarts.reduce((total, restart) => total + (restart.zeroPlayerTimeoutMs ?? 0)
    + (restart.zeroPlayerSettleMs ?? 0) + 300_000, 0);
  const requested = actionBudget + captureBudget + recoveryBudget + SCENARIO_TERMINAL_GRACE_MS;
  if (!Number.isSafeInteger(requested) || requested > MAX_SCENARIO_WALL_BUDGET_MS) {
    throw new Error(`scenario declared wall-time budget exceeds ${MAX_SCENARIO_WALL_BUDGET_MS}ms`);
  }
  return Math.max(SCENARIO_STARTUP_FLOOR_MS, requested);
}

function actionBudgetMs(action) {
  if (action.type === 'wait') return action.ms;
  if (action.type === 'fast_forward' || action.type === 'fast_forward_to_instant') return action.timeoutMs;
  if (Number.isInteger(action.timeoutMs)) return action.timeoutMs;
  if (action.type === 'visit') return VISIT_TIMEOUT_MS;
  if (action.type === 'inspect') return INSPECT_TIMEOUT_MS;
  return 0;
}

function loadPilotProfiles(path) {
  const entries = new Map();
  for (const line of readFileSync(path, 'utf8').split(/\r?\n/)) {
    const trimmed = line.trim();
    if (!trimmed || trimmed.startsWith('#')) continue;
    const separator = trimmed.indexOf('=');
    if (separator < 1) throw new Error(`invalid Frontier v3 pilot catalog line: ${trimmed}`);
    entries.set(trimmed.slice(0, separator).trim(), trimmed.slice(separator + 1).trim());
  }
  const profiles = (entries.get('profiles') ?? '').split(',').map((value) => value.trim()).filter(Boolean);
  if (profiles.length === 0 || new Set(profiles).size !== profiles.length) throw new Error('Frontier v3 pilot catalog must contain unique profile ids');
  for (const profile of profiles) {
    for (const field of ['provider', 'source', 'runner', 'assertion']) {
      if (!entries.get(`${profile}.${field}`)) throw new Error(`Frontier v3 pilot catalog lacks ${profile}.${field}`);
    }
  }
  const defaultProfile = entries.get('default');
  if (!defaultProfile || !profiles.includes(defaultProfile)) throw new Error('Frontier v3 pilot catalog default must be one declared profile');
  return Object.freeze({ profiles: Object.freeze(profiles), defaultProfile });
}

/** Splits one declared scenario around its durable recovery boundary. */
export function restartSegments(scenario) {
  if (!scenario.restart) return null;
  const split = scenario.restart.afterAction;
  const secondary = scenario.restart.secondary;
  return {
    mode: scenario.restart.mode,
    before: segment(scenario, 0, split, scenario.setup ?? [], true),
    ...(secondary === undefined ? {} : {
      middle: segment(scenario, split, secondary.afterAction, scenario.restart.resumeSetup ?? [], false),
      secondary: { afterAction: secondary.afterAction, ...secondary }
    }),
    after: segment(scenario, secondary?.afterAction ?? split, scenario.actions.length,
      secondary === undefined ? (scenario.restart.resumeSetup ?? []) : (secondary.resumeSetup ?? scenario.restart.resumeSetup ?? []), false)
  };
}

function segment(scenario, first, end, setup, includeFirstBoundary) {
  const inRange = (after) => includeFirstBoundary ? after >= first && after <= end : after > first && after <= end;
  const rebase = (entry) => ({ ...entry, after: entry.after - first });
  // A crash declaration belongs to the outer, exact server-JVM boundary.  A split half is a
  // runnable ordinary-client scenario, so retaining it would make the schema demand an abrupt
  // restart that this half deliberately does not own.
  const { restart, crash, ...runnable } = scenario;
  return {
    ...runnable,
    setup,
    actions: scenario.actions.slice(first, end),
    assertions: (scenario.assertions ?? []).filter(({ after }) => inRange(after)).map(rebase),
    frames: (scenario.frames ?? []).filter(({ after }) => inRange(after)).map(rebase)
  };
}

/** Explicit ordinary player prerequisites, distinct from the later gameplay oracle.
 * No arbitrary console target, component-bearing item or canonical mod command. */
function nativePlayerInput(action) {
  if (action?.type !== 'command' || action.nativeInput !== true || typeof action.command !== 'string' || action.command.length > 512) return false;
  return /^\/gamemode (creative|spectator|survival|adventure)$/.test(action.command)
    || /^\/give @s [a-z0-9_.-]+:[a-z0-9_./-]+ [1-9][0-9]{0,3}$/.test(action.command)
    || /^\/item replace entity @s weapon\.mainhand with [a-z0-9_.-]+:[a-z0-9_./-]+ ([1-9]|[1-5][0-9]|6[0-4])$/.test(action.command);
}

function validDiagnosticIdentity(value) {
  return ['summary', 'performance', 'players', 'projection_work', 'aftermath', 'process', 'process_inventory', 'site', 'field_physical', 'forest', 'settlement', 'settlement_layout', 'settlement_security', 'settlement_population', 'resident_life', 'hive', 'hive_transfer', 'hive_mobilization', 'actor', 'item', 'resource', 'player_resource', 'player_inventory', 'container', 'reference_container', 'market_order', 'trade', 'route_construction', 'route_maintenance', 'route_topology', 'physical_delta', 'medical', 'scene', 'intent', 'trace', 'incident', 'transit', 'traversal_foundry', 'hive_foundry', 'recovery', 'first_visibility'].includes(value.view)
    && typeof value.id === 'string' && (['summary', 'performance', 'players', 'projection_work', 'aftermath'].includes(value.view) || Boolean(value.id));
}

function validDiagnosticPath(value) { return typeof value === 'string' && /^[A-Za-z][A-Za-z0-9]*(?:\.[A-Za-z][A-Za-z0-9]*){0,7}$/.test(value); }

// A mature field can legitimately take longer than the normal diagnostic waiter at a
// deliberately moderate simulation rate.  This is not a generic timeout escape hatch:
// the one extended wall budget is tied to an exact site, its terminal HARVESTING epoch,
// and an observed growth-stage increase from the action's fresh baseline receipt.
function matureFieldAdmissionWait(action) {
  return action.timeoutMs <= 600_000
    && action.view === 'site'
    && /^site:[1-9][0-9]*-wheat-field$/.test(action.id)
    && action.requireIncreaseAt === 'growthStage'
    && action.expect?.phase === 'HARVESTING'
    && Number.isInteger(action.expect?.growthEpoch)
    && action.expect.growthEpoch > 0;
}

function requiredId(value, prefix) { return typeof value === 'string' && value.startsWith(prefix) && value.length > prefix.length; }

function validItemKind(value) { return typeof value === 'string' && /^[a-z0-9_.-]+:[a-z0-9_./-]+$/.test(value); }

function validStackCount(value) { return Number.isInteger(value) && value >= 1 && value <= 64; }

/** Read-only post-kill playerdata observation for the two physical/canonical arrival orders. */
function validPlayerSaveSnapshot(value) {
  return value && typeof value === 'object' && Object.keys(value).sort().join(',') === 'expectedCount,item,player'
    && /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/.test(value.player)
    && validItemKind(value.item) && Number.isInteger(value.expectedCount) && value.expectedCount >= 0 && value.expectedCount <= 64;
}

function validatePosition(value) {
  if (!value || !Number.isInteger(value.x) || !Number.isInteger(value.y) || !Number.isInteger(value.z) || value.offset !== undefined) {
    throw new Error('block position must contain integer x, y and z');
  }
}

function validPosition(value) {
  return value && Number.isInteger(value.x) && Number.isInteger(value.y) && Number.isInteger(value.z);
}

/**
 * A materialization scenario may follow one retained anchor published by its
 * exact named diagnostic.  A process cursor is permitted only as an ordinary
 * observer-travel target; it does not select a server entity or grant mutation
 * authority. Scene references disclose only a retained current/next edge; a
 * normal player packet may still place or break there, which is evidence rather
 * than test authority.
 */
function validEntityName(value) {
  if (typeof value === 'string') return Boolean(value) && value.length <= 72;
  const reference = value?.diagnostic;
  return value && Object.keys(value).length === 1 && reference && Object.keys(reference).length === 3
    && validDiagnosticIdentity(reference)
    && ((reference.view === 'actor' && ['name', 'homeGuardName'].includes(reference.field) && requiredId(reference.id, 'resident:'))
      || (['settlement','settlement_security'].includes(reference.view) && ['firstGuardName', 'secondGuardName', 'crossbowName'].includes(reference.field) && requiredId(reference.id, 'settlement:'))
      || (reference.view === 'scene' && reference.field === 'primaryActorName')
      || (reference.view === 'site' && reference.field === 'workerPresentation'));
}

function validResolvablePosition(value) {
  if (validPosition(value)) return value.offset === undefined;
  const reference = value?.diagnostic;
  const translated = value?.offset !== undefined;
  if (translated && (!validPosition(value.offset) || Object.keys(value.offset).length !== 3
      || Math.abs(value.offset.x) > 32 || Math.abs(value.offset.y) > 8 || Math.abs(value.offset.z) > 32)) return false;
  return value && typeof value === 'object' && Object.keys(value).length === (translated ? 2 : 1)
    && reference && typeof reference === 'object' && Object.keys(reference).length === 3
    && ((reference.view === 'site' && requiredId(reference.id, 'site:')
      && ['firstCrop', 'lastCrop', 'boardPosition', 'terminalHarvest.terminalBody'].includes(reference.field))
      || (reference.view === 'trade' && requiredId(reference.id, 'settlement:') && reference.field === 'target')
      || (reference.view === 'forest' && requiredId(reference.id, 'settlement:') && ['firstTree', 'workSource'].includes(reference.field))
      || (reference.view === 'resident_life' && requiredId(reference.id, 'resident:') && ['clinical.bedsidePosition', 'routineGoal', 'routineSeat'].includes(reference.field))
      || (reference.view === 'container' && requiredId(reference.id, 'container:') && reference.field === 'position')
      || (reference.view === 'actor' && (requiredId(reference.id, 'actor:') || requiredId(reference.id, 'resident:')) && ['position', 'firstFieldCrop', 'equipmentInputPosition', 'homeGuardStation', 'homeGroundPosition', 'equipmentCustodyPosition', 'inputEquipmentCarrierPosition'].includes(reference.field))
      || (['settlement','settlement_security','settlement_layout'].includes(reference.view) && requiredId(reference.id, 'settlement:')
        && (['farmAnchor', 'routeSurface', 'firstGuardPosition', 'crossbowPosition', 'layout.firstHousingAnchor', 'layout.anchor', 'layout.overviewView'].includes(reference.field)
          || /^layout\.facilities\.(HALL|HOUSING|FARM|WORKSHOP|DEPOT|INFIRMARY|SMELTERY|FORGE|WOODSHOP|KITCHEN|TEXTILE_WORKSHOP)\.(anchor|entrance|secondaryEntrance|exterior|interior|floor|facadeView)$/.test(reference.field)))
      || (reference.view === 'process' && requiredId(reference.id, 'job:')
        && ['cursor.retainedBody', 'goal.station'].includes(reference.field))
      || (reference.view === 'process' && requiredId(reference.id, 'station:') && reference.field === 'exteriorApproach')
      || (reference.view === 'process' && requiredId(reference.id, 'shipment:') && reference.field === 'actorBody')
      || (reference.view === 'process' && requiredId(reference.id, 'extraction:') && ['position', 'firstSource', 'firstAdjacentSource', 'lowerLanding', 'openingTop'].includes(reference.field))
      || (reference.view === 'process' && requiredId(reference.id, 'work:') && ['actorBody', 'goal'].includes(reference.field))
      || (reference.view === 'scene' && requiredId(reference.id, 'job:')
        && ['productionCurrent', 'productionNext', 'productionNextBody', 'productionFutureBody'].includes(reference.field))
      || (reference.view === 'scene' && requiredId(reference.id, 'service:') && reference.field === 'serviceCurrent')
      || (reference.view === 'scene' && requiredId(reference.id, 'task:')
        && ['patrolCurrent', 'patrolNextSurface', 'patrolNextBody'].includes(reference.field))
      || (reference.view === 'scene' && requiredId(reference.id, 'assault:')
        && ['marchCurrent', 'marchNextBody'].includes(reference.field)));
}

function validPlacePosition(value) {
  if (value?.offset !== undefined && validResolvablePosition(value) && value.diagnostic.view === 'actor'
      && value.diagnostic.field === 'position' && Object.values(value.offset).some(v => v !== 0)) return true;
  if (validPosition(value)) return value.offset === undefined;
  const reference = value?.diagnostic;
  return value && typeof value === 'object' && Object.keys(value).length === 1
    && reference && typeof reference === 'object' && Object.keys(reference).length === 3
    && ((['settlement','settlement_security','settlement_layout'].includes(reference.view) && requiredId(reference.id, 'settlement:')
          && /^layout\.facilities\.(HALL|HOUSING|FARM|WORKSHOP|DEPOT|INFIRMARY|SMELTERY|FORGE|WOODSHOP|KITCHEN|TEXTILE_WORKSHOP)\.floor$/.test(reference.field))
      || (reference.view === 'scene' && requiredId(reference.id, 'job:') && reference.field === 'productionFutureBody')
      || (reference.view === 'site' && requiredId(reference.id, 'site:') && ['firstCrop', 'lastCrop'].includes(reference.field))
      || (reference.view === 'container' && requiredId(reference.id, 'container:') && reference.field === 'position')
      || (reference.view === 'scene' && requiredId(reference.id, 'task:') && reference.field === 'patrolNextBody'));
}

function validDimension(value) { return typeof value === 'string' && /^[a-z0-9_.-]+:[a-z0-9_./-]+$/.test(value); }

function stableToken(value) { return typeof value === 'string' && /^[A-Za-z0-9][A-Za-z0-9_.:-]{2,127}$/.test(value); }

// A process event owns the authoritative revision.  The test-only probe may publish that
// revision only while it is parked at an otherwise exact run/boundary/owner/payload rendezvous.
function validCrashRevision(value) {
  return (Number.isSafeInteger(value) && value >= 0) || value === 'observed_at_boundary';
}

function escapeRegExp(value) { return value.replace(/[.*+?^${}()|[\]\\]/g, '\\$&'); }

export function correlation(runId, step) {
  return `scenario:${runId}:${step}`;
}

/**
 * A native client receives command replies on later render/network ticks.
 *
 * An assertion belongs to its declared evidence action, rather than to a
 * matching diagnostic which happened to arrive earlier. Otherwise a completed
 * final inspection can race the runner: an old process response satisfies the
 * coarse readiness predicate, then the terminal assertion correctly finds no
 * response at its own action step. Callers outside a validated scenario retain
 * the former kind/id-only behavior.
 */
export function hasDiagnosticResponses(diagnostics, assertions) {
  return assertions.every((assertion) => Number.isInteger(assertion.after)
    ? diagnosticForAssertion(diagnostics, assertion) !== undefined
    : diagnostics.some((entry) => entry.value?.kind === assertion.view && entry.value?.id === assertion.id));
}

/** A local pilot annotation is authoritative over the runner's interleaved stdout/stderr view. */
export function pilotDiagnosticActionStep(value, fallbackStep) {
  return Number.isInteger(value?.pilotActionStep) && value.pilotActionStep > 0 ? value.pilotActionStep : fallbackStep;
}

/**
 * Selects evidence emitted while the action named by an assertion was executing.
 * A later read of the same object may legitimately observe a different world state;
 * it cannot retroactively invalidate the earlier milestone.
 */
export function diagnosticForAssertion(diagnostics, assertion) {
  return diagnostics.findLast((entry) => entry.actionStep === assertion.after
    && entry.value?.kind === assertion.view && entry.value?.id === assertion.id);
}

/**
 * Pilot diagnostics are emitted into the structured client log instead of
 * rendering in Minecraft's system-chat surface. The legacy marker remains
 * readable for historical manifests and offline-pilot compatibility.
 */
export function diagnosticFromPilotLine(line) {
  for (const marker of ['PMV3_PILOT_DIAGNOSTIC ', 'PMV3_DIAG ']) {
    const index = line.indexOf(marker);
    if (index < 0) continue;
    try { return { line: line.slice(index), value: JSON.parse(line.slice(index + marker.length)) }; }
    catch { return { line: line.slice(index), error: 'malformed diagnostic' }; }
  }
  return null;
}

/** A pilot lifecycle failure is control-plane evidence, never harmless renderer noise. */
export function pilotFailureFromLine(line) {
  const marker = 'PMV3_PILOT_FATAL ';
  const index = line.indexOf(marker);
  return index < 0 ? null : line.slice(index + marker.length).trim() || 'unstructured fatal lifecycle error';
}

/** The exact run marker, not a stale byte count, bounds one server lifecycle's log. */
export function logOffsetAfterMarker(output, marker) {
  const index = output.lastIndexOf(marker);
  if (index < 0) return undefined;
  const end = output.indexOf('\n', index);
  return end < 0 ? output.length : end + 1;
}

export function newManifest({ scenario, sha256, runId }) {
  return {
    schema: 2,
    scenarioId: scenario.id,
    scenarioSha256: sha256,
    runId,
    pilot: scenario.pilot.username,
    startedAt: new Date().toISOString(),
    setup: [],
    actions: [],
    diagnostics: [],
    frames: [],
    trace: null,
    timing: null,
    build: null
  };
}

/** A line is self-contained so a failed/terminated scenario keeps usable causal evidence. */
export function traceRecord({ runId, kind, correlation: traceCorrelation = null, ...data }) {
  return { schema: 1, source: 'PMV3', runId, kind, correlation: traceCorrelation, at: new Date().toISOString(), ...data };
}

export async function saveManifest(path, manifest) {
  await mkdir(dirname(path), { recursive: true });
  await writeFile(path, `${JSON.stringify(manifest, null, 2)}\n`, 'utf8');
}
