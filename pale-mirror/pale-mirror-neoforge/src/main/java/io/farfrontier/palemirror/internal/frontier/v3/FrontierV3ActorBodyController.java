package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.model.ActorBodyAuthority;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorBodyId;
import io.farfrontier.palemirror.frontier.v3.model.FencedRecoveryPhase;
import io.farfrontier.palemirror.frontier.v3.model.FencedRecoveryAsset;
import io.farfrontier.palemirror.frontier.v3.model.FencedRecoveryDisposition;
import io.farfrontier.palemirror.frontier.v3.model.FrontierWorldState;
import io.farfrontier.palemirror.frontier.v3.model.SceneLease;
import io.farfrontier.palemirror.frontier.v3.model.SurfaceAnchor;
import io.farfrontier.palemirror.frontier.v3.model.BodyPosition;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.Entity;
import java.util.List;
import java.util.Objects;
import java.util.function.BiFunction;

/**
 * One construction/placement/admission owner for every exact actor body.
 * Resource and presentation owners initialize only a not-yet-admitted body;
 * they cannot select the admission protocol or insert it into Minecraft.
 * Existing-body recognition, observation, departure and death also enter this
 * owner; activity and presentation changes never transfer or replace a body.
 */
final class FrontierV3ActorBodyController {
    /** Explanatory only; weak physical-object keys cannot retain a departed NPC or confer authority. */
    private static final java.util.Map<Mob, String> INSPECTION_WAITS = new java.util.WeakHashMap<>();
    static final String RESIDENCE_KEY = "pm_v3_body_residence_generation";
    /** Source firewall and the Forge join event may observe the same object twice. */
    private static final java.util.Map<Mob, JoinedResidence> JOINED_RESIDENCES = new java.util.WeakHashMap<>();
    private record JoinedResidence(long generation, java.util.concurrent.CompletableFuture<Long> durable) { }
    private static boolean residenceReady(Mob body) {
        var joined = JOINED_RESIDENCES.get(body);
        // This fences only this join, not unrelated later owner-journal changes.
        // Other insertion paths already hold their own durable admission ticket.
        return joined == null || joined.generation() == body.getPersistentData().getLong(RESIDENCE_KEY)
                && joined.durable().getNow(null) != null;
    }
    enum Result { APPLIED, DEFERRED, CONFLICT }
    enum Admission { FIRST, RECONSTRUCTION, DEFERRED, CONFLICT }

    @FunctionalInterface
    interface NewBodyProjection {
        boolean initialize(Mob body);
    }

    record BirthRequest(FrontierV3ActorCarrierComposition.InventoryEntry requester,
                        FrontierV3ActorOwnerBinding binding, List<SurfaceAnchor> surfaces,
                        FrontierV3NavigationScope scope,
                        BiFunction<ServerLevel, BlockPos, BlockPos> standing,
                        java.util.function.Function<SurfaceAnchor, FrontierV3BodyPlacement.Permission> placementPermission,
                        NewBodyProjection projection,
                        java.util.Optional<io.farfrontier.palemirror.frontier.v3.model.BodyPosition> retainedSpatialPose) {
        BirthRequest(FrontierV3ActorCarrierComposition.InventoryEntry requester,
                     FrontierV3ActorOwnerBinding binding, List<SurfaceAnchor> surfaces,
                     FrontierV3NavigationScope scope, BiFunction<ServerLevel, BlockPos, BlockPos> standing,
                     java.util.function.Function<SurfaceAnchor, FrontierV3BodyPlacement.Permission> placementPermission, NewBodyProjection projection) {
            this(requester, binding, surfaces, scope, standing, placementPermission, projection, java.util.Optional.empty());
        }
        BirthRequest {
            FrontierV3ActorCarrierComposition.requireRole(requester, FrontierV3ActorCarrierComposition.Role.ADOPTER);
            Objects.requireNonNull(binding); Objects.requireNonNull(scope);
            Objects.requireNonNull(standing); Objects.requireNonNull(placementPermission); Objects.requireNonNull(projection);
            Objects.requireNonNull(retainedSpatialPose);
            surfaces = List.copyOf(surfaces);
            if (surfaces.isEmpty()) throw new IllegalArgumentException("body birth requires an explicit placement zone");
            if (binding.declaration().representation() != FrontierV3ActorCarrierComposition.Representation.LIVE_BODY)
                throw new IllegalArgumentException("body birth requires a declared living representation");
        }
    }

    private FrontierV3ActorBodyController() { }

    /** Called at the actual dead-field write, AFTER all cancellable death events. */
    static boolean commitDeath(ServerLevel level, FrontierV3ServerRuntime<FrontierWorldState, ?> runtime,
                                net.minecraft.world.entity.Entity entity, net.minecraft.world.entity.Entity source,
                                Runnable nativeDeath, java.util.function.BooleanSupplier died) {
        var state = runtime.decodedState().orElse(null);
        if (state == null || !(entity instanceof Mob body)
                || body.level() != level || !recognizes(state, body)) return false;
        var declaration = FrontierV3ActorCarrierComposition.declaredBy(body).orElseThrow();
        if (level.getEntity(declaration.entityId()) != body) return false;
        var ledger = FrontierV3AmbientCarrierLedger.get(level, state.bootstrap().worldId());
        if (!ledger.permitsRecordedOwner(FrontierV3ActorOwnerBinding.body(declaration))
                || !hasKnownResidence(ledger, body, declaration.actorId())
                || !ledger.currentBodyResidence(declaration.actorId(), body.getPersistentData().getLong(RESIDENCE_KEY))) return false;
        // A positively identified indexed fatality also resolves contradictory living unload
        // receipts. Those receipts still forbid movement; they must not hide the actual death.
        // Resource owners prepare their own settlement. That may commit a newer state;
        // the body event must capture the resulting baseline rather than the entry snapshot.
        var resources = FrontierV3ActorDeathResourceComposition.prepare(level, runtime, body,
                ActorBodyAuthority.current(state, declaration.actorId()));
        state = runtime.decodedState().orElse(null);
        if (state == null || runtime.status().kind() != FrontierV3RuntimeStatus.Kind.ACTIVE
                || !recognizes(state, body)) throw new IllegalStateException("body fatality lost authority during resource preparation");
        var actor = state.actorLocations().get(declaration.actorId());
        var id = ActorBodyAuthority.current(state, declaration.actorId());
        var observed = FrontierV3BodyObservation.capture(body).supportedBody();
        String cause = source == null ? "environment" : "entity:" + source.getUUID();
        var payload = new io.farfrontier.palemirror.frontier.v3.model.execution.ActorBodyDied(id, actor.body(),
                actor.condition().health(), observed, FrontierV3ActorBodyDeparture.execution(state, declaration.actorId()), cause);
        var fatality = FrontierV3BodyFatalityOperation.commit(level, runtime, body, payload, resources.effects(), nativeDeath, died);
        // The native outcome is retained by the fatality owner; canonical death may
        // still be waiting on disk. Its ordinary recovery path completes aftermath.
        if (runtime.decodedState().orElseThrow().actorLocations().get(declaration.actorId())
                .condition().status() == io.farfrontier.palemirror.frontier.v3.model.ActorLifeStatus.ALIVE) return true;
        FrontierV3BodyOperationIntegration.recover(level, runtime.decodedState().orElseThrow(), ledger, declaration.actorId());
        ledger.persist(level, state.bootstrap().worldId());
        FrontierV3GoalNavigation.retireIncarnation(body, id);
        resources.settle();
        // A witnessed death is handled even while an exact resource owner awaits
        // confirmation. The explicit fatality outbox retains corpse/aftermath custody;
        // its registered recovery path calls finish again after those receipts commit.
        if(FrontierV3BodyFatalityOperation.finish(level, runtime, fatality, id))
            retireDeadActor(level,runtime.decodedState().orElseThrow(),declaration.actorId());
        return true;
    }

    /** Read-only eligibility for host deferral; the departure transition keeps all exact fences. */
    static boolean departurePending(ServerLevel level, FrontierWorldState state,
                                    io.farfrontier.palemirror.frontier.v3.api.SubjectId actor) {
        var ledger = FrontierV3AmbientCarrierLedger.get(level, state.bootstrap().worldId());
        return ledger.bodyDeparture(actor).filter(receipt -> departurePending(state, receipt)).isPresent();
    }

    static boolean departurePending(FrontierWorldState state, FrontierV3ActorBodyDeparture receipt) {
        // Saved historical receipts may outlive their incarnation. As in progressDeparture,
        // establish exact current evidence before requesting its retained physical authority.
        if (!receipt.current(state)) return false;
        var body = ActorBodyAuthority.current(state, receipt.identity().actorId());
        var phase = ActorBodyAuthority.require(state, body).phase();
        return phase == FencedRecoveryPhase.RUNNING || phase == FencedRecoveryPhase.AMBIGUOUS;
    }

    /** Called by bounded actor probes, including actors with no remaining projection scope. */
    static void progressDeparture(ServerLevel level, FrontierV3ServerRuntime<FrontierWorldState, ?> runtime,
                                  FrontierWorldState state, io.farfrontier.palemirror.frontier.v3.api.SubjectId actor) {
        var indexed = level.getEntity(ActorBodyId.entityId(state.bootstrap().worldId(), actor));
        if (indexed instanceof Mob living && living.isAlive() && recognizesRecordedBody(level, state, living)
                && (ActorBodyAuthority.require(state, ActorBodyAuthority.current(state, actor)).phase() == FencedRecoveryPhase.RUNNING
                    || ActorBodyAuthority.require(state, ActorBodyAuthority.current(state, actor)).phase() == FencedRecoveryPhase.AMBIGUOUS)
                && FrontierV3AmbientCarrierLedger.get(level, state.bootstrap().worldId()).currentBodyResidence(actor,
                    living.getPersistentData().getLong(RESIDENCE_KEY))
                && FrontierV3NativeBodyResidence.reconcile(level, living)) {
            // Native visibility may close immediately; durable absence does not.
            // Do not fabricate a receipt or skip the existing save/sync/read fence.
            io.farfrontier.palemirror.PaleMirrorMod.LOGGER.info("PMV3_BODY_RESIDENCY_DRAIN actor={} epoch={} column={} reason=NATIVE_INACTIVE_ENTITY_COLUMN",
                    actor.value(), ActorBodyAuthority.current(state, actor).physicalEpoch(), living.chunkPosition());
            return;
        }
        FrontierV3BodyStoredRecovery.offer(level, runtime, state, actor);
        var ledger = FrontierV3AmbientCarrierLedger.get(level, state.bootstrap().worldId());
        var receipt = ledger.bodyDeparture(actor).orElse(null);
        if (receipt == null || !receipt.current(state) || !ledger.savedBodyDeparture(receipt)
                || !ledger.currentBodyResidence(actor, receipt.residenceGeneration())
                || departureReadPending(level, receipt)
                || level.getEntity(receipt.identity().entityId()) != null
                || FrontierV3AmbientPendingAdmissions.get(runtime, receipt.identity().entityId()) != null) return;
        var body = ActorBodyAuthority.current(state, actor);
        var phase = ActorBodyAuthority.require(state, body).phase();
        if (phase == FencedRecoveryPhase.PREPARED) {
            FrontierV3BodyOperationIntegration.confirmSavedDeparture(level, runtime, state, receipt);
            return;
        }
        if (phase != FencedRecoveryPhase.RUNNING && phase != FencedRecoveryPhase.AMBIGUOUS) return;
        // A process must first settle its own hand/effect/observation obligations.
        // These are explicit projection-scope constraints, never a body owner lookup.
        var ambient = state.ambientLeases().get(actor);
        if (ambient != null && ambient.status() != io.farfrontier.palemirror.frontier.v3.model.AmbientLeaseStatus.CLOSED
                || state.sceneLeases().values().stream().anyMatch(scene -> scene.retainsMemberCustody(actor))) return;
        // Attached stores and other inventory owners outlive a presentation/activity.
        // Their registered fence must settle before fencing this saved body, not after
        // an irreversible ledger write followed by a rejected domain transition.
        if (io.farfrontier.palemirror.frontier.v3.model.ActorInventoryInteractionFences.pending(state, actor)) return;
        var declaration = receipt.identity();
        if (!ledger.fence(declaration, declaration.epoch(), 0L)) return;
        if (!ledger.prepareActorDurable(level, state.bootstrap().worldId(), actor)) {
            FrontierV3ActorProbeSchedule.wake(runtime, state, actor, level.getGameTime());
            return;
        }
        var location = state.actorLocations().get(actor);
        var payload = new io.farfrontier.palemirror.frontier.v3.model.execution.ActorBodyUnloaded(body,
                location.body(), location.condition().health(), receipt.observed().body(), receipt.observed().health(),
                FrontierV3ActorBodyDeparture.execution(state, actor), location.departurePose(), receipt.departurePose());
        boolean confirmed = FrontierV3BodyDepartureOperation.confirm(level, runtime, receipt, payload,
                () -> ledger.savedBodyDeparture(receipt) && ledger.currentBodyResidence(actor, receipt.residenceGeneration())
                        && receipt.current(runtime.decodedState().orElseThrow()) && !departureReadPending(level, receipt)
                        && level.getEntity(receipt.identity().entityId()) == null
                        && FrontierV3AmbientPendingAdmissions.get(runtime, receipt.identity().entityId()) == null);
        if (!confirmed) FrontierV3ActorProbeSchedule.wake(runtime, runtime.decodedState().orElseThrow(), actor, level.getGameTime());
    }

    /** Save completion wakes the existing body executor, never submits an unload
     * from a callback or grants COLD authority from a queued notification. */
    static void savedDepartureAvailable(ServerLevel level, FrontierV3ServerRuntime<FrontierWorldState, ?> runtime,
                                         FrontierWorldState state, FrontierV3ActorBodyDeparture receipt) {
        if (receipt.current(state) && FrontierV3AmbientCarrierLedger.get(level, state.bootstrap().worldId()).savedBodyDeparture(receipt))
            FrontierV3ActorProbeSchedule.wake(runtime, state, receipt.identity().actorId(), level.getGameTime());
    }

    /** Final terrain witness for all common bodies, including already-hidden entity sections. */
    static void observeTerrainDeparture(ServerLevel level, FrontierWorldState state,
                                        net.minecraft.world.level.chunk.LevelChunk chunk) {
        var manager = ((io.farfrontier.palemirror.internal.frontier.v3.mixin.FrontierV3ServerEntityManagerAccessor) level)
                .frontierV3$getEntityManager();
        var sections = ((io.farfrontier.palemirror.internal.frontier.v3.mixin.FrontierV3EntityPermanentStorageAccessor) manager)
                .frontierV3$getSectionStorage();
        sections.getExistingSectionsInChunk(chunk.getPos().toLong()).flatMap(section -> section.getEntities())
                .filter(entity -> entity instanceof Mob && recognizesRecordedBody(level, state, entity))
                .forEach(entity -> FrontierV3BodyObservation.observeTerrainDeparture(entity, chunk));
    }

    /** The source callback records physical facts, never discovers a job/scene owner. */
    static boolean observeLeave(ServerLevel level, FrontierV3ServerRuntime<FrontierWorldState, ?> runtime,
                                net.minecraft.world.entity.Entity entity) {
        if (!(entity instanceof Mob body)
                || entity.getRemovalReason() != net.minecraft.world.entity.Entity.RemovalReason.UNLOADED_TO_CHUNK) return false;
        if (!Float.isFinite(body.getHealth())) {
            io.farfrontier.palemirror.PaleMirrorMod.LOGGER.error(
                    "PMV3_BODY_DEPARTURE_REJECTED entity={} reason=NON_FINITE_HEALTH health={} position={}",
                    body.getUUID(), body.getHealth(), body.position());
            return false;
        }
        if (!(body.getHealth() > 0.0F)) return false;
        var state = runtime.decodedState().orElse(null);
        if (state == null) return false;
        var receipt = capture(level, state, body, true).orElse(null);
        var declaration = FrontierV3ActorCarrierComposition.declaredByUnloading(body).orElse(null);
        if (receipt == null) {
            if (declaration != null) io.farfrontier.palemirror.PaleMirrorMod.LOGGER.error(
                    "PMV3_BODY_DEPARTURE_REJECTED actor={} entity={} reason=CAPTURE_UNAVAILABLE epoch={} residence={} position={} indexed={}",
                    declaration.actorId(), body.getUUID(), declaration.epoch(),
                    body.getPersistentData().getLong(RESIDENCE_KEY), body.position(), level.getEntity(body.getUUID()) != null);
            return false;
        }
        boolean recorded = FrontierV3AmbientCarrierLedger.get(level, state.bootstrap().worldId()).recordBodyDeparture(receipt);
        io.farfrontier.palemirror.PaleMirrorMod.LOGGER.info(
                "PMV3_BODY_DEPARTURE_OBSERVED actor={} entity={} epoch={} residence={} position={} recorded={}",
                receipt.identity().actorId(), body.getUUID(), receipt.identity().epoch(),
                receipt.residenceGeneration(), receipt.observed().body(), recorded);
        return recorded;
    }

    static void observeJoin(ServerLevel level, FrontierV3ServerRuntime<FrontierWorldState, ?> runtime,
                            net.minecraft.world.entity.Entity entity) {
        FrontierV3BodyObservation.forgetDeparture(entity);
        if (!(entity instanceof Mob body) || !body.isAlive()) return;
        var state = runtime.decodedState().orElse(null);
        if (state == null) return;
        var declaration = FrontierV3ActorCarrierComposition.declaredBy(body).orElse(null);
        if (declaration == null || body.level() != level || !recognizesDeclaration(state, declaration)) return;
        var indexed = level.getEntity(declaration.entityId());
        if (indexed != null && indexed != body) return;
        var ledger = FrontierV3AmbientCarrierLedger.get(level, state.bootstrap().worldId());
        if (!ledger.permitsRecordedOwner(FrontierV3ActorOwnerBinding.body(declaration))
                || !hasKnownResidence(ledger, body, declaration.actorId())) return;
        ensureOrdinaryPhysics(body);
        long residence = body.getPersistentData().getLong(RESIDENCE_KEY);
        var joined = JOINED_RESIDENCES.get(body);
        if (joined != null && joined.generation() == residence) return;
        var receipt = ledger.bodyDeparture(declaration.actorId()).orElse(null);
        if (receipt != null) {
            var actual = captureReturnedBody(level, state, body).orElse(null);
            String rejection = actual == null ? "RETURN_CAPTURE_UNAVAILABLE"
                    : !receipt.current(state) ? "DEPARTURE_NOT_CURRENT"
                    : receipt.residenceGeneration() != actual.residenceGeneration() ? "RESIDENCE_MISMATCH"
                    : !receipt.identity().equals(actual.identity()) ? "IDENTITY_MISMATCH"
                    : !returnedObservationMatches(state, body, receipt, actual) ? "OBSERVATION_MISMATCH"
                    : !receipt.offhand().equals(actual.offhand()) || !receipt.mainhand().equals(actual.mainhand()) ? "HAND_MISMATCH"
                    : !ledger.resumeBodyDeparture(receipt) ? "LEDGER_RETURN_CONFLICT" : null;
            if (rejection != null) {
                io.farfrontier.palemirror.PaleMirrorMod.LOGGER.error(
                        "PMV3_BODY_RETURN_REJECTED actor={} entity={} reason={} expected={} actual={}",
                        declaration.actorId(), body.getUUID(), rejection, receipt, actual);
                return;
            }
        }
        // Private first/reconstruction insertion already reserved this residency.
        if (ledger.pendingAdoption(declaration.actorId()).isPresent()
                || ledger.firstAdmission(declaration.actorId()).filter(value ->
                    value.phase() == FrontierV3ActorFirstAdmission.Phase.PENDING).isPresent()) {
            if (!ledger.currentBodyResidence(declaration.actorId(), residence)) return;
            JOINED_RESIDENCES.put(body, new JoinedResidence(residence, java.util.concurrent.CompletableFuture.completedFuture(0L))); return;
        }
        if (!recognizesRecordedBody(level, state, body)) return;
        long next = ledger.beginBodyResidence(FrontierV3ActorOwnerBinding.from(body).orElseThrow().declaration());
        body.getPersistentData().putLong(RESIDENCE_KEY, next);
        // Native entity writes await this journal prefix at the storage boundary;
        // execution/inspection polls the actor receipt instead of stalling each join.
        var durable = ledger.persistAsync(level, state.bootstrap().worldId());
        JOINED_RESIDENCES.put(body, new JoinedResidence(next, durable));
    }

    private static boolean hasKnownResidence(FrontierV3AmbientCarrierLedger ledger, net.minecraft.world.entity.Entity body,
                                             io.farfrontier.palemirror.frontier.v3.api.SubjectId actor) {
        return body.getPersistentData().contains(RESIDENCE_KEY, net.minecraft.nbt.Tag.TAG_LONG)
                && ledger.knownBodyResidence(actor, body.getPersistentData().getLong(RESIDENCE_KEY));
    }

    /** Returning a saved body proves lifetime/pose, never grounded work or goal arrival. */
    static java.util.Optional<FrontierV3ActorBodyDeparture> captureReturnedBody(
            ServerLevel level, FrontierWorldState state, Mob body) {
        return capture(level, state, body, false);
    }

    /** Pre-fix vehicle removal captured the already dismounted chair cell after
     * the saved passenger had been serialized at its seated contact. Recognize
     * only that retained case from the exact current native carrier/reservation;
     * identity, residence, health and hands remain independently mandatory.
     */
    static boolean returnedObservationMatches(FrontierWorldState state, Mob body,
            FrontierV3ActorBodyDeparture receipt, FrontierV3ActorBodyDeparture actual) {
        if (receipt.observed().equals(actual.observed())) return true;
        var use = state.humanPopulation().seats().uses().get(receipt.identity().actorId());
        if (use == null || use.phase() != io.farfrontier.palemirror.frontier.v3.model.seating.SeatUse.Phase.SEATED
                || use.pendingBody().isPresent() || !receipt.executionAtCapture().equals(java.util.Optional.of(use.execution()))
                || !receipt.observed().actorId().equals(actual.observed().actorId())
                || !receipt.observed().health().equals(actual.observed().health())) return false;
        var chair = use.place().chair();
        return receipt.observed().body().equals(new BodyPosition(chair.x(), chair.y(), chair.z()))
                && receipt.canonicalBody().equals(use.place().contact().standingBody())
                && actual.observed().body().equals(use.place().contact().standingBody())
                && FrontierV3SeatExecutor.seated(state, use, body);
    }

    private static java.util.Optional<FrontierV3ActorBodyDeparture> capture(ServerLevel level, FrontierWorldState state,
                                                                          Mob body, boolean departing) {
        var declaration = (departing ? FrontierV3ActorCarrierComposition.declaredByUnloading(body)
                : FrontierV3ActorCarrierComposition.declaredBy(body)).orElse(null);
        if (body.level() != level || declaration == null || !recognizesDeclaration(state, declaration))
            return java.util.Optional.empty();
        var indexed = level.getEntity(declaration.entityId());
        if (indexed != null && indexed != body) return java.util.Optional.empty();
        var ledger = FrontierV3AmbientCarrierLedger.get(level, state.bootstrap().worldId());
        if (!ledger.permitsRecordedOwner(FrontierV3ActorOwnerBinding.body(declaration))) return java.util.Optional.empty();
        var metadata = body.getPersistentData();
        if (!metadata.contains(RESIDENCE_KEY, net.minecraft.nbt.Tag.TAG_LONG)) return java.util.Optional.empty();
        long residence = metadata.getLong(RESIDENCE_KEY);
        if (!(departing ? ledger.currentBodyResidence(declaration.actorId(), residence)
                : ledger.knownBodyResidence(declaration.actorId(), residence))) return java.util.Optional.empty();
        // Unload certifies physical custody/pose, not a grounded work checkpoint.
        // Minecraft can stop ticking a jumping body before its final storage callback.
        // Keep the actual classified pose (also retained in vanilla's save witness),
        // rather than waiting for an impossible landing or inventing an old support.
        // Live arrivals/inspection still require actual supported contact. COLD work
        // must establish its normal known route/station, independently of this receipt.
        // The same spatial observation is admissible on both sides of storage.
        // Requiring support here cancels a saved airborne body before Minecraft
        // can index it and apply gravity. Grounded execution/arrival remains
        // independently fenced by inspectCurrent and semantic movement.
        var health = FrontierV3HealthObservation.survivor(body.getHealth());
        if (health.isEmpty()) return java.util.Optional.empty();
        var position = departing ? FrontierV3BodyObservation.captureForDeparture(body).position()
                : FrontierV3BodyObservationSave.returnedPosition(body);
        var off = body.getOffhandItem(); var main = body.getMainHandItem();
        if (!FrontierV3ActorHandEvidence.capturable(off) || !FrontierV3ActorHandEvidence.capturable(main)) return java.util.Optional.empty();
        var actor = state.actorLocations().get(declaration.actorId());
        return java.util.Optional.of(new FrontierV3ActorBodyDeparture(declaration.inactiveCarrier(), residence,
                new io.farfrontier.palemirror.frontier.v3.model.SceneMemberPosition(declaration.actorId(), position,
                    health.orElseThrow()),
                actor.body(), actor.condition().health(), FrontierV3ActorBodyDeparture.execution(state, declaration.actorId()),
                FrontierV3ActorHandEvidence.observed(off), FrontierV3ActorHandEvidence.observed(main),
                FrontierV3StoredAttachedStorage.capture(state, declaration.actorId(), body),
                (departing?FrontierV3BodyObservation.captureForDeparture(body).departureContact():FrontierV3BodyObservationSave.returnedDepartureContact(body))
                        .map(contact->new io.farfrontier.palemirror.frontier.v3.model.execution.ActorDeparturePose(
                                new ActorBodyId(declaration.actorId(),declaration.epoch()),contact))));
    }

    /** Body provenance is independent of the currently selected activity and its scene. */
    static boolean recognizes(FrontierWorldState state, net.minecraft.world.entity.Entity entity) {
        if (entity == null || entity.isRemoved()) return false;
        var declaration = FrontierV3ActorCarrierComposition.declaredBy(entity).orElse(null);
        return declaration != null && recognizesDeclaration(state, declaration);
    }

    static boolean recognizesDeclaration(FrontierWorldState state, FrontierV3ActorCarrierComposition.Declaration declaration) {
        var actor = state.actorLocations().get(declaration.actorId());
        if (actor == null || actor.condition().status() != io.farfrontier.palemirror.frontier.v3.model.ActorLifeStatus.ALIVE) return false;
        return recognizesDeclaration(ActorBodyAuthority.ownedState(state, declaration.actorId()), declaration);
    }
    static boolean recognizesDeclaration(io.farfrontier.palemirror.frontier.v3.model.ActorBodyState state,
            FrontierV3ActorCarrierComposition.Declaration declaration) {
        var actor = state.location();
        if (!state.owner().subject().equals(declaration.actorId())
                || declaration.representation() != FrontierV3ActorCarrierComposition.Representation.LIVE_BODY
                || actor.kind() != declaration.kind()
                || actor.condition().status() != io.farfrontier.palemirror.frontier.v3.model.ActorLifeStatus.ALIVE
                || !SceneLease.deterministicEntityId(state.owner().world(), declaration.actorId()).equals(declaration.entityId())) return false;
        var retained = state.recovery().current().get(ActorBodyId.recoveryBindingId(declaration.actorId()));
        return retained != null && retained.authorityEpoch() == declaration.epoch();
    }

    static boolean recognizesSourceJoin(ServerLevel level,FrontierWorldState state,net.minecraft.world.entity.Entity entity){
        return retainsRecordedBody(level,state,entity) || recognizesRecordedBody(level,state,entity)
                || FrontierV3BodyFatalityOperation.recognizesCorpse(level,state,entity);
    }

    /** A joining private admission can precede the UUID index, never replace another object. */
    static boolean retainsRecordedBody(ServerLevel level, FrontierWorldState state, net.minecraft.world.entity.Entity entity) {
        if (entity == null || entity.level() != level || !recognizes(state, entity)) return false;
        var binding = FrontierV3ActorOwnerBinding.from(entity).orElseThrow();
        var declaration = binding.declaration();
        var indexed = level.getEntity(declaration.entityId());
        if (indexed != null && indexed != entity) return false;
        var ledger = FrontierV3AmbientCarrierLedger.get(level, state.bootstrap().worldId());
        if (!hasKnownResidence(ledger, entity, declaration.actorId())) return false;
        if (!ledger.currentBodyResidence(declaration.actorId(), entity.getPersistentData().getLong(RESIDENCE_KEY))) return false;
        if (ledger.hasCarrier(declaration.actorId()) || ledger.hasDepartureConflict(declaration.actorId())) return false;
        return ledger.pendingAdoption(declaration.actorId()).filter(value -> value.matches(binding)).isPresent()
                || ledger.firstAdmission(declaration.actorId())
                    .filter(value -> value.phase() == FrontierV3ActorFirstAdmission.Phase.PENDING
                        && value.attempt().orElseThrow().equals(binding)).isPresent();
    }

    /** Lifetime recognition requires physical history, never an active scene or ambient scope. */
    static boolean recognizesRecordedBody(ServerLevel level, FrontierWorldState state, net.minecraft.world.entity.Entity entity) {
        if (entity == null || entity.level() != level || !recognizes(state, entity)) return false;
        var declaration = FrontierV3ActorCarrierComposition.declaredBy(entity).orElseThrow();
        var indexed = level.getEntity(declaration.entityId());
        if (indexed != null && indexed != entity) return false;
        var ledger = FrontierV3AmbientCarrierLedger.get(level, state.bootstrap().worldId());
        if (!hasKnownResidence(ledger, entity, declaration.actorId())) return false;
        if (ledger.hasCarrier(declaration.actorId()) || ledger.hasBodyDeparture(declaration.actorId())
                || ledger.hasDepartureConflict(declaration.actorId())
                || !ledger.permitsRecordedOwner(FrontierV3ActorOwnerBinding.body(declaration))) return false;
        var phase = ActorBodyAuthority.require(state, ActorBodyAuthority.current(state, declaration.actorId())).phase();
        return phase == FencedRecoveryPhase.RUNNING || phase == FencedRecoveryPhase.AMBIGUOUS
                // A native save can settle the insertion ledger before supported admission
                // is observed. The same saved PREPARED body must still be indexable so the
                // common observer can confirm it. Completed insertion is not a new birth
                // permission; exact canonical epoch, recorded owner, absence of competing
                // custody and current residence were/are all required here.
                || phase == FencedRecoveryPhase.PREPARED && ledger.currentBodyResidence(declaration.actorId(),
                    entity.getPersistentData().getLong(RESIDENCE_KEY));
    }

    /**
     * Quarantine stops execution, never the native retention of an exact saved body.
     * Read-only departure matching does not consume its fence or fabricate an arrival.
     */
    static boolean recognizesPassiveBody(ServerLevel level, FrontierWorldState state,
                                         net.minecraft.world.entity.Entity entity) {
        if (retainsRecordedBody(level, state, entity) || recognizesRecordedBody(level, state, entity)) return true;
        if (!(entity instanceof Mob body) || !body.isAlive() || body.level() != level || !recognizes(state, body)) return false;
        var declaration = FrontierV3ActorCarrierComposition.declaredBy(body).orElseThrow();
        var indexed = level.getEntity(body.getUUID());
        if (indexed != null && indexed != body) return false;
        var ledger = FrontierV3AmbientCarrierLedger.get(level, state.bootstrap().worldId());
        if (ledger.hasDepartureConflict(declaration.actorId())) return false;
        var receipt = ledger.bodyDeparture(declaration.actorId()).orElse(null);
        if (receipt == null || !receipt.current(state)) return false;
        var actual = captureReturnedBody(level, state, body).orElse(null);
        return actual != null && receipt.residenceGeneration() == actual.residenceGeneration()
                && receipt.identity().equals(actual.identity()) && returnedObservationMatches(state, body, receipt, actual)
                && receipt.offhand().equals(actual.offhand()) && receipt.mainhand().equals(actual.mainhand())
                && receipt.attachedStorage().equals(actual.attachedStorage());
    }

    /** Called only after the join firewall has accepted this exact physical object. */
    static void confirmPresent(ServerLevel level, FrontierV3ServerRuntime<FrontierWorldState, ?> runtime,
                               net.minecraft.world.entity.Entity entity) {
        var state = runtime.decodedState().orElse(null);
        if (state == null || runtime.status().kind() != FrontierV3RuntimeStatus.Kind.ACTIVE
                || !(entity instanceof Mob body) || !body.isAlive()
                || level.getEntity(body.getUUID()) != body
                || !recognizesRecordedBody(level, state, entity)) return;
        var declaration = FrontierV3ActorCarrierComposition.declaredBy(body).orElseThrow();
        if (!FrontierV3AmbientCarrierLedger.get(level, state.bootstrap().worldId()).currentBodyResidence(
                declaration.actorId(), body.getPersistentData().getLong(RESIDENCE_KEY))) return;
        if (!residenceReady(body)) return;
        ensureOrdinaryPhysics(body);
        var id = ActorBodyAuthority.current(state, declaration.actorId());
        if (ActorBodyAuthority.require(state, id).phase() == FencedRecoveryPhase.RUNNING) return;
        var physicalObservation = FrontierV3BodyObservation.capture(body);
        var observed = physicalObservation.supportedBody();
        if (observed.isEmpty()) return;
        var location = state.actorLocations().get(declaration.actorId());
        var health = FrontierV3HealthObservation.survivor(body.getHealth()).orElse(null);
        if (health == null) return;
        var consequence = new io.farfrontier.palemirror.frontier.v3.model.execution.ActorBodyPresent(id,
                location.body(), location.condition().health(), observed.orElseThrow(), health, location.departurePose(),
                physicalObservation.departureContact().map(contact->new io.farfrontier.palemirror.frontier.v3.model.execution.ActorDeparturePose(id,contact)));
        if (!FrontierV3BodyOperationIntegration.confirm(level, runtime, state, body, declaration.actorId(), consequence)) {
            var result = FrontierV3CommandSubmission.submit(runtime, "actor-body-present", declaration.actorId().value(), consequence);
            runtime.afterCommand(result, () -> runtime.decodedState().ifPresent(current -> {
                if (current.actorLocations().containsKey(declaration.actorId()))
                    FrontierV3ActorProbeSchedule.wake(runtime, current, declaration.actorId(), level.getGameTime());
            }));
        }
    }

    /** A physical insertion is not execution readiness until the common observation is durable. */
    static boolean readyForExecution(ServerLevel level, FrontierWorldState state,
                                     java.util.Collection<ActorBodyId> expectedBodies) {
        for (ActorBodyId expected : expectedBodies) {
            if (!expected.equals(ActorBodyAuthority.current(state, expected.actorId()))
                    || ActorBodyAuthority.require(state, expected).phase() != FencedRecoveryPhase.RUNNING)
                return false;
            var entity = level.getEntity(ActorBodyId.entityId(state.bootstrap().worldId(), expected.actorId()));
            if (!(entity instanceof Mob body) || !body.isAlive()
                    || !recognizesRecordedBody(level, state, body)) return false;
            if (!FrontierV3AmbientCarrierLedger.get(level, state.bootstrap().worldId()).currentBodyResidence(
                    expected.actorId(), body.getPersistentData().getLong(RESIDENCE_KEY))) return false;
        }
        return true;
    }

    /** Common inspection of one indexed resident object; family receipts cannot confer body permission. */
    static boolean inspectCurrent(ServerLevel level, FrontierV3ServerRuntime<FrontierWorldState, ?> runtime, Mob body) {
        var state = runtime.decodedState().orElse(null);
        if (state == null || runtime.status().kind() != FrontierV3RuntimeStatus.Kind.ACTIVE
                || !body.isAlive()) return inspectionDeferred(body, "RUNTIME_OR_LIFE");
        if (!recognizesRecordedBody(level, state, body)) return inspectionDeferred(body, "RECORDED_BODY_IDENTITY");
        if (level.getEntity(body.getUUID()) != body) return inspectionDeferred(body, "INDEXED_OBJECT");
        var declaration = FrontierV3ActorCarrierComposition.declaredBy(body).orElseThrow();
        var ledger = FrontierV3AmbientCarrierLedger.get(level, state.bootstrap().worldId());
        if (!ledger.currentBodyResidence(declaration.actorId(), body.getPersistentData().getLong(RESIDENCE_KEY)))
            return inspectionDeferred(body, "RESIDENCE_GENERATION");
        if (!residenceReady(body)) return inspectionDeferred(body, "RESIDENCE_DURABILITY");
        ensureOrdinaryPhysics(body);
        var id = ActorBodyAuthority.current(state, declaration.actorId());
        var phase = ActorBodyAuthority.require(state, id).phase();
        if (phase != FencedRecoveryPhase.RUNNING && phase != FencedRecoveryPhase.AMBIGUOUS)
            return inspectionDeferred(body, "BODY_PHASE:" + phase);
        var physicalObservation = FrontierV3BodyObservation.capture(body);
        var observed = physicalObservation.supportedBody();
        if (observed.isEmpty()) return inspectionDeferred(body, "SUPPORTED_CONTACT:chunk=" + FrontierV3LoadedWorld.ready(level, body.getOnPos()));
        var actor = state.actorLocations().get(declaration.actorId());
        var pose=physicalObservation.departureContact().map(contact->
                new io.farfrontier.palemirror.frontier.v3.model.execution.ActorDeparturePose(id,contact));
        var health = FrontierV3HealthObservation.survivor(body.getHealth()).orElse(null);
        if (health == null) return inspectionDeferred(body, "INVALID_SURVIVOR_HEALTH:" + body.getHealth());
        if (phase == FencedRecoveryPhase.RUNNING && actor.body().equals(observed.orElseThrow())
                && actor.condition().health().equals(health) && actor.departurePose().equals(pose)) { INSPECTION_WAITS.remove(body); return true; }
        var receipt = new io.farfrontier.palemirror.frontier.v3.model.execution.ActorBodyInspected(id,
                io.farfrontier.palemirror.frontier.v3.model.execution.ActorBodyInspected.Source.INDEXED_LIVING,
                actor.body(), actor.condition().health(), observed.orElseThrow(), health,
                FrontierV3ActorBodyDeparture.execution(state, declaration.actorId()), actor.departurePose(), pose);
        var result = FrontierV3CommandSubmission.submitResult(runtime, "actor-body-inspected", declaration.actorId().value(), receipt);
        if (result instanceof io.farfrontier.palemirror.frontier.v3.api.CommandResult.Accepted) {
            INSPECTION_WAITS.remove(body); return true;
        }
        if (result instanceof io.farfrontier.palemirror.frontier.v3.api.CommandResult.Pending pending) {
            long residence = body.getPersistentData().getLong(RESIDENCE_KEY);
            runtime.afterCommand(result, () -> {
                var current = runtime.decodedState().orElse(null);
                if (current != null && current.actorLocations().containsKey(declaration.actorId())
                        && !body.isRemoved() && body.isAlive() && level.getEntity(body.getUUID()) == body
                        && id.equals(ActorBodyAuthority.current(current, declaration.actorId()))
                        && body.getPersistentData().getLong(RESIDENCE_KEY) == residence
                        && ledger.currentBodyResidence(declaration.actorId(), residence))
                    FrontierV3ActorProbeSchedule.wake(runtime, current, declaration.actorId(), level.getGameTime());
            });
            return inspectionDeferred(body, "OBSERVATION_PENDING:" + pending.reason());
        }
        return inspectionDeferred(body, "OBSERVATION_REJECTED:" + result);
    }

    /** Physics belongs to the physical incarnation, never its ambient/work presentation.
     * Native travel supplies passive physics independently of steering or path availability.
     * Registration never integrates another turn or awards goal arrival.
     */
    private static void ensureOrdinaryPhysics(Mob body) {
        if (!FrontierV3ControlledMobMotion.ordinaryPhysicsRegistered(body))
            FrontierV3ControlledMobMotion.restoreOrdinaryPhysics(body);
    }

    private static boolean inspectionDeferred(Mob body, String reason) {
        if (!reason.equals(INSPECTION_WAITS.put(body, reason)))
            io.farfrontier.palemirror.PaleMirrorMod.LOGGER.info(
                    "PMV3_BODY_INSPECTION_WAIT entity={} reason={} physical={},{},{} onGround={}",
                    body.getUUID(), reason, body.getX(), body.getY(), body.getZ(), body.onGround());
        return false;
    }

    /** Record a saved physical checkpoint before its process settles hands/effects and closes.
     * The exact unload/save/sync/read fence belongs here, never to a scene's route policy.
     * This retains physical custody and grants no loaded actuator or semantic arrival.
     */
    static boolean checkpointSavedDeparture(ServerLevel level, FrontierV3ServerRuntime<FrontierWorldState, ?> runtime,
                                             io.farfrontier.palemirror.frontier.v3.api.SubjectId actorId) {
        var state = runtime.decodedState().orElse(null);
        if (state == null || runtime.status().kind() != FrontierV3RuntimeStatus.Kind.ACTIVE) return false;
        var ledger = FrontierV3AmbientCarrierLedger.get(level, state.bootstrap().worldId());
        var physical = ledger.bodyDeparture(actorId).orElse(null);
        if (physical == null || !physical.current(state) || !ledger.savedBodyDeparture(physical)
                || !ledger.currentBodyResidence(actorId, physical.residenceGeneration())
                || departureReadPending(level, physical)
                || level.getEntity(physical.identity().entityId()) != null
                || FrontierV3AmbientPendingAdmissions.get(runtime, physical.identity().entityId()) != null) return false;
        var id = ActorBodyAuthority.current(state, actorId);
        var phase = ActorBodyAuthority.require(state, id).phase();
        if (phase != FencedRecoveryPhase.RUNNING && phase != FencedRecoveryPhase.AMBIGUOUS) return false;
        var actor = state.actorLocations().get(actorId);
        if (!actor.body().equals(physical.observed().body()) || !actor.condition().health().equals(physical.observed().health())
                || !actor.departurePose().equals(physical.departurePose())) {
            var receipt = new io.farfrontier.palemirror.frontier.v3.model.execution.ActorBodyInspected(id,
                    io.farfrontier.palemirror.frontier.v3.model.execution.ActorBodyInspected.Source.SAVED_DEPARTURE,
                    actor.body(), actor.condition().health(), physical.observed().body(), physical.observed().health(),
                    FrontierV3ActorBodyDeparture.execution(state, actorId), actor.departurePose(), physical.departurePose());
            var result = FrontierV3CommandSubmission.submitResult(runtime, "actor-body-saved-checkpoint", actorId.value(), receipt);
            if (result instanceof io.farfrontier.palemirror.frontier.v3.api.CommandResult.Pending)
                FrontierV3ActorProbeSchedule.wake(runtime, runtime.decodedState().orElseThrow(), actorId, level.getGameTime());
            if (!(result instanceof io.farfrontier.palemirror.frontier.v3.api.CommandResult.Accepted)) return false;
        }
        if (!ledger.fence(physical.identity(), id.physicalEpoch(), 0L)) return false;
        boolean durable = ledger.prepareActorDurable(level, state.bootstrap().worldId(), actorId);
        if (!durable) FrontierV3ActorProbeSchedule.wake(runtime, runtime.decodedState().orElseThrow(), actorId, level.getGameTime());
        return durable;
    }

    /** Protect the reservation interval before the durable returned-body fence is published. */
    static boolean departureReadPending(ServerLevel level, FrontierV3ActorBodyDeparture receipt) {
        return FrontierV3DepartureReturnReadFence.readPending(level, receipt.observed().body());
    }

    /** Read-only conversion of explicit disk body identity; no scene/activity supplies an epoch or pose. */
    static java.util.Optional<FrontierV3ActorBodyDeparture> storedDeparture(FrontierWorldState state,
            ActorBodyId body, FrontierV3SceneDeparturePersistence.SavedBody saved) {
        try {
            var actor = state.actorLocations().get(body.actorId());
            var phase = ActorBodyAuthority.require(state, body).phase();
            if (actor == null || actor.condition().status() != io.farfrontier.palemirror.frontier.v3.model.ActorLifeStatus.ALIVE
                    || phase != FencedRecoveryPhase.RUNNING && phase != FencedRecoveryPhase.AMBIGUOUS) return java.util.Optional.empty();
            var kind = io.farfrontier.palemirror.frontier.v3.model.ActorKind.valueOf(saved.kind());
            var inactive = FrontierV3ActorCarrierComposition.fromCanonical(state, body.actorId(), kind,
                    FrontierV3ActorCarrierComposition.Owner.ACTOR_BODY, ActorBodyId.entityId(state.bootstrap().worldId(), body.actorId()),
                    FrontierV3ActorCarrierComposition.Representation.INACTIVE_CARRIER, 0L, body.physicalEpoch());
            var receipt = new FrontierV3ActorBodyDeparture(inactive, saved.residenceGeneration(),
                    new io.farfrontier.palemirror.frontier.v3.model.SceneMemberPosition(body.actorId(), saved.body(), saved.health()),
                    actor.body(), actor.condition().health(), FrontierV3ActorBodyDeparture.execution(state, body.actorId()),
                    saved.offhand(), saved.mainhand(), saved.attachedStorage(),saved.departurePose());
            return saved.matches(receipt) ? java.util.Optional.of(receipt) : java.util.Optional.empty();
        } catch (IllegalArgumentException staleOrForeign) { return java.util.Optional.empty(); }
    }

    /** Preserve an already observed physical baseline when independently confirming its exact saved row. */
    static java.util.Optional<FrontierV3ActorBodyDeparture> storedDepartureForConfirmation(FrontierWorldState state,
            ActorBodyId body, FrontierV3SceneDeparturePersistence.SavedBody saved,
            java.util.Optional<FrontierV3ActorBodyDeparture> recorded) {
        var converted = storedDeparture(state, body, saved);
        if (converted.isEmpty() || recorded.isEmpty()) return converted;
        return recorded.filter(receipt -> receipt.current(state) && saved.matches(receipt));
    }

    /** Positive no-load disk proof supplies a missing unload callback, independently of process scopes. */
    static boolean confirmStoredDeparture(ServerLevel level, FrontierV3ServerRuntime<FrontierWorldState, ?> runtime,
            ActorBodyId body, io.farfrontier.palemirror.frontier.v3.model.ActorLocation expected,
            FrontierV3StoredEntityCensus.Result census, net.minecraft.world.level.ChunkPos column,
            FrontierV3StoredEntityInspection.StampedSnapshot snapshot) {
        var state = runtime.decodedState().orElse(null);
        if (state == null || runtime.status().kind() != FrontierV3RuntimeStatus.Kind.ACTIVE) return false;
        var entityId = ActorBodyId.entityId(state.bootstrap().worldId(), body.actorId());
        if (!expected.equals(state.actorLocations().get(body.actorId()))
                || !census.stillCurrent(level) || !census.uniqueAt(entityId, column) || !snapshot.stillCurrent(level, column)
                || level.getEntity(entityId) != null || FrontierV3AmbientPendingAdmissions.get(runtime, entityId) != null) return false;
        var saved = snapshot.snapshot().actors().get(entityId);
        if (saved == null) return false;
        var ledger = FrontierV3AmbientCarrierLedger.get(level, state.bootstrap().worldId());
        var receipt = storedDepartureForConfirmation(state, body, saved, ledger.bodyDeparture(body.actorId())).orElse(null);
        if (receipt == null) return false;
        if (!ledger.currentBodyResidence(body.actorId(), receipt.residenceGeneration())
                || !ledger.permitsRecordedOwner(FrontierV3ActorOwnerBinding.body(
                    receipt.identity().liveBody(FrontierV3ActorCarrierComposition.Owner.ACTOR_BODY, 0L, body.physicalEpoch())))
                || !ledger.recordBodyDeparture(receipt)) return false;
        ledger.publishSavedDepartures(java.util.List.of(receipt), java.util.List.of(), java.util.List.of(),
                () -> ledger.persist(level, state.bootstrap().worldId()));
        if (!ledger.savedBodyDeparture(receipt)) return false;
        savedDepartureAvailable(level, runtime, state, receipt);
        return true;
    }

    /** Native provenance stays available until the sole fatality owner releases it. */
    static void retireDeadActor(ServerLevel level,FrontierWorldState state,io.farfrontier.palemirror.frontier.v3.api.SubjectId actor){
        if(FrontierV3BodyFatalityOperation.holdsActor(level,actor))return;
        var ledger=FrontierV3AmbientCarrierLedger.get(level,state.bootstrap().worldId());
        ledger.retireDeadActor(state,actor);ledger.persist(level,state.bootstrap().worldId());
    }
    /** Bounded actor probes supply candidates; historical scene membership never authorizes removal. */
    static void cleanRetired(ServerLevel level, FrontierWorldState state,
                             io.farfrontier.palemirror.frontier.v3.api.SubjectId actorId) {
        var location = state.actorLocations().get(actorId);
        if (location != null && location.condition().status() == io.farfrontier.palemirror.frontier.v3.model.ActorLifeStatus.DEAD) {
            var ledger = FrontierV3AmbientCarrierLedger.get(level, state.bootstrap().worldId());
            // A native column may arrive after startup recovery. Its positive
            // admission evidence must be reconsidered before the body is discarded.
            FrontierV3BodyOperationIntegration.recover(level, state, ledger, actorId);
            retireDeadActor(level,state,actorId);
        }
        var entity = level.getEntity(SceneLease.deterministicEntityId(state.bootstrap().worldId(), actorId));
        if (entity instanceof Mob body) discardRetired(level, state, body);
    }

    /** Read-only evidence for already-applied resource settlement; never actuation or revival. */
    static boolean recognizesRetiredDeadBody(ServerLevel level, FrontierWorldState state, net.minecraft.world.entity.Entity body) {
        if (body == null || body.level() != level || body.isRemoved()) return false;
        var declaration = FrontierV3ActorCarrierComposition.declaredBy(body).orElse(null);
        if (declaration == null || declaration.representation() != FrontierV3ActorCarrierComposition.Representation.LIVE_BODY
                || !body.getUUID().equals(declaration.entityId())
                || !SceneLease.deterministicEntityId(state.bootstrap().worldId(), declaration.actorId()).equals(declaration.entityId())) return false;
        var actor = state.actorLocations().get(declaration.actorId());
        var retired = state.fencedRecovery().tombstones().get(
                io.farfrontier.palemirror.frontier.v3.model.execution.ActorBodyId.recoveryBindingId(declaration.actorId()));
        return actor != null && actor.kind() == declaration.kind()
                && actor.condition().status() == io.farfrontier.palemirror.frontier.v3.model.ActorLifeStatus.DEAD
                && retired != null && retired.retiredEpoch() == declaration.epoch();
    }

    static boolean discardRetired(ServerLevel level, FrontierWorldState state, Mob body) {
        if (body.level() != level || body.isRemoved()) return false;
        var declaration = FrontierV3ActorCarrierComposition.declaredBy(body).orElse(null);
        if (declaration == null) return false;
        var actor = state.actorLocations().get(declaration.actorId());
        if (actor == null || actor.kind() != declaration.kind()
                || !SceneLease.deterministicEntityId(state.bootstrap().worldId(), declaration.actorId()).equals(declaration.entityId()))
            return false;
        var id = new io.farfrontier.palemirror.frontier.v3.model.execution.ActorBodyId(declaration.actorId(), declaration.epoch());
        boolean dead = recognizesRetiredDeadBody(level, state, body);
        if (dead && FrontierV3BodyFatalityOperation.holdsBody(level, state, body)) return false;
        var ledger = FrontierV3AmbientCarrierLedger.get(level, state.bootstrap().worldId());
        if (!dead && (!ledger.fencesBody(declaration)
                || !ledger.prepareActorDurable(level, state.bootstrap().worldId(), declaration.actorId()))) return false;
        if (!FrontierV3GoalNavigation.retireIncarnation(body, id)) return false;
        body.discard();
        return true;
    }

    /** A canceled passenger is still reachable from its accepted seat root and would otherwise save again. */
    static boolean discardRetiredJoin(ServerLevel level, FrontierWorldState state, Entity entity) {
        if (!(entity instanceof Mob body) || body.level() != level || body.isRemoved()) return false;
        var declaration = FrontierV3ActorCarrierComposition.declaredBy(body).orElse(null);
        var ledger = FrontierV3AmbientCarrierLedger.get(level, state.bootstrap().worldId());
        if (!retiredJoin(state, ledger, declaration, body.getPersistentData().getLong(RESIDENCE_KEY))) return false;
        if (!FrontierV3GoalNavigation.retireIncarnation(body, new ActorBodyId(declaration.actorId(), declaration.epoch()))) return false;
        body.stopRiding();
        body.discard();
        return true;
    }

    /** Exact durable BODY tombstones retire only known historical residences, never a competing current body. */
    static boolean retiredJoin(FrontierWorldState state, FrontierV3AmbientCarrierLedger ledger,
            FrontierV3ActorCarrierComposition.Declaration declaration, long residence) {
        if (declaration == null || declaration.representation() != FrontierV3ActorCarrierComposition.Representation.LIVE_BODY)
            return false;
        var actor = state.actorLocations().get(declaration.actorId());
        var retired = state.fencedRecovery().tombstones().get(ActorBodyId.recoveryBindingId(declaration.actorId()));
        return actor != null && actor.kind() == declaration.kind()
                && ActorBodyId.entityId(state.bootstrap().worldId(), declaration.actorId()).equals(declaration.entityId())
                && !ledger.hasDepartureConflict(declaration.actorId())
                && ledger.knownBodyResidence(declaration.actorId(), residence)
                && retired != null && retired.asset() == FencedRecoveryAsset.BODY
                && retired.ownerId().equals(declaration.actorId()) && retired.ownerRevision() == 0L
                && (retired.disposition() == FencedRecoveryDisposition.REJECT_STALE
                    || retired.disposition() == FencedRecoveryDisposition.RESUME_COLD)
                && declaration.epoch() <= retired.retiredEpoch();
    }

    static Result materialize(ServerLevel level, FrontierWorldState state, BirthRequest request) {
        var actor = request.binding().declaration().actorId();
        var owned = ActorBodyAuthority.ownedState(state, actor);
        var growth = state.hiveColony().spawnedBioforms().get(actor);
        var facts = new FrontierV3ActorBirthFacts(owned, java.util.Optional.ofNullable(growth).map(value -> new SurfaceAnchor(value.position())),
                () -> io.farfrontier.palemirror.frontier.v3.model.KnownPedestrianRouteKnowledge.forFrontier(state)
                    .forProfile(owned.location().navigationProfile()).geometry(),
                body -> FrontierV3ActorExactItemProjection.prepareNew(state, actor, body)
                    && FrontierV3ActorCarryProjection.prepareNew(state, actor, body));
        return materialize(level, facts, request);
    }

    static Result materialize(ServerLevel level, FrontierV3ActorBirthFacts facts, BirthRequest request) {
        var state = facts.body(); var actor = state.location();
        var declaration = request.binding().declaration();
        if (!state.owner().subject().equals(declaration.actorId()))
            throw new IllegalArgumentException("body birth facts belong to another actor");
        var ledger = FrontierV3AmbientCarrierLedger.get(level, state.owner().world());
        FrontierV3BodyOperationIntegration.recover(level, state.owner().world(), java.util.Optional.of(actor), ledger, declaration.actorId());
        var ticket = FrontierV3BodyInsertionJournal.get(level, state.owner().world(), declaration.actorId());
        if (ticket != null && (!ticket.binding().equals(request.binding()) || !ticket.current(ledger))) return Result.CONFLICT;
        if (ticket != null && !ticket.ready()) return Result.DEFERRED;
        Admission admission = ticket == null ? admission(state, request.binding(), ledger, level.getEntity(declaration.entityId()) != null)
                : ticket.admission();
        if (ticket != null && (!recognizesDeclaration(state, declaration)
                || state.require(new ActorBodyId(declaration.actorId(), declaration.epoch())).phase() != FencedRecoveryPhase.PREPARED
                || level.getEntity(declaration.entityId()) != null)) return Result.CONFLICT;
        if (admission == Admission.CONFLICT) return Result.CONFLICT;
        if (admission == Admission.DEFERRED
                || !FrontierV3NativeBodyResidence.admissionReady(level, request.surfaces().getFirst())) return Result.DEFERRED;
        // Only the controller has the producer capability. Families supply exact
        // demand and owned projections, never their own creation permission.
        Mob body = FrontierV3ActorCarrierFactory.create(
                FrontierV3ActorCarrierComposition.InventoryEntry.ACTOR_BODY, level, declaration,
                actor.condition());
        var navigationProfile = actor.navigationProfile();
        if (!navigationProfile.matchesDimensions(body.getBbWidth(), body.getBbHeight()))
            throw new IllegalStateException("declared navigation profile differs from Minecraft body: " + declaration.actorId()
                    + "; declared=" + navigationProfile + "; actual=" + body.getBbWidth() + "x" + body.getBbHeight());
        var surfaces = request.surfaces();
        var permission = request.placementPermission();
        var retainedContact = actor.departurePose()
                .map(io.farfrontier.palemirror.frontier.v3.model.execution.ActorDeparturePose::contact);
        if (retainedContact.isPresent() && (request.retainedSpatialPose().isEmpty()
                || !request.retainedSpatialPose().orElseThrow().equals(actor.body())
                || !surfaces.getFirst().equals(retainedContact.orElseThrow().support()))) return Result.CONFLICT;
        // Growth declares a nest-relative column. Its first body can settle
        // onto the surveyed native floor in that column, within its drop
        // capability, without creating a different actor or a route arrival.
        boolean grownFirstContact = admission == Admission.FIRST
                && request.requester() == FrontierV3ActorCarrierComposition.InventoryEntry.AMBIENT_BODY
                && request.retainedSpatialPose().filter(pose -> facts.firstGrowthSurface()
                    .filter(pose.supportingSurface()::equals).isPresent()).isPresent();
        if (retainedContact.isEmpty() && (admission == Admission.RECONSTRUCTION || grownFirstContact) && request.retainedSpatialPose().isPresent()) {
            var pose = request.retainedSpatialPose().orElseThrow();
            if (!actor.body().equals(pose)) return Result.CONFLICT;
            var contact = reconstructionContact(pose, facts.reconstructionGeometry().get(), navigationProfile, surface -> {
                var support = new BlockPos(surface.x(), surface.y(), surface.z());
                return support.above().equals(request.standing().apply(level, support))
                        && (surface.y() != pose.y() || FrontierV3SemanticMovement.point(level, surface).y >= pose.y()
                            && FrontierV3SemanticMovement.point(level, surface).y < pose.y() + 1.0D);
            });
            if (contact.isPresent() && surfaces.getFirst().equals(pose.supportingSurface())) {
                var grounded = contact.orElseThrow();
                surfaces = java.util.stream.Stream.concat(java.util.stream.Stream.of(grounded),
                        surfaces.stream().skip(1)).distinct().toList();
                var original = permission;
                // Vertical settling of an absent body is physical placement,
                // not a new task station or semantic goal arrival. The owner still
                // grants its original pose, while its hard scope bounds the contact.
                permission = surface -> original.apply(surface.equals(grounded) ? pose.supportingSurface() : surface);
            }
        }
        var assessed = retainedContact.isPresent()
                ? FrontierV3BodyPlacement.assessRetained(level, body, retainedContact.orElseThrow(), navigationProfile, request.scope(), permission)
                : FrontierV3BodyPlacement.assess(level, body, surfaces, request.scope(), request.standing(), permission);
        var placement = assessed.surface();
        if (placement.isEmpty()) {
            FrontierV3PhysicalWaitTrace.admission(level,declaration.actorId(),"birth-placement:"+assessed.rejections().stream().limit(8).toList());
            return Result.DEFERRED;
        }
        var point = retainedContact.map(contact -> new net.minecraft.world.phys.Vec3(contact.x(), contact.feetY(), contact.z()))
                .orElseGet(() -> FrontierV3SemanticMovement.point(level, placement.orElseThrow()));
        body.setPos(point.x, point.y, point.z);
        FrontierV3BodyObservation.refreshGroundContact(level, body);
        body.setPersistenceRequired();
        body.setNoAi(true);
        request.binding().stamp(body);
        if (ticket == null) {
            // Family initializers may prepare independent attached-inventory custody.
            // Do not open that dependent boundary while the insertion permit still
            // waits for disk: loss of HOT demand must remain safely cancellable.
            ticket = FrontierV3BodyInsertionJournal.prepare(level, state.owner().world(), ledger, request.binding(), admission, body);
            return Result.DEFERRED; // No server-thread wait or dependent projection.
        }
        body.getPersistentData().putLong(FrontierV3NativeOperationMarkers.LIFETIME,
                ledger.bodyOperation(declaration.actorId()).orElseThrow().participant().incarnation());
        if (!request.projection().initialize(body)) return Result.CONFLICT;
        // Every managed body uses the witnessed resource-transfer port, never autonomous Vanilla pickup.
        body.setCanPickUpLoot(false);
        // Inventory admission belongs to the body owner, not an optional scene/ambient callback.
        if (!facts.resources().initialize(body)) return Result.CONFLICT;
        // A resource projection is not allowed to change the complete physical
        // declaration, and must not have admitted or removed its private body.
        if (body.isRemoved() || !body.isAlive() || !body.position().equals(point) || level.getEntity(declaration.entityId()) != null
                || !FrontierV3ActorOwnerBinding.from(body).filter(request.binding()::equals).isPresent())
            return Result.CONFLICT;
        if (!FrontierV3BodyPlacement.available(level, body, body.getBoundingBox())) return Result.DEFERRED;
        body.getPersistentData().putLong(RESIDENCE_KEY, ticket.residence());
        var result = FrontierV3BodyOperationIntegration.insert(level, body, ledger, ticket);
        if (result.status() == FrontierV3MinecraftOperation.Status.NOT_APPLIED) {
            FrontierV3BodyInsertionJournal.consume(level, ticket); // A refused precondition may leave the unattempted ticket.
            FrontierV3BodyOperationIntegration.reject(level, state.owner().world(), ledger,
                    ledger.bodyOperation(declaration.actorId()).orElseThrow());
        }
        // Both admission boundaries restore the exact unused permission on a synchronous
        // false, or throw if that absence is not provable. A canceled, uncreated insertion
        // is retryable, not a family conflict. Unknown outcomes remain durable and fenced.
        return result.complete() ? Result.APPLIED
                : result.status() == FrontierV3MinecraftOperation.Status.AMBIGUOUS
                    || result.status() == FrontierV3MinecraftOperation.Status.SOURCE_CHANGED ? Result.CONFLICT : Result.DEFERRED;
    }

    /** Known same-column contact only; never relocate a live actor or manufacture missing-body authority. */
    static java.util.Optional<SurfaceAnchor> reconstructionContact(FrontierWorldState state,
            io.farfrontier.palemirror.frontier.v3.model.BodyPosition pose,
            io.farfrontier.palemirror.frontier.v3.model.navigation.UnitNavigationProfile profile,
            java.util.function.Predicate<SurfaceAnchor> currentStandingColumn) {
        return reconstructionContact(pose,
                io.farfrontier.palemirror.frontier.v3.model.KnownPedestrianRouteKnowledge.forFrontier(state).forProfile(profile).geometry(), profile, currentStandingColumn);
    }
    static java.util.Optional<SurfaceAnchor> reconstructionContact(
            io.farfrontier.palemirror.frontier.v3.model.BodyPosition pose,
            io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRouteGeometry geometry) {
        return reconstructionContact(pose, geometry, io.farfrontier.palemirror.frontier.v3.model.navigation.UnitNavigationProfile.VILLAGER, surface -> false);
    }
    static java.util.Optional<SurfaceAnchor> reconstructionContact(
            io.farfrontier.palemirror.frontier.v3.model.BodyPosition pose,
            io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRouteGeometry geometry,
            io.farfrontier.palemirror.frontier.v3.model.navigation.UnitNavigationProfile profile,
            java.util.function.Predicate<SurfaceAnchor> currentStandingColumn) {
        // A positive native contact outranks an older surveyed floor below it.
        // Otherwise reconstruction can try to settle through a still-present
        // block, then reject every admission on the blocked lower column.
        if (currentStandingColumn.test(pose.supportingSurface())) return java.util.Optional.empty();
        // The same candidate policy as COLD; actual native placement still proves
        // collision/clearance before creating the reconstructed body.
        return io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianVerticalSettlement.candidate(
                pose, geometry, profile).filter(surface -> surface.y() != pose.y() || currentStandingColumn.test(surface));
    }

    /** Whole-set recovery preflight uses the same common admission and exact pending ticket. */
    static boolean resumableAdmission(ServerLevel level, FrontierWorldState state, FrontierV3ActorOwnerBinding binding) {
        var ledger = FrontierV3AmbientCarrierLedger.get(level, state.bootstrap().worldId());
        var ticket = FrontierV3BodyInsertionJournal.get(level, state.bootstrap().worldId(), binding.declaration().actorId());
        if (ticket != null) return ticket.binding().equals(binding) && ticket.current(ledger)
                && recognizesDeclaration(state, binding.declaration())
                && ActorBodyAuthority.require(state, ActorBodyAuthority.current(state, binding.declaration().actorId())).phase() == FencedRecoveryPhase.PREPARED
                && level.getEntity(binding.declaration().entityId()) == null;
        var decision = admission(state, binding, ledger, level.getEntity(binding.declaration().entityId()) != null);
        return decision == Admission.FIRST || decision == Admission.RECONSTRUCTION;
    }

    /** Exact physical incarnation plus durable history, never UUID absence alone. */
    static Admission admission(FrontierWorldState state, FrontierV3ActorOwnerBinding binding,
                               FrontierV3AmbientCarrierLedger ledger, boolean bodyPresent) {
        return admission(ActorBodyAuthority.ownedState(state, binding.declaration().actorId()), binding, ledger, bodyPresent);
    }

    /** Same admission policy for independently persisted body facts; never assembles a global world image. */
    static Admission admission(io.farfrontier.palemirror.frontier.v3.model.ActorBodyState state, FrontierV3ActorOwnerBinding binding,
            FrontierV3AmbientCarrierLedger ledger, boolean bodyPresent) {
        var declaration = binding.declaration(); var actor = state.location();
        if (!state.owner().subject().equals(declaration.actorId()) || actor.kind() != declaration.kind()
                || declaration.representation() != FrontierV3ActorCarrierComposition.Representation.LIVE_BODY
                || !SceneLease.deterministicEntityId(state.owner().world(), declaration.actorId()).equals(declaration.entityId()))
            throw new IllegalArgumentException("birth declaration does not identify its canonical actor body");
        var retained = state.recovery().current().get(ActorBodyId.recoveryBindingId(state.owner().subject()));
        if (retained == null || retained.authorityEpoch() != declaration.epoch())
            throw new IllegalArgumentException("birth declaration has an absent or stale physical incarnation");
        if (actor.condition().status() != io.farfrontier.palemirror.frontier.v3.model.ActorLifeStatus.ALIVE
                || retained.phase() != FencedRecoveryPhase.PREPARED || bodyPresent) return Admission.CONFLICT;
        if (ledger.hasDepartureConflict(declaration.actorId())) return Admission.CONFLICT;
        var pending = ledger.pendingAdoption(declaration.actorId()).orElse(null);
        if (pending != null) return pending.matches(binding) ? Admission.DEFERRED : Admission.CONFLICT;
        var first = ledger.firstAdmission(declaration.actorId()).orElse(null);
        if (first != null && first.phase() == FrontierV3ActorFirstAdmission.Phase.PENDING)
            return binding.equals(first.attempt().orElseThrow()) ? Admission.DEFERRED : Admission.CONFLICT;
        var reconciliation = ledger.reconciliation(declaration, bodyPresent);
        if (reconciliation == FrontierV3AmbientCarrierLedger.Reconciliation.READY) {
            return first != null && first.identity().matches(declaration)
                    && first.phase() == FrontierV3ActorFirstAdmission.Phase.ESTABLISHED
                    ? Admission.RECONSTRUCTION : Admission.CONFLICT;
        }
        return reconciliation == FrontierV3AmbientCarrierLedger.Reconciliation.NO_FENCED_CARRIER
                && hasUnusedFirstAdmission(ledger, declaration) ? Admission.FIRST : Admission.CONFLICT;
    }

    static boolean hasUnusedFirstAdmission(FrontierV3AmbientCarrierLedger ledger,
                                           FrontierV3ActorCarrierComposition.Declaration declaration) {
        return ledger.firstAdmission(declaration.actorId()).filter(value ->
                value.identity().matches(declaration) && (value.phase() == FrontierV3ActorFirstAdmission.Phase.NEVER_CREATED
                    || value.phase() == FrontierV3ActorFirstAdmission.Phase.PROVEN_ABSENT
                        && value.attempt().orElseThrow().declaration().equals(declaration))).isPresent();
    }

}
