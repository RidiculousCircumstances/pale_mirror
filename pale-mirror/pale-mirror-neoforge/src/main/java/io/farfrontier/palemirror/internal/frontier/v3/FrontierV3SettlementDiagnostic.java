package io.farfrontier.palemirror.internal.frontier.v3;
import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import static io.farfrontier.palemirror.internal.frontier.v3.FrontierV3DiagnosticJson.*;
/** Read-only settlement composition; bounded layout anchors have their own smaller view. */
final class FrontierV3SettlementDiagnostic {
    static String render(String id, FrontierScheduleView checkpoint, FrontierWorldState state) {
        SubjectId subject = subject(id).orElse(null);
        FrontierSettlementWorkDiagnostic value = subject == null ? null
                : FrontierSettlementWorkDiagnostic.inspect(checkpoint, state, subject).orElse(null);
        FrontierV3SettlementIngressGeometry.Value geometry = FrontierV3SettlementIngressGeometry.find(state, subject).orElse(null);
        if (value == null || geometry == null) return unavailable("settlement", id, checkpoint, "not_found");
        int availableFood = SettlementFoodPolicy.usableBread(state, subject);
        var foodStores = ResourceStorageSelection.containers(state, subject, SettlementFoodPolicy.BREAD,
                java.util.Set.of(ResourceStorageRole.WAREHOUSE));
        var livingResidents = state.humanPopulation().residents().values().stream()
                .filter(resident -> resident.settlementId().equals(subject))
                .filter(resident -> state.actorLocations().get(resident.id()).condition().status() == ActorLifeStatus.ALIVE)
                .map(ResidentProfile::id).collect(java.util.stream.Collectors.toSet());
        var nextNeedReview = checkpoint.schedules().stream()
                .filter(action -> action.kind().equals("frontier.resident.need.review"))
                .filter(action -> livingResidents.contains(action.subject()))
                .mapToLong(action -> action.dueAt().ticks()).min();
        int heldFood = state.inventory().fungibleResources().bindings().values().stream()
                .filter(binding -> binding.itemKind().equals(SettlementFoodPolicy.BREAD))
                .filter(binding -> {
                    CustodyAccount account = state.inventory().fungibleResources().accounts().get(binding.accountId());
                    return account != null && account.custody() instanceof ResourceCustody.Container container && foodStores.contains(container.containerId());
                }).mapToInt(PhysicalStackBinding::quantity).sum();
        int reservedFood = state.inventory().fungibleResources().claims().values().stream()
                .filter(claim -> claim.itemKind().equals(SettlementFoodPolicy.BREAD))
                .filter(claim -> claim.economicOwnerId().equals(subject)).mapToInt(ClaimAllocation::quantity).sum();
        int activeMeals = (int) state.humanPopulation().meals().values().stream()
                .filter(meal -> meal.settlementId().equals(subject)).count();
        int reserve = SettlementFoodPolicy.reserveRequirement(state, subject, checkpoint.instant().ticks());
        int nourished = (int) livingResidents.stream()
                .filter(resident -> state.humanPopulation().nutrition(resident).status() == ResidentNutritionStatus.NOURISHED).count();
        int hungry = (int) livingResidents.stream()
                .filter(resident -> state.humanPopulation().nutrition(resident).status() == ResidentNutritionStatus.HUNGRY).count();
        int starving = (int) livingResidents.stream()
                .filter(resident -> state.humanPopulation().nutrition(resident).status() == ResidentNutritionStatus.STARVING).count();
        var guards = io.farfrontier.palemirror.frontier.v3.model.GuardEquipment.in(state, subject);
        var readyGuard=guards.stream().filter(duty->duty.phase()==io.farfrontier.palemirror.frontier.v3.model.GuardDuty.Phase.ON_DUTY
                && state.actorLocations().get(duty.execution().actorId()).condition().status()==ActorLifeStatus.ALIVE
                && io.farfrontier.palemirror.frontier.v3.model.GuardEquipment.held(state,duty)).findFirst();
        return base("settlement", id, checkpoint) + FrontierV3RangedDiagnostic.settlement(state,subject) + ",\"status\":\"ok\"" + FrontierV3SettlementStockDiagnosticJson.render(state, subject)
                + ",\"guardTarget\":" + io.farfrontier.palemirror.frontier.v3.model.GuardEquipment.target(state, subject)
                + ",\"hasArmedGuard\":"+readyGuard.isPresent()
                + ",\"guardsApproved\":" + SettlementWorkPolicy.permissions(state,subject).workers(ResidentWorkKind.GUARD).size()
                + ",\"security\":" + FrontierV3SecurityDiagnostic.read(state,subject,checkpoint.instant().ticks())
                + ",\"guardsAssigned\":" + guards.size() + ",\"guardsReady\":" + guards.stream().filter(duty ->
                    state.actorLocations().get(duty.execution().actorId()).condition().status() == ActorLifeStatus.ALIVE
                    && io.farfrontier.palemirror.frontier.v3.model.GuardEquipment.held(state, duty)).count()
                + ",\"guardActors\":" + strings(guards.stream().map(duty -> duty.execution().actorId().value()).toList())
                + ",\"guardNames\":" + strings(guards.stream().map(duty -> state.humanPopulation().resident(duty.execution().actorId()).name()).toList())
                + ",\"firstGuardPosition\":" + readyGuard.map(duty->position(io.farfrontier.palemirror.frontier.v3.process.ActorMovementProcess.bodyAt(state,duty.execution().actorId(),checkpoint.instant().ticks()))).orElse("null")
                + ",\"firstGuardName\":\"" + quote(readyGuard.map(duty->state.humanPopulation().resident(duty.execution().actorId()).name()).orElse("")) + "\""
                + ",\"secondGuardName\":\"" + quote(guards.stream().filter(duty->readyGuard.filter(first->first.id().equals(duty.id())).isEmpty())
                    .filter(duty->io.farfrontier.palemirror.frontier.v3.model.GuardEquipment.held(state,duty))
                    .findFirst().map(duty->state.humanPopulation().resident(duty.execution().actorId()).name()).orElse("")) + "\""
                + ",\"strategic\":" + lane(value.strategic())
                + ",\"facility\":" + lane(value.facility()) + ",\"readySites\":" + strings(value.readySites())
                + ",\"pendingHarvestSchedules\":" + strings(value.pendingHarvestSchedules())
                + ",\"harvestAdmission\":\"" + quote(value.harvestAdmission()) + "\",\"livingFarmers\":" + value.livingFarmers()
                + ",\"availableFarmer\":\"" + quote(value.availableFarmerId()) + "\",\"farmStatus\":\"" + quote(value.farmStatus())
                + "\",\"harvestStorageId\":\"" + quote(value.harvestStorageId()) + "\",\"harvestStorageAvailable\":" + value.harvestStorageAvailable()
                + ",\"quarantine\":\"" + (state.humanPopulation().quarantined(subject) ? "QUARANTINED" : "NORMAL") + "\",\"activeCases\":"
                + state.humanPopulation().activeCases(subject) + ",\"food\":{\"status\":\""
                + (SettlementFoodPolicy.breadStock(state, subject) == 0 ? "SHORTAGE"
                        : hungry + starving > 0 ? "RESIDENTS_HUNGRY"
                        : SettlementFoodPolicy.breadStock(state, subject) < reserve ? "RESERVE_LOW" : "SECURE")
                + "\",\"stock\":" + SettlementFoodPolicy.breadStock(state, subject)
                + ",\"available\":" + availableFood + ",\"coldAvailable\":" + SettlementFoodPolicy.coldUsableBread(state, subject)
                + ",\"availabilityScope\":\"UNCLAIMED_USABLE_STOCK_NOT_SERVICE_ADMISSION\""
                + ",\"reserve\":" + reserve + ",\"held\":" + heldFood + ",\"reserved\":" + reservedFood
                + ",\"activeMeals\":" + activeMeals + ",\"nourished\":" + nourished + ",\"hungry\":" + hungry
                + ",\"starving\":" + starving
                + ",\"nextNeedReviewAt\":" + (nextNeedReview.isPresent() ? Long.toString(nextNeedReview.getAsLong()) : "null") + "}"
                + ",\"farmAnchor\":" + position(geometry.farmAnchor())
                + ",\"routeSurface\":" + position(geometry.routeSurface()) + ",\"layout\":" + FrontierV3SettlementLayoutDiagnostic.read(state, FrontierWorldStateSupport.settlement(state.bootstrap(), subject)) + "}";
    }
    private static String lane(FrontierSettlementWorkDiagnostic.Lane lane) {
        return "{\"objective\":\"" + quote(lane.objectiveId()) + "\",\"kind\":\"" + quote(lane.kind())
                + "\",\"status\":\"" + quote(lane.status()) + "\"}";
    }
    private FrontierV3SettlementDiagnostic() { }
}
