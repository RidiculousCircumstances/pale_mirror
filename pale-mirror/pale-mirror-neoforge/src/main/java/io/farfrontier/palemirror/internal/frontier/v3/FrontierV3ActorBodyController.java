package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.model.ActorBodyAuthority;
import io.farfrontier.palemirror.frontier.v3.model.ActorBodyState;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorBodyId;
import io.farfrontier.palemirror.frontier.v3.model.FencedRecoveryPhase;
import io.farfrontier.palemirror.frontier.v3.model.FencedRecoveryAsset;
import io.farfrontier.palemirror.frontier.v3.model.FencedRecoveryDisposition;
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
    private record JoinedResidence(long generation) { }
    static boolean residenceReady(Mob body) {
        var joined = JOINED_RESIDENCES.get(body);
        // This fences only this join, not unrelated later owner-journal changes.
        // Other insertion paths already hold their own durable admission ticket.
        return joined == null || joined.generation() == body.getPersistentData().getLong(RESIDENCE_KEY);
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
                        java.util.function.Function<SurfaceAnchor, FrontierV3BodyPlacement.Permission> placementPermission,
                        NewBodyProjection projection,
                        java.util.Optional<io.farfrontier.palemirror.frontier.v3.model.BodyPosition> retainedSpatialPose) {
        BirthRequest(FrontierV3ActorCarrierComposition.InventoryEntry requester,
                     FrontierV3ActorOwnerBinding binding, List<SurfaceAnchor> surfaces,
                     FrontierV3NavigationScope scope,
                     java.util.function.Function<SurfaceAnchor, FrontierV3BodyPlacement.Permission> placementPermission, NewBodyProjection projection) {
            this(requester, binding, surfaces, scope, placementPermission, projection, java.util.Optional.empty());
        }
        BirthRequest {
            FrontierV3ActorCarrierComposition.requireRole(requester, FrontierV3ActorCarrierComposition.Role.ADOPTER);
            Objects.requireNonNull(binding); Objects.requireNonNull(scope);
            Objects.requireNonNull(placementPermission); Objects.requireNonNull(projection);
            Objects.requireNonNull(retainedSpatialPose);
            surfaces = List.copyOf(surfaces);
            if (surfaces.isEmpty()) throw new IllegalArgumentException("body birth requires an explicit placement zone");
            if (binding.declaration().representation() != FrontierV3ActorCarrierComposition.Representation.LIVE_BODY)
                throw new IllegalArgumentException("body birth requires a declared living representation");
        }
    }

    private FrontierV3ActorBodyController() { }

    /** One native residence protocol; callers provide their own resource/return proof. */
    static void observeJoin(ServerLevel level, ActorBodyState state, net.minecraft.world.entity.Entity entity,
            java.util.function.Predicate<FrontierV3ActorBodyDeparture> departureCurrent,
            java.util.function.Function<Mob, java.util.Optional<FrontierV3ActorBodyDeparture>> returnedCapture,
            java.util.function.BiPredicate<FrontierV3ActorBodyDeparture, FrontierV3ActorBodyDeparture> returnedMatches) {
        FrontierV3BodyObservation.forgetDeparture(entity);
        if (!(entity instanceof Mob body) || !body.isAlive()) return;
        var declaration = FrontierV3ActorCarrierComposition.declaredBy(body).orElse(null);
        if (declaration == null || body.level() != level || !recognizesDeclaration(state, declaration)) return;
        var indexed = level.getEntity(declaration.entityId());
        if (indexed != null && indexed != body) return;
        var ledger = FrontierV3AmbientCarrierLedger.get(level, state.owner().world());
        if (!ledger.permitsRecordedOwner(FrontierV3ActorOwnerBinding.body(declaration))
                || !hasKnownResidence(ledger, body, declaration.actorId())) return;
        ensureOrdinaryPhysics(body);
        long residence = body.getPersistentData().getLong(RESIDENCE_KEY);
        var joined = JOINED_RESIDENCES.get(body);
        if (joined != null && joined.generation() == residence) return;
        var receipt = ledger.bodyDeparture(declaration.actorId()).orElse(null);
        if (receipt != null) {
            var actual = returnedCapture.apply(body).orElse(null);
            String rejection = actual == null ? "RETURN_CAPTURE_UNAVAILABLE"
                    : !departureCurrent.test(receipt) ? "DEPARTURE_NOT_CURRENT"
                    : receipt.residenceGeneration() != actual.residenceGeneration() ? "RESIDENCE_MISMATCH"
                    : !receipt.identity().equals(actual.identity()) ? "IDENTITY_MISMATCH"
                    : !returnedMatches.test(receipt, actual) ? "OBSERVATION_MISMATCH"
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
            JOINED_RESIDENCES.put(body, new JoinedResidence(residence)); return;
        }
        if (!FrontierV3ActorBodyRecognition.recorded(level, state, body)) return;
        long next = ledger.beginBodyResidence(FrontierV3ActorOwnerBinding.from(body).orElseThrow().declaration());
        body.getPersistentData().putLong(RESIDENCE_KEY, next);
        // Native entity writes await this journal prefix at the storage boundary;
        // execution/inspection polls the actor receipt instead of stalling each join.
        JOINED_RESIDENCES.put(body, new JoinedResidence(next));
    }

    static boolean hasKnownResidence(FrontierV3AmbientCarrierLedger ledger, net.minecraft.world.entity.Entity body,
                                             io.farfrontier.palemirror.frontier.v3.api.SubjectId actor) {
        return body.getPersistentData().contains(RESIDENCE_KEY, net.minecraft.nbt.Tag.TAG_LONG)
                && ledger.knownBodyResidence(actor, body.getPersistentData().getLong(RESIDENCE_KEY));
    }

    static java.util.Optional<FrontierV3ActorBodyDeparture> capture(ServerLevel level, ActorBodyState state,
            Mob body, boolean departing,
            java.util.Optional<io.farfrontier.palemirror.frontier.v3.model.execution.ActorExecutionId> execution,
            java.util.Optional<FrontierV3StoredAttachedStorage> attachedStorage) {
        var declaration = (departing ? FrontierV3ActorCarrierComposition.declaredByUnloading(body)
                : FrontierV3ActorCarrierComposition.declaredBy(body)).orElse(null);
        if (body.level() != level || declaration == null || !recognizesDeclaration(state, declaration))
            return java.util.Optional.empty();
        var indexed = level.getEntity(declaration.entityId());
        if (indexed != null && indexed != body) return java.util.Optional.empty();
        var ledger = FrontierV3AmbientCarrierLedger.get(level, state.owner().world());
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
        final FrontierV3ActorPocketEvidence.Pockets pockets;
        try {pockets=FrontierV3ActorPocketEvidence.observed(body);}
        catch(IllegalArgumentException unsupportedInventory){return java.util.Optional.empty();}
        var actor = state.location();
        return java.util.Optional.of(new FrontierV3ActorBodyDeparture(declaration.inactiveCarrier(), residence,
                new io.farfrontier.palemirror.frontier.v3.model.SceneMemberPosition(declaration.actorId(), position,
                    health.orElseThrow()),
                actor.body(), actor.condition().health(), execution,
                FrontierV3ActorHandEvidence.observed(off), FrontierV3ActorHandEvidence.observed(main),
                attachedStorage,
                departing?FrontierV3BodyObservation.departurePose(body,new ActorBodyId(declaration.actorId(),declaration.epoch()),FrontierV3BodyObservation.captureForDeparture(body))
                        :FrontierV3BodyObservationSave.returnedDeparturePose(body,new ActorBodyId(declaration.actorId(),declaration.epoch())),pockets));
    }

    static boolean recognizesDeclaration(io.farfrontier.palemirror.frontier.v3.model.ActorBodyState state,
            FrontierV3ActorCarrierComposition.Declaration declaration) {
        return FrontierV3ActorBodyRecognition.declaration(state, declaration);
    }

    /** Physics belongs to the physical incarnation, never its ambient/work presentation.
     * Native travel supplies passive physics independently of steering or path availability.
     * Registration never integrates another turn or awards goal arrival.
     */
    static void ensureOrdinaryPhysics(Mob body) {
        if (!FrontierV3ControlledMobMotion.ordinaryPhysicsRegistered(body))
            FrontierV3ControlledMobMotion.restoreOrdinaryPhysics(body);
    }

    /** Protect the reservation interval before the durable returned-body fence is published. */
    static boolean departureReadPending(ServerLevel level, FrontierV3ActorBodyDeparture receipt) {
        return FrontierV3DepartureReturnReadFence.readPending(level, receipt.observed().body());
    }

    static Result materialize(ServerLevel level, FrontierV3ActorBirthFacts facts, BirthRequest request) {
        var state = facts.body(); var actor = state.location();
        var declaration = request.binding().declaration();
        if (!state.owner().subject().equals(declaration.actorId()))
            throw new IllegalArgumentException("body birth facts belong to another actor");
        var ledger = FrontierV3AmbientCarrierLedger.get(level, state.owner().world());
        FrontierV3BodyOperationIntegration.recover(level, state.owner().world(), java.util.Optional.of(actor), ledger, declaration.actorId());
        var ticket = FrontierV3BodyInsertionPermit.get(level, state.owner().world(), declaration.actorId());
        if (ticket != null && (!ticket.binding().equals(request.binding()) || !ticket.current(ledger))) return Result.CONFLICT;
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
        // The same shapes that recorded this pose on departure decide whether it can be taken again: a body
        // that went cold beside an open door or trapdoor must be able to return there.
        BiFunction<ServerLevel, BlockPos, BlockPos> standing = (world, at) -> FrontierV3StandingPosition.aboveExactFloor(world, at, navigationProfile);
        var surfaces = request.surfaces();
        var permission = request.placementPermission();
        var retainedContact = actor.coldContact().or(() -> actor.departurePose()
                .filter(io.farfrontier.palemirror.frontier.v3.model.execution.ActorDeparturePose::supported)
                .map(io.farfrontier.palemirror.frontier.v3.model.execution.ActorDeparturePose::contact));
        var spatial=actor.coldTransitPoint().or(()->actor.departurePose().filter(pose->!pose.supported()).map(io.farfrontier.palemirror.frontier.v3.model.execution.ActorDeparturePose::point));
        if (retainedContact.isPresent() && (request.retainedSpatialPose().isEmpty()
                || !request.retainedSpatialPose().orElseThrow().equals(actor.body())
                || !surfaces.getFirst().equals(retainedContact.orElseThrow().support()))) return Result.CONFLICT;
        // Growth declares a nest-relative column. Its first body can settle
        // onto the surveyed native floor in that column, within its drop
        // capability, without creating a different actor or a route arrival.
        boolean grownFirstContact = admission == Admission.FIRST
                && request.requester() == FrontierV3ActorCarrierComposition.InventoryEntry.RESIDENT_BODY
                && request.retainedSpatialPose().filter(pose -> facts.firstGrowthSurface()
                    .filter(pose.supportingSurface()::equals).isPresent()).isPresent();
        if (spatial.isEmpty()&&retainedContact.isEmpty() && (admission == Admission.RECONSTRUCTION || grownFirstContact) && request.retainedSpatialPose().isPresent()) {
            var pose = request.retainedSpatialPose().orElseThrow();
            if (!actor.body().equals(pose)) return Result.CONFLICT;
            var contact = reconstructionContact(pose, facts.reconstructionGeometry().get(), navigationProfile, surface -> {
                var support = new BlockPos(surface.x(), surface.y(), surface.z());
                return support.above().equals(standing.apply(level, support))
                        && (surface.y() != pose.y() || FrontierV3SemanticMovement.point(level, surface, navigationProfile.width()).y >= pose.y()
                            && FrontierV3SemanticMovement.point(level, surface, navigationProfile.width()).y < pose.y() + 1.0D);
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
        // A body saved lying down returns standing where its owner now places it; lying down again is a new contact.
        if (body.isSleeping()) body.stopSleeping();
        final net.minecraft.world.phys.Vec3 point;
        if(spatial.isPresent()) {
            var at=spatial.orElseThrow();var cell=new io.farfrontier.palemirror.frontier.v3.model.BlockPosition((int)Math.floor(at.x()),(int)Math.floor(at.y()),(int)Math.floor(at.z()));
            if(request.retainedSpatialPose().filter(actor.body()::equals).isEmpty()||!request.scope().permits(cell)
                    ||!permission.apply(actor.supportingSurface()).allowed())return Result.CONFLICT;
            point=new net.minecraft.world.phys.Vec3(at.x(),at.y(),at.z());
            body.setPos(point.x,point.y,point.z);
            var box=body.getBoundingBox();
            for(int x=(int)Math.floor(box.minX);x<=(int)Math.floor(box.maxX);x++)for(int z=(int)Math.floor(box.minZ);z<=(int)Math.floor(box.maxZ);z++)
                if(!FrontierV3LoadedWorld.ready(level,new BlockPos(x,(int)Math.floor(box.minY),z)))return Result.DEFERRED;
            if(!FrontierV3BodyPlacement.available(level,body,box))return Result.DEFERRED;
        }else{
        var assessed = retainedContact.isPresent()
                ? FrontierV3BodyPlacement.assessRetained(level, body, retainedContact.orElseThrow(), navigationProfile, request.scope(), permission)
                : FrontierV3BodyPlacement.assess(level, body, surfaces, request.scope(), standing, permission);
        var placement = assessed.surface();
        if (placement.isEmpty()) {
            FrontierV3PhysicalWaitTrace.admission(level,declaration.actorId(),"birth-placement:"+assessed.rejections().stream().limit(8).toList());
            return Result.DEFERRED;
        }
        point = retainedContact.map(contact -> new net.minecraft.world.phys.Vec3(contact.x(), contact.feetY(), contact.z()))
                .orElseGet(() -> FrontierV3SemanticMovement.point(level, placement.orElseThrow(), navigationProfile.width()));
        }
        body.setPos(point.x, point.y, point.z);
        FrontierV3BodyObservation.refreshGroundContact(level, body);
        body.setPersistenceRequired();
        body.setNoAi(true);
        request.binding().stamp(body);
        if (ticket == null) {
            // Family initializers may prepare independent attached-inventory custody.
            // Do not open that dependent boundary while the insertion permit still
            // waits for disk: loss of HOT demand must remain safely cancellable.
            ticket = FrontierV3BodyInsertionPermit.prepare(level, state.owner().world(), ledger, request.binding(), admission, body);
            return Result.DEFERRED; // No server-thread wait or dependent projection.
        }
        body.getPersistentData().putLong(FrontierV3NativeObjectIdentity.LIFETIME,
                ledger.bodyOperation(declaration.actorId()).orElseThrow().participant().incarnation());
        if (!request.projection().initialize(body)) return Result.CONFLICT;
        // Inventory admission belongs to the body owner, not an optional scene/ambient callback.
        var resources = java.util.Objects.requireNonNull(facts.resources().prepare(body));
        if (!resources.ready()) {
            FrontierV3PhysicalWaitTrace.admission(level, declaration.actorId(), "birth-resources:" + resources.waitingFor().orElseThrow());
            return Result.DEFERRED;
        }
        // A resource projection is not allowed to change the complete physical
        // declaration, and must not have admitted or removed its private body.
        if (body.isRemoved() || !body.isAlive() || !body.position().equals(point) || level.getEntity(declaration.entityId()) != null
                || !FrontierV3ActorOwnerBinding.from(body).filter(request.binding()::equals).isPresent())
            return Result.CONFLICT;
        if (!FrontierV3BodyPlacement.available(level, body, body.getBoundingBox())) return Result.DEFERRED;
        body.getPersistentData().putLong(RESIDENCE_KEY, ticket.residence());
        var result = FrontierV3BodyOperationIntegration.insert(level, body, ledger, ticket);
        if (result.complete()) {
            var observation = FrontierV3BodyObservation.capture(body);
            var id = new ActorBodyId(declaration.actorId(), declaration.epoch());
            var present = new io.farfrontier.palemirror.frontier.v3.model.execution.ActorBodyPresent(id,
                    actor.body(), actor.condition().health(), spatial.isPresent()?observation.position():observation.supportedBody().orElseThrow(),
                    FrontierV3HealthObservation.survivor(body.getHealth()).orElseThrow(), actor.departurePose(),
                    FrontierV3BodyObservation.departurePose(body,id,observation));
            FrontierV3OperationLedger.get(level).bindOwnerCommand(result.ticket(), new FrontierV3OperationLedger.OwnerCommand(
                    new io.farfrontier.palemirror.frontier.v3.api.CommandId("body-admission:" + result.ticket()), present));
        }

        if (result.status() == FrontierV3MinecraftOperation.Status.NOT_APPLIED) {
            FrontierV3BodyInsertionPermit.consume(level, ticket); // A refused precondition may leave the unattempted ticket.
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
