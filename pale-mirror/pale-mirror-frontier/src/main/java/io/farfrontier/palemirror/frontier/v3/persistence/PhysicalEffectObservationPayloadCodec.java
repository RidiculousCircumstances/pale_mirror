package io.farfrontier.palemirror.frontier.v3.persistence;

import io.farfrontier.palemirror.frontier.v3.model.*;

import io.farfrontier.palemirror.frontier.v3.api.FixedPosition;
import io.farfrontier.palemirror.frontier.v3.api.FixedScalar;
import io.farfrontier.palemirror.frontier.v3.api.PhysicalIntentId;
import io.farfrontier.palemirror.frontier.v3.api.PhysicalObservationId;
import io.farfrontier.palemirror.frontier.v3.api.SubjectId;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;

/** WAL-payload codec for the physical receipt union. */
final class PhysicalEffectObservationPayloadCodec {
    private PhysicalEffectObservationPayloadCodec() { }

    static void write(DataOutputStream output, PhysicalEffectObservation observation) throws IOException {
        if (observation instanceof CargoHandoffObservation cargo) { output.writeByte(0); cargo(output, cargo); }
        else if (observation instanceof StructuralRepairObservation repair) writeRepair(output, repair);
        else if (observation instanceof RouteConstructionObservation construction) writeConstruction(output, construction);
        else if (observation instanceof DecontaminationObservation decontamination) writeDecontamination(output, decontamination);
        else if (observation instanceof SceneStrikeObservation strike) writeStrike(output, strike);
        else if (observation instanceof ExplosionObservation explosion) writeExplosion(output, explosion);
        else if (observation instanceof ExactItemConsumedObservation consumed) {
            output.writeByte(6); ids(output, consumed); FrontierWorldPayloadCodecs.writeSubject(output, consumed.itemId());
            output.writeByte(consumed.countBefore()); output.writeByte(consumed.countAfter());
        }
        else if (observation instanceof ResourceSitePreparationObservation preparation) {
            output.writeByte(7); ids(output, preparation); FrontierWorldPayloadCodecs.writeSubject(output, preparation.siteId());
            output.writeByte(preparation.preparedSoilSlots()); output.writeByte(preparation.preparedCropSlots());
        }
        else if (observation instanceof ProductionTransformationObservation production) {
            output.writeByte(8); ids(output, production); FrontierWorldPayloadCodecs.writeSubject(output, production.inputItemId());
            FrontierWorldPayloadCodecs.writeSubject(output, production.outputItemId()); output.writeByte(production.inputCount()); output.writeByte(production.outputCount());
        }
        else if (observation instanceof CargoLoadObservation loading) {
            output.writeByte(9); ids(output, loading); FrontierWorldPayloadCodecs.writeSubject(output, loading.contractId());
            FrontierWorldPayloadCodecs.writeSubject(output, loading.cargoId()); FrontierWorldPayloadCodecs.writeSubject(output, loading.itemId()); output.writeByte(loading.itemCount());
        }
        else if (observation instanceof ResourceSiteHarvestObservation harvest) {
            output.writeByte(10); ids(output, harvest); FrontierWorldPayloadCodecs.writeSubject(output, harvest.siteId());
            FrontierWorldPayloadCodecs.writeSubject(output, harvest.workerId()); FrontierWorldPayloadCodecs.writeSubject(output, harvest.output().id());
            FrontierWorldPayloadCodecs.writeSubject(output, harvest.output().economicOwnerId()); FrontierWorldPayloadCodecs.writeString(output, harvest.output().itemKind());
            output.writeByte(harvest.output().count()); FrontierWorldStateCodec.writeCustody(output, harvest.output().custody()); output.writeByte(harvest.harvestedCropSlots());
        }
        else if (observation instanceof RouteConstructionMaterialLoadObservation loading) {
            output.writeByte(12); ids(output, loading); FrontierWorldPayloadCodecs.writeSubject(output, loading.projectId());
            FrontierWorldPayloadCodecs.writeSubject(output, loading.cargoId()); FrontierWorldPayloadCodecs.writeSubject(output, loading.sourceItemId());
            FrontierWorldPayloadCodecs.writeSubject(output, loading.cargoItemId()); output.writeByte(loading.sourceRemainingCount());
        }
        else if (observation instanceof HiveNutrientDepartureObservation departure) {
            output.writeByte(13); ids(output, departure); FrontierWorldPayloadCodecs.writeSubject(output, departure.transferId());
            FrontierWorldPayloadCodecs.writeSubject(output, departure.cargoId()); FrontierWorldPayloadCodecs.writeSubject(output, departure.itemId()); output.writeByte(departure.itemCount());
        }
        else if (observation instanceof HiveNutrientArrivalObservation arrival) {
            output.writeByte(14); ids(output, arrival); FrontierWorldPayloadCodecs.writeSubject(output, arrival.transferId());
            FrontierWorldPayloadCodecs.writeSubject(output, arrival.cargoId()); FrontierWorldPayloadCodecs.writeSubject(output, arrival.itemId()); output.writeByte(arrival.itemCount());
        }
        else if (observation instanceof EquipmentIssueObservation issue) {
            output.writeByte(15); ids(output, issue); FrontierWorldPayloadCodecs.writeSubject(output, issue.assaultId());
            FrontierWorldPayloadCodecs.writeSubject(output, issue.residentId()); FrontierWorldPayloadCodecs.writeSubject(output, issue.itemId());
            FrontierWorldPayloadCodecs.writeSubject(output, issue.sourceSlot().containerId()); output.writeByte(issue.sourceSlot().slot());
        }
        else if (observation instanceof EquipmentReturnObservation returned) {
            output.writeByte(16); ids(output, returned); FrontierWorldPayloadCodecs.writeSubject(output, returned.assaultId());
            FrontierWorldPayloadCodecs.writeSubject(output, returned.residentId()); FrontierWorldPayloadCodecs.writeSubject(output, returned.itemId());
            FrontierWorldPayloadCodecs.writeSubject(output, returned.targetSlot().containerId()); output.writeByte(returned.targetSlot().slot());
        }
        else if (observation instanceof RouteMaintenanceObservation repair) {
            output.writeByte(17); ids(output, repair); FrontierWorldPayloadCodecs.writeSubject(output, repair.maintenanceId());
            FrontierWorldPayloadCodecs.writeSubject(output, repair.itemId()); FrontierWorldPayloadCodecs.writePosition(output, repair.position());
        }
        else if (observation instanceof RouteMaintenanceMaterialLoadObservation loading) {
            output.writeByte(18); ids(output, loading); FrontierWorldPayloadCodecs.writeSubject(output, loading.maintenanceId());
            FrontierWorldPayloadCodecs.writeSubject(output, loading.cargoId()); FrontierWorldPayloadCodecs.writeSubject(output, loading.sourceItemId());
            FrontierWorldPayloadCodecs.writeSubject(output, loading.cargoItemId()); output.writeByte(loading.sourceRemainingCount());
        }
        else if (observation instanceof SettlementServiceInputIssueObservation issue) {
            output.writeByte(19); ids(output, issue); FrontierWorldPayloadCodecs.writeSubject(output, issue.workId());
            FrontierWorldPayloadCodecs.writeSubject(output, issue.workerId()); FrontierWorldPayloadCodecs.writeSubject(output, issue.itemId());
            FrontierWorldPayloadCodecs.writeSubject(output, issue.sourceSlot().containerId()); output.writeByte(issue.sourceSlot().slot());
        }
        else if (observation instanceof ProvisionSourceIssueObservation issue) {
            output.writeByte(23); ids(output, issue); FrontierWorldPayloadCodecs.writeSubject(output, issue.settlementId());
            FrontierWorldPayloadCodecs.writeSubject(output, issue.allocationId()); FrontierWorldPayloadCodecs.writeSubject(output, issue.sourceItemId());
            FrontierWorldPayloadCodecs.writeSubject(output, issue.issuedItemId()); FrontierWorldPayloadCodecs.writeSubject(output, issue.bearerId());
            FrontierWorldPayloadCodecs.writeSubject(output, issue.sourceSlot().containerId()); output.writeByte(issue.sourceSlot().slot());
            output.writeByte(issue.sourceCountBefore()); output.writeByte(issue.sourceCountAfter());
        }
        else if (observation instanceof FungibleCargoHandoffObservation cargo) writeFungibleCargo(output, cargo);
        else if (observation instanceof FungibleResourceConsumedObservation consumed) {
            output.writeByte(21); ids(output, consumed); FrontierWorldPayloadCodecs.writeSubject(output, consumed.accountId());
            FrontierWorldPayloadCodecs.writeSubject(output, consumed.lotId()); FrontierWorldPayloadCodecs.writeSubject(output, consumed.claimId());
            output.writeShort(consumed.consumedCount()); output.writeLong(consumed.authorityEpoch()); output.writeByte(consumed.remainingStacks().size());
            for (FungiblePhysicalObservation.Stack stack : consumed.remainingStacks()) writeConsumedStack(output, stack);
        }
        else if (observation instanceof FungibleNutrientDepartureObservation departure) {
            output.writeByte(22); ids(output, departure); FrontierWorldPayloadCodecs.writeSubject(output, departure.transferId());
            FrontierWorldPayloadCodecs.writeSubject(output, departure.cargoId()); FrontierWorldPayloadCodecs.writeSubject(output, departure.sourceAccountId());
            FrontierWorldPayloadCodecs.writeSubject(output, departure.lotId()); output.writeShort(departure.quantity()); output.writeLong(departure.authorityEpoch());
            output.writeByte(departure.remainingStacks().size());
            for (FungiblePhysicalObservation.Stack stack : departure.remainingStacks()) writeConsumedStack(output, stack);
        }
        else throw new IllegalArgumentException("unknown physical effect observation");
    }

    static PhysicalEffectObservation read(DataInputStream input) throws IOException {
        return switch (input.readUnsignedByte()) {
            case 0 -> cargo(input);
            case 1 -> new StructuralRepairObservation(id(input), intent(input), FrontierWorldPayloadCodecs.readSubject(input).value(), FrontierWorldPayloadCodecs.readPosition(input));
            case 2 -> new RouteConstructionObservation(id(input), intent(input), FrontierWorldPayloadCodecs.readSubject(input).value(), FrontierWorldPayloadCodecs.readSubject(input).value(), FrontierWorldPayloadCodecs.readPosition(input));
            case 3 -> new DecontaminationObservation(id(input), intent(input), FrontierWorldPayloadCodecs.readSubject(input).value(), new InfectionCell(input.readInt(), input.readInt()), input.readLong(), input.readLong());
            case 4 -> strike(input);
            case 5 -> explosion(input);
            case 6 -> new ExactItemConsumedObservation(id(input), intent(input), FrontierWorldPayloadCodecs.readSubject(input).value(), input.readUnsignedByte(), input.readUnsignedByte());
            case 7 -> new ResourceSitePreparationObservation(id(input), intent(input), FrontierWorldPayloadCodecs.readSubject(input).value(), input.readUnsignedByte(), input.readUnsignedByte());
            case 8 -> new ProductionTransformationObservation(id(input), intent(input), FrontierWorldPayloadCodecs.readSubject(input).value(),
                    FrontierWorldPayloadCodecs.readSubject(input).value(), input.readUnsignedByte(), input.readUnsignedByte());
            case 9 -> new CargoLoadObservation(id(input), intent(input), FrontierWorldPayloadCodecs.readSubject(input).value(),
                    FrontierWorldPayloadCodecs.readSubject(input).value(), FrontierWorldPayloadCodecs.readSubject(input).value(), input.readUnsignedByte());
            case 10 -> harvest(input);
            case 11 -> throw new IllegalArgumentException("legacy unsplit route-material receipt is not recoverable");
            case 12 -> new RouteConstructionMaterialLoadObservation(id(input), intent(input), FrontierWorldPayloadCodecs.readSubject(input).value(),
                    FrontierWorldPayloadCodecs.readSubject(input).value(), FrontierWorldPayloadCodecs.readSubject(input).value(),
                    FrontierWorldPayloadCodecs.readSubject(input).value(), input.readUnsignedByte());
            case 13 -> new HiveNutrientDepartureObservation(id(input), intent(input), FrontierWorldPayloadCodecs.readSubject(input).value(),
                    FrontierWorldPayloadCodecs.readSubject(input).value(), FrontierWorldPayloadCodecs.readSubject(input).value(), input.readUnsignedByte());
            case 14 -> new HiveNutrientArrivalObservation(id(input), intent(input), FrontierWorldPayloadCodecs.readSubject(input).value(),
                    FrontierWorldPayloadCodecs.readSubject(input).value(), FrontierWorldPayloadCodecs.readSubject(input).value(), input.readUnsignedByte());
            case 15 -> new EquipmentIssueObservation(id(input), intent(input), FrontierWorldPayloadCodecs.readSubject(input).value(),
                    FrontierWorldPayloadCodecs.readSubject(input).value(), FrontierWorldPayloadCodecs.readSubject(input).value(),
                    new InventoryCustody.ContainerSlot(FrontierWorldPayloadCodecs.readSubject(input).value(), input.readUnsignedByte()));
            case 16 -> new EquipmentReturnObservation(id(input), intent(input), FrontierWorldPayloadCodecs.readSubject(input).value(),
                    FrontierWorldPayloadCodecs.readSubject(input).value(), FrontierWorldPayloadCodecs.readSubject(input).value(),
                    new InventoryCustody.ContainerSlot(FrontierWorldPayloadCodecs.readSubject(input).value(), input.readUnsignedByte()));
            case 17 -> new RouteMaintenanceObservation(id(input), intent(input), FrontierWorldPayloadCodecs.readSubject(input).value(),
                    FrontierWorldPayloadCodecs.readSubject(input).value(), FrontierWorldPayloadCodecs.readPosition(input));
            case 18 -> new RouteMaintenanceMaterialLoadObservation(id(input), intent(input), FrontierWorldPayloadCodecs.readSubject(input).value(),
                    FrontierWorldPayloadCodecs.readSubject(input).value(), FrontierWorldPayloadCodecs.readSubject(input).value(),
                    FrontierWorldPayloadCodecs.readSubject(input).value(), input.readUnsignedByte());
            case 19 -> new SettlementServiceInputIssueObservation(id(input), intent(input), FrontierWorldPayloadCodecs.readSubject(input).value(),
                    FrontierWorldPayloadCodecs.readSubject(input).value(), FrontierWorldPayloadCodecs.readSubject(input).value(),
                    new InventoryCustody.ContainerSlot(FrontierWorldPayloadCodecs.readSubject(input).value(), input.readUnsignedByte()));
            case 20 -> fungibleCargo(input);
            case 21 -> fungibleConsumed(input);
            case 22 -> fungibleNutrientDeparture(input);
            case 23 -> new ProvisionSourceIssueObservation(id(input), intent(input), FrontierWorldPayloadCodecs.readSubject(input).value(),
                    FrontierWorldPayloadCodecs.readSubject(input).value(), FrontierWorldPayloadCodecs.readSubject(input).value(),
                    FrontierWorldPayloadCodecs.readSubject(input).value(), FrontierWorldPayloadCodecs.readSubject(input).value(),
                    new InventoryCustody.ContainerSlot(FrontierWorldPayloadCodecs.readSubject(input).value(), input.readUnsignedByte()),
                    input.readUnsignedByte(), input.readUnsignedByte());
            default -> throw new IllegalArgumentException("unknown physical effect observation kind");
        };
    }

    private static void cargo(DataOutputStream output, CargoHandoffObservation cargo) throws IOException {
        ids(output, cargo); FrontierWorldPayloadCodecs.writeSubject(output, cargo.cargoId()); output.writeByte(cargo.placements().size());
        for (CargoHandoffPlacement placement : cargo.placements()) {
            FrontierWorldPayloadCodecs.writeSubject(output, placement.itemId());
            FrontierWorldPayloadCodecs.writeSubject(output, placement.receiverSlot().containerId()); output.writeByte(placement.receiverSlot().slot());
        }
    }
    private static CargoHandoffObservation cargo(DataInputStream input) throws IOException {
        PhysicalObservationId id = id(input); PhysicalIntentId intent = intent(input); var cargo = FrontierWorldPayloadCodecs.readSubject(input).value();
        java.util.ArrayList<CargoHandoffPlacement> placements = new java.util.ArrayList<>();
        for (int index = 0, count = input.readUnsignedByte(); index < count; index++) placements.add(new CargoHandoffPlacement(
                FrontierWorldPayloadCodecs.readSubject(input).value(), new InventoryCustody.ContainerSlot(FrontierWorldPayloadCodecs.readSubject(input).value(), input.readUnsignedByte())));
        return new CargoHandoffObservation(id, intent, cargo, placements);
    }
    private static void writeFungibleCargo(DataOutputStream output, FungibleCargoHandoffObservation cargo) throws IOException {
        output.writeByte(20); ids(output, cargo); FrontierWorldPayloadCodecs.writeSubject(output, cargo.cargoId()); output.writeLong(cargo.authorityEpoch());
        output.writeByte(cargo.stacks().size());
        for (FungiblePhysicalObservation.Stack stack : cargo.stacks()) {
            if (!(stack.address() instanceof PhysicalStackAddress.ContainerSlot slot)) throw new IllegalArgumentException("fungible cargo receipt has no container slot");
            FrontierWorldPayloadCodecs.writeSubject(output, slot.slot().containerId()); output.writeByte(slot.slot().slot());
            FrontierWorldPayloadCodecs.writeString(output, stack.itemKind()); output.writeByte(stack.quantity());
        }
    }
    private static FungibleCargoHandoffObservation fungibleCargo(DataInputStream input) throws IOException {
        PhysicalObservationId id = id(input); PhysicalIntentId intent = intent(input); var cargo = FrontierWorldPayloadCodecs.readSubject(input).value(); long epoch = input.readLong();
        java.util.ArrayList<FungiblePhysicalObservation.Stack> stacks = new java.util.ArrayList<>();
        for (int index = 0, count = input.readUnsignedByte(); index < count; index++) {
            InventoryCustody.ContainerSlot slot = new InventoryCustody.ContainerSlot(FrontierWorldPayloadCodecs.readSubject(input).value(), input.readUnsignedByte());
            stacks.add(new FungiblePhysicalObservation.Stack(new PhysicalStackAddress.ContainerSlot(slot), FrontierWorldPayloadCodecs.readString(input), input.readUnsignedByte()));
        }
        return new FungibleCargoHandoffObservation(id, intent, cargo, epoch, stacks);
    }
    private static void writeConsumedStack(DataOutputStream output, FungiblePhysicalObservation.Stack stack) throws IOException {
        if (!(stack.address() instanceof PhysicalStackAddress.ContainerSlot slot)) throw new IllegalArgumentException("fungible consumption receipt has no container slot");
        FrontierWorldPayloadCodecs.writeSubject(output, slot.slot().containerId()); output.writeByte(slot.slot().slot());
        FrontierWorldPayloadCodecs.writeString(output, stack.itemKind()); output.writeByte(stack.quantity());
    }
    private static FungibleResourceConsumedObservation fungibleConsumed(DataInputStream input) throws IOException {
        PhysicalObservationId id = id(input); PhysicalIntentId intent = intent(input); var account = FrontierWorldPayloadCodecs.readSubject(input).value();
        var lot = FrontierWorldPayloadCodecs.readSubject(input).value(); var claim = FrontierWorldPayloadCodecs.readSubject(input).value(); int count = input.readUnsignedShort(); long epoch = input.readLong();
        java.util.ArrayList<FungiblePhysicalObservation.Stack> remaining = new java.util.ArrayList<>();
        for (int index = 0, size = input.readUnsignedByte(); index < size; index++) {
            InventoryCustody.ContainerSlot slot = new InventoryCustody.ContainerSlot(FrontierWorldPayloadCodecs.readSubject(input).value(), input.readUnsignedByte());
            remaining.add(new FungiblePhysicalObservation.Stack(new PhysicalStackAddress.ContainerSlot(slot), FrontierWorldPayloadCodecs.readString(input), input.readUnsignedByte()));
        }
        return new FungibleResourceConsumedObservation(id, intent, account, lot, claim, count, epoch, remaining);
    }
    private static FungibleNutrientDepartureObservation fungibleNutrientDeparture(DataInputStream input) throws IOException {
        PhysicalObservationId id = id(input); PhysicalIntentId intent = intent(input);
        SubjectId transfer = FrontierWorldPayloadCodecs.readSubject(input).value(); SubjectId cargo = FrontierWorldPayloadCodecs.readSubject(input).value();
        SubjectId source = FrontierWorldPayloadCodecs.readSubject(input).value(); SubjectId lot = FrontierWorldPayloadCodecs.readSubject(input).value();
        int quantity = input.readUnsignedShort(); long epoch = input.readLong(); java.util.ArrayList<FungiblePhysicalObservation.Stack> remaining = new java.util.ArrayList<>();
        for (int index = 0, size = input.readUnsignedByte(); index < size; index++) {
            InventoryCustody.ContainerSlot slot = new InventoryCustody.ContainerSlot(FrontierWorldPayloadCodecs.readSubject(input).value(), input.readUnsignedByte());
            remaining.add(new FungiblePhysicalObservation.Stack(new PhysicalStackAddress.ContainerSlot(slot), FrontierWorldPayloadCodecs.readString(input), input.readUnsignedByte()));
        }
        return new FungibleNutrientDepartureObservation(id, intent, transfer, cargo, source, lot, quantity, epoch, remaining);
    }
    private static void writeRepair(DataOutputStream output, StructuralRepairObservation value) throws IOException {
        output.writeByte(1); ids(output, value); FrontierWorldPayloadCodecs.writeSubject(output, value.itemId()); FrontierWorldPayloadCodecs.writePosition(output, value.position());
    }
    private static void writeConstruction(DataOutputStream output, RouteConstructionObservation value) throws IOException {
        output.writeByte(2); ids(output, value); FrontierWorldPayloadCodecs.writeSubject(output, value.projectId());
        FrontierWorldPayloadCodecs.writeSubject(output, value.itemId()); FrontierWorldPayloadCodecs.writePosition(output, value.position());
    }
    private static void writeDecontamination(DataOutputStream output, DecontaminationObservation value) throws IOException {
        output.writeByte(3); ids(output, value); FrontierWorldPayloadCodecs.writeSubject(output, value.itemId()); output.writeInt(value.cell().x());
        output.writeInt(value.cell().z()); output.writeLong(value.priorRaw()); output.writeLong(value.remainingRaw());
    }
    private static void writeStrike(DataOutputStream output, SceneStrikeObservation value) throws IOException {
        output.writeByte(4); ids(output, value); FrontierWorldPayloadCodecs.writeSubject(output, value.attackerId());
        FrontierWorldPayloadCodecs.writeSubject(output, value.targetId()); output.writeLong(value.targetHealthBefore().raw()); output.writeLong(value.targetHealthAfter().raw());
    }
    private static void writeExplosion(DataOutputStream output, ExplosionObservation value) throws IOException {
        output.writeByte(5); ids(output, value); output.writeLong(value.origin().x().raw()); output.writeLong(value.origin().y().raw());
        output.writeLong(value.origin().z().raw()); output.writeByte(value.radiusBlocks()); output.writeInt(value.affectedBlockCount()); output.writeInt(value.changedBlockCount());
        output.writeByte(1); output.writeByte(value.entityImpacts().size());
        for (ExplosionEntityImpact impact : value.entityImpacts()) {
            output.writeLong(impact.entityId().getMostSignificantBits()); output.writeLong(impact.entityId().getLeastSignificantBits());
            FrontierWorldPayloadCodecs.writeString(output, impact.entityType()); output.writeBoolean(impact.frontierActorId().isPresent());
            if (impact.frontierActorId().isPresent()) FrontierWorldPayloadCodecs.writeSubject(output, impact.frontierActorId().orElseThrow());
            output.writeBoolean(impact.removed());
        }
        output.writeByte(value.itemImpacts().size());
        for (ExplosionItemImpact impact : value.itemImpacts()) {
            FrontierWorldPayloadCodecs.writeSubject(output, impact.itemId()); output.writeByte(impact.outcome().wireTag());
        }
        output.writeInt(value.affectedInfectionOverlayCount()); output.writeInt(value.changedInfectionOverlayCount());
    }
    private static SceneStrikeObservation strike(DataInputStream input) throws IOException {
        return new SceneStrikeObservation(id(input), intent(input), FrontierWorldPayloadCodecs.readSubject(input).value(),
                FrontierWorldPayloadCodecs.readSubject(input).value(), new FixedScalar(input.readLong()), new FixedScalar(input.readLong()));
    }
    private static ResourceSiteHarvestObservation harvest(DataInputStream input) throws IOException {
        PhysicalObservationId id = id(input); PhysicalIntentId intent = intent(input); var site = FrontierWorldPayloadCodecs.readSubject(input).value();
        var worker = FrontierWorldPayloadCodecs.readSubject(input).value(); var item = FrontierWorldPayloadCodecs.readSubject(input).value();
        var owner = FrontierWorldPayloadCodecs.readSubject(input).value(); String kind = FrontierWorldPayloadCodecs.readString(input);
        int count = input.readUnsignedByte(); InventoryCustody custody = FrontierWorldStateCodec.readCustody(input);
        return new ResourceSiteHarvestObservation(id, intent, site, worker, new ExactItemStack(item, owner, kind, count, custody), input.readUnsignedByte());
    }
    private static ExplosionObservation explosion(DataInputStream input) throws IOException {
        PhysicalObservationId id = id(input); PhysicalIntentId intent = intent(input);
        FixedPosition origin = new FixedPosition(new FixedScalar(input.readLong()), new FixedScalar(input.readLong()), new FixedScalar(input.readLong()));
        int radius = input.readUnsignedByte(), affected = input.readInt(), changed = input.readInt();
        if (input.available() == 0) return new ExplosionObservation(id, intent, origin, radius, affected, changed, java.util.List.of(), java.util.List.of(), 0, 0);
        if (input.readUnsignedByte() != 1) throw new IllegalArgumentException("unknown explosion receipt schema");
        int entities = input.readUnsignedByte(); java.util.ArrayList<ExplosionEntityImpact> entityImpacts = new java.util.ArrayList<>();
        for (int index = 0; index < entities; index++) {
            java.util.UUID entity = new java.util.UUID(input.readLong(), input.readLong()); String type = FrontierWorldPayloadCodecs.readString(input);
            java.util.Optional<io.farfrontier.palemirror.frontier.v3.api.SubjectId> actor = input.readBoolean()
                    ? java.util.Optional.of(FrontierWorldPayloadCodecs.readSubject(input).value()) : java.util.Optional.empty();
            entityImpacts.add(new ExplosionEntityImpact(entity, type, actor, input.readBoolean()));
        }
        int items = input.readUnsignedByte(); java.util.ArrayList<ExplosionItemImpact> itemImpacts = new java.util.ArrayList<>();
        for (int index = 0; index < items; index++) {
            io.farfrontier.palemirror.frontier.v3.api.SubjectId item = FrontierWorldPayloadCodecs.readSubject(input).value(); int outcome = input.readUnsignedByte();
            if (outcome >= ExplosionItemImpact.Outcome.values().length) throw new IllegalArgumentException("unknown explosion item outcome");
            itemImpacts.add(new ExplosionItemImpact(item, FrontierWireTags.require(ExplosionItemImpact.Outcome.class, outcome)));
        }
        return new ExplosionObservation(id, intent, origin, radius, affected, changed, entityImpacts, itemImpacts, input.readInt(), input.readInt());
    }
    private static void ids(DataOutputStream output, PhysicalEffectObservation observation) throws IOException {
        FrontierWorldPayloadCodecs.writeString(output, observation.id().value()); FrontierWorldPayloadCodecs.writeString(output, observation.intentId().value());
    }
    private static PhysicalObservationId id(DataInputStream input) throws IOException { return new PhysicalObservationId(FrontierWorldPayloadCodecs.readString(input)); }
    private static PhysicalIntentId intent(DataInputStream input) throws IOException { return new PhysicalIntentId(FrontierWorldPayloadCodecs.readString(input)); }
}
