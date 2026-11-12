package io.farfrontier.palemirror.internal.frontier.v3;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.combat.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import net.minecraft.server.level.*;
import net.minecraft.world.entity.*;
import net.minecraft.world.InteractionHand;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import java.util.*;
/** Role-independent native weapon/LOS facts and exact melee effects. Never owns locomotion. */
public final class FrontierV3CombatExecutor {
    private static final String ATTEMPT="pm_v3_combat_attempt";
    private static final int MAX_PER_PASS=32;
    private static final Map<ServerLevel,Long> NEXT=new WeakHashMap<>();
    private static final Map<ServerLevel,Integer> CURSOR=new WeakHashMap<>();
    private record DecisionEpoch(java.lang.ref.WeakReference<Object> runtime,FrontierV3CombatDecisions decisions){}
    private static final Map<ServerLevel,DecisionEpoch> DECISIONS=new WeakHashMap<>();
    private static FrontierV3CombatDecisions decisions(ServerLevel level,Object runtime){
        var prior=DECISIONS.get(level);
        if(prior!=null && prior.runtime().get()==runtime)return prior.decisions();
        if(prior!=null)prior.decisions().close();
        var next=new FrontierV3CombatDecisions();DECISIONS.put(level,new DecisionEpoch(new java.lang.ref.WeakReference<>(runtime),next));
        NEXT.remove(level);CURSOR.remove(level);return next;
    }
    /** Disposable sighting pairs; no future input, hidden tracking or recovered motion is invented. */
    static void tick(ServerLevel level,FrontierV3ServerRuntime<FrontierWorldState,FrontierWorldProjection> runtime){
        tick(level,runtime,false);
    }
    /** Ready work has its own bounded host admission; it never starts a population sensing round. */
    private static void tick(ServerLevel level,FrontierV3ServerRuntime<FrontierWorldState,FrontierWorldProjection> runtime,boolean deliveryOnly){
        if(!deliveryOnly)FrontierV3CombatManeuvers.tick(level,runtime);
        var state=runtime.decodedState().orElseThrow();
        var decisions=decisions(level,runtime);
        decisions.poll(runtime.executionView().orElseThrow().instant().ticks(),level.getGameTime());
        FrontierV3CombatManeuverPreparations.reconcile(level,runtime,state);
        for(var strike:state.combat().pending().values().stream().limit(MAX_PER_PASS).toList())execute(level,runtime,strike);
        boolean sensing=!deliveryOnly && level.getGameTime()>=NEXT.getOrDefault(level,0L);
        if(sensing)NEXT.put(level,level.getGameTime()+state.bootstrap().ruleset().melee().sensingInterval());
        // Completed work is delivery, not another sensing round. Waiting for
        // the next capture interval invalidates moving-target recommendations.
        if(!sensing && decisions.readyExecutions().isEmpty())return;
        var capabilities=CombatComposition.CAPABILITIES;
        var readyState=state;long readyTick=runtime.executionView().orElseThrow().instant().ticks();
        var orders=deliveryOnly?decisions.readyExecutions().stream()
                .map(execution->capabilities.current(readyState,execution,readyTick)).flatMap(Optional::stream).toList()
                :capabilities.orders(state,readyTick);
        if(orders.isEmpty()){CURSOR.remove(level);return;}
        var available=new HashSet<>(decisions.readyExecutions());
        var completed=orders.stream().filter(order->available.contains(order.execution())).limit(MAX_PER_PASS).toList();
        var handled=new HashSet<ActorExecutionId>();
        // Apply a bounded completion window independently of the rotating capture
        // window. A large roster must not expire every result before revisiting it.
        for(int phase=0;phase<2;phase++){
        if(phase==1 && !sensing)continue;
        var window=phase==0?completed:orders;
        int cursor=phase==0?0:Math.floorMod(CURSOR.getOrDefault(level,0),orders.size()),visited=0;
        for(int i=0;i<window.size() && visited<MAX_PER_PASS;i++){
            var nominated=window.get(cursor);cursor=(cursor+1)%window.size();if(phase==1)CURSOR.put(level,cursor);
            if(handled.contains(nominated.execution()))continue;
            if(runtime.awaitingCanonicalPredecessor())break;
            boolean waitForStancePublication=false;
            try{
            state=runtime.decodedState().orElseThrow();long tick=runtime.executionView().orElseThrow().instant().ticks();
            var order=capabilities.current(state,nominated.execution(),tick).orElse(null);
            if(order==null)continue;
            if(order.method()==CombatMethod.CROSSBOW){if(contactDefence(level,runtime,state,order,tick))visited++;continue;}
            var declared=state.combat().armaments().get(order.owner());
            if(declared==null || !declared.matches(order)){
                var item=state.inventory().items().get(order.weapon());if(item==null)continue;
                var nativeItem=net.minecraft.core.registries.BuiltInRegistries.ITEM.get(net.minecraft.resources.ResourceLocation.parse(item.itemKind()));
                var definition=FrontierV3WeaponProfiles.read(new net.minecraft.world.item.ItemStack(nativeItem),order.weaponSkill());
                FrontierV3CommandSubmission.submit(runtime,"combat-weapon-definition",order.owner().value(),new CombatEvent.WeaponDefined(order.execution(),order.weapon(),definition));
                state=runtime.decodedState().orElseThrow();order=capabilities.current(state,order.execution(),tick).orElse(null);if(order==null || order.method()!=CombatMethod.MELEE)continue;
            }
            if(!ActorBodyAuthority.retainsPhysicalCustody(state,order.execution().actorId())){FrontierV3CombatTrace.unavailable(level,order,"NO_BODY");trace(order,"NO_BODY","");continue;}
            var body=ActorBodyAuthority.current(state,order.execution().actorId());
            if(!FrontierV3ActorBodyController.readyForExecution(level,state,List.of(body))){
                FrontierV3CombatTrace.unavailable(level,order,"BODY_WAIT");trace(order,"BODY_WAIT",ActorBodyAuthority.require(state,body).phase());continue;
            }
            var actor=level.getEntity(ActorBodyId.entityId(state.bootstrap().worldId(),order.execution().actorId()));
            if(!(actor instanceof Mob fighter) || !fighter.isAlive())continue;
            visited++;handled.add(order.execution());var actuation=FrontierV3ActorActuation.capture(state,fighter,order.execution(),runtime::decodedState).id();
            var item=state.inventory().items().get(order.weapon());var stack=fighter.getMainHandItem();
            if(item==null || !FrontierV3ExactItemPresentation.exactMatch(stack,item)){
                FrontierV3CombatTrace.unavailable(level,order,"WEAPON_WAIT");trace(order,"WEAPON_WAIT",stack);continue;
            }
            var profile=FrontierV3WeaponProfiles.read(stack,order.weaponSkill());var known=state.combat().armaments().get(order.owner());
            if(known==null || !known.matches(order) || !known.profile().equals(profile)){
                FrontierV3CommandSubmission.submit(runtime,"combat-weapon",order.owner().value(),new CombatEvent.WeaponObserved(actuation,order.weapon(),profile));
                state=runtime.decodedState().orElseThrow();
                order=capabilities.current(state,order.execution(),tick).orElse(null);if(order==null || order.method()!=CombatMethod.MELEE)continue;
            }
            var actual=level.getEntity(order.target().entity());
            if(!(actual instanceof LivingEntity target) || !target.isAlive())continue;
            boolean visible=fighter.hasLineOfSight(target);
            double distance=Math.sqrt(target.getBoundingBox().distanceToSqr(fighter.getEyePosition()));
            var motion=observedMotion(fighter,target,actuation,visible,state.bootstrap().ruleset().melee().sensingInterval());
            double separating=motion.separating();
            var attack=MeleeTactics.attack(state.combat(),order,actuation,targetPort(target).identity().incarnation(),tick,
                    profile,distance,separating,motion.lateral(),state.bootstrap().ruleset().melee());
            var rules=state.bootstrap().ruleset().melee();
            if(!state.combat().affords(order.owner(),tick,CombatMechanics.cost(order.profile(),rules.readiness().cost(attack)),rules))attack=order.fallback();
            boolean canSpend=state.combat().affords(order.owner(),tick,CombatMechanics.cost(order.profile(),rules.readiness().cost(attack)),rules);
            var previous=state.combat().stances().get(order.owner());
            boolean wasHolding=previous!=null && previous.observer().equals(actuation) && previous.current(order,tick,rules) && previous.holding();
            double holdReach=rules.holdReach(profile,wasHolding,order.style());
            boolean tacticalReady=MeleeTactics.readyAt(state.combat(),order,new SurfaceAnchor(new BlockPosition(fighter.getOnPos().getX(),fighter.getOnPos().getY(),fighter.getOnPos().getZ())),tick,rules);
            // A preferred flank is a movement goal, never a veto on real close contact.
            boolean holding=visible && distance<=holdReach && (distance<=profile.reach() || MeleeApproach.parent(state,order.execution()).isPresent());
            boolean contact=visible && distance<=profile.reach();
            boolean attackReady=visible && CombatMechanics.unlocked(order.profile(),profile,attack) && MeleeApproach.permits(state,order,profile,attack,distance,rules);
            final var primaryTarget=order.target();
            var allowedTargets=capabilities.require(order.execution()).areaTargets(state,order,tick);
            int opponents=1+(int)allowedTargets.stream().filter(t->!t.equals(primaryTarget)).map(t->level.getEntity(t.entity()))
                .filter(e->e instanceof LivingEntity living && living.isAlive() && fighter.distanceToSqr(living)<=profile.reach()*profile.reach() && fighter.hasLineOfSight(living)).limit(7).count();
            var threat=FrontierV3CombatObservation.observe(fighter,target,actuation,visible,visible && threateningSwing(fighter,target,rules),tick,opponents);
            var targetFacing=visible?CombatFacing.observed(target.getLookAngle().x,target.getLookAngle().z):java.util.Optional.<CombatFacing>empty();
            if(previous==null || !previous.observer().equals(actuation) || !previous.target().equals(order.target())
                    || !previous.threat().equals(threat) || previous.holding()!=holding || previous.attackReady()!=attackReady || previous.targetFacing().isPresent() && targetFacing.isEmpty()
                    || tick-previous.atTick()>=2L*rules.sensingInterval()){
                var observed=FrontierV3CommandSubmission.submit(runtime,"combat-stance",order.owner().value(),new CombatEvent.StanceObserved(new MeleeStance(actuation,order.target(),holding,attackReady,tick,targetFacing,threat)));
                // The future observation is not yet authority for a worker
                // snapshot. Its publication wakes this same bounded owner.
                if(observed instanceof io.farfrontier.palemirror.frontier.v3.api.CommandResult.Pending) {
                    waitForStancePublication=true;
                    runtime.afterCommand(observed,()->runtime.enqueueResponsive(decisions,()->{
                        tick(level,runtime,true);return decisions.readyExecutions().isEmpty();
                    }));
                    continue;
                }
                state=runtime.decodedState().orElseThrow();
                order=capabilities.current(state,order.execution(),tick).orElse(null);if(order==null || order.method()!=CombatMethod.MELEE)continue;
            }
            boolean contactHandoff=CombatEngagementPlanner.contactHandoff(state.combat(),order,actuation,attack,tick,rules);
            if(state.combat().maneuverBlocksStrike(order.owner(),tick,rules.maneuvers()) && !contactHandoff){
                FrontierV3CombatTrace.decision(level,fighter,target,order,attack,"MANEUVER_BUSY",distance,separating,motion.lateral(),motion.x(),motion.z(),canSpend);continue;
            }
            var maneuverFacts=new MeleeManeuvers.Facts(distance,separating,visible && threateningSwing(fighter,target,rules),motion.x(),motion.z());
            var capability=capabilities.require(order.execution());
            var input=new MeleeDecisionAdvice(capability.executionOwner(state,order.execution()),state.combat(),order,actuation,
                    targetPort(target).identity().incarnation(),profile,maneuverFacts,tick,level.getGameTime(),rules,
                    capability.harmedAt(state,order),capability.maneuvers(),attackReady);
            if(phase==1){
                decisions.capture(input);
                FrontierV3CombatTrace.decision(level,fighter,target,order,attack,"DECISION_CAPTURE",distance,separating,motion.lateral(),motion.x(),motion.z(),canSpend);continue;
            }
            var recommendation=decisions.recommendation(input);
            if(recommendation.isEmpty()){
                FrontierV3CombatTrace.decision(level,fighter,target,order,attack,"DECISION_"+decisions.gate(),distance,separating,motion.lateral(),motion.x(),motion.z(),canSpend);
                // A completion already sampled current geometry and permissions.
                // Between sensing rounds, refresh it without waiting another interval.
                // On sensing rounds the rotating capture window retains its full budget.
                if(!sensing)decisions.capture(input);
                else handled.remove(order.execution());
                continue;
            }
            var tactic=recommendation.orElseThrow().choice();
            if(tactic.action()==MeleeDuelPolicy.Action.WAIT){
                FrontierV3CombatTrace.decision(level,fighter,target,order,attack,
                        state.combat().pending().containsKey(order.owner())?"PENDING_EFFECT":state.combat().recovering(order.owner(),tick)?"RECOVERY":"MANEUVER_BUSY",
                        distance,separating,motion.lateral(),motion.x(),motion.z(),canSpend);continue;
            }
            if(tactic.action()==MeleeDuelPolicy.Action.MANEUVER && visible && (state.actorMovements().get(order.execution().actorId())==null
                    || capabilities.require(order.execution()).permitsManeuverInterruption(state,state.actorMovements().get(order.execution().actorId()),order))){
                FrontierV3CombatTrace.decision(level,fighter,target,order,attack,"TACTIC_"+tactic.maneuver().orElseThrow(),distance,separating,motion.lateral(),motion.x(),motion.z(),canSpend);
                var origin=FrontierV3SupportedBodyCapture.observe(level,fighter);
                if(origin.isPresent()){
                    if(FrontierV3CombatManeuverPreparations.offer(level,runtime,order,actuation,origin.orElseThrow().supportingSurface(),
                            maneuverFacts,targetPort(target).identity().incarnation()))continue;
                }
                // A physically unavailable evasion must not prevent an otherwise safe contact attack.
            }
            var decision=MeleeTactics.decide(order,new MeleeTactics.Facts(tick,target.isAlive(),visible,attackReady && tactic.action()!=MeleeDuelPolicy.Action.APPROACH,
                    state.combat().pending().containsKey(order.owner()),state.combat().nextAttack().getOrDefault(order.owner(),0L),canSpend && item.condition().remaining()>=profile.wear()));
            boolean slotReady=decision==MeleeTactics.Decision.ATTACK && canSpend && CombatEngagementPlanner.permitsStrike(state.combat(),order,actuation,attack,tick,rules);
            String traceGate=decision==MeleeTactics.Decision.WAIT
                    ?state.combat().pending().containsKey(order.owner())?"PENDING_EFFECT":!canSpend?"EFFORT":item.condition().remaining()<profile.wear()?"WEAPON_WORN":"RECOVERY"
                    :decision==MeleeTactics.Decision.ATTACK && !slotReady?"WAVE_SLOT":decision.name();
            FrontierV3CombatTrace.decision(level,fighter,target,order,attack,traceGate,distance,separating,motion.lateral(),motion.x(),motion.z(),canSpend);
            if(Boolean.getBoolean("pale_mirror.frontier_v3.combat_trace"))trace(order,"OPPORTUNITY",
                    "distance="+distance+" visible="+visible+" tactical="+tacticalReady+" attack="+attack+" decision="+decision+" actor="+fighter.position()+" target="+target.position());
            if(decision==MeleeTactics.Decision.APPROACH){
                var station=order.station().orElse(null);
                if(station!=null && MeleePositions.legal(order,profile,station) && FrontierV3SemanticMovement.at(level,fighter,station)==SemanticTraversalArrival.Disposition.ARRIVED
                        && !state.combat().rejected(order,station,tick,state.bootstrap().ruleset().melee()))
                    FrontierV3CommandSubmission.submit(runtime,"combat-blocked-position",order.owner().value(),new CombatEvent.PositionBlocked(actuation,order.target(),station));
                continue;
            }
            if(!canSpend || decision!=MeleeTactics.Decision.ATTACK || !slotReady)continue;
            var approach=state.actorMovements().get(order.execution().actorId());
            if(approach!=null && !contactHandoff && !capabilities.require(order.execution()).permitsApproach(state,approach)
                    && !capabilities.require(order.execution()).permitsManeuverInterruption(state,approach,order)){
                FrontierV3CombatTrace.decision(level,fighter,target,order,attack,"MOVEMENT_CHECKPOINT",distance,separating,motion.lateral(),motion.x(),motion.z(),canSpend);continue;
            }
            var additional=attack==MeleeAttack.CIRCLE?allowedTargets.stream().filter(t->!t.equals(primaryTarget))
                .sorted(java.util.Comparator.comparing(t->t.entity().toString())).filter(t->{var e=level.getEntity(t.entity());
                    return e instanceof LivingEntity living && living.isAlive() && fighter.distanceToSqr(living)<=profile.reach()*profile.reach() && fighter.hasLineOfSight(living);})
                .limit(4).map(t->new CombatVictim(t,targetPort((LivingEntity)level.getEntity(t.entity())).identity().incarnation())).toList():java.util.List.<CombatVictim>of();
            FrontierV3CombatManeuverPreparations.cancel(runtime,actuation);
            var strike=new MeleeStrike(order.owner(),order.revision(),actuation,order.target(),order.weapon(),item.condition(),profile,attack,
                    targetPort(target).identity().incarnation(),tick+1,tick,order.profile(),additional);
            var result=FrontierV3CommandSubmission.propose(runtime,"combat-prepare",order.owner().value(),new CombatEvent.Prepared(strike));
            // Queue the exact native intent as soon as canonical publication completes.
            // Its own durable admission, not queueing, starts the visible contact clock.
            runtime.afterCommand(result,()->execute(level,runtime,strike));
            FrontierV3CombatTrace.strike(level,fighter,target,strike,"PREPARE_SUBMITTED",
                    result instanceof io.farfrontier.palemirror.frontier.v3.api.CommandResult.Pending pending?"PENDING_"+pending.reason().name()
                        :result instanceof io.farfrontier.palemirror.frontier.v3.api.CommandResult.Rejected rejected?rejected.toString()
                        :contactHandoff?"CONTACT_HANDOFF_"+result.getClass().getSimpleName():result.getClass().getSimpleName());
            trace(order,"PREPARE",result);
            }finally{if(phase==0 && !waitForStancePublication)decisions.discard(nominated.execution());}
        }
        }
        decisions.flush((owner,values)->runtime.prepareRealtimeBatch(owner,values).map(future->{
            future.whenComplete((value,failure)->runtime.enqueueResponsive(decisions,()->{
                tick(level,runtime,true);return decisions.readyExecutions().isEmpty();
            }));
            return future;
        }));
    }
    private static boolean contactDefence(ServerLevel level,FrontierV3ServerRuntime<FrontierWorldState,FrontierWorldProjection> runtime,
            FrontierWorldState state,CombatOrder order,long tick){
        if(!CombatContactDefence.permits(order,MeleeAttack.KICK)||state.combat().pending().containsKey(order.owner())
                ||state.combat().ranged().unsettled(order.owner())||state.combat().recovering(order.owner(),tick))return false;
        if(!ActorBodyAuthority.retainsPhysicalCustody(state,order.execution().actorId()))return false;
        var body=ActorBodyAuthority.current(state,order.execution().actorId());
        if(!FrontierV3ActorBodyController.readyForExecution(level,state,List.of(body)))return false;
        var actor=level.getEntity(ActorBodyId.entityId(state.bootstrap().worldId(),order.execution().actorId()));
        var opponent=level.getEntity(order.target().entity());
        if(!(actor instanceof Mob fighter)||!fighter.isAlive())return false;
        if(!(opponent instanceof LivingEntity target)||!target.isAlive()
                ||target instanceof ServerPlayer player&&(player.isCreative()||player.isSpectator())||!fighter.hasLineOfSight(target))return true;
        var item=state.inventory().items().get(order.weapon());
        if(item==null||!FrontierV3ExactItemPresentation.exactMatch(fighter.getMainHandItem(),item))return true;
        var profile=FrontierV3WeaponProfiles.read(fighter.getMainHandItem(),order.weaponSkill());
        double distance=Math.sqrt(target.getBoundingBox().distanceToSqr(fighter.getEyePosition()));
        if(distance>CombatMechanics.reach(profile,MeleeAttack.KICK)||!FrontierV3MeleeReach.clearContact(fighter,target))return true;
        var actuation=FrontierV3ActorActuation.capture(state,fighter,order.execution(),runtime::decodedState).id();
        var known=state.combat().armaments().get(order.owner());
        if(known==null||!known.matches(order)||!known.profile().equals(profile)){
            FrontierV3CommandSubmission.submit(runtime,"contact-weapon",order.owner().value(),new CombatEvent.WeaponObserved(actuation,order.weapon(),profile));
            state=runtime.decodedState().orElseThrow();
        }
        FrontierV3CombatFacing.face(fighter,target.getEyePosition());
        FrontierV3CommandSubmission.submit(runtime,"contact-stance",order.owner().value(),new CombatEvent.StanceObserved(
                new MeleeStance(actuation,order.target(),true,true,tick,Optional.empty(),CombatThreatObservation.none())));
        state=runtime.decodedState().orElseThrow();
        var current=CombatComposition.CAPABILITIES.current(state,order.execution(),tick).orElse(null);
        if(current==null||!CombatContactDefence.ready(state,current,actuation,tick))return true;
        var strike=new MeleeStrike(current.owner(),current.revision(),actuation,current.target(),current.weapon(),item.condition(),profile,MeleeAttack.KICK,
                targetPort(target).identity().incarnation(),tick+1,tick,current.profile(),List.of());
        var result=FrontierV3CommandSubmission.propose(runtime,"contact-prepare",current.owner().value(),new CombatEvent.Prepared(strike));
        runtime.afterCommand(result,()->execute(level,runtime,strike));
        FrontierV3CombatTrace.strike(level,fighter,target,strike,"PREPARE_SUBMITTED",result.getClass().getSimpleName());
        return true;
    }
    private static void execute(ServerLevel level,FrontierV3ServerRuntime<FrontierWorldState,FrontierWorldProjection> runtime,MeleeStrike strike) {
        var state=runtime.decodedState().orElseThrow();
        // Completion notifications may outlive normal retirement or a newer strike.
        if(!strike.equals(state.combat().pending().get(strike.owner())))return;
        CombatComposition.CAPABILITIES.require(strike.attacker().execution()).requirePending(state,strike);
        var actor=level.getEntity(ActorBodyId.entityId(state.bootstrap().worldId(),strike.attacker().body().actorId()));
        var opponent=level.getEntity(strike.target().entity());
        var retained=FrontierV3OperationLedger.get(level).find(FrontierV3OperationReceipt.Protocol.MELEE_ATTACK,strike.owner(),"strike-"+strike.attemptOrdinal());
        var ledger=FrontierV3OperationLedger.get(level);
        if(retained.isPresent()) {
            var prior=retained.orElseThrow(); var command=ledger.ownerCommand(prior.ticket());
            if(command.isPresent()) { FrontierV3OperationConfirmation.submitRequired(level,runtime,prior.ticket(),command.orElseThrow().consequence()); return; }
            if(prior.cancelled()) { confirmMiss(level,runtime,strike,prior.ticket()); return; }
            if(actor instanceof Mob fighter && attempt(fighter,strike)) {
                if(runtime.executionView().orElseThrow().instant().ticks()<strike.impactAt(state.bootstrap().ruleset().melee()))return;
                boolean hit=fighter.getPersistentData().getCompound(ATTEMPT).getBoolean("hit");
                FrontierV3OperationConfirmation.submitRequired(level,runtime,prior.ticket(),new CombatEvent.Completed(strike.owner(),strike.attemptOrdinal(),hit?MeleeOutcome.HIT:MeleeOutcome.MISS,
                        hit&&strike.wear()>0?strike.before().wear(strike.wear()):strike.before()));return;
            }
        }
        if(!(actor instanceof Mob fighter) || !(opponent instanceof LivingEntity target)) {
            if(retained.isEmpty()) FrontierV3CommandSubmission.submit(runtime,"combat-unattempted",strike.owner().value(),
                    new CombatEvent.Completed(strike.owner(),strike.attemptOrdinal(),MeleeOutcome.CANCELLED,strike.before()));
            else cancelUnusedOrWait(level,runtime,strike,retained.orElseThrow());
            return;
        }
        if(retained.isEmpty() && (!canActuate(state,strike) || !fighter.isAlive() || !target.isAlive()
                || targetPort(target).identity().incarnation()!=strike.targetIncarnation())) {
            FrontierV3CommandSubmission.submit(runtime,"combat-unattempted",strike.owner().value(),new CombatEvent.Completed(strike.owner(),strike.attemptOrdinal(),MeleeOutcome.CANCELLED,strike.before()));return;
        }
        boolean contactDefence=CombatComposition.CAPABILITIES.current(state,strike.attacker().execution(),runtime.executionView().orElseThrow().instant().ticks())
                .filter(o->CombatContactDefence.permits(o,strike.attack())).isPresent();
        if(!contactDefence&&withdrawForEvasion(level,runtime,state,strike,fighter,target,retained))return;
        if(retained.isEmpty()){
            var permission=CombatComposition.CAPABILITIES.current(state,strike.attacker().execution(),runtime.executionView().orElseThrow().instant().ticks());
            boolean permissionMatches=permission.filter(order->order.permitsStrike(strike.attack()) && order.target().equals(strike.target()) && order.weapon().equals(strike.weapon())).isPresent();
            if(!permissionMatches
                    || !fighter.hasLineOfSight(target)
                    || !MeleeApproach.permits(state,permission.orElseThrow(),strike.profile(),strike.attack(),Math.sqrt(target.getBoundingBox().distanceToSqr(fighter.getEyePosition())),state.bootstrap().ruleset().melee())){
                FrontierV3CombatTrace.strike(level,fighter,target,strike,"CANCELLED",
                        !permissionMatches?"PERMISSION":!fighter.hasLineOfSight(target)?"LOS":"OUTSIDE_APPROACH_ALLOWANCE");
                FrontierV3CombatPresentation.cancel(level,fighter,strike);
                FrontierV3CommandSubmission.submit(runtime,"combat-windup-cancelled",strike.owner().value(),
                        new CombatEvent.Completed(strike.owner(),strike.attemptOrdinal(),MeleeOutcome.CANCELLED,strike.before()));return;
            }

        }
        // Continuation retains the exact declaration and native incarnations admitted before the effect.
        // A respawned player or replacement body cannot become the participant of an old strike.
        List<FrontierV3MinecraftOperation.Participant> ports;
        FrontierV3OperationReceipt.Declaration declaration;
        if(retained.isPresent()) {
            declaration=retained.orElseThrow().declaration();
            ports=FrontierV3OperationParticipantLookup.current(level,declaration.participants());
            if(ports.isEmpty()) { cancelUnusedOrWait(level,runtime,strike,retained.orElseThrow()); return; }
        } else {
            var actorPort=FrontierV3OperationEntityParticipant.current(fighter,strike.attacker().body().physicalEpoch());
            var targetPort=targetPort(target);
            var participants=new ArrayList<FrontierV3MinecraftOperation.Participant>();participants.add(actorPort);participants.add(targetPort);
            for(var v:strike.additional()){
                var e=level.getEntity(v.target().entity());
                if(!(e instanceof LivingEntity living) || targetPort(living).identity().incarnation()!=v.incarnation()){
                    FrontierV3CommandSubmission.submit(runtime,"combat-area-unavailable",strike.owner().value(),new CombatEvent.Completed(strike.owner(),strike.attemptOrdinal(),MeleeOutcome.CANCELLED,strike.before()));return;
                }
                participants.add(targetPort(living));
            }
            ports=List.copyOf(participants);
            declaration=new FrontierV3OperationReceipt.Declaration(FrontierV3OperationReceipt.Protocol.MELEE_ATTACK,strike.owner(),"strike-"+strike.attemptOrdinal(),
                    strike.toString(),ports.stream().map(FrontierV3MinecraftOperation.Participant::identity).collect(java.util.stream.Collectors.toSet()));
        }
        FrontierV3CombatTrace.strike(level,fighter,target,strike,"CANONICAL_READY","PUBLISHED");
        // Native preparation begins in prepareStrike only after this intent is durable.
        // Storage waiting cannot consume the visible windup or its finite contact window.
        var result=FrontierV3MinecraftOperation.applyDeferred(level,declaration,ports,()->{
                    var current=runtime.decodedState().orElseThrow();
                    return canActuate(current,strike) && strike.equals(current.combat().pending().get(strike.owner())) && target.isAlive() && fighter.isAlive()
                            && fighter.hasLineOfSight(target)
                            && FrontierV3CombatPresentation.preparationAvailable(level,fighter,strike)
                            && CombatComposition.CAPABILITIES.current(current,strike.attacker().execution(),runtime.executionView().orElseThrow().instant().ticks())
                                .filter(order->order.permitsStrike(strike.attack()) && order.target().equals(strike.target()) && order.weapon().equals(strike.weapon())).isPresent()
                            && current.inventory().items().containsKey(strike.weapon())
                            && FrontierV3ExactItemPresentation.exactMatch(fighter.getMainHandItem(),current.inventory().items().get(strike.weapon()));
                },nativeEffect(level,fighter,target,strike,()->prepareStrike(level,runtime,fighter,target,strike),
                        ()->runtime.decodedState().orElseThrow().bootstrap().ruleset().melee(),()->{
                            var current=runtime.decodedState().orElseThrow();
                            var permission=CombatComposition.CAPABILITIES.current(current,strike.attacker().execution(),runtime.executionView().orElseThrow().instant().ticks()).orElseThrow();
                            return CombatComposition.CAPABILITIES.require(permission.execution()).areaTargets(current,permission,runtime.executionView().orElseThrow().instant().ticks());
                        },killed->{
                            var current=runtime.decodedState().orElseThrow();
                            CombatComposition.CAPABILITIES.require(strike.attacker().execution()).targetEnded(current,strike.attacker(),killed)
                                .ifPresent(fact->FrontierV3ConfirmedNativeEvent.capture(level,fact.subject(),fact.payload()));
                        }),()->attempt(fighter,strike));
        FrontierV3CombatTrace.strike(level,fighter,target,strike,"OPERATION",result.status().name());
        if(result.status()==FrontierV3MinecraftOperation.Status.WAITING_DURABILITY) {
            ledger.find(declaration).ifPresent(operation->ledger.notifyWhenDurable(operation.ticket(),
                    ()->runtime.enqueueResponsive(strike,()->{
                        execute(level,runtime,strike);
                        return !strike.equals(runtime.decodedState().orElseThrow().combat().pending().get(strike.owner()));
                    })));
        }
        if(result.pending())return;
        // A native outcome can precede a lagging logical deadline. Its positive operation
        // receipt remains authoritative and prevents another attempt while confirmation waits.
        if(result.complete() && runtime.executionView().orElseThrow().instant().ticks()<strike.impactAt(
                runtime.decodedState().orElseThrow().bootstrap().ruleset().melee()))return;
        trace(strike,"RESULT",result.status());
        if(result.complete()) {
            boolean hit=fighter.getPersistentData().getCompound(ATTEMPT).getBoolean("hit");
            var after=hit&&strike.wear()>0?strike.before().wear(strike.wear()):strike.before();
            FrontierV3OperationConfirmation.submitRequired(level,runtime,result.ticket(),new CombatEvent.Completed(strike.owner(),strike.attemptOrdinal(),hit?MeleeOutcome.HIT:MeleeOutcome.MISS,after));
        } else if(result.status()==FrontierV3MinecraftOperation.Status.NOT_APPLIED||result.status()==FrontierV3MinecraftOperation.Status.SOURCE_CHANGED) {
            FrontierV3CombatPresentation.cancel(level,fighter,strike);
            FrontierV3OperationConfirmation.submitRequired(level,runtime,result.ticket(),new CombatEvent.Completed(strike.owner(),strike.attemptOrdinal(),MeleeOutcome.CANCELLED,strike.before()));
        }
    }
    /** Shared native effect for legacy and independently persisted combat intents.
     * The caller owns permission and durable confirmation; these mechanics have one executor.
     */
    static FrontierV3NativeEffect nativeEffect(ServerLevel level,Mob fighter,LivingEntity target,MeleeStrike strike,
            java.util.function.Supplier<FrontierV3NativeEffect.Admission> preparation,
            java.util.function.Supplier<MeleeRules> rules,java.util.function.Supplier<Set<CombatTarget>> allowed,
            java.util.function.Consumer<CombatTarget> killed){
        return new FrontierV3NativeEffect(preparation,()->{
            boolean hit=applyDeclaredImpact(level,fighter,target,strike,rules.get(),allowed.get(),killed);
            var receipt=new CompoundTag();receipt.putString("owner",strike.owner().value());
            receipt.putLong("ordinal",strike.attemptOrdinal());receipt.putBoolean("hit",hit);
            fighter.getPersistentData().put(ATTEMPT,receipt);
            return FrontierV3NativeEffect.Outcome.APPLIED;
        });
    }
    /** Read only this exact native attempt; absence is never proof that no damage happened. */
    static Optional<MeleeOutcome> observedOutcome(Mob body,MeleeStrike strike){
        return attempt(body,strike)?Optional.of(body.getPersistentData().getCompound(ATTEMPT).getBoolean("hit")?MeleeOutcome.HIT:MeleeOutcome.MISS):Optional.empty();
    }
    /** Every area participant was declared before durable admission. Current permission may revoke a secondary target. */
    static boolean applyDeclaredImpact(ServerLevel level,Mob fighter,LivingEntity primary,MeleeStrike strike,MeleeRules rules,
            Set<CombatTarget> allowed,java.util.function.Consumer<CombatTarget> killed){
        boolean hit=applyImpact(level,fighter,primary,strike,rules);
        if(hit && !primary.isAlive())killed.accept(strike.target());
        for(var victim:strike.additional()){
            var other=level.getEntity(victim.target().entity());
            if(other instanceof LivingEntity living && living.isAlive() && targetPort(living).identity().incarnation()==victim.incarnation() && allowed.contains(victim.target())){
                boolean applied=applyImpact(level,fighter,living,strike,rules);hit|=applied;
                if(applied && !living.isAlive())killed.accept(victim.target());
            }
        }
        return hit;
    }
    /** The transaction's actual native effect: approach latitude can never extend damage reach. */
    static boolean applyImpact(ServerLevel level,Mob fighter,LivingEntity target,MeleeStrike strike,MeleeRules rules){
        boolean inReach=Math.sqrt(target.getBoundingBox().distanceToSqr(fighter.getEyePosition()))<=CombatMechanics.reach(strike.profile(),strike.attack());
        boolean clear=inReach && FrontierV3MeleeReach.clearContact(fighter,target);
        boolean window=FrontierV3CombatPresentation.strikeWindow(level,fighter,strike,rules);
        boolean arc=FrontierV3CombatPresentation.strikeArc(fighter,target,strike,rules);
        boolean contact=inReach && clear && window && arc;
        FrontierV3CombatPresentation.impact(level,fighter,strike,target);
        fighter.swing(InteractionHand.MAIN_HAND);
        var source=fighter.damageSources().mobAttack(fighter);
        float damage=contact?EnchantmentHelper.modifyDamage(level,fighter.getMainHandItem(),target,source,(float)CombatMechanics.damage(strike.actorProfile(),strike.profile(),strike.attack())):0;
        float health=target.getHealth();boolean hit=contact && target.hurt(source,damage);
        if(Boolean.getBoolean("pale_mirror.frontier_v3.combat_trace"))trace(strike,"NATIVE_HIT","hit="+hit+" health="+health+"->"+target.getHealth());
        FrontierV3CombatTrace.strike(level,fighter,target,strike,hit?"HIT":"MISS",
                !inReach?"OUT_OF_REACH":!clear?"BODY_BLOCKED":!window?"WINDOW_CLOSED":!arc?"OUTSIDE_ARC":hit?"DAMAGE_APPLIED":"NATIVE_DAMAGE_REFUSED");
        if(hit){
            if(strike.wear()>0)fighter.getMainHandItem().setDamageValue(strike.before().damage()+strike.wear());
            double knockback=CombatMechanics.knockback(strike.actorProfile(),strike.attack());
            if(knockback>0)target.knockback(knockback,fighter.getX()-target.getX(),fighter.getZ()-target.getZ());
            EnchantmentHelper.doPostAttackEffects(level,target,source);fighter.setLastHurtMob(target);
        }
        return hit;
    }
    private static FrontierV3NativeEffect.Admission prepareStrike(ServerLevel level,FrontierV3ServerRuntime<FrontierWorldState,FrontierWorldProjection> runtime,
            Mob fighter,LivingEntity target,MeleeStrike strike){
        var state=runtime.decodedState().orElseThrow();var rules=state.bootstrap().ruleset().melee();
        var admission=prepareImpact(level,fighter,target,strike,rules,runtime.executionView().orElseThrow().instant().ticks());
        if(FrontierV3CombatPresentation.preparationRetained(level,fighter,strike))
            FrontierV3MeleeGuidance.observe(level,state,runtime,fighter,target,strike,
                    FrontierV3CombatPresentation.track(level,fighter,strike,rules,target),runtime.executionView().orElseThrow().instant().ticks());
        FrontierV3CombatTrace.strike(level,fighter,target,strike,"ADMISSION",admission.waitingFor().orElse("READY"));
        return admission;
    }
    /** Runs only after durable intent, before spending the operation's live attempt. */
    static FrontierV3NativeEffect.Admission prepareImpact(ServerLevel level,Mob fighter,LivingEntity target,
            MeleeStrike strike,MeleeRules rules,long canonicalTick){
        fighter.getLookControl().setLookAt(target,30,30);
        // Canonical intent and native operation are durable before this callback.
        // One native warning owns preparation; logical clock catch-up is not a second windup.
        // A retained cue is never restarted.
        long started=FrontierV3CombatPresentation.start(level,fighter,strike,rules,target);
        FrontierV3CombatPresentation.track(level,fighter,strike,rules,target);
        // Journal admission cannot consume the visible contact window.
        if(level.getGameTime()-started<strike.timing(rules).preparationTicks())
            return FrontierV3NativeEffect.Admission.waiting("MELEE_WINDUP");
        if(level.getGameTime()-started>=strike.timing(rules).preparationTicks()+strike.timing(rules).activeTicks())
            return FrontierV3NativeEffect.Admission.READY; // finite observed whiff, still no damage without contact
        if(!FrontierV3MeleeReach.contains(fighter,target,strike.profile())
                || !FrontierV3CombatPresentation.strikeWindow(level,fighter,strike,rules)
                || !FrontierV3CombatPresentation.strikeArc(fighter,target,strike,rules))
            return FrontierV3NativeEffect.Admission.waiting("MELEE_CONTACT_WINDOW");
        return FrontierV3NativeEffect.Admission.READY;
    }
    private static void trace(MeleeStrike strike,String reason,Object detail){
        if(Boolean.getBoolean("pale_mirror.frontier_v3.combat_trace"))io.farfrontier.palemirror.PaleMirrorMod.LOGGER.info(
                "PMV3_MELEE actor={} owner={} ordinal={} reason={} detail={}",strike.attacker().execution().actorId().value(),strike.owner().value(),strike.attemptOrdinal(),reason,detail);
    }
    /** Opt-in bounded native diagnosis; never changes admission or persists another combat state. */
    private static void trace(CombatOrder order,String reason,Object detail){
        if(Boolean.getBoolean("pale_mirror.frontier_v3.combat_trace"))io.farfrontier.palemirror.PaleMirrorMod.LOGGER.info(
                "PMV3_MELEE actor={} owner={} reason={} detail={}",order.execution().actorId().value(),order.owner().value(),reason,detail);
    }
    record ObservedMotion(double x,double z,double separating,double lateral) { }
    static ObservedMotion observedMotion(Mob fighter,LivingEntity target,ActorActuationId observer,boolean visible,int interval){
        var motion=FrontierV3CombatTargetMotion.observe(fighter,target,observer,visible,interval);
        return new ObservedMotion(motion.x(),motion.z(),motion.separating(),motion.lateral());
    }

    /** Only an already visible native swing aimed toward this body can invite a dodge. */
    static boolean threateningSwing(Mob fighter,LivingEntity target,MeleeRules rules){
        return target.swinging && target.swingTime>=0
                && Math.sqrt(fighter.getBoundingBox().distanceToSqr(target.getEyePosition()))<=rules.maneuvers().hurtGapMicros()/1_000_000.0
                && target.getLookAngle().normalize().dot(fighter.getBoundingBox().getCenter().subtract(target.getEyePosition()).normalize())
                    >=Math.cos(Math.toRadians(rules.engagements().quickTurnDegrees()));
    }
    static FrontierV3MinecraftOperation.Participant targetPort(LivingEntity target) {
        return target instanceof ServerPlayer player?FrontierV3OperationPlayers.currentHealth(player):FrontierV3OperationEntityParticipant.nativeObject(target);
    }
    /** A reversible preparation may yield only after its unused journal authority is withdrawn. */
    private static boolean withdrawForEvasion(ServerLevel level,FrontierV3ServerRuntime<FrontierWorldState,FrontierWorldProjection> runtime,
            FrontierWorldState state,MeleeStrike strike,Mob fighter,LivingEntity target,java.util.Optional<FrontierV3OperationReceipt> retained){
        var tick=runtime.executionView().orElseThrow().instant().ticks();
        var order=CombatComposition.CAPABILITIES.current(state,strike.attacker().execution(),tick).orElse(null);
        if(order==null || !order.target().equals(strike.target()) || !order.weapon().equals(strike.weapon())
                || !fighter.hasLineOfSight(target) || !FrontierV3CombatPresentation.reversiblePreparation(level,fighter,strike,state.bootstrap().ruleset().melee()))return false;
        var capability=CombatComposition.CAPABILITIES.require(order.execution());
        var memory=MeleeDuelPolicy.memory(state,order,tick,capability);
        if(memory.signal()<=memory.withdrawnThrough())return false;
        double distance=Math.sqrt(target.getBoundingBox().distanceToSqr(fighter.getEyePosition()));
        var facts=new MeleeManeuvers.Facts(distance,0,threateningSwing(fighter,target,state.bootstrap().ruleset().melee()));
        var lateral=MeleeDuelPolicy.lateral(state,order,facts,tick,capability);
        if(lateral.isEmpty())return false;
        var origin=FrontierV3SupportedBodyCapture.observe(level,fighter);if(origin.isEmpty())return false;
        if(!FrontierV3CombatManeuverPreparations.evasionReady(level,runtime,order,strike,origin.orElseThrow().supportingSurface(),
                facts,targetPort(target).identity().incarnation()))return false;
        var declaration=retained.map(FrontierV3OperationReceipt::declaration).orElseGet(()->{
            var actorPort=FrontierV3OperationEntityParticipant.current(fighter,strike.attacker().body().physicalEpoch());
            var targetPort=targetPort(target);
            return new FrontierV3OperationReceipt.Declaration(FrontierV3OperationReceipt.Protocol.MELEE_ATTACK,strike.owner(),
                    "strike-"+strike.attemptOrdinal(),strike.toString(),java.util.Set.of(actorPort.identity(),targetPort.identity()));
        });
        var cancelled=withdrawPreparation(level,fighter,strike,state.bootstrap().ruleset().melee(),declaration);
        if(cancelled.isEmpty())return false;
        FrontierV3CombatTrace.strike(level,fighter,target,strike,"CANCELLED","TACTICAL_EVASION");
        confirmMiss(level,runtime,strike,cancelled.orElseThrow().ticket());
        FrontierV3CombatManeuverPreparations.cancel(runtime,strike.attacker());
        return true;
    }
    /** Phase alone is insufficient: only a positive unused-operation cancellation withdraws damage authority. */
    static java.util.Optional<FrontierV3OperationReceipt> withdrawPreparation(ServerLevel level,Mob fighter,MeleeStrike strike,MeleeRules rules,
            FrontierV3OperationReceipt.Declaration declaration){
        if(declaration.protocol()!=FrontierV3OperationReceipt.Protocol.MELEE_ATTACK || !declaration.owner().equals(strike.owner())
                || !declaration.operation().equals("strike-"+strike.attemptOrdinal()) || !declaration.fingerprint().equals(strike.toString()))
            throw new IllegalArgumentException("withdrawal lost its exact melee declaration");
        if(!FrontierV3CombatPresentation.reversiblePreparation(level,fighter,strike,rules))return java.util.Optional.empty();
        var cancelled=FrontierV3MinecraftOperation.cancelUnattemptedDeferred(level,declaration);
        if(cancelled.isPresent())FrontierV3CombatPresentation.cancel(level,fighter,strike);
        return cancelled;
    }
    private static void confirmMiss(ServerLevel level, FrontierV3ServerRuntime<FrontierWorldState,FrontierWorldProjection> runtime,
            MeleeStrike strike, UUID ticket) {
        FrontierV3OperationConfirmation.submitRequired(level,runtime,ticket,
                new CombatEvent.Completed(strike.owner(),strike.attemptOrdinal(),MeleeOutcome.CANCELLED,strike.before()));
    }
    private static void cancelUnusedOrWait(ServerLevel level, FrontierV3ServerRuntime<FrontierWorldState,FrontierWorldProjection> runtime,
            MeleeStrike strike, FrontierV3OperationReceipt retained) {
        var cancelled=FrontierV3MinecraftOperation.cancelUnattempted(level,retained.declaration());
        if(cancelled.isPresent()) confirmMiss(level,runtime,strike,cancelled.orElseThrow().ticket());
        // An attempted effect without complete native receipts remains a visible local recovery case.
    }
    private static boolean canActuate(FrontierWorldState state,MeleeStrike strike) {
        try { ActorBodyAuthority.requireActuation(state,strike.attacker()); return true; }
        catch(IllegalArgumentException retired) { return false; }
    }
    private static boolean attempt(Mob body,MeleeStrike strike){
        var receipt=body.getPersistentData().getCompound(ATTEMPT);
        return receipt.getString("owner").equals(strike.owner().value())&&receipt.getLong("ordinal")==strike.attemptOrdinal();
    }
    private FrontierV3CombatExecutor(){}
}
