package io.farfrontier.palemirror.frontier.v3.persistence;

import io.farfrontier.palemirror.frontier.v3.model.combat.*;

import io.farfrontier.palemirror.frontier.v3.model.combat.CombatStyleId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.MovementOrder;
import io.farfrontier.palemirror.frontier.v3.model.navigation.TimedKnownRoute;

import io.farfrontier.palemirror.frontier.v3.api.PhysicalIntentId;
import io.farfrontier.palemirror.frontier.v3.api.SubjectId;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.Map;

/** Schema fragment for exact households, people, birth permits and COLD migration journeys. */
final class HumanPopulationStateCodec {
    private HumanPopulationStateCodec() { }

    static void write(DataOutputStream output, HumanPopulation population) throws IOException {
        FrontierValueCodec.writeCount(output, population.households().size());
        for (Household household : population.households().values().stream().sorted(Comparator.comparing(Household::id)).toList()) {
            FrontierValueCodec.writeString(output, household.id().value()); FrontierValueCodec.writeString(output, household.settlementId().value());
        }
        FrontierValueCodec.writeCount(output, population.residents().size());
        for (ResidentProfile resident : population.residents().values().stream().sorted(Comparator.comparing(ResidentProfile::id)).toList()) writeProfile(output, resident);
        FrontierValueCodec.writeCount(output, population.birthJobs().size());
        for (ResidentBirthJob job : population.birthJobs().values().stream().sorted(Comparator.comparing(ResidentBirthJob::id)).toList()) {
            FrontierValueCodec.writeString(output, job.id().value()); FrontierValueCodec.writeString(output, job.settlementId().value());
            FrontierValueCodec.writeString(output, job.householdId().value()); ColdResourceConsumptionCodec.write(output, job.food());
            FrontierValueCodec.writeString(output, job.foodCommitmentId().value()); writeProfile(output, job.resident()); FrontierValueCodec.writePosition(output, job.position());
        }
        FrontierValueCodec.writeCount(output, population.health().size());
        for (Map.Entry<SubjectId, ResidentHealth> entry : population.health().entrySet().stream().sorted(Map.Entry.comparingByKey()).toList()) {
            FrontierValueCodec.writeString(output, entry.getKey().value()); output.writeByte(entry.getValue().status().wireTag()); output.writeLong(entry.getValue().sinceTick());
            HumanPopulationPayloadCodecs.writeStarvation(output, entry.getValue().starvation());
        }
        FrontierValueCodec.writeCount(output, population.nutrition().size());
        for (Map.Entry<SubjectId, ResidentNutrition> entry : population.nutrition().entrySet().stream().sorted(Map.Entry.comparingByKey()).toList()) {
            FrontierValueCodec.writeString(output, entry.getKey().value()); output.writeByte(entry.getValue().status().wireTag());
            FrontierValueCodec.writeCount(output, entry.getValue().satietyUnits());
            output.writeLong(entry.getValue().lastEvaluatedTick()); output.writeLong(entry.getValue().fractionalProgress());
        }
        FrontierValueCodec.writeCount(output, population.quarantines().size());
        for (Map.Entry<SubjectId, SettlementQuarantine> entry : population.quarantines().entrySet().stream().sorted(Map.Entry.comparingByKey()).toList()) {
            FrontierValueCodec.writeString(output, entry.getKey().value()); output.writeByte(entry.getValue().status().wireTag()); output.writeLong(entry.getValue().sinceTick());
        }
        FrontierValueCodec.writeCount(output, population.migrations().size());
        for (ResidentMigrationJourney journey : population.migrations().values().stream().sorted(Comparator.comparing(ResidentMigrationJourney::residentId)).toList()) {
            FrontierValueCodec.writeString(output, journey.residentId().value()); FrontierValueCodec.writeString(output, journey.originSettlementId().value());
            FrontierValueCodec.writeString(output, journey.destinationHouseholdId().value()); FrontierValueCodec.writeString(output, journey.destinationSettlementId().value());
            FrontierValueCodec.writeCount(output, journey.route().size());
            for (BlockPosition position : journey.route()) FrontierValueCodec.writePosition(output, position);
            FrontierValueCodec.writeCount(output, journey.routeIndex()); output.writeByte(journey.status().wireTag()); output.writeBoolean(journey.blockReason().isPresent());
            if (journey.blockReason().isPresent()) output.writeByte(journey.blockReason().orElseThrow().wireTag());
            ActorExecutionStateCodec.writeId(output, journey.executionId());
            StationApproachStateCodec.write(output, journey.spatial());
        }
        FrontierValueCodec.writeCount(output, population.provisions().size());
        for (SettlementProvision provision : population.provisions().values().stream().sorted(Comparator.comparing(SettlementProvision::settlementId)).toList()) {
            FrontierValueCodec.writeString(output, provision.settlementId().value()); FrontierValueCodec.writeCount(output, provision.cycleOrdinal());
            output.writeLong(provision.startedAtTick()); FrontierValueCodec.writeCount(output, provision.requiredRations());
            FrontierValueCodec.writeCount(output, provision.fulfilledRations()); FrontierValueCodec.writeCount(output, provision.recipientIds().size());
            for (SubjectId recipient : provision.recipientIds()) FrontierValueCodec.writeString(output, recipient.value());
            FrontierValueCodec.writeCount(output, provision.allocations().size());
            for (SettlementRationAllocation allocation : provision.allocations()) {
                FrontierValueCodec.writeString(output, allocation.itemId().value()); output.writeBoolean(allocation.fungible());
                if (allocation.fungible()) {
                    FrontierValueCodec.writeString(output, allocation.fungibleSource().orElseThrow().accountId().value());
                    FrontierValueCodec.writeString(output, allocation.fungibleSource().orElseThrow().claimId().value());
                }
                FrontierValueCodec.writeCount(output, allocation.recipientIds().size());
                for (SubjectId recipient : allocation.recipientIds()) FrontierValueCodec.writeString(output, recipient.value());
            }
            FrontierValueCodec.writeCount(output, provision.nextAllocation()); output.writeByte(provision.status().wireTag()); output.writeBoolean(provision.activeIntentId().isPresent());
            if (provision.activeIntentId().isPresent()) FrontierValueCodec.writeString(output, provision.activeIntentId().orElseThrow().value());
        }
        FrontierValueCodec.writeCount(output, population.medicalOperations().size());
        for (MedicalEvacuationOperation operation : population.medicalOperations().values().stream().sorted(Comparator.comparing(MedicalEvacuationOperation::id)).toList()) {
            FrontierValueCodec.writeString(output, operation.id().value()); FrontierValueCodec.writeString(output, operation.settlementId().value());
            FrontierValueCodec.writeString(output, operation.patientId().value()); FrontierValueCodec.writeString(output, operation.infirmaryId().value());
            FrontierValueCodec.writeString(output, operation.team().id().value()); FrontierValueCodec.writeString(output, operation.team().leaderId().value());
            FrontierValueCodec.writeCount(output, operation.team().memberIds().size());
            for (SubjectId member : operation.team().memberIds()) FrontierValueCodec.writeString(output, member.value());
            FrontierValueCodec.writeString(output, operation.supplyItemId().value());
            FrontierValueCodec.writeString(output, operation.supplyContainerId().value());
            FrontierValueCodec.writeString(output, operation.consumptionIntentId().value());
            output.writeByte(operation.status().wireTag()); output.writeLong(operation.terminalAtTick());
        }
        FrontierValueCodec.writeCount(output, population.schedules().size());
        for (Map.Entry<SubjectId, SettlementDailySchedule> entry : population.schedules().entrySet().stream()
                .sorted(Map.Entry.comparingByKey()).toList()) {
            FrontierValueCodec.writeString(output, entry.getKey().value());
            output.writeInt(entry.getValue().dayTicks());
            FrontierValueCodec.writeCount(output, entry.getValue().segments().size());
            for (SettlementDailySchedule.Segment segment : entry.getValue().segments()) {
                output.writeInt(segment.startInclusive()); output.writeInt(segment.endExclusive());
                output.writeByte(FrontierWireTags.tag(segment.window()));
            }
            if (sleeps(entry.getValue().segments())) output.writeShort(entry.getValue().workPermille());
        }
        FrontierValueCodec.writeCount(output, population.meals().size());
        for (ResidentMeal meal : population.meals().values().stream().sorted(Comparator.comparing(ResidentMeal::residentId)).toList()) {
            writeMeal(output, meal);
        }
        FrontierValueCodec.writeCount(output, population.mealResourceObligations().size());
        for (var obligation : population.mealResourceObligations().values().stream()
                .sorted(Comparator.comparing(ResidentMealResourceObligation::residentId)).toList()) {
            ActorExecutionStateCodec.writeId(output, obligation.executionId());
            FrontierValueCodec.writeString(output, obligation.body().actorId().value());
            output.writeLong(obligation.body().physicalEpoch());
            FrontierValueCodec.writeString(output, obligation.settlementId().value());
            ResidentFoodSourceCodec.write(output, obligation.source());
            FrontierValueCodec.writeString(output, obligation.actorAccountId().value());
            writeFoodPortion(output, obligation.portion());
            output.writeByte(FrontierWireTags.tag(obligation.custodyState()));
            output.writeBoolean(obligation.pendingPhysicalStep().isPresent());
            if (obligation.pendingPhysicalStep().isPresent()) writeMealPhysicalStep(output, obligation.pendingPhysicalStep().orElseThrow());
            output.writeLong(obligation.retiredAtTick());
        }
        ClinicalStateCodec.write(output,population.clinical(),population.restPlaces());
        SeatStateCodec.write(output,population.seats());
    }

    static HumanPopulation read(DataInputStream input, boolean hasHealth, boolean hasMigrations, boolean hasProvisions, boolean hasNutrition,
                                boolean hasCapabilityProfile, boolean hasMedicalOperations, boolean hasMedicalTerminalTick,
                                boolean hasResidentLife) throws IOException {
        Map<SubjectId, Household> households = new LinkedHashMap<>();
        for (int index = 0, count = FrontierValueCodec.readCount(input); index < count; index++) {
            SubjectId id = new SubjectId(FrontierValueCodec.readString(input));
            if (households.put(id, new Household(id, new SubjectId(FrontierValueCodec.readString(input)))) != null) throw new IllegalArgumentException("duplicate household id");
        }
        Map<SubjectId, ResidentProfile> residents = new LinkedHashMap<>();
        for (int index = 0, count = FrontierValueCodec.readCount(input); index < count; index++) {
            ResidentProfile resident = readProfile(input, hasCapabilityProfile);
            if (residents.put(resident.id(), resident) != null) throw new IllegalArgumentException("duplicate resident id");
        }
        Map<SubjectId, ResidentBirthJob> birthJobs = new LinkedHashMap<>();
        for (int index = 0, count = FrontierValueCodec.readCount(input); index < count; index++) {
            SubjectId id = new SubjectId(FrontierValueCodec.readString(input)); SubjectId settlement = new SubjectId(FrontierValueCodec.readString(input));
            SubjectId household = new SubjectId(FrontierValueCodec.readString(input)); ColdResourceConsumption food = ColdResourceConsumptionCodec.read(input);
            ResidentBirthJob job = new ResidentBirthJob(id, settlement, household, food, new SubjectId(FrontierValueCodec.readString(input)),
                    readProfile(input, hasCapabilityProfile), FrontierValueCodec.readPosition(input));
            if (birthJobs.put(id, job) != null) throw new IllegalArgumentException("duplicate resident birth job");
        }
        if (!hasHealth) return new HumanPopulation(households, residents, birthJobs);
        Map<SubjectId, ResidentHealth> health = new LinkedHashMap<>();
        for (int index = 0, count = FrontierValueCodec.readCount(input); index < count; index++) {
            SubjectId id = new SubjectId(FrontierValueCodec.readString(input)); int status = input.readUnsignedByte();
            if (status >= ResidentHealthStatus.values().length || health.put(id, new ResidentHealth(FrontierWireTags.require(ResidentHealthStatus.class, status), input.readLong(),
                    HumanPopulationPayloadCodecs.readStarvation(input))) != null) {
                throw new IllegalArgumentException("invalid or duplicate resident health");
            }
        }
        Map<SubjectId, ResidentNutrition> nutrition = new LinkedHashMap<>();
        if (hasNutrition) {
            for (int index = 0, count = FrontierValueCodec.readCount(input); index < count; index++) {
                SubjectId id = new SubjectId(FrontierValueCodec.readString(input)); int status = input.readUnsignedByte();
                if (status >= ResidentNutritionStatus.values().length || nutrition.put(id, new ResidentNutrition(FrontierWireTags.require(ResidentNutritionStatus.class, status),
                        FrontierValueCodec.readCount(input), input.readLong(), input.readLong())) != null) {
                    throw new IllegalArgumentException("invalid or duplicate resident nutrition");
                }
            }
        }
        Map<SubjectId, SettlementQuarantine> quarantines = new LinkedHashMap<>();
        for (int index = 0, count = FrontierValueCodec.readCount(input); index < count; index++) {
            SubjectId id = new SubjectId(FrontierValueCodec.readString(input)); int status = input.readUnsignedByte();
            if (status >= SettlementQuarantineStatus.values().length
                    || quarantines.put(id, new SettlementQuarantine(FrontierWireTags.require(SettlementQuarantineStatus.class, status), input.readLong())) != null) {
                throw new IllegalArgumentException("invalid or duplicate settlement quarantine");
            }
        }
        if (!hasMigrations) return new HumanPopulation(households, residents, birthJobs, health, quarantines);
        Map<SubjectId, ResidentMigrationJourney> migrations = new LinkedHashMap<>();
        for (int index = 0, count = FrontierValueCodec.readCount(input); index < count; index++) {
            SubjectId resident = new SubjectId(FrontierValueCodec.readString(input)); SubjectId origin = new SubjectId(FrontierValueCodec.readString(input));
            SubjectId household = new SubjectId(FrontierValueCodec.readString(input)); SubjectId destination = new SubjectId(FrontierValueCodec.readString(input));
            java.util.List<BlockPosition> route = new java.util.ArrayList<>();
            for (int point = 0, points = FrontierValueCodec.readCount(input); point < points; point++) route.add(FrontierValueCodec.readPosition(input));
            int routeIndex = FrontierValueCodec.readCount(input); int status = input.readUnsignedByte(); boolean blocked = input.readBoolean();
            if (status >= ResidentMigrationStatus.values().length) throw new IllegalArgumentException("unknown resident migration status");
            java.util.Optional<ResidentMigrationBlockReason> reason = blocked
                    ? java.util.Optional.of(readBlockReason(input)) : java.util.Optional.empty();
            ResidentMigrationJourney journey = new ResidentMigrationJourney(resident, origin, household, destination, route, routeIndex,
                    FrontierWireTags.require(ResidentMigrationStatus.class, status), reason, ActorExecutionStateCodec.readId(input),
                    StationApproachStateCodec.read(input));
            if (migrations.put(resident, journey) != null) throw new IllegalArgumentException("duplicate resident migration journey");
        }
        if (!hasProvisions) return new HumanPopulation(households, residents, birthJobs, health, quarantines, migrations);
        Map<SubjectId, SettlementProvision> provisions = new LinkedHashMap<>();
        for (int index = 0, count = FrontierValueCodec.readCount(input); index < count; index++) {
            SubjectId settlement = new SubjectId(FrontierValueCodec.readString(input)); int cycle = FrontierValueCodec.readCount(input);
            long startedAt = input.readLong(); int required = FrontierValueCodec.readCount(input); int fulfilled = FrontierValueCodec.readCount(input);
            java.util.List<SubjectId> recipients = new java.util.ArrayList<>();
            if (hasNutrition) {
                for (int recipient = 0, recipientCount = FrontierValueCodec.readCount(input); recipient < recipientCount; recipient++) {
                    recipients.add(new SubjectId(FrontierValueCodec.readString(input)));
                }
            } else recipients.addAll(legacyRecipients(residents, settlement, required));
            java.util.List<SettlementRationAllocation> allocations = new java.util.ArrayList<>();
            for (int allocation = 0, allocationCount = FrontierValueCodec.readCount(input); allocation < allocationCount; allocation++) {
                SubjectId item = new SubjectId(FrontierValueCodec.readString(input)); boolean fungible = input.readBoolean();
                SettlementRationAllocation.FungibleSource source = fungible ? new SettlementRationAllocation.FungibleSource(
                        new SubjectId(FrontierValueCodec.readString(input)), new SubjectId(FrontierValueCodec.readString(input))) : null;
                java.util.List<SubjectId> allocationRecipients = new java.util.ArrayList<>();
                if (hasNutrition) {
                    for (int recipient = 0, recipientCount = FrontierValueCodec.readCount(input); recipient < recipientCount; recipient++) {
                        allocationRecipients.add(new SubjectId(FrontierValueCodec.readString(input)));
                    }
                } else {
                    int legacyCount = FrontierValueCodec.readCount(input); int start = allocations.stream().mapToInt(SettlementRationAllocation::count).sum();
                    allocationRecipients.addAll(recipients.subList(start, Math.min(Math.addExact(start, legacyCount), recipients.size())));
                }
                allocations.add(fungible ? new SettlementRationAllocation(item, allocationRecipients, java.util.Optional.of(source))
                        : new SettlementRationAllocation(item, allocationRecipients));
            }
            int next = FrontierValueCodec.readCount(input); int status = input.readUnsignedByte(); boolean active = input.readBoolean();
            if (status >= SettlementProvisionStatus.values().length) throw new IllegalArgumentException("unknown settlement provision status");
            java.util.Optional<PhysicalIntentId> intent = active ? java.util.Optional.of(new PhysicalIntentId(FrontierValueCodec.readString(input))) : java.util.Optional.empty();
            SettlementProvision provision = new SettlementProvision(settlement, cycle, startedAt, required, fulfilled, recipients, allocations, next,
                    FrontierWireTags.require(SettlementProvisionStatus.class, status), intent);
            if (provisions.put(settlement, provision) != null) throw new IllegalArgumentException("duplicate settlement provision");
        }
        if (!hasNutrition) nutrition = legacyNutrition(residents, provisions);
        Map<SubjectId, MedicalEvacuationOperation> medicalOperations = new LinkedHashMap<>();
        if (hasMedicalOperations) {
            for (int index = 0, count = FrontierValueCodec.readCount(input); index < count; index++) {
                SubjectId id = new SubjectId(FrontierValueCodec.readString(input)); SubjectId settlement = new SubjectId(FrontierValueCodec.readString(input));
                SubjectId patient = new SubjectId(FrontierValueCodec.readString(input)); SubjectId infirmary = new SubjectId(FrontierValueCodec.readString(input));
                SubjectId teamId = new SubjectId(FrontierValueCodec.readString(input)); SubjectId leader = new SubjectId(FrontierValueCodec.readString(input));
                java.util.List<SubjectId> members = new java.util.ArrayList<>();
                for (int member = 0, memberCount = FrontierValueCodec.readCount(input); member < memberCount; member++) members.add(new SubjectId(FrontierValueCodec.readString(input)));
                SubjectId supply = new SubjectId(FrontierValueCodec.readString(input));
                SubjectId supplyContainer = new SubjectId(FrontierValueCodec.readString(input));
                PhysicalIntentId intent = new PhysicalIntentId(FrontierValueCodec.readString(input)); int status = input.readUnsignedByte();
                if (status >= MedicalEvacuationStatus.values().length) throw new IllegalArgumentException("unknown medical operation status");
                MedicalEvacuationTeam team = new MedicalEvacuationTeam(teamId, id, settlement, leader, members);
                MedicalEvacuationStatus medicalStatus = FrontierWireTags.require(MedicalEvacuationStatus.class, status);
                long terminalAtTick = hasMedicalTerminalTick ? input.readLong() : medicalStatus == MedicalEvacuationStatus.COMPLETED ? 0L : -1L;
                MedicalEvacuationOperation operation = new MedicalEvacuationOperation(id, settlement, patient, infirmary, team, supply, supplyContainer, intent,
                        medicalStatus, terminalAtTick);
                if (medicalOperations.put(id, operation) != null) throw new IllegalArgumentException("duplicate medical operation id");
            }
        }
        if (!hasResidentLife) return new HumanPopulation(households, residents, birthJobs, health, quarantines,
                migrations, provisions, nutrition, medicalOperations);
        Map<SubjectId, SettlementDailySchedule> schedules = new LinkedHashMap<>();
        for (int index = 0, count = FrontierValueCodec.readCount(input); index < count; index++) {
            SubjectId id = new SubjectId(FrontierValueCodec.readString(input));
            int dayTicks = input.readInt();
            java.util.List<SettlementDailySchedule.Segment> segments = new java.util.ArrayList<>();
            for (int segment = 0, segmentCount = FrontierValueCodec.readCount(input);
                 segment < segmentCount; segment++) {
                int start = input.readInt(), end = input.readInt(), tag = input.readUnsignedByte();
                segments.add(new SettlementDailySchedule.Segment(start, end,
                        FrontierWireTags.require(SettlementDailySchedule.Window.class, tag)));
            }
            var schedule = sleeps(segments) ? new SettlementDailySchedule(dayTicks, segments, input.readUnsignedShort())
                    : new SettlementDailySchedule(dayTicks, segments);
            if (schedules.put(id, schedule) != null)
                throw new IllegalArgumentException("duplicate settlement schedule");
        }
        Map<SubjectId, ResidentMeal> meals = new LinkedHashMap<>();
        for (int index = 0, count = FrontierValueCodec.readCount(input); index < count; index++) {
            ResidentMeal meal = readMeal(input);
            if (meals.put(meal.residentId(), meal) != null) throw new IllegalArgumentException("duplicate resident meal");
        }
        Map<SubjectId, ResidentMealResourceObligation> obligations = new LinkedHashMap<>();
        int retainedCount = FrontierValueCodec.readCount(input);
        if (retainedCount > HumanPopulation.MAX_RESIDENTS) throw new IllegalArgumentException("too many retired meal resource obligations");
        for (int index = 0; index < retainedCount; index++) {
            var execution = ActorExecutionStateCodec.readId(input);
            var body = new io.farfrontier.palemirror.frontier.v3.model.execution.ActorBodyId(
                    new SubjectId(FrontierValueCodec.readString(input)), input.readLong());
            var settlement = new SubjectId(FrontierValueCodec.readString(input));
            var source = ResidentFoodSourceCodec.read(input);
            var held = new SubjectId(FrontierValueCodec.readString(input));
            var portion = readFoodPortion(input);
            var custody = FrontierWireTags.require(ResidentMealResourceObligation.CustodyState.class, input.readUnsignedByte());
            var pending = input.readBoolean() ? java.util.Optional.of(readMealPhysicalStep(input))
                    : java.util.Optional.<ResidentMealPhysicalStep>empty();
            var obligation = new ResidentMealResourceObligation(execution, body, settlement, source, held,
                    portion, custody, pending, input.readLong());
            if (obligations.put(obligation.residentId(), obligation) != null)
                throw new IllegalArgumentException("duplicate retired meal resource obligation");
        }
        var clinical=ClinicalStateCodec.read(input);
        return new HumanPopulation(households, residents, birthJobs, health, quarantines, migrations,
                provisions, nutrition, medicalOperations, schedules, meals, obligations,clinical.clinical(),clinical.rest(),SeatStateCodec.read(input));
    }

    static void writeMeal(DataOutputStream output, ResidentMeal meal) throws IOException {
        FrontierValueCodec.writeString(output, meal.residentId().value());
        FrontierValueCodec.writeString(output, meal.settlementId().value());
        ResidentFoodSourceCodec.write(output, meal.source());
        FrontierValueCodec.writePosition(output, meal.clearingSurface().support());
        MealDestinationCodec.write(output, meal.destination());
        FrontierValueCodec.writeString(output, meal.actorAccountId().value());
        writeFoodPortion(output, meal.portion());
        FrontierValueCodec.writeString(output, meal.claimId().value());
        ActorExecutionStateCodec.writeId(output, meal.executionId());
        output.writeBoolean(meal.retainedWorkOwner().isPresent());
        if (meal.retainedWorkOwner().isPresent()) FrontierValueCodec.writeString(output, meal.retainedWorkOwner().orElseThrow().value());
        output.writeByte(FrontierWireTags.tag(meal.phase())); output.writeLong(meal.startedAtTick());
        output.writeBoolean(meal.waitReason().isPresent());
        if (meal.waitReason().isPresent()) output.writeByte(FrontierWireTags.tag(meal.waitReason().orElseThrow()));
        output.writeBoolean(meal.pendingPhysicalStep().isPresent());
        if (meal.pendingPhysicalStep().isPresent()) {
            ResidentMealPhysicalStep step = meal.pendingPhysicalStep().orElseThrow();
            writeMealPhysicalStep(output, step);
        }
        output.writeBoolean(meal.coldTravel().isPresent());
        if (meal.coldTravel().isPresent()) {
            TimedKnownRoute travel = meal.coldTravel().orElseThrow();
            output.writeLong(travel.departedAtTick()); output.writeLong(travel.ticksPerEdge());
            output.writeLong(travel.authorityEpoch());
            FrontierValueCodec.writeCount(output, travel.route().size());
            for (SurfaceAnchor surface : travel.route()) FrontierValueCodec.writePosition(output, surface.support());
        }
    }

    static void writeFoodPortion(DataOutputStream output, FoodPortion portion) throws IOException {
        FrontierValueCodec.writeString(output, portion.itemKind()); output.writeInt(portion.nutritionPerItem());
        output.writeByte(portion.lotQuantities().size());
        for (var entry : new java.util.TreeMap<>(portion.lotQuantities()).entrySet()) {
            FrontierValueCodec.writeString(output, entry.getKey().value()); output.writeByte(entry.getValue());
        }
    }

    static FoodPortion readFoodPortion(DataInputStream input) throws IOException {
        String kind = FrontierValueCodec.readString(input); int nutrition = input.readInt();
        int count = input.readUnsignedByte();
        if (count < 1 || count > 64) throw new IllegalArgumentException("invalid portion lot count");
        Map<SubjectId, Integer> lots = new LinkedHashMap<>();
        for (int i = 0; i < count; i++)
            if (lots.put(new SubjectId(FrontierValueCodec.readString(input)), input.readUnsignedByte()) != null)
                throw new IllegalArgumentException("duplicate portion lot");
        return new FoodPortion(kind, nutrition, lots);
    }

    static void writeMealPhysicalStep(DataOutputStream output, ResidentMealPhysicalStep step) throws IOException {
        output.writeByte(FrontierWireTags.tag(step.phase())); output.writeByte(step.sourceCounts().size());
        for (var entry : new java.util.TreeMap<>(step.sourceCounts()).entrySet()) {
            output.writeByte(entry.getKey()); output.writeByte(entry.getValue());
        }
        output.writeByte(step.consumptionQuantity()); output.writeLong(step.sourceEpoch());
        output.writeLong(step.destinationEpoch()); output.writeLong(step.ambientRevision());
        ActorExecutionStateCodec.writeId(output, step.executionId());
    }

    static ResidentMealPhysicalStep readMealPhysicalStep(DataInputStream input) throws IOException {
        var phase = FrontierWireTags.require(ResidentMeal.Phase.class, input.readUnsignedByte());
        int count = input.readUnsignedByte();
        if (count > 27) throw new IllegalArgumentException("too many meal source slots");
        Map<Integer, Integer> sources = new LinkedHashMap<>();
        for (int i = 0; i < count; i++)
            if (sources.put(input.readUnsignedByte(), input.readUnsignedByte()) != null)
                throw new IllegalArgumentException("duplicate meal source slot");
        return new ResidentMealPhysicalStep(phase, sources, input.readUnsignedByte(),
                input.readLong(), input.readLong(), input.readLong(), ActorExecutionStateCodec.readId(input));
    }

    static ResidentMeal readMeal(DataInputStream input) throws IOException {
        SubjectId resident = new SubjectId(FrontierValueCodec.readString(input));
        SubjectId settlement = new SubjectId(FrontierValueCodec.readString(input));
        var source = ResidentFoodSourceCodec.read(input);
        SurfaceAnchor clearing = new SurfaceAnchor(FrontierValueCodec.readPosition(input));
        var destination = MealDestinationCodec.read(input);
        SubjectId actor = new SubjectId(FrontierValueCodec.readString(input));
        FoodPortion portion = readFoodPortion(input);
        SubjectId claim = new SubjectId(FrontierValueCodec.readString(input));
        var executionId = ActorExecutionStateCodec.readId(input);
        java.util.Optional<SubjectId> retained = input.readBoolean()
                ? java.util.Optional.of(new SubjectId(FrontierValueCodec.readString(input)))
                : java.util.Optional.empty();
        int phase = input.readUnsignedByte(); long started = input.readLong();
        java.util.Optional<ResidentActivityChoice.Wait> wait = java.util.Optional.empty();
        if (input.readBoolean()) {
            int tag = input.readUnsignedByte();
            wait = java.util.Optional.of(FrontierWireTags.require(ResidentActivityChoice.Wait.class, tag));
        }
        java.util.Optional<ResidentMealPhysicalStep> pending = java.util.Optional.empty();
        if (input.readBoolean()) pending = java.util.Optional.of(readMealPhysicalStep(input));
        ResidentMeal meal = new ResidentMeal(resident, settlement, source, clearing, destination, actor, portion,
                claim, retained, FrontierWireTags.require(ResidentMeal.Phase.class, phase), started, wait, pending,
                java.util.Optional.empty(), executionId);
        if (!input.readBoolean()) return meal;
        long departedAt = input.readLong(), ticksPerEdge = input.readLong(), epoch = input.readLong();
        int length = FrontierValueCodec.readCount(input);
        if (length < 1 || length > TimedKnownRoute.MAX_SURFACES)
            throw new IllegalArgumentException("meal COLD route length is invalid");
        java.util.ArrayList<SurfaceAnchor> route = new java.util.ArrayList<>(length);
        for (int index = 0; index < length; index++)
            route.add(new SurfaceAnchor(FrontierValueCodec.readPosition(input)));
        MovementOrder order = new MovementOrder(resident, resident, FrontierWireTags.tag(meal.phase()), 1L,
                java.util.List.of(route.getLast()), TraversalCapability.PEDESTRIAN,
                MovementOrder.ArrivalPolicy.EXACT_STATION);
        return meal.withColdTravel(new TimedKnownRoute(order, route, departedAt, ticksPerEdge, epoch));
    }

    private static java.util.List<SubjectId> legacyRecipients(Map<SubjectId, ResidentProfile> residents, SubjectId settlement, int required) {
        return residents.values().stream().filter(resident -> resident.settlementId().equals(settlement)).map(ResidentProfile::id).sorted().limit(required).toList();
    }

    private static Map<SubjectId, ResidentNutrition> legacyNutrition(Map<SubjectId, ResidentProfile> residents, Map<SubjectId, SettlementProvision> provisions) {
        Map<SubjectId, ResidentNutrition> values = new LinkedHashMap<>();
        residents.values().forEach(resident -> values.put(resident.id(), ResidentNutrition.nourishedAt(
                provisions.get(resident.settlementId()).cycleOrdinal())));
        return values;
    }

    private static ResidentMigrationBlockReason readBlockReason(DataInputStream input) throws IOException {
        int reason = input.readUnsignedByte();
        if (reason >= ResidentMigrationBlockReason.values().length) throw new IllegalArgumentException("unknown resident migration block reason");
        return FrontierWireTags.require(ResidentMigrationBlockReason.class, reason);
    }

    static void writeProfile(DataOutputStream output, ResidentProfile resident) throws IOException {
        FrontierValueCodec.writeString(output, resident.id().value()); FrontierValueCodec.writeString(output, resident.householdId().value());
        FrontierValueCodec.writeString(output, resident.settlementId().value()); output.writeByte(resident.role().wireTag());
        FrontierValueCodec.writeString(output, resident.name()); output.writeLong(resident.birthTick());
        for (ResidentSkill skill : ResidentSkill.values()) output.writeByte(resident.skill(skill));
        for (HumanCapability capability : HumanCapability.values()) output.writeByte(resident.capability(capability));
        ResidentCharacteristics characteristics = resident.characteristics();
        output.writeByte(characteristics.version()); output.writeInt(characteristics.baseMetabolismPermille());
        FrontierValueCodec.writeCount(output, characteristics.metabolismModifiers().size());
        for (var entry : characteristics.metabolismModifiers().entrySet().stream().sorted(Map.Entry.comparingByKey()).toList()) {
            FrontierValueCodec.writeString(output, entry.getKey().value());
            output.writeInt(entry.getValue().deltaPermille());
        }
        WorkStateCodec.writeModifiers(output, characteristics.workModifiers());
        FrontierValueCodec.writeString(output,resident.combatStyle().value());
        output.writeInt(characteristics.movementModifiers().basePermille());
        output.writeInt(characteristics.movementModifiers().factors().size());
        for(var factor:characteristics.movementModifiers().factors().entrySet().stream().sorted(Map.Entry.comparingByKey()).toList()) {
            FrontierValueCodec.writeString(output,factor.getKey().value()); output.writeInt(factor.getValue());
        }
        CombatProfileCodec.write(output,resident.combatProfile());
    }

    static ResidentProfile readProfile(DataInputStream input, boolean hasCapabilityProfile) throws IOException {
        SubjectId id = new SubjectId(FrontierValueCodec.readString(input)); SubjectId household = new SubjectId(FrontierValueCodec.readString(input));
        SubjectId settlement = new SubjectId(FrontierValueCodec.readString(input)); int role = input.readUnsignedByte();
        if (role >= ResidentRole.values().length) throw new IllegalArgumentException("unknown resident role");
        if (!hasCapabilityProfile) throw new IllegalArgumentException("unnamed resident schema is unsupported");
        String name = FrontierValueCodec.readString(input);
        long birthTick = input.readLong(); var skills = new java.util.EnumMap<ResidentSkill, Integer>(ResidentSkill.class);
        for (ResidentSkill skill : ResidentSkill.values()) skills.put(skill, input.readUnsignedByte());
        var capabilities = new java.util.EnumMap<HumanCapability, Integer>(HumanCapability.class);
        for (HumanCapability capability : HumanCapability.values()) capabilities.put(capability, input.readUnsignedByte());
        int version = input.readUnsignedByte(); int base = input.readInt();
        Map<SubjectId, ResidentCharacteristics.MetabolismModifier> modifiers = new LinkedHashMap<>();
        for (int index = 0, count = FrontierValueCodec.readCount(input); index < count; index++) {
            SubjectId source = new SubjectId(FrontierValueCodec.readString(input));
            var modifier = new ResidentCharacteristics.MetabolismModifier(source, input.readInt());
            if (modifiers.put(source, modifier) != null) throw new IllegalArgumentException("duplicate resident characteristic modifier");
        }
        var work=WorkStateCodec.readModifiers(input);
        var style=new CombatStyleId(FrontierValueCodec.readString(input));
        int movementBase=input.readInt();
        int movementCount=UnitGroupStateCodec.count(input,ResidentCharacteristics.MAX_MODIFIERS);
        var movement=new LinkedHashMap<SubjectId,Integer>();
        for(int i=0;i<movementCount;i++) if(movement.putIfAbsent(new SubjectId(FrontierValueCodec.readString(input)),input.readInt())!=null)
            throw new IllegalArgumentException("duplicate movement modifier");
        return new ResidentProfile(id, household, settlement, FrontierWireTags.require(ResidentRole.class, role), name,
                birthTick, skills, capabilities, new ResidentCharacteristics(version, base, modifiers, work,
                    new ResidentMovementModifiers(movementBase,movement)),style,CombatProfileCodec.read(input));
    }
    /** Schedules saved before people slept have no such window and no share of work after them. */
    private static boolean sleeps(java.util.List<SettlementDailySchedule.Segment> segments) {
        return segments.stream().anyMatch(segment -> segment.window() == SettlementDailySchedule.Window.SLEEP);
    }
}
