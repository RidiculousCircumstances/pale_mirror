package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.PhysicalIntentId;
import io.farfrontier.palemirror.frontier.v3.api.SubjectId;

import java.util.List;
import java.util.Objects;

/** Durable permit for one exact resident, held until physical food consumption is observed. */
public record ResidentBirthJob(SubjectId id, SubjectId settlementId, SubjectId householdId, SubjectId foodItemId,
                               PhysicalIntentId consumptionIntentId, ResidentProfile resident, BlockPosition position,
                               List<SubjectId> participantIds, SubjectId homeFacilityId, int bedSlot, HouseholdBirthStage stage) {
    public ResidentBirthJob {
        Objects.requireNonNull(id, "resident birth job id"); Objects.requireNonNull(settlementId, "resident birth settlement");
        Objects.requireNonNull(householdId, "resident birth household"); Objects.requireNonNull(foodItemId, "resident birth food");
        Objects.requireNonNull(consumptionIntentId, "resident birth consumption intent"); Objects.requireNonNull(resident, "resident birth output");
        Objects.requireNonNull(position, "resident birth position");
        participantIds = List.copyOf(Objects.requireNonNull(participantIds, "resident birth participants"));
        Objects.requireNonNull(homeFacilityId, "resident birth home facility"); Objects.requireNonNull(stage, "resident birth stage");
        if (participantIds.isEmpty() || participantIds.size() > 2 || participantIds.stream().distinct().count() != participantIds.size() || bedSlot < 0) {
            throw new IllegalArgumentException("resident birth needs one bounded exact household participant and bed reservation");
        }
        if (!id.value().startsWith("job:resident-birth-") || !settlementId.equals(resident.settlementId()) || !householdId.equals(resident.householdId())) {
            throw new IllegalArgumentException("resident birth job must bind one exact output and household");
        }
    }
    public ResidentBirthJob(SubjectId id, SubjectId settlementId, SubjectId householdId, SubjectId foodItemId,
                            PhysicalIntentId consumptionIntentId, ResidentProfile resident, BlockPosition position) {
        this(id, settlementId, householdId, foodItemId, consumptionIntentId, resident, position, List.of(resident.id()),
                new SubjectId("facility:birth-home-" + householdId.value().substring("household:".length())), 0, HouseholdBirthStage.PREPARING);
    }
    public ResidentBirthJob withStage(HouseholdBirthStage next) {
        return new ResidentBirthJob(id, settlementId, householdId, foodItemId, consumptionIntentId, resident, position, participantIds, homeFacilityId, bedSlot, next);
    }
}
