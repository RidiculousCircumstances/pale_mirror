package io.farfrontier.palemirror.frontier.v3.simulation;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.InventoryCustody;
import io.farfrontier.palemirror.frontier.v3.model.ProductionOperation;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import java.util.*;

/** Retained station obligations are durable. A runnable review, actor
 * publication or native vacancy is not implied by its presence in an archive. */
final class ArchiveStationContact {
    private ArchiveStationContact() { }

    static Map<String, Object> read(Collection<Object> states, long tick,
            Map<String, ResidentAuthorityState> people, Map<String, ActorBodyOwnerState> bodies) {
        var stocks = new HashMap<CanonicalOwnerId, ResourceStockState>();
        for (var state : states) if (state instanceof ResourceStockState store) stocks.put(store.owner(), store);
        var equipment = new TreeMap<SubjectId, ExactEquipmentState>();
        for (var state : states) if (state instanceof ExactEquipmentOwnerRecord.State exact)
            exact.equipment().ifPresent(owner -> equipment.put(owner.owner().subject(), owner));
        var fields = new HashMap<CanonicalOwnerId, CultivationOwnerState>();
        for (var state : states) if (state instanceof CultivationOwnerState field)
            fields.put(field.owner(), field);
        var rows = new TreeMap<String, Object>();
        for (var state : states) {
            if (!(state instanceof ProductionStationOwnerState station)) continue;
            var evidence = new TreeMap<String, Object>();
            evidence.put("revision", station.revision());
            evidence.put("home", station.home().value());
            evidence.put("hasOrder", station.supply().isPresent());
            // Same test as FrontierV3OwnedProductionStations.hasCurrentDeadline.
            // An old tick on an already transformed port is not a labour timer.
            if (station.nextReviewTick() < Long.MAX_VALUE
                    && station.machine().operation().filter(operation -> !operation.transformed()).isPresent()) {
                evidence.put("reviewTick", station.nextReviewTick());
                evidence.put("reviewReached", station.nextReviewTick() <= tick);
            }
            station.pending().ifPresent(effect -> {
                evidence.put("effect", effect.intent().toString());
                evidence.put("effectAdopted", effect.adopted());
                evidence.put("receipt", effect.cold().map(request -> {
                    var resources = stocks.get(request.target());
                    if (resources == null) return "MISSING_STOCK_OWNER";
                    return resources.accepted(request) ? "EXACT_COLD_RECEIPT" : "UNVERIFIED_COLD_RECEIPT";
                }).orElse("NATIVE_EFFECT_BARRIER"));
            });
            station.machine().operation().ifPresent(operation -> {
                evidence.put("operation", operation.id().value().value());
                evidence.put("recipe", operation.recipeId().value());
                evidence.put("phase", operation.transformed() ? "TRANSFORMED" : operation.complete() ? "COMPLETED" : "ACTIVE");
                operation.progress().ifPresent(work -> {
                    evidence.put("observedWork", work.completedMilliWork());
                    evidence.put("requiredWork", work.requiredMilliWork());
                    evidence.put("workObservationTick", work.evaluatedAtTick());
                    if (work.running()) {
                        evidence.put("permittedThroughExclusive", work.activeUntilTick());
                        if (tick >= work.evaluatedAtTick()) {
                            evidence.put("workAtBoundaryWithinGrant", work.completedAt(tick));
                            long atExpiry = work.completedAt(work.activeUntilTick());
                            evidence.put("workAtExpiryWithoutRenewal", atExpiry);
                            if (atExpiry == work.requiredMilliWork()) {
                                long remaining = work.requiredMilliWork() - work.completedMilliWork();
                                evidence.put("completionWithinGrant", Math.addExact(work.evaluatedAtTick(),
                                        Math.ceilDiv(remaining, work.ratePermille())));
                            }
                        }
                    }
                });
                if (operation.transformed() && operation.inputCustody() instanceof ProductionOperation.RepairInput) {
                    evidence.put("exactOutput", operation.outputId().value());
                    var tool = equipment.get(operation.outputId());
                    if (tool == null) evidence.put("departure", "NO_EQUIPMENT_RECORD");
                    else {
                        var slot = new InventoryCustody.ContainerSlot(station.station().containerId(), station.station().outputSlot());
                        evidence.put("conditionFence", tool.maintenance().isPresent());
                        evidence.put("reserved", tool.reservation().isPresent());
                        tool.reservation().ifPresent(hold -> {
                            var actor = hold.activity().target().subject();
                            evidence.put("reservationActor", actor.value());
                            evidence.put("reservationOwner", hold.operation().producer().subject().value());
                            evidence.put("reservationKind", hold.activity().activity().kind().name());
                            var controller = fields.get(hold.operation().producer());
                            if (controller == null) return;
                            var job = controller.jobs().get(actor);
                            if (job == null || !job.equipment().map(value -> value.claim()).equals(tool.reservation())) {
                                evidence.put("collection", "NO_MATCHING_FIELD_TOOL");
                                return;
                            }
                            var authority = people.get(actor.value());
                            evidence.put("collection", job.phase().name());
                            evidence.put("field", job.site().value());
                            var grant = authority == null ? Optional.<ResidentAuthorityState.Grant>empty()
                                    : job.activeGrant(authority).filter(value -> authority.permitsActuation(value.execution()));
                            evidence.put("collectionGrant", grant.isPresent());
                            var physical = bodies.get(actor.value());
                            if (physical != null) physical.travel().filter(value -> grant.filter(value.grant()::equals).isPresent())
                                    .ifPresent(value -> evidence.put("collectionSegmentArrival", value.journey().arrivalTick()));
                        });
                        evidence.put("departure", tool.currentItem().filter(item -> item.custody().equals(slot)).isPresent()
                                ? "EXACT_OUTPUT_DEPARTURE" : "TARGET_NOT_IN_PORT");
                    }
                }
            });
            station.worker().ifPresent(grant -> {
                var id = grant.execution().actorId().value();
                evidence.put("resident", id);
                evidence.put("generation", grant.execution().generation());
                var person = people.get(id);
                var physical = bodies.get(id);
                String contact;
                if (station.machine().operation().orElseThrow().transformed()) contact = "ATTENDANCE_ENDED";
                else if (person == null || physical == null) contact = "MISSING_ACTOR";
                else if (!person.current().equals(Optional.of(grant)) || !person.permitsActuation(grant.execution()))
                    contact = "NO_CURRENT_EXECUTION";
                else if (physical.travel().isPresent()) contact = "ON_ROUTE";
                else if (!physical.body().location().supportingSurface().equals(station.station().workerStation()))
                    contact = "AWAY";
                else contact = "REQUIRES_NATIVE_PRESENCE_OR_VACANCY";
                evidence.put("workerBoundary", contact);
            });
            rows.put(station.owner().subject().value(), evidence);
        }
        return rows;
    }
}
