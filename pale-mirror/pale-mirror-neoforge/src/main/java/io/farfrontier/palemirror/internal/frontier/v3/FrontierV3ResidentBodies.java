package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.ChunkPos;
import org.apache.pekko.actor.typed.ActorSystem;

/** Native consumers of independent body publications. Uses the existing body
 * controller, physical journal and ambient service's bounded probe allowance.
 * This directory has no canonical population, activity or resource state.
 */
final class FrontierV3ResidentBodies {
    interface Resources {
        String diagnostic(ServerLevel level, SubjectId actor);
        void bindReady(java.util.function.Consumer<SubjectId> ready);
        SubjectId pollReadyActor();
        List<CanonicalOwnerId> capture(ServerLevel level, Mob body, ActorBodyDied death);
        FrontierV3NativeEffect.Admission prepareBirth(ServerLevel level, Mob body, SubjectId actor);
        boolean departureReady(ResidentAuthorityState authority, FrontierV3ActorBodyDeparture departure);
        void beforeNativeDeath(Mob body, List<CanonicalOwnerId> owners);
        boolean settled(ServerLevel level, ActorBodyDied death, FrontierV3OperationReceipt operation, FrontierV3BodyResourceSnapshot snapshot);
        boolean released(FrontierV3OperationReceipt operation,FrontierV3BodyResourceSnapshot snapshot);
    }
    private final Resources resources;
    private final java.util.function.BiPredicate<SubjectId, SurfaceAnchor> supportAdmission;
    private final FrontierBootstrap bootstrap;
    private final Runnable ready;
    private final Map<SubjectId, Body> byActor;
    private final List<Body> ordered;
    private int cursor;
    private final java.util.concurrent.ConcurrentLinkedQueue<SubjectId> continuations=new java.util.concurrent.ConcurrentLinkedQueue<>();
    private final Set<SubjectId> continuationQueued=java.util.concurrent.ConcurrentHashMap.newKeySet();
    private final java.util.concurrent.ConcurrentLinkedQueue<SubjectId> fatalities = new java.util.concurrent.ConcurrentLinkedQueue<>();
    private final Set<SubjectId> fatalityQueued = java.util.concurrent.ConcurrentHashMap.newKeySet();
    private final FrontierV3DueQueue<SubjectId> travelDeadlines = new FrontierV3DueQueue<>(Comparator.naturalOrder());
    private int continuationTurn;
    private static final class Body {
        final FrontierV3ResidentOwners.ResidentHandle resident;
        final FrontierV3OwnedBodyConfirmation confirmation;
        final FrontierV3OwnedBodyTravel travel;
        final FrontierV3OwnedVitality vitality;
        final FrontierV3OwnedBodyPlacement placement;
        final FrontierV3OwnedActorHandoff handoff;
        Throwable conflict;
        volatile boolean fatality;
        Body(FrontierV3ResidentOwners.ResidentHandle resident, ActorSystem<?> system, Runnable ready,
                Runnable observationReady, java.util.function.LongConsumer travelDue, FrontierV3OwnedBodyTravel.Source motion,
                WorldBounds bounds, java.util.function.Predicate<ActorBodyOwnerState> supportAdmission) {
            this.resident = resident; confirmation = new FrontierV3OwnedBodyConfirmation(resident, system, ready, observationReady, bounds, supportAdmission);
            vitality = new FrontierV3OwnedVitality(resident, confirmation, motion);
            travel = new FrontierV3OwnedBodyTravel(resident, confirmation, motion, ready, travelDue);
            placement = new FrontierV3OwnedBodyPlacement(resident, ready);
            handoff = new FrontierV3OwnedActorHandoff(resident.bodyId(), resident.authority(), system, () -> {
                if (confirmation.pending() || confirmation.pinned()) return Optional.empty();
                return resident.authorityView().flatMap(authority -> confirmation.published()
                        .map(body -> new FrontierV3OwnedActorHandoff.Access(authority.state(), body)));
            }, ready, java.time.Duration.ofSeconds(3));
        }
    }
    FrontierV3ResidentBodies(FrontierBootstrap bootstrap,
            Map<SubjectId, FrontierV3ResidentOwners.ResidentHandle> residents, ActorSystem<?> system, Runnable ready, Resources resources, FrontierV3OwnedBodyTravel.Source motion,
            java.util.function.Predicate<ActorBodyOwnerState> bodySupportAdmission, java.util.function.BiPredicate<SubjectId, SurfaceAnchor> supportAdmission) {
        this.supportAdmission = Objects.requireNonNull(supportAdmission);
        this.resources = Objects.requireNonNull(resources); this.bootstrap = Objects.requireNonNull(bootstrap); this.ready = Objects.requireNonNull(ready);
        var entries = new LinkedHashMap<SubjectId, Body>();
        residents.entrySet().stream().sorted(Map.Entry.comparingByKey()).forEach(entry ->
                entries.put(entry.getKey(), new Body(entry.getValue(), system, () -> wake(entry.getKey()), ready,
                        tick -> travelDeadlines.schedule(entry.getKey(), tick), motion, bootstrap.bounds(), bodySupportAdmission)));
        byActor = Map.copyOf(entries); ordered = List.copyOf(entries.values());
        resources.bindReady(this::wake);
    }
    /** Includes accepted and sent transitions, even before the directory receives their publication. */
    boolean supportUnavailable(ServerLevel level, BlockPosition source, long tick, CanonicalOwnerId consumer, Runnable ready) {
        boolean physical = FrontierV3MinecraftBlockExtraction.supportsActor(level, source);
        for (var body : ordered) if (body.resident.failed() || body.conflict != null || body.confirmation.retainsSupport(source, tick)) {
            body.resident.onSupportChange(consumer, ready);
            if (!body.confirmation.retainsSupport(source, tick)) ready.run();
            return true;
        }
        return physical;
    }
    private void wake(SubjectId actor) {
        var body = byActor.get(actor);
        if(body == null)throw new IllegalArgumentException("foreign body continuation address");
        if (body.fatality) { if (fatalityQueued.add(actor)) fatalities.offer(actor); }
        else if(continuationQueued.add(actor))continuations.offer(actor);
        ready.run();
    }
    Optional<ActorBodyState> state(SubjectId actor) {
        var body = byActor.get(actor);
        return body == null ? Optional.empty() : body.confirmation.published().map(ActorBodyOwnerState::body);
    }
    private CommandId command(String kind, SubjectId actor, long... generations) {
        var path = new StringBuilder(kind).append(':').append(ActorBodyId.entityId(bootstrap.worldId(), actor));
        for (long generation : generations) path.append('/').append(generation);
        return new CommandId(path.toString());
    }
    /** Routine position acknowledgements do not pin motion. Native consequences and handoffs do. */
    boolean courtesyReady(SubjectId actor) {
        var body = byActor.get(actor);
        return body != null && !body.fatality && body.conflict == null && !body.resident.failed()
                && !body.confirmation.pinned() && body.confirmation.failure().isEmpty();
    }
    boolean owns(SubjectId actor) { return byActor.containsKey(actor); }
    boolean holdsAttachedDeath(ServerLevel level, Entity entity, SubjectId actor) {
        var body = byActor.get(actor);
        return body != null && body.resident.declaration().attachedStorage().isPresent()
                && state(actor).filter(value -> FrontierV3ActorBodyRecognition.recorded(level, value, entity)).isPresent()
                && FrontierV3BodyFatalityOperation.holdsActor(level, actor);
    }
    boolean rejectRetiredJoin(ServerLevel level, Entity entity) {
        var declaration = FrontierV3ActorCarrierComposition.declaredBy(entity).orElse(null);
        return declaration != null && state(declaration.actorId())
                .filter(value -> FrontierV3StoredBodyDeparture.rejectRetired(level, value, entity)).isPresent();
    }
    /** Reads owner publications and native evidence without polling, waking or reconciling them. */
    String diagnostic(ServerLevel level, SubjectId actor) {
        var body = byActor.get(actor);
        var published = body == null ? Optional.<ActorBodyOwnerState>empty() : body.confirmation.published();
        if (published.isEmpty()) return FrontierV3ServerDiagnostic.base(level, "actor", actor.value(), bootstrap.worldId()) + ",\"status\":\"owner_recovering\"}";
        var owner = published.orElseThrow(); var state = owner.body(); var location = state.location();
        var binding = state.recovery().current().get(ActorBodyId.recoveryBindingId(actor));
        var tombstone = state.recovery().tombstones().get(ActorBodyId.recoveryBindingId(actor));
        var entityId = ActorBodyId.entityId(bootstrap.worldId(), actor);
        var nativeBody = level.getEntity(entityId);
        var authority = body.resident.authorityView();
        var ledger = FrontierV3AmbientCarrierLedger.get(level, bootstrap.worldId());
        return FrontierV3ServerDiagnostic.base(level, "actor", actor.value(), bootstrap.worldId())
                + ",\"status\":\"" + (body.conflict != null || body.resident.failed() ? "conflict" : "ok")
                + "\",\"ownership\":\"PEKKO_PERSISTENT\",\"actorKind\":\"" + location.kind()
                + "\",\"owner\":\"" + FrontierV3ServerDiagnostic.quote(body.resident.declaration().settlementId().value())
                + "\",\"name\":\"" + FrontierV3ServerDiagnostic.quote(ResidentNames.create(bootstrap.seed(), actor))
                + "\",\"life\":\"" + location.condition().status() + "\",\"healthRaw\":" + location.condition().health().raw()
                + ",\"position\":" + FrontierV3ServerDiagnostic.position(location.body())
                + ",\"bodySequence\":" + owner.sequence() + ",\"bodyEpoch\":"
                + (binding != null ? binding.authorityEpoch() : tombstone != null ? tombstone.retiredEpoch() : 0)
                + ",\"bodyPhase\":\"" + (binding != null ? binding.phase().name() : tombstone != null ? "RETIRED" : "UNMATERIALIZED")
                + "\",\"bodyRetirement\":\"" + (tombstone == null ? "NONE" : tombstone.disposition().name())
                + "\",\"entityUuid\":\"" + entityId + "\",\"nativePresent\":" + (nativeBody != null)
                + ",\"nativeRecorded\":" + (nativeBody != null && FrontierV3ActorBodyRecognition.recorded(level, state, nativeBody))
                + ",\"nativeHealth\":" + (nativeBody instanceof Mob mob ? Float.toString(mob.getHealth()) : "null")
                + (nativeBody instanceof Mob mob ? FrontierV3NavigationDiagnosticJson.fragment(FrontierV3MinecraftGoalNavigation.observation(mob)) : "")
                + ",\"physicalAdmission\":{\"entityUuid\":\"" + entityId + "\",\"status\":\""
                + (nativeBody == null ? "NOT_INDEXED" : "INDEXED") + "\",\"pending\":"
                + (binding != null && binding.phase() == FencedRecoveryPhase.PREPARED)
                + ",\"placement\":" + FrontierV3ServerDiagnostic.position(location.body())
                + ",\"observedExact\":" + (nativeBody == null ? "null" : "{\"x\":" + nativeBody.getX()
                    + ",\"y\":" + nativeBody.getY() + ",\"z\":" + nativeBody.getZ() + "}") + "}"
                + ",\"bodyColdGate\":\"" + FrontierV3ServerDiagnostic.quote(body.travel.diagnostic()) + "\""
                + ",\"bodyColdRoute\":" + new com.google.gson.Gson().toJson(body.travel.routeDiagnostic())
                + ",\"bodyColdTravel\":" + owner.travel().isPresent()
                + ",\"bodyTravelKind\":\"" + owner.travel().map(value->value.journey().getClass().getSimpleName()).orElse("NONE") + "\""
                + ",\"bodyWater\":" + owner.travel().map(value->value.journey())
                        .filter(io.farfrontier.palemirror.frontier.v3.model.navigation.WaterJourney.class::isInstance)
                        .map(io.farfrontier.palemirror.frontier.v3.model.navigation.WaterJourney.class::cast)
                        .map(water->new com.google.gson.Gson().toJson(Map.of("crossing",water.crossing(),"target",water.targetShore(),
                                "order",water.order(),"nativeClockPaused",water.physicalPoint().isPresent()))).orElse("null")
                + ",\"bodyColdArrivalTick\":" + owner.travel().map(value -> value.journey().arrivalTick()).orElse(-1L)
                + ",\"bodyColdProjectedPose\":" + owner.travel().map(value -> new com.google.gson.Gson()
                        .toJson(value.journey().pointAt(level.getGameTime()))).orElse("null")
                + resources.diagnostic(level, actor)
                + ",\"bodyFatalityPending\":" + FrontierV3BodyFatalityOperation.holdsActor(level, actor)
                + ",\"birthOwnerPending\":" + ledger.bodyOperation(actor).isPresent()
                + ",\"durabilityPending\":" + body.confirmation.pending()
                + ",\"bodyNativeConsequencePinned\":" + body.confirmation.pinned()
                + ",\"durabilityUnavailable\":" + body.confirmation.failure().isPresent()
                + ",\"departurePending\":" + ledger.hasBodyDeparture(actor)
                + ",\"bodyDepartureSaved\":" + ledger.bodyDeparture(actor).filter(ledger::savedBodyDeparture).isPresent()
                + ",\"bodyDepartureConflict\":" + ledger.hasDepartureConflict(actor)
                + ",\"bodyReturnRead\":" + ledger.returnRead(actor)
                + ",\"authorityRecovered\":" + authority.isPresent()
                + ",\"authorityDead\":" + authority.map(value -> value.state().death().isPresent()).orElse(false)
                + authority.flatMap(value -> value.state().pending()).map(pending ->
                    ",\"authorityHandoff\":{\"change\":\"" + pending.change().getClass().getSimpleName()
                    + "\",\"activityReady\":" + pending.activityReady() + ",\"physicalReady\":" + pending.physicalReady()
                    + ",\"resumeReady\":" + pending.resumeReady() + "}").orElse("")
                + (FrontierV3PersistentHosts.security(level) == null ? "" : FrontierV3PersistentHosts.security(level).actorDiagnostic(level, actor)) + "}";
    }
    String diagnostic(ServerLevel level) {
        long indexed = ordered.stream().filter(body -> level.getEntity(ActorBodyId.entityId(bootstrap.worldId(),
                body.resident.declaration().id())) != null).count();
        long conflicts = ordered.stream().filter(body -> body.conflict != null).count();
        long running = ordered.stream().map(body -> body.confirmation.published()).flatMap(Optional::stream)
                .filter(value -> value.body().recovery().current().values().stream().anyMatch(binding -> binding.phase() == FencedRecoveryPhase.RUNNING)).count();
        long dead = ordered.stream().map(body -> body.confirmation.published()).flatMap(Optional::stream)
                .filter(value -> value.body().location().condition().status() == ActorLifeStatus.DEAD).count();
        return "bodyOwnersRunning=" + running + " bodyOwnersDead=" + dead + " nativeBodies=" + indexed + " bodyConflicts=" + conflicts;
    }
    int advance(ServerLevel level, FrontierV3ResidentEnvironment environment,
            FrontierV3PhysicalTransitionBudget budget, int maximum) {
        FrontierV3BodyStoredRecovery.progressIndependent(level, environment);
        if(maximum<1 || ordered.isEmpty())return 0;
        for (int i = 0; i < maximum && travelDeadlines.ready(level.getGameTime()); i++)
            wake(travelDeadlines.poll(level.getGameTime()).orElseThrow());
        for(int i=0;i<maximum;i++) {var actor=resources.pollReadyActor();if(actor==null)break;wake(actor);}
        int count=0,audits=0;var served=new HashSet<SubjectId>();
        // Retain background progress even during sustained fatality work.
        if(budget.tryStart()) {
            var body=ordered.get(cursor);cursor=(cursor+1)%ordered.size();audits++;count++;
            served.add(body.resident.declaration().id());advanceOne(level,environment,body);
        }
        count += resumeReady(level, environment, budget, maximum - count, served);
        while(count<maximum && audits<ordered.size() && budget.tryStart()) {
            var body=ordered.get(cursor);cursor=(cursor+1)%ordered.size();audits++;
            if(!served.add(body.resident.declaration().id()))continue;
            count++;advanceOne(level,environment,body);
        }
        return count;
    }
    /** Ready callbacks may resume finite operations within the existing native
     * turn budget. They never start another census or passive position audit. */
    void resumeReady(ServerLevel level, FrontierV3ResidentEnvironment environment,
            FrontierV3PhysicalTransitionBudget budget) {
        for (int i = 0; i < 8; i++) { var actor = resources.pollReadyActor(); if (actor == null) break; wake(actor); }
        resumeReady(level, environment, budget, 8, new HashSet<>());
    }
    private int resumeReady(ServerLevel level, FrontierV3ResidentEnvironment environment,
            FrontierV3PhysicalTransitionBudget budget, int maximum, Set<SubjectId> served) {
        int count = 0;
        int readyCount=Math.min(Math.min(8,maximum),continuationQueued.size() + fatalityQueued.size());
        for(int i=0;i<readyCount && budget.tryStart();i++) {
            // Keep the ordinary share across callbacks: a time budget may end
            // before the final slot of a batch, even on every successive pass.
            boolean ordinaryTurn = continuationTurn == 7;
            continuationTurn = (continuationTurn + 1) % 8;
            var actor = ordinaryTurn ? null : fatalities.poll();
            if (actor != null) fatalityQueued.remove(actor);
            else {
                actor = continuations.poll();
                if (actor != null) continuationQueued.remove(actor);
                else { actor = fatalities.poll(); if (actor != null) fatalityQueued.remove(actor); }
            }
            if(actor==null)break;
            var body=byActor.get(actor);
            if(!served.add(actor)){wake(actor);continue;}
            count++;advanceOne(level,environment,body);
        }
        return count;
    }
    private void advanceOne(ServerLevel level,FrontierV3ResidentEnvironment environment,Body body) {
        if(body.conflict!=null || body.resident.failed())return;
        try {advance(level,environment,body);}
        catch(RuntimeException conflict) {
            body.conflict=conflict;
            io.farfrontier.palemirror.PaleMirrorMod.LOGGER.error("PMV3_OWNED_BODY_CONFLICT actor={}",body.resident.declaration().id(),conflict);
        }
    }
    private void advance(ServerLevel level, FrontierV3ResidentEnvironment environment, Body body) {
        var owner = body.confirmation.current().orElse(null);
        if (owner == null || body.confirmation.waiting()) return;
        body.handoff.advance(level);
        var state = owner.body(); var actor = state.owner().subject();
        var ledger = FrontierV3AmbientCarrierLedger.get(level, bootstrap.worldId());
        var currentBody = state.recovery().current().get(ActorBodyId.recoveryBindingId(actor));
        var retiredBody = state.recovery().tombstones().get(ActorBodyId.recoveryBindingId(actor));
        long physicalEpoch = currentBody != null ? currentBody.authorityEpoch() : retiredBody != null ? retiredBody.retiredEpoch() : 0L;
        if(physicalEpoch>0) {
            var operations=FrontierV3OperationLedger.get(level);
            var key=bootstrap.worldId().value()+"/epoch:"+physicalEpoch+"/residence:"+ledger.bodyResidence(actor);
            operations.find(FrontierV3OperationReceipt.Protocol.BODY_DEPARTURE,actor,key).filter(FrontierV3OperationReceipt::ownerClosed).ifPresent(closed->{
                operations.retire(closed.ticket());operations.setDirty();
            });
            if(FrontierV3OperationConfirmation.resumeBound(level,body.confirmation,FrontierV3OperationReceipt.Protocol.BODY_DEPARTURE,actor,key,() -> wake(actor)))return;
        }
        if (state.recovery().current().isEmpty() && state.recovery().tombstones().isEmpty() && state.recovery().retiredEpochFloor()==0
                && ledger.firstAdmission(actor).filter(permission -> permission.attemptGeneration() > 0).isPresent())
            throw new IllegalStateException("native body history outlived its PostgreSQL owner history");
        FrontierV3BodyOperationIntegration.recover(level, bootstrap.worldId(), Optional.of(state.location()), ledger, actor);
        // A birth already observed before the native death keeps its own exact
        // consequence until closure. Never require a dead carrier to become alive.
        var admission = ledger.bodyOperation(actor).orElse(null);
        if (admission != null && state.recovery().current().get(ActorBodyId.recoveryBindingId(actor)) != null) {
            var operations = FrontierV3OperationLedger.get(level);
            // Retirement can remove the row before its forced receipt is ready.
            // The integration above owns that retained link and missing-history diagnosis.
            if (operations.find(admission.operation().ticket()).isEmpty()) return;
            var retained = operations.ownerCommand(admission.operation().ticket()).orElse(null);
            if (retained != null && retained.consequence() instanceof ActorBodyPresent) {
                FrontierV3OperationConfirmation.submitRecovery(level, body.confirmation, admission.operation().ticket(), retained.consequence(), () -> wake(actor));
                return;
            }
        }
        if (fatality(level, body, state) || state.location().condition().status() != ActorLifeStatus.ALIVE) return;
        var indexed = level.getEntity(ActorBodyId.entityId(bootstrap.worldId(), actor));
        if (indexed != null) {
            body.placement.clear();
            if (!(indexed instanceof Mob nativeBody) || !join(level, indexed))
                throw new IllegalStateException("indexed independent body failed exact ownership proof");
            // Vanilla may retain an indexed body in its non-ticking visible halo.
            // Use the common native store/unload protocol before considering COLD
            // custody; neither an inactive scene nor an unindexed UUID is absence.
            if (nativeBody.isAlive() && currentBody != null
                    && (currentBody.phase() == FencedRecoveryPhase.RUNNING || currentBody.phase() == FencedRecoveryPhase.AMBIGUOUS)
                    && !body.confirmation.pinned() && ledger.bodyOperation(actor).isEmpty()
                    && ledger.currentBodyResidence(actor, nativeBody.getPersistentData().getLong(FrontierV3ActorBodyController.RESIDENCE_KEY))
                    && FrontierV3NativeBodyResidence.reconcile(level, nativeBody)) {
                io.farfrontier.palemirror.PaleMirrorMod.LOGGER.info("PMV3_BODY_RESIDENCY_DRAIN actor={} epoch={} column={} reason=NATIVE_INACTIVE_ENTITY_COLUMN",
                        actor.value(), currentBody.authorityEpoch(), nativeBody.chunkPosition());
                return;
            }
            if (body.vitality.advance(level, nativeBody)) return;
            if(body.travel.advanceNative(level,environment,nativeBody)){observe(level,body,state,nativeBody);return;}
            observe(level, body, state, nativeBody); return;
        }
        if(currentBody!=null && currentBody.phase()==FencedRecoveryPhase.PREPARED
                && !FrontierV3SceneDemand.observe(level,state.location()).active()) {
            var unused=FrontierV3BodyInsertionPermit.get(level,bootstrap.worldId(),actor);
            if(unused!=null){FrontierV3BodyInsertionPermit.reject(level,ledger,unused);return;}
            var id=new ActorBodyId(actor,currentBody.authorityEpoch());
            if(!FrontierV3OperationLedger.get(level).hasOpenEntity(ActorBodyId.entityId(bootstrap.worldId(),actor))
                    && FrontierV3ActorBodyCustody.unstartedEvidence(id,state.location().kind(),ActorBodyId.entityId(bootstrap.worldId(),actor),
                        ledger.firstAdmission(actor),ledger.inactiveCarrier(actor),ledger.pendingAdoption(actor).isPresent() || ledger.bodyOperation(actor).isPresent() || ledger.hasDepartureConflict(actor))) {
                body.confirmation.change(command("body-cancel-preparation",actor,id.physicalEpoch()),new ActorBodyOwnerEvent.PreparationCancelled(id));return;
            }
        }
        FrontierV3BodyStoredRecovery.offerIndependent(level, environment, () -> storedAccess(body));
        var departure = ledger.bodyDeparture(actor).orElse(null);
        if (departure != null && departure.current(owner) && ledger.savedBodyDeparture(departure)
                && !FrontierV3ActorBodyController.departureReadPending(level, departure)
                && (!state.location().body().equals(departure.observed().body())
                    || !state.location().condition().health().equals(departure.observed().health())
                    || !state.location().departurePose().equals(departure.departurePose()))) {
            var epoch = departure.identity().epoch();
            body.confirmation.change(command("body-saved", actor, epoch, departure.residenceGeneration()),
                    new ActorBodyOwnerEvent.Observed(new ActorBodyInspected(new ActorBodyId(actor, epoch), ActorBodyInspected.Source.SAVED_DEPARTURE,
                        state.location().body(), state.location().condition().health(), departure.observed().body(), departure.observed().health(),
                        departure.executionAtCapture(), state.location().departurePose(), departure.departurePose())));
            return;
        }
        if (departure != null && departure.current(owner) && ledger.savedBodyDeparture(departure)
                && ledger.currentBodyResidence(actor, departure.residenceGeneration()) && !FrontierV3ActorBodyController.departureReadPending(level, departure)
                && body.resident.authorityView().filter(view -> resources.departureReady(view.state(), departure)).isPresent()) {
            var physical = state.recovery().current().get(ActorBodyId.recoveryBindingId(actor));
            if (physical != null && (physical.phase() == FencedRecoveryPhase.RUNNING || physical.phase() == FencedRecoveryPhase.AMBIGUOUS)) {
                if (!ledger.fence(departure.identity(), departure.identity().epoch(), 0L)) return;
                var unloaded=departure.unload(owner);
                FrontierV3BodyDepartureOperation.confirm(level, bootstrap.worldId(), body.confirmation, departure, unloaded,
                        () -> ledger.savedBodyDeparture(departure) && ledger.currentBodyResidence(actor, departure.residenceGeneration())
                            && departure.current(body.confirmation.published().orElseThrow())
                            && !FrontierV3ActorBodyController.departureReadPending(level, departure)
                            && level.getEntity(departure.identity().entityId()) == null, () -> wake(actor));
                return;
            }
        }
        if (body.vitality.advance(level, null)) return;
        if (body.travel.advance(level, environment)) return;
        var presentation = FrontierV3SceneDemand.presentationPosition(state.location());
        if (!FrontierV3SceneDemand.observe(level, state.location()).active()
                || !environment.staticVisibilityComplete(new ChunkPos(presentation.x() >> 4, presentation.z() >> 4))) return;
        var binding = state.recovery().current().get(ActorBodyId.recoveryBindingId(actor));
        if (binding == null) {
            long epoch = state.recovery().nextEpoch(ActorBodyId.recoveryBindingId(actor));
            body.confirmation.change(command("body-prepare", actor, epoch),
                    new ActorBodyOwnerEvent.Prepared(new ActorBodyId(actor, epoch))); return;
        }
        var id = new ActorBodyId(actor, binding.authorityEpoch());
        if (binding.phase() != FencedRecoveryPhase.PREPARED || ledger.hasBodyDeparture(actor)
                && !FrontierV3ActorBodyCustody.unstartedEvidence(id, state.location().kind(), ActorBodyId.entityId(bootstrap.worldId(), actor),
                    ledger.firstAdmission(actor), ledger.inactiveCarrier(actor), ledger.pendingAdoption(actor).isPresent() || ledger.hasDepartureConflict(actor))) return;
        var declaration = new FrontierV3ActorCarrierComposition.Declaration(actor, state.location().kind(),
                FrontierV3ActorCarrierComposition.Owner.ACTOR_BODY, ActorBodyId.entityId(bootstrap.worldId(), actor),
                FrontierV3ActorCarrierComposition.Representation.LIVE_BODY, 0L, id.physicalEpoch());
        var facts = new FrontierV3ActorBirthFacts(state, Optional.empty(),
                () -> KnownPedestrianRouteKnowledge.forFrontier(environment.geometry())
                    .forProfile(state.location().navigationProfile()).geometry(), nativeBody -> resources.prepareBirth(level, nativeBody, actor));
        var placement = body.placement.read(level, environment, state, id);
        var priorInsertion = FrontierV3BodyInsertionPermit.get(level, bootstrap.worldId(), actor);
        var result = FrontierV3ActorBodyController.materialize(level, facts,
                new FrontierV3ActorBodyController.BirthRequest(FrontierV3ActorCarrierComposition.InventoryEntry.RESIDENT_BODY,
                    FrontierV3ActorOwnerBinding.body(declaration), placement.surfaces(), placement.scope(),
                    FrontierV3StandingPosition::aboveExactFloor, candidate -> supportAdmission.test(actor, candidate)
                        ? placement.permission(candidate) : FrontierV3BodyPlacement.Permission.exact(false), nativeBody -> {
                        nativeBody.setCustomName(Component.literal(ResidentNames.create(bootstrap.seed(), actor)));
                        nativeBody.setCustomNameVisible(true); return true;
                    }, Optional.of(state.location().body())));
        if (result == FrontierV3ActorBodyController.Result.DEFERRED && priorInsertion == null
                && FrontierV3BodyInsertionPermit.get(level, bootstrap.worldId(), actor) != null)
            wake(actor); // One new finite preparation; unchanged refusal waits for its own producer.
        if (result == FrontierV3ActorBodyController.Result.CONFLICT)
            throw new IllegalStateException("independent body admission conflicts with retained native history");
        if (result == FrontierV3ActorBodyController.Result.APPLIED
                && level.getEntity(declaration.entityId()) instanceof Mob admitted)
            observe(level, body, state, admitted);
    }
    private static Optional<FrontierV3StoredBodyDeparture.Access> storedAccess(Body body) {
        if (body.conflict != null || body.resident.failed() || body.confirmation.pending() || body.confirmation.pinned()) return Optional.empty();
        var authority = body.resident.authorityView();
        if (authority.isEmpty()) return Optional.empty();
        return body.confirmation.published().map(value -> new FrontierV3StoredBodyDeparture.Access(value,
                authority.orElseThrow().state().current().map(ResidentAuthorityState.Grant::execution)));
    }
    boolean join(ServerLevel level, Entity entity) {
        var declaration = FrontierV3ActorCarrierComposition.declaredBy(entity).orElse(null);
        if (declaration == null || !(entity instanceof Mob nativeBody)) return false;
        var body = byActor.get(declaration.actorId());
        var owner = body == null ? null : body.confirmation.published().orElse(null);
        if (owner == null) return false;
        var state = owner.body();
        if (!nativeBody.isAlive() || state.location().condition().status() == ActorLifeStatus.DEAD) return corpse(level, state, nativeBody);
        FrontierV3ActorBodyController.observeJoin(level, state, entity, receipt -> receipt.current(owner),
                nativeValue -> capture(level, state, nativeValue, false),
                (expected, actual) -> expected.observed().equals(actual.observed()) && expected.departurePose().equals(actual.departurePose())
                        && expected.attachedStorage().equals(actual.attachedStorage()));
        return FrontierV3ActorBodyRecognition.retained(level, state, nativeBody)
                || FrontierV3ActorBodyRecognition.recorded(level, state, nativeBody);
    }
    private Optional<FrontierV3ActorBodyDeparture> capture(ServerLevel level, ActorBodyState state, Mob nativeBody, boolean departing) {
        var handle = byActor.get(state.owner().subject()).resident;
        var execution = handle.authorityView().flatMap(value -> value.state().current()).map(value -> value.execution());
        var attached = handle.declaration().attachedStorage().flatMap(asset -> FrontierV3StoredAttachedStorage.capture(asset, nativeBody));
        if (handle.declaration().attachedStorage().isPresent() && attached.isEmpty()) return Optional.empty();
        return FrontierV3ActorBodyController.capture(level, state, nativeBody, departing, execution, attached);
    }
    boolean leave(ServerLevel level, Entity entity) {
        var declaration = FrontierV3ActorCarrierComposition.declaredByUnloading(entity).orElse(null);
        // setRemoved has already run: LivingEntity.isAlive() is false even for
        // a healthy chunk departure. The common capture validates positive
        // finite health and the current epoch/residence, and captures the hands.
        if (declaration == null || !(entity instanceof Mob body)) return false;
        var state = state(declaration.actorId()).orElse(null); if (state == null) return false;
        var receipt = capture(level, state, body, true).orElse(null);
        if (receipt == null) {
            io.farfrontier.palemirror.PaleMirrorMod.LOGGER.error("PMV3_OWNED_BODY_DEPARTURE_REJECTED actor={} epoch={} reason=CAPTURE_UNAVAILABLE health={} position={}",
                    declaration.actorId(), declaration.epoch(), body.getHealth(), body.position());
            return false;
        }
        boolean recorded = FrontierV3AmbientCarrierLedger.get(level, bootstrap.worldId()).recordBodyDeparture(receipt);
        if (!recorded || Boolean.getBoolean("pale_mirror.frontier_v3.combat_trace"))
            io.farfrontier.palemirror.PaleMirrorMod.LOGGER.info("PMV3_OWNED_BODY_DEPARTURE actor={} epoch={} residence={} recorded={}",
                    declaration.actorId(), declaration.epoch(), receipt.residenceGeneration(), recorded);
        return recorded;
    }
    boolean commitDeath(ServerLevel level, Entity entity, Entity source, Runnable nativeDeath,
            java.util.function.BooleanSupplier died) {
        var declaration = FrontierV3ActorCarrierComposition.declaredBy(entity).orElse(null);
        if (declaration == null || !(entity instanceof Mob nativeBody)) return false;
        var body = byActor.get(declaration.actorId()); if (body == null) return false;
        var state = state(declaration.actorId()).orElseThrow();
        var ledger = FrontierV3AmbientCarrierLedger.get(level, bootstrap.worldId());
        if (level.getEntity(declaration.entityId()) != entity || !FrontierV3ActorBodyRecognition.recorded(level, state, entity)
                || !ledger.currentBodyResidence(declaration.actorId(), entity.getPersistentData().getLong(FrontierV3ActorBodyController.RESIDENCE_KEY)))
            throw new IllegalStateException("independent fatality lost its exact native body");
        var id = new ActorBodyId(declaration.actorId(), declaration.epoch());
        if (state.require(id).phase() == FencedRecoveryPhase.PREPARED) {
            var admission = ledger.bodyOperation(declaration.actorId()).orElseThrow();
            var retained = FrontierV3OperationLedger.get(level).ownerCommand(admission.operation().ticket()).orElseThrow();
            if (!(retained.consequence() instanceof ActorBodyPresent present) || !present.body().equals(id))
                throw new IllegalStateException("unconfirmed fatality lacks its positive birth observation");
        }
        var execution = body.resident.authorityView().flatMap(value -> value.state().current()).map(value -> value.execution());
        var consequence = new ActorBodyDied(id, state.location().body(), state.location().condition().health(),
                FrontierV3BodyObservation.capture(nativeBody).supportedBody(), execution,
                source == null ? "environment" : "entity:" + source.getUUID());
        var owners = resources.capture(level, nativeBody, consequence);
        var attached = body.resident.declaration().attachedStorage().map(asset -> FrontierV3StoredAttachedStorage.capture(asset, nativeBody)
                .orElseThrow(() -> new IllegalStateException("fatality lost its declared native pack inventory")).save()).orElseGet(net.minecraft.nbt.CompoundTag::new);
        var snapshot = FrontierV3BodyResourceSnapshot.capture(level, nativeBody, attached, owners);
        FrontierV3BodyFatalityOperation.commitOwned(level, bootstrap.worldId(), nativeBody, consequence, snapshot,
                () -> { resources.beforeNativeDeath(nativeBody, owners); nativeDeath.run(); }, died);
        body.fatality=true;FrontierV3GoalNavigation.retireIncarnation(nativeBody, id);wake(id.actorId()); return true;
    }
    private boolean fatality(ServerLevel level, Body body, ActorBodyState state) {
        var id = state.recovery().current().get(ActorBodyId.recoveryBindingId(state.owner().subject()));
        var retired = state.recovery().tombstones().get(ActorBodyId.recoveryBindingId(state.owner().subject()));
        long epoch = id != null ? id.authorityEpoch() : retired != null ? retired.retiredEpoch() : 0L;
        if (epoch == 0) return false;
        var carriers = FrontierV3AmbientCarrierLedger.get(level, bootstrap.worldId());
        // One declared body generation/residence, not a scan of the global journal.
        var journal = FrontierV3OperationLedger.get(level);
        String key = bootstrap.worldId().value() + "/epoch:" + epoch + "/residence:" + residence(carriers, state.owner().subject());
        var operation = journal.find(FrontierV3OperationReceipt.Protocol.OWNED_BODY_FATALITY, state.owner().subject(), key).orElse(null);
        if (operation == null) {body.fatality=false;return false;}
        body.fatality=true;
        var retained = journal.ownerCommand(operation.ticket()).orElseThrow();
        if (!(retained.consequence() instanceof ActorBodyDied death) || !death.body().equals(new ActorBodyId(state.owner().subject(), epoch)))
            throw new IllegalStateException("foreign retained body fatality");
        var snapshot = FrontierV3BodyResourceSnapshot.decode(retained.context());
        if(operation.ownerClosed()) {
            if(resources.released(operation,snapshot)) {journal.forgetCheckpoint(operation.ticket());body.fatality=false;}
            return body.fatality;
        }
        if (!FrontierV3OperationConfirmation.submitRecovery(level, body.confirmation, operation.ticket(), death, ()->wake(state.owner().subject()))) return true;
        // A transferred family must settle its own resources before corpse retirement.
        // Never erase a held item merely because the old family hook has no record of it.
        if (!resources.settled(level, death, operation, snapshot)) {
            FrontierV3OperationDiagnostics.waiting(level, operation.declaration(),
                    FrontierV3OperationDiagnostics.Backpressure.OWNER_AFTERMATH, "independent held-resource settlement");
            return true;
        }

        if(FrontierV3OperationConfirmation.completeOwner(journal, body.confirmation, operation.ticket())) {
            if(resources.released(operation,snapshot)) {journal.forgetCheckpoint(operation.ticket());body.fatality=false;}
        }
        return true;
    }
    private long residence(FrontierV3AmbientCarrierLedger ledger, SubjectId actor) {
        return ledger.bodyResidence(actor);
    }
    private boolean corpse(ServerLevel level, ActorBodyState state, Mob nativeBody) {
        var declaration = FrontierV3ActorCarrierComposition.declaredBy(nativeBody).orElse(null);
        if (nativeBody.isAlive() || declaration == null || !ActorBodyId.entityId(bootstrap.worldId(), declaration.actorId()).equals(nativeBody.getUUID())) return false;
        var retired = state.recovery().tombstones().get(ActorBodyId.recoveryBindingId(declaration.actorId()));
        var current=state.recovery().current().get(ActorBodyId.recoveryBindingId(declaration.actorId()));
        long epoch=current!=null?current.authorityEpoch():retired!=null?retired.retiredEpoch():0;
        if(epoch!=declaration.epoch())return false;
        var journal = FrontierV3OperationLedger.get(level);
        String key = bootstrap.worldId().value() + "/epoch:" + declaration.epoch() + "/residence:"
                + nativeBody.getPersistentData().getLong(FrontierV3ActorBodyController.RESIDENCE_KEY);
        return journal.find(FrontierV3OperationReceipt.Protocol.OWNED_BODY_FATALITY, declaration.actorId(), key)
                .filter(operation -> !operation.ownerClosed() && operation.declaration().participants().size() == 1
                    && operation.declaration().participants().iterator().next().incarnation() == nativeBody.getPersistentData().getLong(FrontierV3NativeObjectIdentity.LIFETIME)
                    && operation.applied().equals(operation.declaration().participants())
                    && journal.ownerCommand(operation.ticket()).filter(command->command.consequence() instanceof ActorBodyDied death
                        && death.body().equals(new ActorBodyId(declaration.actorId(),declaration.epoch()))).isPresent())
                .isPresent();
    }
    private void observe(ServerLevel level, Body body, ActorBodyState state, Mob nativeBody) {
        if (!FrontierV3ActorBodyController.residenceReady(nativeBody) || !nativeBody.isAlive()) return;
        var actor = state.owner().subject();
        var binding = state.recovery().current().get(ActorBodyId.recoveryBindingId(actor));
        if (binding == null) return;
        var observation = FrontierV3BodyObservation.capture(nativeBody);
        var observed = observation.position();
        var health = FrontierV3HealthObservation.survivor(nativeBody.getHealth()).orElse(null);
        if (health == null) return;
        var id = new ActorBodyId(actor, binding.authorityEpoch());
        var pose = FrontierV3BodyObservation.departurePose(nativeBody,id,observation);
        var before = state.location();
        var ledger = FrontierV3AmbientCarrierLedger.get(level, bootstrap.worldId());
        var link = ledger.bodyOperation(actor).orElse(null);
        if (link != null) {
            if (binding.phase() == FencedRecoveryPhase.PREPARED) {
                if (link.rejected() || FrontierV3ActorOwnerBinding.from(nativeBody).filter(link.binding()::equals).isEmpty()
                        || nativeBody.getPersistentData().getLong(FrontierV3ActorBodyController.RESIDENCE_KEY) != link.residence()
                        || nativeBody.getPersistentData().getLong(FrontierV3NativeObjectIdentity.LIFETIME) != link.participant().incarnation()) return;
                var consequence = new ActorBodyPresent(id, before.body(), before.condition().health(), observed, health, before.departurePose(), pose);
                FrontierV3OperationConfirmation.submitRecovery(level, body.confirmation, link.operation().ticket(), consequence, () -> wake(actor));
            } else {
                var retained = FrontierV3OperationLedger.get(level).ownerCommand(link.operation().ticket()).orElse(null);
                if (retained != null && retained.consequence() instanceof ActorBodyPresent present && present.body().equals(id))
                    FrontierV3OperationConfirmation.submitRecovery(level, body.confirmation, link.operation().ticket(), present, () -> wake(actor));
            }
            return; // Native owner closure must precede a later body receipt.
        }
        if (binding.phase() == FencedRecoveryPhase.PREPARED) {
            body.confirmation.change(command("body-present", actor, id.physicalEpoch()),
                    new ActorBodyOwnerEvent.Observed(new ActorBodyPresent(id, before.body(), before.condition().health(), observed, health, before.departurePose(), pose)));
        } else if (!body.confirmation.pinned() && (!before.body().equals(observed) || !before.condition().health().equals(health)
                || !before.departurePose().equals(pose))) {
            var execution = body.resident.authorityView().flatMap(value -> value.state().current()).map(value -> value.execution());
            body.confirmation.change(command("body-inspected", actor, body.confirmation.current().orElseThrow().sequence()),
                    new ActorBodyOwnerEvent.Observed(new ActorBodyInspected(id, ActorBodyInspected.Source.INDEXED_LIVING,
                        before.body(), before.condition().health(), observed, health, execution, before.departurePose(), pose)));
        }
    }
}
