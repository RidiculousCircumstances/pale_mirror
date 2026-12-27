package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.model.ownership.EquipmentContainerMove;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.ResourceStockSource;
import io.farfrontier.palemirror.frontier.v3.model.ownership.SettlementActivityState;
import io.farfrontier.palemirror.frontier.v3.model.ownership.GuardRecruitmentState;
import io.farfrontier.palemirror.frontier.v3.model.ownership.ExactEquipmentState;
import io.farfrontier.palemirror.frontier.v3.model.combat.CombatTarget;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorBodyId;
import io.farfrontier.palemirror.frontier.v3.model.security.SecurityEvent;
import io.farfrontier.palemirror.frontier.v3.model.security.SecurityState;
import io.farfrontier.palemirror.frontier.v3.model.security.GuardMission;
import java.util.*;
import java.util.function.LongSupplier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.*;
import org.apache.pekko.actor.typed.ActorSystem;

/** Native observation routing only; the persistent security owner decides responses and retains the facts. */
final class FrontierV3ResidentSecurity {
    private final FrontierBootstrap bootstrap;
    private final Map<SubjectId, FrontierV3ResidentOwners.ResidentHandle> residents;
    private final Map<SubjectId, FrontierV3SecurityOwners.Handle> homes;
    private final FrontierV3SecurityOwners.Bindings bindings;
    private final Map<SubjectId, FrontierV3OwnedSecurityConfirmation> confirmations;
    private final Runnable ready;
    private final ActorSystem<?> system;
    private final Map<SubjectId, FrontierV3OwnedGuard> guards = new LinkedHashMap<>();
    private int guardCursor;
    private final FrontierV3OwnedRoutePatrol routePatrols;
    private final FrontierV3OwnedGuardEmployment employment;
    private final FrontierV3OwnedSecurityDispatch dispatch;
    FrontierV3ResidentSecurity(FrontierBootstrap bootstrap, Map<SubjectId, FrontierV3ResidentOwners.ResidentHandle> residents,
            FrontierV3SecurityOwners.Bindings bindings, ActorSystem<?> system, LongSupplier tick, Runnable ready) {
        this.bootstrap = Objects.requireNonNull(bootstrap); this.residents = Map.copyOf(residents); this.bindings = Objects.requireNonNull(bindings); this.homes = bindings.homes(); this.ready = Objects.requireNonNull(ready); this.system = system;
        var receipts = new LinkedHashMap<SubjectId, FrontierV3OwnedSecurityConfirmation>();
        homes.forEach((id, home) -> receipts.put(id, new FrontierV3OwnedSecurityConfirmation(home, system, tick, ready))); confirmations = Map.copyOf(receipts);
        employment = new FrontierV3OwnedGuardEmployment(bootstrap, residents, bindings, system, ready);
        dispatch = new FrontierV3OwnedSecurityDispatch(bootstrap, residents, bindings, system, ready);
        routePatrols = new FrontierV3OwnedRoutePatrol(bootstrap, bindings, residents, system, ready);
    }
    FrontierV3SecurityOwners.Bindings bindings() { return bindings; }
    /** Recorder-only projection of already published owners; never wakes or reconciles them. */
    boolean traceFacts(Mob nativeBody, SubjectId actor, long epoch, com.google.gson.JsonObject row) {
        var person = residents.get(actor); if (person == null) return false;
        row.addProperty("ownerModel", "PEKKO_PERSISTENT"); row.addProperty("combatClock", "WORLD");
        var facts = person.actuationFacts().orElse(null); var activity = person.authorityView().flatMap(value -> value.state().current()).orElse(null);
        if (facts == null || activity == null || !FrontierV3ActorActuation.current(facts,
                new io.farfrontier.palemirror.frontier.v3.model.execution.ActorActuationId(new ActorBodyId(actor, epoch), activity.execution()), nativeBody)) return true;
        var current = activity.execution(); row.addProperty("activity", current.activityKind().name()); row.addProperty("owner", current.activityOwnerId().value());
        var position = new com.google.gson.JsonObject(); var point = facts.location().supportingSurface();
        position.addProperty("x", point.x()); position.addProperty("y", point.y()); position.addProperty("z", point.z()); row.add("canonicalPosition", position);
        var fight = bindings.combat().get(current.activityOwnerId()); var state = fight == null || fight.failed() ? null : fight.state().orElse(null);
        if (state == null) return true;
        row.addProperty("combatPending", state.busy()); row.addProperty("combatLastAttempt", state.lastAttempt());
        state.ranged().pending().filter(value -> value.request().shot().attacker().execution().equals(current)).ifPresent(value -> {
            var shot = value.request().shot(); row.addProperty("rangedTechnique", shot.technique().name()); row.addProperty("rangedAttempt", shot.attemptOrdinal());
            row.addProperty("rangedPreparedAt", shot.preparedAt()); row.addProperty("rangedPhase", value.phase().name()); row.addProperty("rangedNativeClosed", value.nativeClosed());
        });
        Optional.ofNullable(state.mechanics().ranged().followups().get(current.activityOwnerId())).filter(value -> value.execution().equals(current)).ifPresent(value -> {
            row.addProperty("lastRangedTechnique", value.technique().name()); row.addProperty("lastRangedEmissionAt", value.atTick());
        });
        var home = homes.get(person.declaration().settlementId());
        var appointment = home == null ? null : home.view().map(value -> value.state().appointments().get(current.activityOwnerId())).orElse(null);
        var guard = guards.get(current.activityOwnerId());
        if (appointment != null && guard != null) home.view().flatMap(value -> value.state().security().response(current.activityOwnerId()))
                .ifPresent(response -> guard.traceMovement(row, appointment.duty(), response.assignedAt()));
        return true;
    }
    boolean ownsHome(SubjectId home) { return homes.containsKey(home); }
    boolean observedDamage(ServerLevel level, LivingEntity victim, Entity attacker, float damage) {
        var declaration = FrontierV3ActorCarrierComposition.declaredBy(victim).orElse(null);
        var resident = declaration == null ? null : residents.get(declaration.actorId());
        if (resident == null) return false;
        var body = FrontierV3PersistentHosts.independentBody(level, declaration.actorId()).orElseThrow(
                () -> new IllegalStateException("native resident damage without a recovered body owner"));
        if (!victim.getUUID().equals(ActorBodyId.entityId(bootstrap.worldId(), declaration.actorId()))
                || !FrontierV3ActorBodyRecognition.recorded(level, body, victim)) return true;
        var exact = new ActorBodyId(declaration.actorId(), declaration.epoch()); body.require(exact);
        var target = new CombatTarget(attacker instanceof ServerPlayer ? CombatTarget.Kind.PLAYER : CombatTarget.Kind.HOSTILE_MOB,
                attacker.getUUID(), level.dimension().location().toString());
        int radius = bootstrap.ruleset().security().observationRadius();
        var seen = victim.distanceToSqr(attacker) <= radius * (double) radius && victim.hasLineOfSight(attacker)
                ? Optional.of(position(attacker)) : Optional.<BlockPosition>empty();
        var home = resident.declaration().settlementId();
        FrontierV3ConfirmedNativeEvent.capture(level, home, new SecurityEvent.Incident(home, exact, target, position(victim), seen, damage)); return true;
    }
    Optional<Boolean> confirm(ServerLevel level, UUID ticket, FrontierPayload fact) {
        SubjectId home = switch (fact) {
            case SecurityEvent.Incident incident -> incident.home();
            case SecurityEvent.ContactEnded ended -> ended.home();
            default -> null;
        };
        var confirmation = home == null ? null : confirmations.get(home);
        if (confirmation == null) return Optional.empty();
        var ledger = FrontierV3OperationLedger.get(level);
        var command = ledger.ownerCommand(ticket).orElseThrow();
        if (!ledger.require(ticket).ownerClosed() && !confirmation.available(command.id())) return Optional.of(false);
        return Optional.of(FrontierV3ConfirmedNativeEvent.confirm(ledger, confirmation, ticket));
    }
    void tick(ServerLevel level, FrontierV3ResidentEnvironment environment) {
        employment.advance(level, environment);
        dispatch.advance(level, environment);
        var addresses = bindings.combat();
        for (var entry : addresses.entrySet()) if (!guards.containsKey(entry.getKey())) {
            var home = homes.values().stream().filter(candidate -> candidate.view().map(value -> value.state().appointments().containsKey(entry.getKey())).orElse(false)).findFirst().orElse(null);
            if (home != null) guards.put(entry.getKey(), new FrontierV3OwnedGuard(bootstrap, home, entry.getValue(), bindings, residents, system, ready));
        }
        var budget = new FrontierV3PhysicalTransitionBudget(1_000_000L, System::nanoTime);
        routePatrols.advance(level, environment, budget);
        if (guards.isEmpty()) return;
        var ordered = List.copyOf(guards.values()); int count = Math.min(8, ordered.size());
        for (int index = 0; index < count && budget.tryStart(); index++) {
            guardCursor = Math.floorMod(guardCursor, ordered.size()); ordered.get(guardCursor).advance(level, environment); guardCursor++;
        }
    }
    String actorDiagnostic(ServerLevel level, SubjectId actor) {
        var appointment = homes.values().stream().flatMap(home -> home.view().stream()).flatMap(home -> home.state().appointments().values().stream())
                .filter(value -> value.duty().execution().actorId().equals(actor)).findFirst().orElse(null);
        var resident = residents.get(actor);
        var seed = resident == null ? Optional.<FrontierV3SecurityOwners.EquipmentHandle>empty() : bindings.equipment().values().stream()
                .filter(item -> appointment != null ? item.owner.subject().equals(appointment.duty().weapon())
                        : item.seed.item().economicOwnerId().equals(resident.declaration().settlementId())
                            && GuardEquipment.RECRUITMENT_REQUIREMENTS.serviceable(bootstrap.ruleset().tools(), item.seed.item()))
                .sorted(java.util.Comparator.comparing(item -> item.owner.subject())).findFirst();
        var input = seed.map(item -> ",\"equipmentInputPosition\":" + FrontierV3ServerDiagnostic.position(BodyPosition.above(item.seed.serviceStation()))).orElse("");
        input += seed.flatMap(value -> value.state().map(state -> {
            var position = value.seed.surface().position(); Integer count = null;
            var container = FrontierV3FixedContainerProviders.inspect(level, new net.minecraft.core.BlockPos(position.x(), position.y(), position.z()), value.seed.container()).orElse(null);
            if (container != null) {
                count = 0;
                for (int slot = 0; slot < container.inventory().getContainerSize(); slot++)
                    if (FrontierV3ExactItemPresentation.exactMatch(container.inventory().getItem(slot), state.lastItem())) count += container.inventory().getItem(slot).getCount();
            }
            return ",\"inputEquipmentLoanHeld\":" + state.reservation().isPresent() + ",\"inputEquipmentStored\":"
                    + (!state.retired() && state.item().custody() instanceof InventoryCustody.ContainerSlot) + ",\"inputEquipmentNativeStoredCount\":" + count
                    + ",\"inputEquipmentTransferPending\":" + state.transfer().isPresent() + ",\"inputEquipmentLastOutcome\":\""
                    + state.lastClosedTransfer().map(done -> done.observed().outcome().name()).orElse("NONE") + "\"" + inputMenuMoveDiagnostic(level,state);
        })).orElse("");
        if (resident != null) {
            var economy = bindings.economies().get(resident.declaration().settlementId());
            input += economy == null ? "" : economy.state().map(value -> ",\"economicOfferSequence\":" + value.offerSequence()
                    + ",\"economicGuardTarget\":" + value.guardTarget()
                    + ",\"economicOfferPending\":" + value.pending().isPresent()
                    + ",\"economicGuardPermitted\":" + value.permissions().permits(ResidentWorkKind.GUARD, actor)).orElse("");
        }
        if (resident != null) {
            var local = homes.get(resident.declaration().settlementId());
            var roster = local == null ? List.<io.farfrontier.palemirror.frontier.v3.model.ownership.GuardRecruitmentState.Appointment>of()
                    : local.view().map(value -> List.copyOf(value.state().appointments().values())).orElse(List.of());
            int armed = 0; net.minecraft.world.entity.Entity observed = null;
            for (var member : roster) {
                var resource = bindings.equipment().get(member.duty().weapon());
                var carrier = level.getEntity(ActorBodyId.entityId(bootstrap.worldId(), member.duty().execution().actorId()));
                if (resource != null && carrier instanceof Mob mob && mob.isAlive() && member.duty().phase() == GuardDuty.Phase.ON_DUTY
                        && resource.state().filter(value -> !value.retired() && value.item().custody().equals(new InventoryCustody.Actor(member.duty().execution().actorId()))
                            && FrontierV3ExactItemPresentation.exactMatch(mob.getMainHandItem(), value.item())).isPresent()) { armed++; observed = carrier; }
            }
            long savedCold = roster.stream().filter(member -> {
                var person = residents.get(member.duty().execution().actorId());
                return person != null && person.bodyView().filter(view -> FrontierV3BodyVacancy.read(level, view.state())
                        .filter(vacancy -> vacancy.kind() == io.farfrontier.palemirror.frontier.v3.model.ownership.ActorBodyTravel.Vacancy.Kind.FENCED_SAVED).isPresent()).isPresent();
            }).count();
            boolean coldResponseTravel = local != null && local.view().filter(view -> roster.stream().anyMatch(member -> {
                var person = residents.get(member.duty().execution().actorId());
                return view.state().security().response(member.duty().id()).isPresent() && person != null
                        && person.bodyView().filter(body -> body.state().travel().isPresent()
                            && FrontierV3BodyVacancy.read(level, body.state()).isPresent()).isPresent();
            })).isPresent();
            input += ",\"homeSavedColdGuardCount\":" + savedCold + ",\"homeHasColdResponseTravel\":" + coldResponseTravel;
            input += ",\"homeGuardCount\":" + roster.size() + ",\"homeArmedGuardCount\":" + armed;
            if (local != null && local.peerRead().isPresent()) {
                var peers = local.peerRead().orElseThrow();
                input += ",\"homeSecurityEquipmentReads\":" + peers.equipment()
                        + ",\"homeSecurityAuthorityReads\":" + peers.authorities()
                        + ",\"homeSecurityStockRevision\":" + peers.stockRevision();
            }
            long used = roster.stream().map(value -> bindings.equipment().get(value.duty().weapon())).filter(Objects::nonNull)
                    .filter(value -> value.state().filter(state -> state.lastItem().condition().damage() > 0).isPresent()).count();
            input += ",\"homeMultipleGuardWeaponsUsed\":" + (used >= 2);
            var homeState = local == null ? null : local.view().map(value -> value.state()).orElse(null);
            var coordinator = bindings.encounters().get(resident.declaration().settlementId());
            var encounter = coordinator == null ? null : coordinator.view().map(value -> value.state()).orElse(null);
            input += ",\"homeCombatCoordinatorRecovered\":" + (encounter != null)
                    + ",\"homeCombatParticipantCount\":" + (encounter == null ? -1 : encounter.plans().values().stream().mapToInt(value -> value.participants().size()).sum())
                    + ",\"homeCombatCommitmentCount\":" + (encounter == null ? -1 : encounter.committed().size())
                    + ",\"homeCombatDistinctRoles\":" + (encounter != null && encounter.plans().values().stream()
                        .anyMatch(value -> value.participants().values().stream().map(member -> member.role()).distinct().count() > 1));
            input += ",\"homeContactCount\":" + (homeState == null ? -1 : homeState.security().contactsIn(resident.declaration().settlementId()).size());
            var assigned = homeState == null ? Map.<SubjectId, io.farfrontier.palemirror.frontier.v3.model.security.SecurityState.Response>of()
                    : homeState.security().responsesIn(resident.declaration().settlementId());
            input += ",\"homeUnpostedGuardCount\":" + roster.stream().filter(value -> value.duty().mission()
                        .filter(mission -> !mission.post().target().equals(resident.declaration().settlementId())).isEmpty()).count()
                    + ",\"homeResponseCount\":" + assigned.size()
                    + ",\"homeReinforcementCount\":" + assigned.values().stream().filter(value -> !value.engagement().kind().local()).count()
                    + ",\"homeReturningGuardCount\":" + roster.stream().filter(value -> value.duty().mission().filter(mission -> mission.stage() == GuardMission.Stage.RETURN).isPresent()).count()
                    + ",\"homeSearchingGuardCount\":" + roster.stream().filter(value -> value.duty().mission().filter(mission -> mission.stage() == GuardMission.Stage.SEARCH).isPresent()).count();
            var subjectBody = level.getEntity(ActorBodyId.entityId(bootstrap.worldId(), actor));
            boolean allBeyondScene = subjectBody != null && !roster.isEmpty() && roster.stream().allMatch(member -> {
                var carrier = level.getEntity(ActorBodyId.entityId(bootstrap.worldId(), member.duty().execution().actorId()));
                return carrier != null && carrier.distanceToSqr(subjectBody) > (double) FrontierV3SceneDemand.RADIUS_BLOCKS * FrontierV3SceneDemand.RADIUS_BLOCKS;
            });
            input += ",\"homeAllGuardsBeyondActorScene\":" + allBeyondScene;
            long nearbyGuards = subjectBody == null ? -1 : roster.stream().filter(value -> {
                var guardBody = level.getEntity(ActorBodyId.entityId(bootstrap.worldId(), value.duty().execution().actorId()));
                return guardBody instanceof Mob mob && mob.isAlive() && new SurfaceAnchor(position(mob)).manhattanDistance(new SurfaceAnchor(position(subjectBody)))
                        <= bootstrap.ruleset().security().observationRadius();
            }).count();
            input += ",\"homeGuardsNearActor\":" + nearbyGuards;
            var intercepts = roster.stream().map(value -> value.duty()).filter(duty -> assigned.containsKey(duty.id()))
                    .flatMap(duty -> duty.mission().stream()).filter(mission -> mission.stage() == GuardMission.Stage.INTERCEPT).map(GuardMission::station).toList();
            input += ",\"homeCombatAttackStationConflict\":" + (intercepts.stream().distinct().count() != intercepts.size());
            var visibleRoster = new com.google.gson.JsonArray();
            for (var member : roster.stream().sorted(Comparator.comparing(value -> value.duty().id())).limit(16).toList()) {
                var row = new com.google.gson.JsonObject(); var role = member.duty();
                row.addProperty("actor", role.execution().actorId().value()); row.addProperty("generation", role.execution().generation());
                row.addProperty("phase", role.phase().name()); row.addProperty("mission", role.mission().map(value -> value.stage().name()).orElse("NONE"));
                row.addProperty("response", assigned.containsKey(role.id()));
                row.addProperty("combatRole", encounter == null ? "NONE" : encounter.plans().values().stream()
                        .map(value -> value.participants().get(role.id())).filter(Objects::nonNull).map(value -> value.role().name()).findFirst().orElse("NONE"));
                row.add("attackStation", role.mission().filter(value -> value.stage() == GuardMission.Stage.INTERCEPT)
                        .map(value -> com.google.gson.JsonParser.parseString(FrontierV3ServerDiagnostic.position(value.station().standingBody())))
                        .orElse(com.google.gson.JsonNull.INSTANCE));
                var resource = bindings.equipment().get(role.weapon());
                row.addProperty("weaponDamage", resource == null ? -1 : resource.state().map(value -> value.lastItem().condition().damage()).orElse(-1));
                row.addProperty("responseKind", Optional.ofNullable(assigned.get(role.id())).map(value -> value.engagement().kind().name()).orElse("NONE"));
                row.add("post", role.mission().map(value -> com.google.gson.JsonParser.parseString(FrontierV3ServerDiagnostic.position(value.post().station().standingBody())))
                        .orElse(com.google.gson.JsonNull.INSTANCE));
                var carrier = level.getEntity(ActorBodyId.entityId(bootstrap.worldId(), role.execution().actorId()));
                row.addProperty("nativePresent", carrier != null);
                row.addProperty("bodyEpoch", carrier == null ? -1 : FrontierV3ActorCarrierComposition.declaredBy(carrier).map(value -> value.epoch()).orElse(-1L));
                row.addProperty("atPost", carrier instanceof Mob mob && role.mission().filter(value -> value.response().isEmpty()
                        && FrontierV3SemanticMovement.arrived(level, mob, value.post().station())).isPresent());
                if (carrier != null) row.add("position", com.google.gson.JsonParser.parseString(FrontierV3ServerDiagnostic.position(BodyPosition.above(new SurfaceAnchor(position(carrier))))));
                visibleRoster.add(row);
            }
            input += ",\"homeGuardRosterTruncated\":" + (roster.size() > 16) + ",\"homeGuardRoster\":" + visibleRoster;
            if (armed == 1 && observed != null) input += ",\"homeGuardPosition\":" + FrontierV3ServerDiagnostic.position(BodyPosition.above(new SurfaceAnchor(position(observed))))
                    + ",\"homeGuardUuid\":\"" + observed.getUUID() + "\"";
            if (roster.size() == 1) {
                var member = roster.getFirst(); var release = member.retirement(); var exit = release.flatMap(value -> value.exit());
                var guardName = residents.get(member.duty().execution().actorId()).authorityView().flatMap(value -> value.state().profile()).map(value -> value.name()).orElse("");
                input += ",\"homeGuardActor\":\"" + FrontierV3ServerDiagnostic.quote(member.duty().execution().actorId().value()) + "\""
                        + ",\"homeGuardName\":\"" + FrontierV3ServerDiagnostic.quote(guardName) + "\""
                        + ",\"homeGuardGeneration\":" + member.duty().execution().generation()
                        + ",\"homeGuardMission\":\"" + member.duty().mission().map(value -> value.stage().name()).orElse("NONE") + "\""
                        + ",\"homeGuardVisitOrdinal\":" + member.duty().mission().map(value -> value.visitOrdinal()).orElse(-1L)
                        + ",\"homeGuardProtectedTargetId\":\"" + member.duty().mission().map(value -> FrontierV3ServerDiagnostic.quote(value.target().value())).orElse("NONE") + "\""
                        + ",\"homeGuardProtectedTargetKind\":\"" + member.duty().mission().map(value -> value.targetKind().name()).orElse("NONE") + "\""
                        + ",\"homeGuardWatchUntil\":" + member.duty().mission().map(value -> value.watchUntil()).orElse(0L)
                        + ",\"homeGuardNativeAtPost\":" + (observed instanceof Mob mob && member.duty().mission().filter(value -> value.response().isEmpty()
                            && FrontierV3SemanticMovement.arrived(level, mob, value.post().station())).isPresent())
                        + ",\"homeGuardStation\":" + member.duty().mission().map(value -> FrontierV3ServerDiagnostic.position(value.station().standingBody())).orElse("null")
                        + ",\"homeGuardReleasePhase\":\"" + release.map(value -> value.phase().name()).orElse("NONE")
                        + "\",\"homeGuardExitGoalRetained\":" + exit.isPresent()
                        + ",\"homeGuardExitReplanned\":" + exit.filter(value -> value.order().goalRevision() > release.orElseThrow().activity().operation().sequence()).isPresent()
                        + ",\"homeGuardExitRequiresClimb\":" + exit.filter(value -> value.order().legalStations().stream()
                            .allMatch(surface -> surface.y() > member.duty().source().station().y())).isPresent()
                        + ",\"homeGuardExitGoalRevision\":" + exit.map(value -> value.order().goalRevision()).orElse(-1L)
                        + ",\"homeGuardExitFeetTargets\":[" + exit.stream().flatMap(value -> value.order().legalStations().stream())
                            .map(surface -> FrontierV3ServerDiagnostic.position(surface.standingBody())).collect(java.util.stream.Collectors.joining(",")) + "]";
            }
        }
        if (resident != null) {
            input += ",\"homeDispatchGate\":\"" + FrontierV3ServerDiagnostic.quote(dispatch.diagnostic(resident.declaration().settlementId())) + "\"";
            var home = homes.get(resident.declaration().settlementId());
            long supplied = home == null ? 0 : home.view().stream().flatMap(value -> value.state().appointments().values().stream())
                    .filter(value -> value.duty().method() == io.farfrontier.palemirror.frontier.v3.model.combat.CombatMethod.CROSSBOW && value.duty().phase() == GuardDuty.Phase.ON_DUTY)
                    .map(value -> stockRead(level, value.duty().execution().actorId(), value))
                    .filter(value -> value != null && value.owned() > 0 && value.owned() == value.nativeCount() && !value.supplyPending() && !value.effectPending()).count();
            input += ",\"homeRangedGuardSuppliedCount\":" + supplied;
        }
        input += deathDiagnostic(level, actor);
        var stockNative=FrontierV3PersistentHosts.stockNative(level);
        if(stockNative!=null && resident!=null)input+=stockNative.diagnostic(level,resident.declaration().settlementId());
        if (resident != null) {
            var household = bindings.activities().get(resident.declaration().settlementId());
            var homeStock = bindings.resources().get(resident.declaration().settlementId());
            if (homeStock != null) input += homeStock.state().map(state -> ",\"homeBread\":" + state.resources().totalQuantity(state.owner().subject(), FoodCatalog.BREAD)
                    + ",\"homeWheat\":" + state.resources().totalQuantity(state.owner().subject(), "minecraft:wheat")
                    + ",\"homeCoal\":" + state.resources().totalQuantity(state.owner().subject(), "minecraft:coal")
                    + ",\"homeBoundBread\":" + state.resources().bindings().values().stream().filter(value -> value.itemKind().equals(FoodCatalog.BREAD)).mapToInt(PhysicalStackBinding::quantity).sum()
                    + ",\"homeColdSources\":" + state.sources().containers().values().stream().filter(ResourceStockSource::permitsCold).count()
                    + ",\"homeHotSources\":" + state.sources().containers().values().stream().filter(value -> value.phase() == ResourceStockSource.Phase.HOT).count()
                    + ",\"homeLoadingSources\":" + state.sources().containers().values().stream().filter(value -> value.phase() == ResourceStockSource.Phase.LOADING).count()
                    + ",\"homeSourceConflicts\":" + state.sources().containers().values().stream().filter(value -> value.phase() == ResourceStockSource.Phase.CONFLICT).count()).orElse("");
            if (household != null) input += household.state().map(state -> {
                var person = state.people().get(actor); if (person == null) return "";
                long nutritionTick = level.getGameTime();
                var metabolism = resident.authorityView().flatMap(view -> view.state().profile())
                        .map(profile -> profile.characteristics().effectiveMetabolismPermille(nutritionTick));
                var currentNutrition = metabolism.map(rate -> person.nutrition().accrueThrough(nutritionTick, bootstrap.ruleset().residentLife(), rate));
                var currentStarvation = resident.bodyView().flatMap(view -> metabolism.map(rate ->
                        resident.authorityView().orElseThrow().state().alive() && view.state().body().location().condition().status() == ActorLifeStatus.ALIVE
                                ? person.starvation().integrateThrough(person.nutrition(), nutritionTick, bootstrap.ruleset().residentLife(), rate) : person.starvation()));
                var mealContainer=person.meal().flatMap(value->value.storageSupply()).map(order->order.containerEndpoint().containerId());
                var mealSource=mealContainer.flatMap(id->Optional.ofNullable(homeStock).flatMap(handle->handle.state())
                        .map(stock->stock.sources().containers().get(id)));
                return ",\"householdRevision\":" + state.revision() + ",\"homeMealsConsumed\":" + state.people().values().stream().mapToLong(SettlementActivityState.Person::mealsConsumed).sum()
                        + ",\"nutritionSatiety\":" + person.nutrition().satietyUnits()
                        + ",\"nutritionCurrentSatiety\":" + currentNutrition.map(value -> Integer.toString(value.satietyUnits())).orElse("null")
                        + ",\"starvationSeverity\":" + person.starvation().severityUnits()
                        + ",\"starvationCurrentSeverity\":" + currentStarvation.map(value -> Integer.toString(value.severityUnits())).orElse("null")
                        + ",\"starvationExposureRemainder\":" + person.starvation().exposureRemainder()
                        + ",\"starvationRecoveryRemainder\":" + person.starvation().recoveryRemainder()
                        + ",\"nutritionEvaluatedAtTick\":" + person.nutrition().lastEvaluatedTick()
                        + ",\"nutritionFractionalProgress\":" + person.nutrition().fractionalProgress()
                        + ",\"nutritionMetabolismPermille\":" + metabolism.map(Object::toString).orElse("null")
                        + ",\"mealsConsumed\":" + person.mealsConsumed() + ",\"mealStage\":\"" + person.meal().map(value -> value.stage().name()).orElse("NONE")
                        + "\",\"mealPhase\":\"" + person.meal().map(value -> value.activity().phase().name()).orElse("NONE")
                        + "\",\"mealSourceContainer\":\"" + FrontierV3ServerDiagnostic.quote(mealContainer.map(SubjectId::value).orElse(""))
                        + "\",\"mealSourcePhase\":\"" + mealSource.map(value->value.phase().name()).orElse("NONE")
                        + "\",\"mealSourceGeneration\":" + mealSource.map(ResourceStockSource::generation).orElse(-1L)
                        + ",\"mealSourcePermitsCold\":" + mealSource.map(ResourceStockSource::permitsCold).orElse(false)
                        + ",\"restKind\":\"" + person.rest().map(value -> value.sleeping() ? "SLEEP" : "LEISURE").orElse("NONE")
                        + "\",\"restStage\":\"" + person.rest().map(value -> value.stage().name() + (value.settled() ? "/SETTLED" : "")).orElse("NONE")
                        + "\",\"restSeat\":\"" + FrontierV3ServerDiagnostic.quote(person.rest().flatMap(value -> value.seat()).map(value -> value.place().id().toString()).orElse(""))
                        + "\",\"restUnits\":" + person.fatigue().map(value -> value.restUnits()).orElse(-1) + ",\"recreationUnits\":" + person.recreation().map(value -> value.units()).orElse(-1)
                        + ",\"productionStage\":\"" + person.production().map(value -> value.stage().name()).orElse("NONE")
                        + "\",\"productionPhase\":\"" + person.production().map(value -> value.phase().name()).orElse("NONE")
                        + "\",\"productionWork\":\"" + person.production().map(value -> value.work().getClass().getSimpleName()).orElse("NONE")
                        + "\",\"productionTrip\":" + person.production().map(value -> value.trip()).orElse(-1)
                        + ",\"productionStation\":\"" + person.production().map(value -> value.station().id().value()).orElse("")
                        + "\",\"householdStockPending\":" + state.stock().isPresent();
            }).orElse("");
        }
        var economy = FrontierV3PersistentHosts.economy(level);
        if (economy != null) input += economy.diagnostic(actor);
        if (resident != null) {
            var group = routePatrols.diagnostic(resident.declaration().settlementId());
            if (!group.isEmpty()) input += "," + group.toString().substring(1, group.toString().length() - 1);
        }
        if (appointment == null) return input + ",\"guardPhase\":null";
        var duty = appointment.duty(); var guard = guards.get(duty.id()); var fight = bindings.combat().get(duty.id());
        var investigation = homes.get(duty.home()).view().flatMap(value -> value.state().security().response(duty.id())).flatMap(SecurityState.Response::investigation);
        input += ",\"guardApproachUntil\":" + investigation.map(SecurityState.Investigation::approachUntil).orElse(0L)
                + ",\"guardSearchUntil\":" + investigation.map(SecurityState.Investigation::searchUntil).orElse(0L);
        input += stockDiagnostic(level, actor, appointment);
        var item = bindings.equipment().get(duty.weapon());
        var entity = level.getEntity(ActorBodyId.entityId(bootstrap.worldId(), actor));
        if (entity instanceof Mob observedBody) {
            var navigation = FrontierV3MinecraftGoalNavigation.observation(observedBody);
            input += ",\"guardNavigationStatus\":\"" + FrontierV3ServerDiagnostic.quote(navigation.status())
                    + "\",\"guardNavigationReason\":\"" + FrontierV3ServerDiagnostic.quote(navigation.reason())
                    + "\",\"guardNavigationBlockers\":[" + navigation.blockers().stream().map(value -> "\""
                        + FrontierV3ServerDiagnostic.quote(value.actorId().value()) + "\"").collect(java.util.stream.Collectors.joining(",")) + "]";
        }
        input += ",\"guardNativeWeaponCurrent\":" + (entity instanceof Mob mob && item!=null && item.state().filter(state->!state.retired()
                && state.item().custody().equals(new InventoryCustody.Actor(actor))
                && FrontierV3ActorHandEvidence.matches(mob.getMainHandItem(),FrontierV3OwnedExactAddress.materializedStack(state.owner(),state.item()))).isPresent());
        boolean atPost = entity instanceof Mob mob && duty.mission().filter(mission -> mission.response().isEmpty()
                && FrontierV3SemanticMovement.arrived(level, mob, mission.post().station())).isPresent();
        return input + nativeRangedDiagnostic(fight, entity) + (guard == null ? "" : guard.patrolDiagnostic(duty)) + ",\"guardMethod\":\"" + duty.method() + "\",\"guardAtPost\":" + atPost
                + ",\"guardPhase\":\"" + duty.phase() + "\",\"guardMission\":\"" + duty.mission().map(mission -> mission.stage().name()).orElse("NONE")
                + "\",\"guardGate\":\"" + FrontierV3ServerDiagnostic.quote(guard == null ? "RECOVERING" : guard.diagnostic())
                + "\",\"guardHasResponse\":" + duty.mission().flatMap(GuardMission::response).isPresent()
                + ",\"guardSearchPausing\":" + duty.mission().flatMap(GuardMission::search).filter(value -> value.pauseUntil() > level.getGameTime()).isPresent()
                + ",\"guardSearchProbe\":" + duty.mission().flatMap(GuardMission::search).map(GuardMission.Search::probe).orElse(-1)
                + ",\"guardSearchPauseUntil\":" + duty.mission().flatMap(GuardMission::search).map(GuardMission.Search::pauseUntil).orElse(0L)
                + ",\"guardSearchSightingRevision\":" + duty.mission().flatMap(GuardMission::search).map(GuardMission.Search::sightingRevision).orElse(0L)
                + ",\"guardSearchVisited\":" + duty.mission().flatMap(GuardMission::search).map(value -> value.visited().size()).orElse(0)
                + ",\"combatPending\":" + (fight != null && fight.state().map(value -> value.busy()).orElse(false))
                + ",\"combatRangedPhase\":\"" + (fight == null ? "NONE" : fight.state().flatMap(value -> value.ranged().pending())
                    .map(value -> value.observed().map(observed -> observed.ammunition().outcome()
                        == io.farfrontier.palemirror.frontier.v3.model.ownership.ResourceStockChange.Outcome.AMBIGUOUS
                            ? "WAITING_NATIVE_OUTCOME" : "CLOSING").orElse(value.phase().name())).orElse("NONE")) + "\""
                + ",\"combatLastAttempt\":" + (fight == null ? 0 : fight.state().map(value -> value.lastAttempt()).orElse(0L))
                + ",\"combatLastRangedAttempt\":" + (fight == null ? 0 : fight.state().flatMap(value -> value.ranged().lastClosed())
                    .map(value -> value.observed().request().shot().attemptOrdinal()).orElse(0L))
                + ",\"combatLastRangedOutcome\":\"" + (fight == null ? "NONE" : fight.state().flatMap(value -> value.ranged().lastClosed())
                    .map(value -> value.observed().ammunition().outcome().name()).orElse("NONE")) + "\""
                + ",\"combatRangedHasEmitted\":" + (fight != null && fight.state().map(value ->
                    Optional.ofNullable(value.mechanics().ranged().followups().get(duty.id())).filter(last -> last.execution().equals(duty.execution())).isPresent()).orElse(false))
                + ",\"combatLastOutcome\":\"" + (fight == null ? "NONE" : fight.state().flatMap(value -> value.lastClosed())
                    .map(value -> value.observed().impact().orElseThrow().name()).orElse("NONE")) + "\""
                + ",\"guardWeaponDamage\":" + (item == null ? -1 : item.state().map(value -> value.lastItem().condition().damage()).orElse(-1));
    }
    private static String nativeRangedDiagnostic(FrontierV3SecurityOwners.CombatHandle fight, net.minecraft.world.entity.Entity entity) {
        var request=fight==null?null:fight.state().flatMap(value->value.ranged().pending()).map(value->value.request()).orElse(null);
        if (!(entity instanceof Mob mob) || request==null
                || mob.getPersistentData().getLong(FrontierV3NativeObjectIdentity.LIFETIME)!=request.attackerIncarnation())
            return ",\"combatRangedNativePreparation\":null";
        var observation=FrontierV3RangedCombatExecutor.preparationObservation(mob,request.shot()).orElse(null);
        return observation==null?",\"combatRangedNativePreparation\":null":",\"combatRangedNativePreparation\":{\"attempt\":"
                +request.shot().attemptOrdinal()+",\"startedAt\":"+observation.startedAt()+",\"clear\":"+observation.clear()+"}";
    }
    private static String inputMenuMoveDiagnostic(ServerLevel level,ExactEquipmentState state) {
        var item=state.lastItem();
        UUID player=item.custody() instanceof InventoryCustody.Player held?held.playerId():state.containerMove().pending()
                .map(EquipmentContainerMove.Pending::request).filter(EquipmentContainerMove.Prepared.class::isInstance)
                .map(EquipmentContainerMove.Prepared.class::cast).map(EquipmentContainerMove.Prepared::player)
                .orElseGet(()->state.containerMove().lastClosed().map(value->value.observed().request())
                    .filter(EquipmentContainerMove.Prepared.class::isInstance).map(EquipmentContainerMove.Prepared.class::cast)
                    .map(EquipmentContainerMove.Prepared::player).orElse(null));
        var nativePlayer=player==null?null:level.getServer().getPlayerList().getPlayer(player);Integer playerCount=null;
        if(nativePlayer!=null) {
            playerCount=0;
            for(int slot=0;slot<nativePlayer.getInventory().getContainerSize();slot++) {
                var stack=nativePlayer.getInventory().getItem(slot);
                if(FrontierV3ExactItemPresentation.exactMatch(stack,item))playerCount+=stack.getCount();
            }
            if(FrontierV3ExactItemPresentation.exactMatch(nativePlayer.containerMenu.getCarried(),item))playerCount+=nativePlayer.containerMenu.getCarried().getCount();
        }
        var carrier=item.custody() instanceof InventoryCustody.WorldCarrier ground?level.getEntity(ground.carrierId()):null;
        var nativeCarrier=carrier instanceof net.minecraft.world.entity.item.ItemEntity drop && !drop.isRemoved()
                && FrontierV3ExactItemPresentation.exactMatch(drop.getItem(),item)?drop:null;
        var pickup=state.groundPickup().pending().map(value->value.request()).orElseGet(()->state.groundPickup().lastClosed().map(value->value.observed().request()).orElse(null));
        String custody=state.retired()?"RETIRED":switch(item.custody()) {
            case InventoryCustody.ContainerSlot ignored -> "CONTAINER";
            case InventoryCustody.Player ignored -> "PLAYER";
            case InventoryCustody.WorldCarrier ignored -> "WORLD_CARRIER";
            case InventoryCustody.Actor ignored -> "ACTOR";
            case InventoryCustody.Cargo ignored -> "CARGO";
        };
        var actorDrop=state.actorDrop().pending().map(value->value.request()).or(()->state.actorDrop().lastClosed().map(value->value.observed().request())).orElse(null);
        var borrower=item.custody() instanceof InventoryCustody.Actor held?held.actorId():actorDrop==null?null:actorDrop.actuation().body().actorId();
        var body=borrower==null?null:level.getEntity(ActorBodyId.entityId(state.owner().world(),borrower));
        Integer nativeHand=body instanceof Mob mob?FrontierV3ExactItemPresentation.exactMatch(mob.getMainHandItem(),item)?mob.getMainHandItem().getCount():0:null;
        return ",\"inputEquipmentId\":\""+item.id().value()+"\",\"inputEquipmentCustody\":\""+custody+"\""
                +",\"inputEquipmentActorDropPending\":"+state.actorDrop().pending().isPresent()
                +",\"inputEquipmentActorDropClosed\":"+state.actorDrop().lastClosed().isPresent()
                +",\"inputEquipmentActorDropOutcome\":\""+state.actorDrop().lastClosed().map(value->value.observed().outcome().name()).orElse("NONE")+"\""
                +",\"inputEquipmentNativeBorrowerHandCount\":"+nativeHand
                +",\"inputEquipmentContainerSlot\":"+(item.custody() instanceof InventoryCustody.ContainerSlot slot?slot.slot():-1)
                +",\"inputEquipmentNativePlayerCount\":"+playerCount+",\"inputEquipmentMenuMovePending\":"+state.containerMove().pending().isPresent()
                +",\"inputEquipmentMenuMoveClosed\":"+state.containerMove().lastClosed().isPresent()
                +",\"inputEquipmentContainerMoveKind\":\""+state.containerMove().pending().map(EquipmentContainerMove.Pending::request)
                    .or(()->state.containerMove().lastClosed().map(value->value.observed().request()))
                    .map(value->value instanceof EquipmentContainerMove.DropPrepared?"DROP":"MENU").orElse("NONE")+"\""
                +",\"inputEquipmentMenuMoveOutcome\":\""+state.containerMove().lastClosed().map(value->value.observed().outcome().name()).orElse("NONE")+"\""
                +",\"inputEquipmentRetired\":"+state.retired()+",\"inputEquipmentPickupPending\":"+state.groundPickup().pending().isPresent()
                +",\"inputEquipmentPickupClosed\":"+state.groundPickup().lastClosed().isPresent()
                +",\"inputEquipmentPickupDisposition\":\""+(pickup==null?"NONE":pickup.disposition().name())+"\""
                +",\"inputEquipmentPickupOutcome\":\""+state.groundPickup().lastClosed().map(value->value.observed().outcome().name()).orElse("NONE")+"\""
                +",\"inputEquipmentTossPending\":"+state.playerToss().pending().isPresent()+",\"inputEquipmentTossClosed\":"+state.playerToss().lastClosed().isPresent()
                +",\"inputEquipmentNativeCarrierCount\":"+(nativeCarrier==null?0:nativeCarrier.getItem().getCount())
                +",\"inputEquipmentCarrierGrounded\":"+(nativeCarrier!=null && nativeCarrier.onGround())
                +",\"inputEquipmentCarrierPosition\":"+(nativeCarrier==null?"null":FrontierV3ServerDiagnostic.position(new BlockPosition(
                    nativeCarrier.blockPosition().getX(),nativeCarrier.blockPosition().getY(),nativeCarrier.blockPosition().getZ())));
    }
    private record StockRead(String phase,int owned,int nativeCount,boolean supplyPending,boolean effectPending) { }
    private StockRead stockRead(ServerLevel level, SubjectId actor, GuardRecruitmentState.Appointment appointment) {
        var access = appointment.stock().orElse(null);
        if (access == null) return null;
        var resource = bindings.resources().get(access.access().target().subject());
        var read = resource == null || resource.failed() ? null : resource.read().orElse(null);
        int owned = read == null ? -1 : read.actors().getOrDefault(actor, List.of()).stream().mapToInt(account ->
                read.state().resources().unclaimedQuantity(account.id(), appointment.duty().home(), GuardAmmunition.ARROW)).sum();
        var body = level.getEntity(ActorBodyId.entityId(bootstrap.worldId(), actor)); int nativeCount = -1;
        if (body instanceof Mob mob) {
            nativeCount = 0;
            for (var slot : FrontierV3ActorResourceSlots.supportedSlots(mob)) {
                var stack = FrontierV3ActorResourceSlots.get(mob, slot);
                if (stack.is(net.minecraft.world.item.Items.ARROW) && net.minecraft.world.item.ItemStack.isSameItemSameComponents(stack,
                        new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.ARROW, stack.getCount()))) nativeCount += stack.getCount();
            }
        }
        return new StockRead(access.phase().name(),owned,nativeCount,access.transfer().isPresent(),read != null && read.state().pending().containsKey(access.access().client()));
    }
    private String stockDiagnostic(ServerLevel level, SubjectId actor, GuardRecruitmentState.Appointment appointment) {
        var read = stockRead(level,actor,appointment);
        if (read == null) return ",\"guardStockAccess\":null";
        return ",\"guardStockAccess\":\"" + read.phase() + "\",\"guardOwnedArrows\":" + read.owned() + ",\"guardNativeArrows\":" + read.nativeCount()
                + ",\"guardSupplyPending\":" + read.supplyPending() + ",\"guardStockEffectPending\":" + read.effectPending();
    }
    private String deathDiagnostic(ServerLevel level, SubjectId actor) {
        var owned = bindings.equipment().values().stream().flatMap(value -> value.state().stream())
                .filter(value -> value.death().pending().map(pending -> pending.request().death().body().actorId().equals(actor)).orElse(false)
                    || value.death().lastClosed().map(done -> done.observed().request().death().body().actorId().equals(actor)).orElse(false)).findFirst().orElse(null);
        if (owned == null) return ",\"equipmentDeathClosed\":false";
        var request = owned.death().pending().map(pending -> pending.request())
                .orElseGet(() -> owned.death().lastClosed().orElseThrow().observed().request());
        var image=owned.lastItem();
        var carrierId=image.custody() instanceof InventoryCustody.WorldCarrier ground?ground.carrierId():request.carrier();
        var carrier = level.getEntity(carrierId);
        net.minecraft.world.entity.Entity holder=owned.retired()?null:switch(image.custody()) {
            case InventoryCustody.WorldCarrier ground -> level.getEntity(ground.carrierId());
            case InventoryCustody.Player player -> level.getServer().getPlayerList().getPlayer(player.playerId());
            default -> null;
        };
        return ",\"equipmentDeathClosed\":" + owned.death().lastClosed().isPresent()
                + ",\"equipmentDeathPending\":" + owned.death().pending().isPresent()
                + ",\"equipmentLoanHeld\":" + owned.reservation().isPresent()
                + ",\"equipmentCustody\":\"" + (owned.retired()?"RETIRED":image.custody() instanceof InventoryCustody.WorldCarrier ? "WORLD_CARRIER" : image.custody() instanceof InventoryCustody.Player ? "PLAYER" : "ACTOR") + "\""
                + ",\"equipmentRetired\":"+owned.retired()+",\"equipmentLossPending\":"+owned.groundLoss().active()
                + ",\"equipmentLossClosed\":"+owned.groundLoss().lastClosed().isPresent()
                + ",\"equipmentPickupPending\":"+owned.groundPickup().pending().isPresent()+",\"equipmentPickupClosed\":"+owned.groundPickup().lastClosed().isPresent()
                + ",\"equipmentTossPending\":"+owned.playerToss().pending().isPresent()+",\"equipmentTossClosed\":"+owned.playerToss().lastClosed().isPresent()
                + ",\"equipmentCustodyPosition\":"+(holder!=null && !holder.isRemoved() && holder.level()==level
                    ? "{\"x\":"+holder.getX()+",\"y\":"+holder.getY()+",\"z\":"+holder.getZ()+"}" : "null")
                + ",\"equipmentCarrierUuid\":\"" + carrierId + "\",\"equipmentDamage\":" + image.condition().damage()
                + ",\"nativeEquipmentCarrierCount\":" + level.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class,
                    new net.minecraft.world.phys.AABB(request.position().x() - 16, request.position().y() - 8, request.position().z() - 16,
                        request.position().x() + 16, request.position().y() + 8, request.position().z() + 16),
                    item -> FrontierV3ExactItemPresentation.itemId(item.getItem()).filter(image.id()::equals).isPresent()).size()
                + ",\"nativeEquipmentCarrier\":" + (carrier instanceof net.minecraft.world.entity.item.ItemEntity item
                    && FrontierV3ExactItemPresentation.exactMatch(item.getItem(), image));
    }
    String diagnostic() {
        return "economicEmployment=" + employment.diagnostic() + " economicOwners=" + bindings.economies().size() + " securityOwners=" + homes.size()
                + " recoveredSecurityOwners=" + homes.values().stream().filter(home -> home.view().isPresent()).count()
                + " failedSecurityOwners=" + homes.values().stream().filter(FrontierV3SecurityOwners.Handle::failed).count()
                + " guardControllers=" + guards.size() + " securityDeliveryUnavailable=" + confirmations.values().stream().filter(value -> value.failure().isPresent()).count();
    }
    private static BlockPosition position(Entity entity) {
        return new BlockPosition(net.minecraft.util.Mth.floor(entity.getX()), net.minecraft.util.Mth.floor(entity.getY()) - 1, net.minecraft.util.Mth.floor(entity.getZ()));
    }
}
