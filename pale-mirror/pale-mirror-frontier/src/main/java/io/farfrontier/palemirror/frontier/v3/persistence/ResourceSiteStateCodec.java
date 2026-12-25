package io.farfrontier.palemirror.frontier.v3.persistence;

import io.farfrontier.palemirror.frontier.v3.model.*;

import io.farfrontier.palemirror.frontier.v3.api.PhysicalIntentId;
import io.farfrontier.palemirror.frontier.v3.api.SubjectId;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

/** Fail-closed snapshot fragment for bounded resource-site lifecycle and active physical work. */
final class ResourceSiteStateCodec {
    private static final int MAX_SITES = ResourceSiteState.MAX_SITES;
    private ResourceSiteStateCodec() { }

    static void write(DataOutputStream output, ResourceSiteState state) throws IOException {
        if (state.sites().size() > MAX_SITES) throw new IllegalArgumentException("resource-site retention limit exceeded");
        output.writeInt(state.sites().size());
        for (ResourceSiteLifecycle lifecycle : state.sites().values().stream().sorted(Comparator.comparing(ResourceSiteLifecycle::siteId)).toList()) {
            var declaration = state.declarations().get(lifecycle.siteId());
            FrontierValueCodec.writeString(output, declaration.settlementId().value());
            FrontierValueCodec.writeString(output, declaration.facilityId().value());
            output.writeByte(declaration.kind().wireTag());
            output.writeByte(declaration.land().kind().wireTag()); output.writeInt(declaration.land().ground().size());
            for (var entry : declaration.land().ground().entrySet().stream().sorted(Comparator.comparingLong(e -> e.getKey().value())).toList()) {
                output.writeLong(entry.getKey().value()); output.writeByte(ResourceFieldCycleStateCodec.soilTag(entry.getValue()));
            }
            FrontierValueCodec.writeString(output, lifecycle.siteId().value()); output.writeByte(lifecycle.phase().wireTag());
            output.writeLong(lifecycle.growthEpoch()); output.writeByte(lifecycle.growthStage());
            output.writeBoolean(lifecycle.preparationWork().isPresent());
            if (lifecycle.preparationWork().isPresent()) writeWork(output, lifecycle.preparationWork().orElseThrow());
            output.writeLong(lifecycle.harvestSequence());
            output.writeByte(lifecycle.harvestJobs().size());
            for (var job : lifecycle.harvestJobs().values().stream()
                    .sorted(Comparator.comparing(ResourceSiteHarvestJob::id)).toList()) writeWork(output, job);
            output.writeBoolean(lifecycle.conflictDisposition().isPresent());
            if (lifecycle.conflictDisposition().isPresent()) {
                ResourceSiteConflictDisposition disposition = lifecycle.conflictDisposition().orElseThrow();
                output.writeInt(disposition.position().x()); output.writeInt(disposition.position().y()); output.writeInt(disposition.position().z());
                output.writeByte(disposition.reason().wireTag()); output.writeByte(disposition.policy().wireTag());
                writeIncident(output, disposition.incident());
            }
            output.writeByte(lifecycle.harvestLineages().size());
            for (var lineage : lifecycle.harvestLineages().values().stream()
                    .sorted(Comparator.comparing(ResourceSiteHarvestLineage::predecessorIntentId)).toList())
                writeHarvestLineage(output, lineage);
            ResourceFieldCycleStateCodec.write(output, state.cycle(lifecycle.siteId()));
            var worldHolds = state.pendingWorldChanges().entrySet().stream()
                    .filter(entry -> entry.getKey().owner().equals(lifecycle.siteId())).sorted(Map.Entry.comparingByKey()).toList();
            output.writeInt(worldHolds.size());
            for (var entry : worldHolds) {
                output.writeByte(entry.getKey().family().wireTag());
                byte[] encoded = ResourceSitePayloadCodecs.cellObserved().encode(entry.getValue());
                output.writeInt(encoded.length); output.write(encoded);
            }
            var foreignHolds = state.pendingForeignChanges().entrySet().stream()
                    .filter(entry -> entry.getKey().owner().equals(lifecycle.siteId())).sorted(Map.Entry.comparingByKey()).toList();
            output.writeInt(foreignHolds.size());
            for (var entry : foreignHolds) {
                output.writeByte(entry.getKey().family().wireTag());
                byte[] encoded = ResourceSitePayloadCodecs.foreignChangeHeld().encode(entry.getValue());
                output.writeInt(encoded.length); output.write(encoded);
            }
        }
        output.writeInt(state.cultivation().size());
        for (var entry : state.cultivation().entrySet().stream().sorted(Map.Entry.comparingByKey()).toList()) {
            FrontierValueCodec.writeString(output, entry.getKey().value());
            CultivationReviewStateCodec.write(output, entry.getValue());
        }
    }

    static ResourceSiteState read(DataInputStream input) throws IOException {
        int count = input.readInt(); if (count < 0 || count > MAX_SITES) throw new IllegalArgumentException("resource-site retention limit exceeded");
        Map<SubjectId, ResourceSiteLifecycle> sites = new LinkedHashMap<>();
        Map<SubjectId, ResourceSiteDeclaration> declarations = new LinkedHashMap<>();
        Map<SubjectId, ResourceFieldCycle> cycles = new LinkedHashMap<>();
        Map<CellMutationKey, ResourceFieldCellObserved> heldWorldChanges = new LinkedHashMap<>();
        Map<CellMutationKey, ResourceFieldForeignChangeHeld> heldForeignChanges = new LinkedHashMap<>();
        for (int index = 0; index < count; index++) {
            var settlement = new SubjectId(FrontierValueCodec.readString(input));
            var facility = new SubjectId(FrontierValueCodec.readString(input));
            var kind = ResourceSiteKind.fromWireTag(input.readUnsignedByte());
            var origin = FieldLandOrigin.Kind.decode(input.readUnsignedByte());
            int groundCount = input.readInt();
            if (groundCount < 0 || groundCount > ResourceFieldLayout.MAX_CELLS) throw new IllegalArgumentException("unbounded initial land");
            var ground = new LinkedHashMap<ResourceFieldLayout.CellId, ResourceFieldCycle.Soil>();
            for (int cell = 0; cell < groundCount; cell++)
                if (ground.put(new ResourceFieldLayout.CellId(input.readLong()), ResourceFieldCycleStateCodec.soil(input.readUnsignedByte())) != null)
                    throw new IllegalArgumentException("duplicate initial land cell");
            SubjectId siteId = new SubjectId(FrontierValueCodec.readString(input)); int phase = input.readUnsignedByte();
            declarations.put(siteId, new ResourceSiteDeclaration(siteId, settlement, facility, kind, new FieldLandOrigin(origin, ground)));
            long epoch = input.readLong(); int stage = input.readUnsignedByte(); boolean hasWork = input.readBoolean();
            if (phase >= ResourceSitePhase.values().length) throw new IllegalArgumentException("unknown resource-site phase");
            Optional<ResourceSitePreparationJob> work = Optional.empty();
            if (hasWork) {
                ResourceSiteWork decoded = readWork(input);
                if (!(decoded instanceof ResourceSitePreparationJob preparation))
                    throw new IllegalArgumentException("preparation slot contains a foreign work type");
                work = Optional.of(preparation);
            }
            long sequence = input.readLong();
            int jobCount = input.readUnsignedByte();
            if (jobCount > ResourceSiteLifecycle.MAX_HARVEST_WORKERS)
                throw new IllegalArgumentException("field execution retention limit exceeded");
            Map<SubjectId, ResourceSiteHarvestJob> jobs = new LinkedHashMap<>();
            for (int worker = 0; worker < jobCount; worker++) {
                ResourceSiteWork decoded = readWork(input);
                if (!(decoded instanceof ResourceSiteHarvestJob job) || jobs.put(job.id(), job) != null)
                    throw new IllegalArgumentException("field execution has a foreign type or duplicate identity");
            }
            Optional<ResourceSiteConflictDisposition> disposition = Optional.empty();
            if (input.readBoolean()) {
                BlockPosition position = new BlockPosition(input.readInt(), input.readInt(), input.readInt());
                ResourceSiteConflictReason reason = FrontierWireTags.require(ResourceSiteConflictReason.class, input.readUnsignedByte());
                ResourceSiteConflictPolicy policy = FrontierWireTags.require(ResourceSiteConflictPolicy.class, input.readUnsignedByte());
                disposition = Optional.of(new ResourceSiteConflictDisposition(position, reason, policy, readIncident(input)));
            }
            int historyCount = input.readUnsignedByte();
            if (historyCount > ResourceSiteLifecycle.MAX_HARVEST_WORKERS * 2)
                throw new IllegalArgumentException("field history retention limit exceeded");
            Map<PhysicalIntentId, ResourceSiteHarvestLineage> histories = new LinkedHashMap<>();
            for (int history = 0; history < historyCount; history++) {
                var lineage = readHarvestLineage(input);
                if (histories.put(lineage.predecessorIntentId(), lineage) != null)
                    throw new IllegalArgumentException("duplicate field history intent");
            }
            ResourceSiteLifecycle lifecycle = new ResourceSiteLifecycle(siteId, FrontierWireTags.require(ResourceSitePhase.class, phase),
                    epoch, stage, work, disposition, jobs, histories, sequence);
            if (sites.put(siteId, lifecycle) != null) throw new IllegalArgumentException("duplicate resource-site lifecycle");
            cycles.put(siteId, ResourceFieldCycleStateCodec.read(input));
            int worldCount = input.readInt();
            if (worldCount < 0 || worldCount > cycles.get(siteId).layout().cells().size())
                throw new IllegalArgumentException("invalid cell mutation count");
            for (int mutation = 0; mutation < worldCount; mutation++) {
                var family = CellMutationKey.OwnerFamily.decode(input.readUnsignedByte());
                int length = input.readInt();
                if (length < 1 || length > 600) throw new IllegalArgumentException("invalid held world field change length");
                var held = (ResourceFieldCellObserved) ResourceSitePayloadCodecs.cellObserved().decode(input.readNBytes(length));
                var key = new CellMutationKey(family, held.siteId(), held.cellId().value());
                if (held.source() != ResourceFieldCellObserved.Source.WORLD || !siteId.equals(held.siteId())
                        || !key.equals(ResourceSiteState.mutationKey(held.siteId(), held.cellId()))
                        || heldWorldChanges.put(key, held) != null)
                    throw new IllegalArgumentException("held world cell has a foreign declaration or duplicate address");
            }
            int foreignCount = input.readInt();
            if (foreignCount < 0 || foreignCount > cycles.get(siteId).layout().cells().size())
                throw new IllegalArgumentException("invalid foreign cell mutation count");
            for (int mutation = 0; mutation < foreignCount; mutation++) {
                var family = CellMutationKey.OwnerFamily.decode(input.readUnsignedByte());
                int length = input.readInt();
                if (length < 1 || length > 600) throw new IllegalArgumentException("invalid held foreign field change length");
                var held = (ResourceFieldForeignChangeHeld) ResourceSitePayloadCodecs.foreignChangeHeld().decode(input.readNBytes(length));
                var key = new CellMutationKey(family, held.siteId(), held.cellId().value());
                if (!siteId.equals(held.siteId()) || !key.equals(ResourceSiteState.mutationKey(held.siteId(), held.cellId()))
                        || heldForeignChanges.put(key, held) != null)
                    throw new IllegalArgumentException("held foreign cell has a foreign declaration or duplicate address");
            }
        }
        int reviews = input.readInt();
        if (reviews < 0 || reviews > ResourceSiteState.MAX_SITES) throw new IllegalArgumentException("unbounded cultivation reviews");
        var cultivation = new LinkedHashMap<SubjectId, CultivationReview>();
        for (int i = 0; i < reviews; i++) {
            var home = new SubjectId(FrontierValueCodec.readString(input));
            if (cultivation.put(home, CultivationReviewStateCodec.read(input)) != null) throw new IllegalArgumentException("duplicate cultivation home");
        }
        return new ResourceSiteState(declarations, sites, cycles, heldWorldChanges, heldForeignChanges, cultivation);
    }

    private static void writeHarvestLineage(DataOutputStream output, ResourceSiteHarvestLineage lineage) throws IOException {
        FrontierValueCodec.writeString(output, lineage.predecessorJobId().value());
        FrontierValueCodec.writeString(output, lineage.predecessorTaskId().value());
        FrontierValueCodec.writeString(output, lineage.workerId().value());
        FrontierValueCodec.writeString(output, lineage.actorAccountId().value());
        FrontierValueCodec.writeString(output, lineage.depotAccountId().value());
        FrontierValueCodec.writeString(output, lineage.outputItemId().value());
        output.writeLong(lineage.completedGrowthEpoch());
        output.writeInt(lineage.terminalBody().x()); output.writeInt(lineage.terminalBody().y()); output.writeInt(lineage.terminalBody().z());
        FrontierValueCodec.writeString(output, lineage.predecessorIntentId().value());
        FrontierValueCodec.writeCustody(output, lineage.outputSlot());
        output.writeBoolean(lineage.outputReceiptResolved());
        output.writeBoolean(lineage.successorTaskId().isPresent());
        if (lineage.successorTaskId().isPresent()) {
            FrontierValueCodec.writeString(output, lineage.successorTaskId().orElseThrow().value());
            FrontierValueCodec.writeString(output, lineage.successorJobId().orElseThrow().value());
        }
        ResourceSiteHarvestCausality causality = lineage.causality();
        FrontierValueCodec.writeString(output, causality.coldScheduleId()); output.writeLong(causality.coldDueAt());
        output.writeByte(causality.hotLeaseIds().size());
        for (var lease : causality.hotLeaseIds()) FrontierValueCodec.writeString(output, lease.value());
        FrontierValueCodec.writeString(output, causality.expectedPhysical());
        FrontierValueCodec.writeString(output, causality.observedPhysical());
        FrontierValueCodec.writeString(output, causality.reconciliation());
        RetainedDiagnosticTrace trace = causality.trace();
        FrontierValueCodec.writeString(output, trace.correlation()); FrontierValueCodec.writeString(output, trace.driver());
        FrontierValueCodec.writeString(output, trace.coldCommandId()); FrontierValueCodec.writeString(output, trace.coldEventId());
        output.writeLong(trace.coldRevision()); output.writeLong(trace.coldInstant()); FrontierValueCodec.writeString(output, trace.observationId());
        FrontierValueCodec.writeString(output, trace.observationCommandId()); FrontierValueCodec.writeString(output, trace.observationEventId());
        output.writeLong(trace.observationRevision()); output.writeLong(trace.observationInstant());
    }

    private static ResourceSiteHarvestLineage readHarvestLineage(DataInputStream input) throws IOException {
        SubjectId predecessorJob = new SubjectId(FrontierValueCodec.readString(input));
        SubjectId predecessorTask = new SubjectId(FrontierValueCodec.readString(input));
        SubjectId worker = new SubjectId(FrontierValueCodec.readString(input));
        SubjectId actorAccount = new SubjectId(FrontierValueCodec.readString(input));
        SubjectId depotAccount = new SubjectId(FrontierValueCodec.readString(input));
        SubjectId output = new SubjectId(FrontierValueCodec.readString(input));
        long epoch = input.readLong();
        BodyPosition terminal = new BodyPosition(input.readInt(), input.readInt(), input.readInt());
        PhysicalIntentId intent = new PhysicalIntentId(FrontierValueCodec.readString(input));
        InventoryCustody.ContainerSlot slot = readOutputSlot(input); boolean confirmed = input.readBoolean();
        Optional<SubjectId> successorTask = Optional.empty(); Optional<SubjectId> successorJob = Optional.empty();
        if (input.readBoolean()) {
            successorTask = Optional.of(new SubjectId(FrontierValueCodec.readString(input)));
            successorJob = Optional.of(new SubjectId(FrontierValueCodec.readString(input)));
        }
        String schedule = FrontierValueCodec.readString(input); long due = input.readLong(); int leaseCount = input.readUnsignedByte();
        if (leaseCount > 32) throw new IllegalArgumentException("resource-site harvest HOT lease retention limit exceeded");
        java.util.List<io.farfrontier.palemirror.frontier.v3.api.SceneLeaseId> leases = new java.util.ArrayList<>();
        for (int index = 0; index < leaseCount; index++) leases.add(new io.farfrontier.palemirror.frontier.v3.api.SceneLeaseId(FrontierValueCodec.readString(input)));
        String expected = FrontierValueCodec.readString(input), observed = FrontierValueCodec.readString(input), reconciliation = FrontierValueCodec.readString(input);
        RetainedDiagnosticTrace trace = new RetainedDiagnosticTrace(FrontierValueCodec.readString(input), FrontierValueCodec.readString(input),
                FrontierValueCodec.readString(input), FrontierValueCodec.readString(input), input.readLong(), input.readLong(),
                FrontierValueCodec.readString(input), FrontierValueCodec.readString(input), FrontierValueCodec.readString(input), input.readLong(), input.readLong());
        ResourceSiteHarvestCausality causality = new ResourceSiteHarvestCausality(schedule, due, leases, intent, expected, observed, reconciliation, trace);
        return new ResourceSiteHarvestLineage(predecessorJob, predecessorTask, worker, actorAccount, depotAccount,
                output, epoch, terminal, intent, slot, confirmed,
                successorTask, successorJob, causality);
    }

    private static void writeIncident(DataOutputStream output, ConflictIncident incident) throws IOException {
        FrontierValueCodec.writeString(output, incident.id());
        output.writeShort(incident.diagnostic().reason().wireTag()); output.writeByte(incident.diagnostic().category().wireTag());
        output.writeByte(DiagnosticWireTags.ownerTag(incident.diagnostic().owner().kind())); FrontierValueCodec.writeString(output, incident.ownerId().value());
        output.writeByte(DiagnosticWireTags.subjectTag(incident.diagnostic().subject().kind())); FrontierValueCodec.writeString(output, incident.subjectId().value());
        output.writeByte(incident.diagnostic().disposition().wireTag()); FrontierValueCodec.writeString(output, incident.source());
        FrontierValueCodec.writeString(output, incident.expectedFact()); FrontierValueCodec.writeString(output, incident.observedFact());
        FrontierValueCodec.writeString(output, incident.preCanonicalFact()); FrontierValueCodec.writeString(output, incident.postCanonicalFact());
        FrontierValueCodec.writeString(output, incident.traceCorrelation());
    }

    private static ConflictIncident readIncident(DataInputStream input) throws IOException {
        String id = FrontierValueCodec.readString(input);
        DiagnosticReason reason = DiagnosticWireTags.reason(input.readUnsignedShort());
        DiagnosticCategory category = DiagnosticWireTags.category(input.readUnsignedByte());
        DiagnosticOwner owner = new DiagnosticOwner(DiagnosticWireTags.ownerKind(input.readUnsignedByte()), new SubjectId(FrontierValueCodec.readString(input)));
        DiagnosticSubject subject = new DiagnosticSubject(DiagnosticWireTags.subjectKind(input.readUnsignedByte()), new SubjectId(FrontierValueCodec.readString(input)));
        DiagnosticDisposition disposition = DiagnosticWireTags.disposition(input.readUnsignedByte());
        return new ConflictIncident(id, new DiagnosticTuple(reason, category, owner, subject, disposition), FrontierValueCodec.readString(input),
                FrontierValueCodec.readString(input), FrontierValueCodec.readString(input), FrontierValueCodec.readString(input),
                FrontierValueCodec.readString(input), FrontierValueCodec.readString(input));
    }

    private static void writeWork(DataOutputStream output, ResourceSiteWork work) throws IOException {
        if (work instanceof ResourceSitePreparationJob preparation) {
            output.writeByte(0); writeIdentity(output, preparation); return;
        }
        if (work instanceof ResourceSiteHarvestJob harvest) {
            output.writeByte(1); writeIdentity(output, harvest); FrontierValueCodec.writeString(output, harvest.taskId().value());
            FrontierValueCodec.writeString(output, harvest.workerId().value());
            FrontierValueCodec.writeString(output, harvest.actorAccountId().value());
            FrontierValueCodec.writeString(output, harvest.depotAccountId().value());
            FrontierValueCodec.writeString(output, harvest.outputItemId().value()); FrontierValueCodec.writeCustody(output, harvest.outputSlot());
            output.writeInt(harvest.progress().totalCropSlots()); output.writeInt(harvest.progress().completedCropSlots());
            output.writeInt(harvest.progress().pendingCropSlotIndex());
            output.writeInt(harvest.progress().selectedCropSlotIndex());
            output.writeInt(harvest.progress().lastCompletedCropSlotIndex());
            WorkStateCodec.writeProgress(output, harvest.progress().work());
            ResourceSiteHarvestAcceptanceCodec.writeOptional(output, harvest.progress().acceptance());
            output.writeInt(harvest.deliveredYieldQuantity());
            output.writeInt(harvest.harvestedYieldQuantity());
            output.writeLong(harvest.storageRevision());
            WorkToolAssignmentCodec.write(output, harvest.equipment());
            output.writeLong(harvest.target().layoutRevision());
            output.writeLong(harvest.target().cellId().value());
            output.writeLong(harvest.target().generation());
            output.writeBoolean(harvest.returningForBatch());
            output.writeBoolean(harvest.batchSuccessorSlot().isPresent());
            if (harvest.batchSuccessorSlot().isPresent())
                FrontierValueCodec.writeCustody(output, harvest.batchSuccessorSlot().orElseThrow());
            output.writeBoolean(harvest.lastConfirmedBatch().isPresent());
            if (harvest.lastConfirmedBatch().isPresent()) {
                ResourceSiteHarvestBatchDelivered batch = harvest.lastConfirmedBatch().orElseThrow();
                output.writeInt(batch.deliveredYieldBefore());
                PhysicalEffectObservationPayloadCodec.write(output, batch.receipt());
            }
            output.writeBoolean(harvest.navigationBlock().isPresent());
            if (harvest.navigationBlock().isPresent()) {
                var blocked = harvest.navigationBlock().orElseThrow();
                output.writeInt(blocked.target().x()); output.writeInt(blocked.target().y()); output.writeInt(blocked.target().z());
                output.writeLong(blocked.layoutRevision());
                output.writeByte(blocked.reason().wireTag());
            }
            return;
        }
        throw new IllegalArgumentException("unknown resource-site work type");
    }

    private static ResourceSiteWork readWork(DataInputStream input) throws IOException {
        int kind = input.readUnsignedByte(); SubjectId id = new SubjectId(FrontierValueCodec.readString(input));
        SubjectId site = new SubjectId(FrontierValueCodec.readString(input)); PhysicalIntentId intent = new PhysicalIntentId(FrontierValueCodec.readString(input));
        return switch (kind) {
            case 0 -> new ResourceSitePreparationJob(id, site, intent);
            case 1 -> readHarvestWork(input, id, site, intent);
            default -> throw new IllegalArgumentException("unknown resource-site work type");
        };
    }

    private static ResourceSiteHarvestJob readHarvestWork(DataInputStream input, SubjectId id, SubjectId site,
                                                          PhysicalIntentId intent) throws IOException {
        SubjectId task = new SubjectId(FrontierValueCodec.readString(input));
        SubjectId worker = new SubjectId(FrontierValueCodec.readString(input));
        SubjectId actor = new SubjectId(FrontierValueCodec.readString(input));
        SubjectId depot = new SubjectId(FrontierValueCodec.readString(input));
        SubjectId output = new SubjectId(FrontierValueCodec.readString(input));
        InventoryCustody.ContainerSlot slot = readOutputSlot(input);
        ResourceSiteHarvestProgress progress = new ResourceSiteHarvestProgress(input.readInt(), input.readInt(), input.readInt(),
                input.readInt(), input.readInt(), WorkStateCodec.readProgress(input), ResourceSiteHarvestAcceptanceCodec.readOptional(input));
        int delivered = input.readInt(), harvested = input.readInt();
        long storageRevision = input.readLong();
        var equipment = WorkToolAssignmentCodec.read(input);
        var target = new io.farfrontier.palemirror.frontier.v3.model.ResourceFieldWorkTarget(site,
                input.readLong(), new io.farfrontier.palemirror.frontier.v3.model.ResourceFieldLayout.CellId(input.readLong()), input.readLong());
        boolean returning = input.readBoolean();
        java.util.Optional<InventoryCustody.ContainerSlot> successorSlot = input.readBoolean()
                ? java.util.Optional.of(readOutputSlot(input)) : java.util.Optional.empty();
        java.util.Optional<ResourceSiteHarvestBatchDelivered> lastBatch = java.util.Optional.empty();
        if (input.readBoolean()) {
            int before = input.readInt();
            PhysicalEffectObservation observation = PhysicalEffectObservationPayloadCodec.read(input);
            if (!(observation instanceof ResourceSiteHarvestDeliveryObservation receipt))
                throw new IllegalArgumentException("field snapshot has a foreign batch receipt");
            lastBatch = java.util.Optional.of(new ResourceSiteHarvestBatchDelivered(receipt, before));
        }
        java.util.Optional<ResourceSiteHarvestNavigationBlock> navigationBlock = java.util.Optional.empty();
        if (input.readBoolean()) navigationBlock = java.util.Optional.of(new ResourceSiteHarvestNavigationBlock(
                SurfaceAnchor.at(input.readInt(), input.readInt(), input.readInt()),
                input.readLong(), ResourceSiteHarvestNavigationBlock.Reason.requireWireTag(input.readUnsignedByte())));
        return new ResourceSiteHarvestJob(id, task, site, worker, actor, depot, output, slot, intent,
                progress, delivered, returning,
                successorSlot, lastBatch, navigationBlock, harvested, target, storageRevision, equipment);
    }

    private static InventoryCustody.ContainerSlot readOutputSlot(DataInputStream input) throws IOException {
        InventoryCustody custody = FrontierValueCodec.readCustody(input);
        if (custody instanceof InventoryCustody.ContainerSlot slot) return slot;
        throw new IllegalArgumentException("resource-site harvest output must target a container slot");
    }

    private static void writeIdentity(DataOutputStream output, ResourceSiteWork work) throws IOException {
        FrontierValueCodec.writeString(output, work.id().value()); FrontierValueCodec.writeString(output, work.siteId().value());
        FrontierValueCodec.writeString(output, work.intentId().value());
    }
}
