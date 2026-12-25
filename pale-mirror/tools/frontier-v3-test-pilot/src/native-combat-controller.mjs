import { EventEmitter } from 'node:events';
import { createRequire } from 'node:module';
import { setImmediate as yieldTasks } from 'node:timers/promises';

const require = createRequire(import.meta.url);
const { PVP } = require('mineflayer-pvp/lib/PVP.js');
const { MaxDamageOffset } = require('mineflayer-pvp');
const { Vec3 } = require('vec3');

/** Only the bridge's explicit pre-input expiry may request a fresh decision.
 * Never replay an input after ambiguous delivery, lease loss or a wrong session. */
export function canRefreshExpiredCombatInput(error, session, observedTick, terminal, consecutiveExpiries) {
  return error.message === 'Expired combat observation' && consecutiveExpiries < 2
    && terminal.active && terminal.session === session
    && Number.isSafeInteger(terminal.tick) && terminal.tick - observedTick > 2;
}

/** Reuses the upstream combat policy, without starting a Mineflayer network client.
 * Its GoalFollow is translated to bounded native forward input, not vanilla block A*.
 * Minecraft owns geometry, reach, cooldown, collision and actual player packets.
 */
export class NativeCombatController {
  constructor({ playerUuid, targetUuid, dimension }) {
    this.identity = { playerUuid, targetUuid, dimension };
    this.lastTick = -1;
    this.bot = new EventEmitter();
    Object.assign(this.bot, {
      version: '1.21.1', registry: require('prismarine-registry')('1.21.1'),
      entity: { position: new Vec3(0, 0, 0) }, inventory: { slots: [null, null] },
      supportFeature: feature => {
        if (feature === 'doesntHaveOffHandSlot') return true; // No shield controls in this adapter.
        throw new Error(`Unsupported native controller feature: ${feature}`);
      },
      getEquipmentDestSlot: hand => hand === 'hand' ? 0 : 1,
      lookAt: async () => { if (this.pending) this.pending.look = true; },
      attack: target => {
        if (target.uuid !== targetUuid) throw new Error('Controller attempted a different target');
        if (this.pending) this.pending.attack = true;
      },
      pathfinder: {
        setMovements: () => {}, // Upstream metadata only; native world is never mapped to vanilla IDs.
        setGoal: goal => { this.follow = goal; },
        stop: () => { this.follow = null; queueMicrotask(() => this.bot.emit('path_stop')); }
      }
    });
    this.policy = new PVP(this.bot);
    this.policy.attackRange = 3;
    this.policy.viewDistance = 16;
    this.policy.meleeAttackRate = new MaxDamageOffset(0, 0);
  }

  async decide(observation) {
    const { playerUuid, targetUuid, dimension } = this.identity;
    if (observation.player?.uuid !== playerUuid || observation.target?.uuid !== targetUuid
        || observation.dimension !== dimension || observation.game_mode !== 'survival'
        || !observation.player.alive || !observation.target.alive)
      throw new Error('Native player, target or dimension changed');
    if (!Number.isSafeInteger(observation.tick) || observation.tick <= this.lastTick)
      throw new Error('Stale native observation');
    if (![observation.player, observation.target].every(e => [e.x, e.y, e.z, e.health].every(Number.isFinite)))
      throw new Error('Invalid native pose or health');
    this.lastTick = observation.tick;
    this.bot.entity.position = new Vec3(observation.player.x, observation.player.y, observation.player.z);
    const held = observation.player.held_item?.replace(/^minecraft:/, '');
    this.bot.inventory.slots[0] = held && held !== 'air' ? { name: held } : null;
    if (!this.target) {
      this.target = { uuid: targetUuid, metadata: {}, name: observation.target.type };
      this.updateTarget(observation.target);
      await this.policy.attack(this.target);
    } else this.updateTarget(observation.target);
    this.pending = { observed_tick: observation.tick, look: false, forward: false, attack: false };
    // 1.3.2 subscribes to this legacy event name. Emit once per actual client tick.
    this.bot.emit('physicTick');
    await yieldTasks(); // Upstream attack/look tasks complete before the command is sent.
    const distance = this.target.position.distanceTo(this.bot.entity.position);
    if (distance > 16) throw new Error('Target left native local pursuit range');
    this.pending.forward = Boolean(this.follow && distance * distance > this.follow.rangeSq);
    this.pending.look ||= this.pending.forward;
    this.pending.attack &&= observation.line_of_sight && observation.cooldown >= 0.95;
    const result = this.pending; this.pending = null;
    return result;
  }

  updateTarget(value) {
    this.target.position = new Vec3(value.x, value.y, value.z);
    this.target.height = value.height;
  }

  stop() { this.pending = null; this.policy.forceStop(); }
}
