/** Explicit fixture identity binding, never substring replacement or NPC state mutation. */
export function bindCombatActor(template, actorId) {
  const declared = (template.nativeCombat ?? template.combatProgress ?? template.rangedProgress)?.actorId
    ?? template.setup?.find(action => action.type === 'bind_combat_actor')?.templateActor;
  if (!/^resident:[a-z0-9_-]+$/.test(declared ?? '') || !/^resident:[a-z0-9_-]+$/.test(actorId))
    throw new Error('Combat binding needs a declared combat template and an exact resident id');
  const previous = declared;
  return bindActorIdentity(template, previous, actorId);
}

/** Bind a declared recovery consumer to its retained subject; never select a replacement. */
export function bindActorIdentity(template, previous, actorId) {
  if (![previous, actorId].every(value => /^resident:[a-z0-9_-]+$/.test(value ?? '')))
    throw new Error('Actor identity binding needs two exact resident ids');
  function bind(value) {
    if (typeof value === 'string') return value === previous ? actorId : value;
    if (Array.isArray(value)) return value.map(bind);
    if (value && typeof value === 'object') return Object.fromEntries(Object.entries(value).map(([key, item]) => [key, bind(item)]));
    return value;
  }
  return bind(template);
}
