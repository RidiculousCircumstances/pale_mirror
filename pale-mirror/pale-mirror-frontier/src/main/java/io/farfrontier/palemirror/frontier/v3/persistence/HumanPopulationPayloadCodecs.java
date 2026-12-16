package io.farfrontier.palemirror.frontier.v3.persistence;

import io.farfrontier.palemirror.frontier.v3.model.combat.*;

import io.farfrontier.palemirror.frontier.v3.model.combat.CombatStyleId;
import io.farfrontier.palemirror.frontier.v3.model.*;

import io.farfrontier.palemirror.frontier.v3.api.FrontierPayload;
import io.farfrontier.palemirror.frontier.v3.kernel.PayloadCodec;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;

/** Wire codecs owned by the human-population boundary. */
final class HumanPopulationPayloadCodecs {
    private static final int BORN_FORMAT = 0x52424f35; // RBO5: explicit actor combat profile on birth.
    private HumanPopulationPayloadCodecs() { }

    static PayloadCodec starvationIntegrated() {
        return new PayloadCodec() {
            @Override public String type() { return "frontier.resident_starvation_integrated"; }
            @Override public byte[] encode(FrontierPayload payload) {
                return FrontierPayloadIO.encodePayload(output -> {
                    ResidentStarvationIntegrated value = (ResidentStarvationIntegrated) payload;
                    FrontierValueCodec.writeSubject(output, value.residentId());
                    output.writeLong(value.previousNutritionTick()); output.writeLong(value.atTick());
                    writeStarvation(output, value.previous()); writeStarvation(output, value.next());
                });
            }
            @Override public FrontierPayload decode(byte[] bytes) {
                return FrontierPayloadIO.decodePayload(bytes, input -> new ResidentStarvationIntegrated(
                        FrontierValueCodec.readSubject(input).value(), input.readLong(), input.readLong(),
                        readStarvation(input), readStarvation(input)));
            }
        };
    }

    static void writeStarvation(java.io.DataOutputStream output, ResidentStarvation value) throws java.io.IOException {
        output.writeInt(value.severityUnits()); output.writeLong(value.exposureRemainder()); output.writeLong(value.recoveryRemainder());
    }

    static ResidentStarvation readStarvation(java.io.DataInputStream input) throws java.io.IOException {
        return new ResidentStarvation(input.readInt(), input.readLong(), input.readLong());
    }

    static PayloadCodec needIntegrated() {
        return new PayloadCodec() {
            @Override public String type() { return "frontier.resident_need_integrated"; }
            @Override public byte[] encode(FrontierPayload payload) {
                return FrontierPayloadIO.encodePayload(output -> {
                    ResidentNeedIntegrated value = (ResidentNeedIntegrated) payload;
                    FrontierValueCodec.writeSubject(output, value.residentId());
                    output.writeLong(value.atTick()); output.writeLong(value.previousTick());
                    output.writeInt(value.satietyUnits()); output.writeLong(value.fractionalProgress());
                });
            }
            @Override public FrontierPayload decode(byte[] bytes) {
                return FrontierPayloadIO.decodePayload(bytes, input ->
                        new ResidentNeedIntegrated(FrontierValueCodec.readSubject(input).value(),
                                input.readLong(), input.readLong(), input.readInt(), input.readLong()));
            }
        };
    }

    static PayloadCodec workModifiersChanged() {
        return new PayloadCodec() {
            @Override public String type() { return "frontier.resident_work_modifiers_changed"; }
            @Override public byte[] encode(FrontierPayload payload) {
                var value = (ResidentWorkModifiersChanged) payload;
                return FrontierPayloadIO.encodePayload(out -> {
                    FrontierValueCodec.writeSubject(out, value.residentId()); out.writeLong(value.atTick());
                    WorkStateCodec.writeModifiers(out, value.previous()); WorkStateCodec.writeModifiers(out, value.next());
                });
            }
            @Override public FrontierPayload decode(byte[] bytes) {
                return FrontierPayloadIO.decodePayload(bytes, in -> new ResidentWorkModifiersChanged(
                        FrontierValueCodec.readSubject(in).value(), in.readLong(),
                        WorkStateCodec.readModifiers(in), WorkStateCodec.readModifiers(in)));
            }
        };
    }
    static PayloadCodec metabolismChanged() {
        return new PayloadCodec() {
            @Override public String type() { return "frontier.resident_metabolism_changed"; }
            @Override public byte[] encode(FrontierPayload payload) {
                return FrontierPayloadIO.encodePayload(output -> {
                    ResidentMetabolismChanged changed = (ResidentMetabolismChanged) payload;
                    FrontierValueCodec.writeSubject(output, changed.residentId());
                    output.writeLong(changed.atTick());
                    writeCharacteristics(output, changed.previous());
                    writeCharacteristics(output, changed.next());
                });
            }
            @Override public FrontierPayload decode(byte[] bytes) {
                return FrontierPayloadIO.decodePayload(bytes, input ->
                        new ResidentMetabolismChanged(FrontierValueCodec.readSubject(input).value(),
                                input.readLong(), readCharacteristics(input), readCharacteristics(input)));
            }
        };
    }

    private static void writeCharacteristics(DataOutputStream output, ResidentCharacteristics characteristics) throws IOException {
        output.writeByte(characteristics.version()); output.writeInt(characteristics.baseMetabolismPermille());
        FrontierValueCodec.writeCount(output, characteristics.metabolismModifiers().size());
        for (var entry : characteristics.metabolismModifiers().entrySet().stream().sorted(java.util.Map.Entry.comparingByKey()).toList()) {
            FrontierValueCodec.writeSubject(output, entry.getKey());
            output.writeInt(entry.getValue().deltaPermille());
        }
        WorkStateCodec.writeModifiers(output, characteristics.workModifiers());
    }

    private static ResidentCharacteristics readCharacteristics(DataInputStream input) throws IOException {
        int version = input.readUnsignedByte(); int base = input.readInt();
        java.util.Map<io.farfrontier.palemirror.frontier.v3.api.SubjectId, ResidentCharacteristics.MetabolismModifier> modifiers = new java.util.LinkedHashMap<>();
        for (int index = 0, count = FrontierValueCodec.readCount(input); index < count; index++) {
            var source = FrontierValueCodec.readSubject(input).value();
            var modifier = new ResidentCharacteristics.MetabolismModifier(source, input.readInt());
            if (modifiers.put(source, modifier) != null) throw new IllegalArgumentException("duplicate metabolism modifier");
        }
        return new ResidentCharacteristics(version, base, modifiers, WorkStateCodec.readModifiers(input));
    }

    static PayloadCodec mealStarted() {
        return new PayloadCodec() {
            @Override public String type() { return "frontier.resident_meal_started"; }
            @Override public byte[] encode(FrontierPayload payload) {
                return FrontierPayloadIO.encodePayload(output -> {
                    var started = (ResidentMealStarted) payload;
                    HumanPopulationStateCodec.writeMeal(output, started.meal());
                    PedestrianRouteReceiptCodec.write(output, started.clearingAccess());
                });
            }
            @Override public FrontierPayload decode(byte[] bytes) {
                return FrontierPayloadIO.decodePayload(bytes,
                        input -> new ResidentMealStarted(HumanPopulationStateCodec.readMeal(input),
                                PedestrianRouteReceiptCodec.read(input)));
            }
        };
    }

    static PayloadCodec mealHotArrived() {
        return new PayloadCodec() {
            @Override public String type() { return "frontier.resident_meal_hot_arrived"; }
            @Override public byte[] encode(FrontierPayload payload) {
                return FrontierPayloadIO.encodePayload(output -> {
                    ResidentMealHotArrived arrived = (ResidentMealHotArrived) payload;
                    FrontierValueCodec.writeSubject(output, arrived.residentId());
                    output.writeLong(arrived.ambientRevision());
                    output.writeInt(arrived.observedBody().x()); output.writeInt(arrived.observedBody().y());
                    output.writeInt(arrived.observedBody().z());
                    ActorHotObservationCodec.write(output, arrived.observation());
                });
            }
            @Override public FrontierPayload decode(byte[] bytes) {
                return FrontierPayloadIO.decodePayload(bytes, input -> new ResidentMealHotArrived(
                        FrontierValueCodec.readSubject(input).value(), input.readLong(),
                        new BodyPosition(input.readInt(), input.readInt(), input.readInt()), ActorHotObservationCodec.read(input)));
            }
        };
    }

    static PayloadCodec mealHotEffectPrepared() {
        return new PayloadCodec() {
            @Override public String type() { return "frontier.resident_meal_hot_effect_prepared"; }
            @Override public byte[] encode(FrontierPayload payload) {
                return FrontierPayloadIO.encodePayload(output -> {
                    ResidentMealHotEffectPrepared prepared = (ResidentMealHotEffectPrepared) payload;
                    FrontierValueCodec.writeSubject(output, prepared.residentId());
                    ResidentMealPhysicalStep step = prepared.step();
                    HumanPopulationStateCodec.writeMealPhysicalStep(output, step);
                    output.writeBoolean(prepared.seatBody().isPresent());
                    if (prepared.seatBody().isPresent()) CombatWire.actuation(output, prepared.seatBody().orElseThrow());
                });
            }
            @Override public FrontierPayload decode(byte[] bytes) {
                return FrontierPayloadIO.decodePayload(bytes, input -> new ResidentMealHotEffectPrepared(
                        FrontierValueCodec.readSubject(input).value(), HumanPopulationStateCodec.readMealPhysicalStep(input),
                        input.readBoolean() ? java.util.Optional.of(CombatWire.actuation(input)) : java.util.Optional.empty()));
            }
        };
    }

    static PayloadCodec mealHotEffectCancelled() {
        return new PayloadCodec() {
            @Override public String type() { return "frontier.resident_meal_hot_effect_cancelled"; }
            @Override public byte[] encode(FrontierPayload payload) {
                var cancelled = (ResidentMealHotEffectCancelled) payload;
                return FrontierPayloadIO.encodePayload(output -> {
                    FrontierValueCodec.writeSubject(output, cancelled.body().actorId());
                    output.writeLong(cancelled.body().physicalEpoch());
                    HumanPopulationStateCodec.writeMealPhysicalStep(output, cancelled.step());
                });
            }
            @Override public FrontierPayload decode(byte[] bytes) {
                return FrontierPayloadIO.decodePayload(bytes, input -> new ResidentMealHotEffectCancelled(
                        new io.farfrontier.palemirror.frontier.v3.model.execution.ActorBodyId(
                                FrontierValueCodec.readSubject(input).value(), input.readLong()),
                        HumanPopulationStateCodec.readMealPhysicalStep(input)));
            }
        };
    }

    static PayloadCodec mealHotEffectObserved() {
        return new PayloadCodec() {
            @Override public String type() { return "frontier.resident_meal_hot_effect_observed"; }
            @Override public byte[] encode(FrontierPayload payload) {
                return FrontierPayloadIO.encodePayload(output -> {
                    ResidentMealHotEffectObserved observed = (ResidentMealHotEffectObserved) payload;
                    FrontierValueCodec.writeSubject(output, observed.residentId());
                    output.writeByte(FrontierWireTags.tag(observed.phase())); output.writeLong(observed.ambientRevision());
                    output.writeInt(observed.observedBody().x()); output.writeInt(observed.observedBody().y());
                    output.writeInt(observed.observedBody().z());
                    PhysicalObservationStackCodec.writeStacks(output, observed.remainingSource());
                    PhysicalObservationStackCodec.writeStacks(output, observed.destination());
                    ActorExecutionStateCodec.writeId(output, observed.executionId());
                });
            }
            @Override public FrontierPayload decode(byte[] bytes) {
                return FrontierPayloadIO.decodePayload(bytes, input -> new ResidentMealHotEffectObserved(
                        FrontierValueCodec.readSubject(input).value(),
                        FrontierWireTags.require(ResidentMeal.Phase.class, input.readUnsignedByte()),
                        input.readLong(), new BodyPosition(input.readInt(), input.readInt(), input.readInt()),
                        PhysicalObservationStackCodec.readStacks(input), PhysicalObservationStackCodec.readStacks(input), ActorExecutionStateCodec.readId(input)));
            }
        };
    }

    static PayloadCodec mealResourceEffectObserved() {
        return new PayloadCodec() {
            @Override public String type() { return "frontier.resident_meal_resource_effect_observed"; }
            @Override public byte[] encode(FrontierPayload payload) {
                return FrontierPayloadIO.encodePayload(output -> {
                    var observed = (ResidentMealResourceEffectObserved) payload;
                    FrontierValueCodec.writeSubject(output, observed.body().actorId());
                    output.writeLong(observed.body().physicalEpoch());
                    ActorExecutionStateCodec.writeId(output, observed.executionId());
                    HumanPopulationStateCodec.writeMealPhysicalStep(output, observed.step());
                    output.writeByte(FrontierWireTags.tag(observed.outcome()));
                    PhysicalObservationStackCodec.writeStacks(output, observed.remainingSource());
                    PhysicalObservationStackCodec.writeStacks(output, observed.destination());
                });
            }
            @Override public FrontierPayload decode(byte[] bytes) {
                return FrontierPayloadIO.decodePayload(bytes, input -> new ResidentMealResourceEffectObserved(
                        new io.farfrontier.palemirror.frontier.v3.model.execution.ActorBodyId(
                                FrontierValueCodec.readSubject(input).value(), input.readLong()),
                        ActorExecutionStateCodec.readId(input), HumanPopulationStateCodec.readMealPhysicalStep(input),
                        FrontierWireTags.require(ResidentMealResourceEffectObserved.Outcome.class, input.readUnsignedByte()),
                        PhysicalObservationStackCodec.readStacks(input), PhysicalObservationStackCodec.readStacks(input)));
            }
        };
    }

    static PayloadCodec mealPortionDispositionObserved() {
        return new PayloadCodec() {
            @Override public String type() { return "frontier.resident_meal_portion_disposition_observed"; }
            @Override public byte[] encode(FrontierPayload payload) {
                return FrontierPayloadIO.encodePayload(output -> {
                    var observed = (ResidentMealPortionDispositionObserved) payload;
                    FrontierValueCodec.writeSubject(output, observed.body().actorId());
                    output.writeLong(observed.body().physicalEpoch());
                    ActorExecutionStateCodec.writeId(output, observed.executionId());
                    output.writeLong(observed.sourceEpoch());
                    output.writeByte(FrontierWireTags.tag(observed.outcome()));
                    GroundDispositionCodec.write(output, observed.ground());
                });
            }
            @Override public FrontierPayload decode(byte[] bytes) {
                return FrontierPayloadIO.decodePayload(bytes, input -> new ResidentMealPortionDispositionObserved(
                        new io.farfrontier.palemirror.frontier.v3.model.execution.ActorBodyId(
                                FrontierValueCodec.readSubject(input).value(), input.readLong()),
                        ActorExecutionStateCodec.readId(input), input.readLong(),
                        FrontierWireTags.require(ResidentMealPortionDispositionObserved.Outcome.class, input.readUnsignedByte()),
                        GroundDispositionCodec.read(input)));
            }
        };
    }

    static PayloadCodec mealHotHandMaterialized() {
        return mealHand("frontier.resident_meal_hot_hand_materialized", true);
    }

    static PayloadCodec mealHotHandReleased() {
        return mealHand("frontier.resident_meal_hot_hand_released", false);
    }

    static PayloadCodec mealClearanceRequired() {
        return new PayloadCodec() {
            @Override public String type() { return "frontier.resident_meal_clearance_required"; }
            @Override public byte[] encode(FrontierPayload payload) {
                var required = (ResidentMealClearanceRequired) payload;
                return FrontierPayloadIO.encodePayload(output -> {
                    ActorExecutionStateCodec.writeId(output, required.execution());
                    FrontierValueCodec.writePosition(output, required.body().supportingSurface().support());
                });
            }
            @Override public FrontierPayload decode(byte[] bytes) {
                return FrontierPayloadIO.decodePayload(bytes, input -> new ResidentMealClearanceRequired(
                        ActorExecutionStateCodec.readId(input),
                        BodyPosition.above(new SurfaceAnchor(FrontierValueCodec.readPosition(input)))));
            }
        };
    }

    static PayloadCodec mealSeatReselected() {
        return new PayloadCodec() {
            public String type() { return "frontier.resident_meal_seat_reselected"; }
            public byte[] encode(FrontierPayload payload) {
                var e = (ResidentMealSeatReselected) payload;
                return FrontierPayloadIO.encodePayload(out -> {
                    CombatWire.actuation(out, e.actor()); out.writeLong(e.revision());
                    out.writeUTF(e.destination().buildingId().value()); out.writeUTF(e.destination().localId());
                });
            }
            public FrontierPayload decode(byte[] bytes) {
                return FrontierPayloadIO.decodePayload(bytes, in -> new ResidentMealSeatReselected(
                        CombatWire.actuation(in), in.readLong(), new io.farfrontier.palemirror.frontier.v3.model.seating.SeatPlace.Id(new io.farfrontier.palemirror.frontier.v3.api.SubjectId(in.readUTF()), in.readUTF())));
            }
        };
    }
    static PayloadCodec mealEntranceRequested() {
        return new PayloadCodec() {
            public String type() { return "frontier.resident_meal_entrance_requested"; }
            public byte[] encode(FrontierPayload payload) { return FrontierPayloadIO.encodePayload(out -> CombatWire.actuation(out, ((ResidentMealEntranceRequested) payload).actor())); }
            public FrontierPayload decode(byte[] bytes) { return FrontierPayloadIO.decodePayload(bytes, in -> new ResidentMealEntranceRequested(CombatWire.actuation(in))); }
        };
    }
    static PayloadCodec mealDiningRequired() {
        return new PayloadCodec() {
            @Override public String type() { return "frontier.resident_meal_dining_required"; }
            @Override public byte[] encode(FrontierPayload payload) {
                var required = (ResidentMealDiningRequired) payload;
                return FrontierPayloadIO.encodePayload(output -> {
                    ActorExecutionStateCodec.writeId(output, required.execution());
                    FrontierValueCodec.writePosition(output, required.body().supportingSurface().support());
                });
            }
            @Override public FrontierPayload decode(byte[] bytes) {
                return FrontierPayloadIO.decodePayload(bytes, input -> new ResidentMealDiningRequired(
                        ActorExecutionStateCodec.readId(input),
                        BodyPosition.above(new SurfaceAnchor(FrontierValueCodec.readPosition(input)))));
            }
        };
    }

    static PayloadCodec mealApproachRequired() {
        return new PayloadCodec() {
            @Override public String type() { return "frontier.resident_meal_approach_required"; }
            @Override public byte[] encode(FrontierPayload payload) {
                var required = (ResidentMealApproachRequired) payload;
                return FrontierPayloadIO.encodePayload(output -> {
                    ActorExecutionStateCodec.writeId(output, required.execution());
                    FrontierValueCodec.writePosition(output, required.body().supportingSurface().support());
                });
            }
            @Override public FrontierPayload decode(byte[] bytes) {
                return FrontierPayloadIO.decodePayload(bytes, input -> new ResidentMealApproachRequired(
                        ActorExecutionStateCodec.readId(input),
                        BodyPosition.above(new SurfaceAnchor(FrontierValueCodec.readPosition(input)))));
            }
        };
    }

    static PayloadCodec mealHotAccessCleared() {
        return new PayloadCodec() {
            @Override public String type() { return "frontier.resident_meal_hot_access_cleared"; }
            @Override public byte[] encode(FrontierPayload payload) {
                return FrontierPayloadIO.encodePayload(output -> {
                    ResidentMealHotAccessCleared cleared = (ResidentMealHotAccessCleared) payload;
                    FrontierValueCodec.writeSubject(output, cleared.residentId());
                    output.writeLong(cleared.ambientRevision());
                    FrontierValueCodec.writePosition(output, cleared.observedBody().supportingSurface().support());
                    ActorHotObservationCodec.write(output, cleared.observation());
                });
            }
            @Override public FrontierPayload decode(byte[] bytes) {
                return FrontierPayloadIO.decodePayload(bytes, input -> new ResidentMealHotAccessCleared(
                        FrontierValueCodec.readSubject(input).value(), input.readLong(),
                        BodyPosition.above(new SurfaceAnchor(FrontierValueCodec.readPosition(input))), ActorHotObservationCodec.read(input)));
            }
        };
    }

    private static PayloadCodec mealHand(String type, boolean materialized) {
        return new PayloadCodec() {
            @Override public String type() { return type; }
            @Override public byte[] encode(FrontierPayload payload) {
                return FrontierPayloadIO.encodePayload(output -> {
                    io.farfrontier.palemirror.frontier.v3.api.SubjectId id;
                    long revision;
                    io.farfrontier.palemirror.frontier.v3.model.execution.ActorExecutionId executionId;
                    FungiblePhysicalObservation.Stack hand;
                    if (materialized) {
                        ResidentMealHotHandMaterialized value = (ResidentMealHotHandMaterialized) payload;
                        id = value.residentId(); revision = value.ambientRevision(); hand = value.observedHand(); executionId = value.executionId();
                    } else {
                        ResidentMealHotHandReleased value = (ResidentMealHotHandReleased) payload;
                        id = value.residentId(); revision = value.ambientRevision(); hand = value.observedHand(); executionId = value.executionId();
                    }
                    FrontierValueCodec.writeSubject(output, id); output.writeLong(revision);
                    PhysicalObservationStackCodec.writeStacks(output, java.util.List.of(hand));
                    ActorExecutionStateCodec.writeId(output, executionId);
                });
            }
            @Override public FrontierPayload decode(byte[] bytes) {
                return FrontierPayloadIO.decodePayload(bytes, input -> {
                    var id = FrontierValueCodec.readSubject(input).value(); long revision = input.readLong();
                    var hands = PhysicalObservationStackCodec.readStacks(input);
                    if (hands.size() != 1) throw new IllegalArgumentException("meal hand witness needs one exact stack");
                    var executionId = ActorExecutionStateCodec.readId(input);
                    return materialized ? new ResidentMealHotHandMaterialized(id, revision, hands.getFirst(), executionId)
                            : new ResidentMealHotHandReleased(id, revision, hands.getFirst(), executionId);
                });
            }
        };
    }

    static PayloadCodec mealGrounded() {
        return new PayloadCodec() {
            @Override public String type() { return "frontier.resident_meal_grounded"; }
            @Override public byte[] encode(FrontierPayload payload) {
                var value = (ResidentMealGrounded) payload;
                return FrontierPayloadIO.encodePayload(out -> {
                    ActorExecutionStateCodec.writeId(out, value.execution()); out.writeLong(value.atTick());
                    FrontierValueCodec.writePosition(out, value.from().supportingSurface().support());
                    FrontierValueCodec.writePosition(out, value.landing().support());
                });
            }
            @Override public FrontierPayload decode(byte[] bytes) {
                return FrontierPayloadIO.decodePayload(bytes, in -> new ResidentMealGrounded(
                        ActorExecutionStateCodec.readId(in), in.readLong(),
                        BodyPosition.aboveSupportCell(FrontierValueCodec.readPosition(in)),
                        new SurfaceAnchor(FrontierValueCodec.readPosition(in))));
            }
        };
    }
    static PayloadCodec mealColdStep() {
        return new PayloadCodec() {
            @Override public String type() { return "frontier.resident_meal_cold_step"; }
            @Override public byte[] encode(FrontierPayload payload) {
                return FrontierPayloadIO.encodePayload(output -> {
                    ResidentMealColdStep value = (ResidentMealColdStep) payload;
                    FrontierValueCodec.writeSubject(output, value.residentId());
                    output.writeByte(FrontierWireTags.tag(value.expectedPhase()));
                    output.writeLong(value.atTick());
                    output.writeBoolean(value.nextSurface().isPresent());
                    if (value.nextSurface().isPresent()) FrontierValueCodec.writePosition(output,
                            value.nextSurface().orElseThrow().support());
                    ActorExecutionStateCodec.writeId(output, value.executionId());
                    PedestrianRouteReceiptCodec.write(output, value.plannedRoute());
                });
            }
            @Override public FrontierPayload decode(byte[] bytes) {
                return FrontierPayloadIO.decodePayload(bytes, input -> {
                    var resident = FrontierValueCodec.readSubject(input).value();
                    var phase = FrontierWireTags.require(ResidentMeal.Phase.class, input.readUnsignedByte());
                    long atTick = input.readLong();
                    var next = input.readBoolean() ? java.util.Optional.of(
                            new SurfaceAnchor(FrontierValueCodec.readPosition(input)))
                            : java.util.Optional.<SurfaceAnchor>empty();
                    var execution = ActorExecutionStateCodec.readId(input);
                    return new ResidentMealColdStep(resident, phase, atTick, next, execution, PedestrianRouteReceiptCodec.read(input));
                });
            }
        };
    }

    static PayloadCodec born() {
        return new PayloadCodec() {
            @Override public String type() { return "frontier.resident_born"; }
            @Override public byte[] encode(FrontierPayload payload) { return FrontierPayloadIO.encodePayload(output -> {
                ResidentBorn birth = (ResidentBorn) payload; ActorBirthIdentityCodec.write(output, birth.birth());
                output.writeInt(BORN_FORMAT); FrontierValueCodec.writeSubject(output, birth.jobId());
                writeProfile(output, birth.resident()); FrontierValueCodec.writePosition(output, birth.position());
            }); }
            @Override public FrontierPayload decode(byte[] bytes) { return FrontierPayloadIO.decodePayload(bytes,
                    input -> {
                        var birth = ActorBirthIdentityCodec.read(input);
                        if (input.readInt() != BORN_FORMAT) throw new IllegalArgumentException("resident birth lacks current job envelope");
                        var jobId = FrontierValueCodec.readSubject(input).value();
                        return new ResidentBorn(jobId, readProfile(input), FrontierValueCodec.readPosition(input), birth);
                    }); }
        };
    }

    static PayloadCodec migrated() {
        return new PayloadCodec() {
            @Override public String type() { return "frontier.resident_migrated"; }
            @Override public byte[] encode(FrontierPayload payload) { return FrontierPayloadIO.encodePayload(output -> {
                ResidentMigrated migration = (ResidentMigrated) payload;
                FrontierValueCodec.writeSubject(output, migration.residentId()); FrontierValueCodec.writeSubject(output, migration.destinationHouseholdId());
                FrontierValueCodec.writeSubject(output, migration.destinationSettlementId()); FrontierValueCodec.writePosition(output, migration.destination());
                ActorExecutionStateCodec.writeId(output, migration.executionId());
            }); }
            @Override public FrontierPayload decode(byte[] bytes) { return FrontierPayloadIO.decodePayload(bytes, input -> new ResidentMigrated(
                    FrontierValueCodec.readSubject(input).value(), FrontierValueCodec.readSubject(input).value(),
                    FrontierValueCodec.readSubject(input).value(), FrontierValueCodec.readPosition(input), ActorExecutionStateCodec.readId(input))); }
        };
    }

    static PayloadCodec birthStarted() {
        return new PayloadCodec() {
            @Override public String type() { return "frontier.resident_birth_started"; }
            @Override public byte[] encode(FrontierPayload payload) { return FrontierPayloadIO.encodePayload(output -> writeBirthJob(output, ((ResidentBirthStarted) payload).job())); }
            @Override public FrontierPayload decode(byte[] bytes) { return FrontierPayloadIO.decodePayload(bytes, input -> new ResidentBirthStarted(readBirthJob(input))); }
        };
    }

    static PayloadCodec birthCancelled() {
        return new PayloadCodec() {
            @Override public String type() { return "frontier.resident_birth_cancelled"; }
            @Override public byte[] encode(FrontierPayload payload) { return FrontierPayloadIO.encodePayload(output ->
                    FrontierValueCodec.writeSubject(output, ((ResidentBirthCancelled) payload).jobId())); }
            @Override public FrontierPayload decode(byte[] bytes) { return FrontierPayloadIO.decodePayload(bytes,
                    input -> new ResidentBirthCancelled(FrontierValueCodec.readSubject(input).value())); }
        };
    }

    static PayloadCodec migrationStarted() {
        return new PayloadCodec() {
            @Override public String type() { return "frontier.resident_migration_started"; }
            @Override public byte[] encode(FrontierPayload payload) { return FrontierPayloadIO.encodePayload(output -> writeJourney(output, ((ResidentMigrationStarted) payload).journey())); }
            @Override public FrontierPayload decode(byte[] bytes) { return FrontierPayloadIO.decodePayload(bytes, input -> new ResidentMigrationStarted(readJourney(input))); }
        };
    }

    static PayloadCodec migrationAdvanced() {
        return new PayloadCodec() {
            @Override public String type() { return "frontier.resident_migration_advanced"; }
            @Override public byte[] encode(FrontierPayload payload) { return FrontierPayloadIO.encodePayload(output -> {
                ResidentMigrationAdvanced advanced = (ResidentMigrationAdvanced) payload;
                FrontierValueCodec.writeSubject(output, advanced.residentId()); FrontierValueCodec.writeCount(output, advanced.nextRouteIndex());
                ActorExecutionStateCodec.writeId(output, advanced.executionId());
                output.writeLong(advanced.routeRevision());
            }); }
            @Override public FrontierPayload decode(byte[] bytes) { return FrontierPayloadIO.decodePayload(bytes,
                    input -> {
                        var resident = FrontierValueCodec.readSubject(input).value(); int next = FrontierValueCodec.readCount(input);
                        var execution = ActorExecutionStateCodec.readId(input);
                        return new ResidentMigrationAdvanced(resident, next, input.readLong(), execution);
                    }); }
        };
    }

    static PayloadCodec migrationRejoinAdvanced() {
        return new PayloadCodec() {
            @Override public String type() { return "frontier.resident_migration_rejoin_advanced"; }
            @Override public byte[] encode(FrontierPayload payload) {
                var value = (ResidentMigrationRejoinAdvanced) payload;
                return FrontierPayloadIO.encodePayload(out -> {
                    FrontierValueCodec.writeSubject(out, value.residentId()); out.writeLong(value.routeRevision());
                    FrontierValueCodec.writeCount(out, value.nextRejoinCursor()); ActorExecutionStateCodec.writeId(out, value.executionId());
                    TraversalRejoinCodec.write(out, java.util.Optional.of(value.approach()));
                });
            }
            @Override public FrontierPayload decode(byte[] bytes) {
                return FrontierPayloadIO.decodePayload(bytes, in -> new ResidentMigrationRejoinAdvanced(
                        FrontierValueCodec.readSubject(in).value(), in.readLong(), FrontierValueCodec.readCount(in),
                        ActorExecutionStateCodec.readId(in), TraversalRejoinCodec.read(in).orElseThrow()));
            }
        };
    }

    static PayloadCodec transitAdvanced() {
        return new PayloadCodec() {
            @Override public String type() { return "frontier.resident_transit_advanced"; }
            @Override public byte[] encode(FrontierPayload payload) { return FrontierPayloadIO.encodePayload(output -> {
                ResidentTransitAdvanced advanced = (ResidentTransitAdvanced) payload;
                FrontierValueCodec.writeSubject(output, advanced.residentId()); FrontierValueCodec.writeCount(output, advanced.nextRouteIndex());
                ActorExecutionStateCodec.writeId(output, advanced.executionId());
                output.writeLong(advanced.routeRevision()); output.writeLong(advanced.leaseRevision());
                FrontierValueCodec.writeSubject(output, advanced.bodyId().actorId()); output.writeLong(advanced.bodyId().physicalEpoch());
            }); }
            @Override public FrontierPayload decode(byte[] bytes) { return FrontierPayloadIO.decodePayload(bytes,
                    input -> {
                        var resident = FrontierValueCodec.readSubject(input).value(); int next = FrontierValueCodec.readCount(input);
                        var execution = ActorExecutionStateCodec.readId(input); long routeRevision = input.readLong(), leaseRevision = input.readLong();
                        var body = new io.farfrontier.palemirror.frontier.v3.model.execution.ActorBodyId(
                                FrontierValueCodec.readSubject(input).value(), input.readLong());
                        return new ResidentTransitAdvanced(resident, next, routeRevision, leaseRevision, execution, body);
                    }); }
        };
    }

    static PayloadCodec migrationBlocked() {
        return new PayloadCodec() {
            @Override public String type() { return "frontier.resident_migration_blocked"; }
            @Override public byte[] encode(FrontierPayload payload) { return FrontierPayloadIO.encodePayload(output -> {
                ResidentMigrationBlocked blocked = (ResidentMigrationBlocked) payload;
                FrontierValueCodec.writeSubject(output, blocked.residentId()); output.writeByte(blocked.reason().wireTag()); FrontierValueCodec.writeDiagnosticTuple(output, blocked.diagnostic());
                ActorExecutionStateCodec.writeId(output, blocked.executionId());
            }); }
            @Override public FrontierPayload decode(byte[] bytes) { return FrontierPayloadIO.decodePayload(bytes, input -> {
                var resident = FrontierValueCodec.readSubject(input); int reason = input.readUnsignedByte();
                if (reason >= ResidentMigrationBlockReason.values().length) throw new IllegalArgumentException("unknown resident migration block reason");
                return new ResidentMigrationBlocked(resident.value(), FrontierWireTags.require(ResidentMigrationBlockReason.class, reason), FrontierValueCodec.readDiagnosticTuple(input), ActorExecutionStateCodec.readId(input));
            }); }
        };
    }

    static PayloadCodec migrationResumed() {
        return new PayloadCodec() {
            @Override public String type() { return "frontier.resident_migration_resumed"; }
            @Override public byte[] encode(FrontierPayload payload) { return FrontierPayloadIO.encodePayload(output -> {
                    FrontierValueCodec.writeSubject(output, ((ResidentMigrationResumed) payload).residentId());
                    ActorExecutionStateCodec.writeId(output, ((ResidentMigrationResumed) payload).executionId()); }); }
            @Override public FrontierPayload decode(byte[] bytes) { return FrontierPayloadIO.decodePayload(bytes,
                    input -> new ResidentMigrationResumed(FrontierValueCodec.readSubject(input).value(), ActorExecutionStateCodec.readId(input))); }
        };
    }

    private static void writeProfile(DataOutputStream output, ResidentProfile resident) throws IOException {
        FrontierValueCodec.writeSubject(output, resident.id()); FrontierValueCodec.writeSubject(output, resident.householdId());
        FrontierValueCodec.writeSubject(output, resident.settlementId()); output.writeByte(resident.role().wireTag());
        FrontierValueCodec.writeString(output, resident.name()); output.writeLong(resident.birthTick());
        for (ResidentSkill skill : ResidentSkill.values()) output.writeByte(resident.skill(skill));
        for (HumanCapability capability : HumanCapability.values()) output.writeByte(resident.capability(capability));
        writeCharacteristics(output, resident.characteristics());
        FrontierValueCodec.writeString(output,resident.combatStyle().value());
        CombatProfileCodec.write(output,resident.combatProfile());
    }
    private static ResidentProfile readProfile(DataInputStream input) throws IOException {
        var id = FrontierValueCodec.readSubject(input); var household = FrontierValueCodec.readSubject(input); var settlement = FrontierValueCodec.readSubject(input);
        int role = input.readUnsignedByte(); if (role >= ResidentRole.values().length) throw new IllegalArgumentException("unknown resident role");
        String name = FrontierValueCodec.readString(input);
        long birthTick = input.readLong(); var skills = new java.util.EnumMap<ResidentSkill, Integer>(ResidentSkill.class);
        for (ResidentSkill skill : ResidentSkill.values()) skills.put(skill, input.readUnsignedByte());
        var capabilities = new java.util.EnumMap<HumanCapability, Integer>(HumanCapability.class);
        for (HumanCapability capability : HumanCapability.values()) capabilities.put(capability, input.readUnsignedByte());
        return new ResidentProfile(id.value(), household.value(), settlement.value(), FrontierWireTags.require(ResidentRole.class, role),
                name, birthTick, skills, capabilities, readCharacteristics(input),
                new CombatStyleId(FrontierValueCodec.readString(input)),CombatProfileCodec.read(input));
    }

    private static void writeBirthJob(DataOutputStream output, ResidentBirthJob job) throws IOException {
        FrontierValueCodec.writeSubject(output, job.id()); FrontierValueCodec.writeSubject(output, job.settlementId());
        FrontierValueCodec.writeSubject(output, job.householdId()); ColdResourceConsumptionCodec.write(output, job.food());
        FrontierValueCodec.writeString(output, job.foodCommitmentId().value()); writeProfile(output, job.resident());
        FrontierValueCodec.writePosition(output, job.position());
    }

    private static ResidentBirthJob readBirthJob(DataInputStream input) throws IOException {
        var id = FrontierValueCodec.readSubject(input); var settlement = FrontierValueCodec.readSubject(input);
        var household = FrontierValueCodec.readSubject(input); var food = ColdResourceConsumptionCodec.read(input);
        return new ResidentBirthJob(id.value(), settlement.value(), household.value(), food,
                new io.farfrontier.palemirror.frontier.v3.api.SubjectId(FrontierValueCodec.readString(input)),
                readProfile(input), FrontierValueCodec.readPosition(input));
    }

    private static void writeJourney(DataOutputStream output, ResidentMigrationJourney journey) throws IOException {
        FrontierValueCodec.writeSubject(output, journey.residentId()); FrontierValueCodec.writeSubject(output, journey.originSettlementId());
        FrontierValueCodec.writeSubject(output, journey.destinationHouseholdId()); FrontierValueCodec.writeSubject(output, journey.destinationSettlementId());
        FrontierValueCodec.writeCount(output, journey.route().size()); for (BlockPosition position : journey.route()) FrontierValueCodec.writePosition(output, position);
        FrontierValueCodec.writeCount(output, journey.routeIndex()); output.writeByte(journey.status().wireTag()); output.writeBoolean(journey.blockReason().isPresent());
        if (journey.blockReason().isPresent()) output.writeByte(journey.blockReason().orElseThrow().wireTag());
        ActorExecutionStateCodec.writeId(output, journey.executionId());
        StationApproachStateCodec.write(output, journey.spatial());
    }

    private static ResidentMigrationJourney readJourney(DataInputStream input) throws IOException {
        var resident = FrontierValueCodec.readSubject(input); var origin = FrontierValueCodec.readSubject(input);
        var household = FrontierValueCodec.readSubject(input); var destination = FrontierValueCodec.readSubject(input);
        java.util.List<BlockPosition> route = new java.util.ArrayList<>();
        for (int index = 0, count = FrontierValueCodec.readCount(input); index < count; index++) route.add(FrontierValueCodec.readPosition(input));
        int routeIndex = FrontierValueCodec.readCount(input); int status = input.readUnsignedByte(); boolean blocked = input.readBoolean();
        if (status >= ResidentMigrationStatus.values().length) throw new IllegalArgumentException("unknown resident migration status");
        java.util.Optional<ResidentMigrationBlockReason> reason = java.util.Optional.empty();
        if (blocked) {
            int value = input.readUnsignedByte();
            if (value >= ResidentMigrationBlockReason.values().length) throw new IllegalArgumentException("unknown resident migration block reason");
            reason = java.util.Optional.of(FrontierWireTags.require(ResidentMigrationBlockReason.class, value));
        }
        return new ResidentMigrationJourney(resident.value(), origin.value(), household.value(), destination.value(), route, routeIndex,
                FrontierWireTags.require(ResidentMigrationStatus.class, status), reason, ActorExecutionStateCodec.readId(input),
                StationApproachStateCodec.read(input));
    }
}
