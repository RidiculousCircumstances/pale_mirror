package io.farfrontier.palemirror.frontier.v3.persistence;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import java.io.*;
import java.util.*;

/** Shared current-format decision/assignment grammar. No inventory is copied. */
final class SettlementProductionPlanCodec {
    private SettlementProductionPlanCodec() { }
    static void plan(DataOutputStream out, SettlementProductionPlan value) throws IOException {
        ResidentAuthorityCodec.owner(out, value.owner()); out.writeLong(value.sequence());
        out.writeInt(value.stores().size()); for (var id : value.stores().stream().sorted().toList()) out.writeUTF(id.value());
        out.writeInt(value.managedItems().size()); for (var kind : new TreeSet<>(value.managedItems())) out.writeUTF(kind);
        out.writeInt(value.steps().size());
        for (var step : value.steps()) {
            out.writeUTF(step.id().value()); ResidentAuthorityCodec.owner(out, step.producer()); out.writeUTF(step.recipe().value()); out.writeUTF(step.phase().name());
            FungibleResourceStateCodec.writeResourceCustody(out, step.input()); out.writeBoolean(step.fuelPort().isPresent());
            if (step.fuelPort().isPresent()) FungibleResourceStateCodec.writeResourceCustody(out, step.fuelPort().orElseThrow());
            out.writeInt(step.materials().size()); for (var entry : new TreeMap<>(step.materials()).entrySet()) { out.writeUTF(entry.getKey()); out.writeInt(entry.getValue()); }
            out.writeBoolean(step.preparation().isPresent()); if (step.preparation().isPresent()) ProductionStationOwnerCodec.supply(out, step.preparation().orElseThrow());
            quantities(out, step.fuels()); out.writeBoolean(step.preferredFuel().isPresent()); if (step.preferredFuel().isPresent()) out.writeUTF(step.preferredFuel().orElseThrow());
            out.writeLong(step.heat()); out.writeLong(step.currentHeat()); quantities(out, step.dependencies());
        }
        out.writeInt(value.consumptions().size());
        for (var consumption : value.consumptions()) consumption(out, consumption);
        out.writeInt(value.minimumUrgent().size());
        for (var floor : value.minimumUrgent()) {
            out.writeUTF(floor.item()); out.writeLong(floor.quantity()); out.writeLong(floor.deadlineTick()); out.writeLong(floor.consumedAtCapture());
        }
        out.writeInt(value.sourceRequests().size());
        for (var request : value.sourceRequests()) SourceProductionRequestCodec.write(out, request);
        ProductionMaterialProgrammeCodec.optional(out, value.materialProgramme());
        SupplyPlanCodec.write(out, value.supply()); quantities(out, value.targets());
        quantities(out, value.shortfalls());
        out.writeInt(value.chain().size());
        for (var process : value.chain()) {
            out.writeUTF(process.process()); out.writeUTF(process.product()); out.writeLong(process.batches()); quantities(out, process.inputs()); quantities(out, process.fuels());
        }
        out.writeInt(value.allocations().size());
        for (var allocation : value.allocations()) {
            out.writeUTF(allocation.step().value()); out.writeBoolean(allocation.required());
            quantities(out, allocation.materials()); quantities(out, allocation.fuel()); out.writeInt(allocation.operationBatches());
            out.writeInt(allocation.operationMaterials().size());
            for (var entry : new TreeMap<>(allocation.operationMaterials()).entrySet()) { out.writeUTF(entry.getKey()); out.writeInt(entry.getValue()); }
        }
    }
    static SettlementProductionPlan plan(DataInputStream in) throws IOException {
        var owner = ResidentAuthorityCodec.owner(in); long sequence = in.readLong();
        var stores = new HashSet<SubjectId>(); for (int i = 0, n = count(in, 4096); i < n; i++) if (!stores.add(new SubjectId(in.readUTF()))) throw new IOException("duplicate allocation store");
        var items = new HashSet<String>(); for (int i = 0, n = count(in, 256); i < n; i++) if (!items.add(in.readUTF())) throw new IOException("duplicate allocated item");
        var steps = new ArrayList<SettlementProductionPlan.Step>();
        for (int i = 0, n = count(in, 4096); i < n; i++) {
            var id = new SubjectId(in.readUTF()); var producer = ResidentAuthorityCodec.owner(in); var recipe = new ProductionRecipe.Id(in.readUTF());
            var phase = SettlementProductionPlan.Phase.valueOf(in.readUTF()); var input = container(in);
            var fuel = in.readBoolean() ? Optional.of(container(in)) : Optional.<ResourceCustody.Container>empty();
            var materials = new TreeMap<String, Integer>(); for (int j = 0, m = count(in, 256); j < m; j++) unique(materials, in.readUTF(), in.readInt());
            var preparation = in.readBoolean() ? Optional.of(ProductionStationOwnerCodec.supply(in)) : Optional.<StationSupplyOrder>empty();
            var fuels = quantities(in); var preferred = in.readBoolean() ? Optional.of(in.readUTF()) : Optional.<String>empty();
            steps.add(new SettlementProductionPlan.Step(id, producer, recipe, phase, input, fuel, materials, preparation, fuels, preferred, in.readLong(), in.readLong(), quantities(in)));
        }
        var consumptions = new ArrayList<ResourceConsumptionCommitment>();
        for (int i = 0, n = count(in, 256); i < n; i++) consumptions.add(consumption(in));
        var minimum = new ArrayList<EconomicCoverageFloor>();
        for (int i = 0, n = count(in, 256); i < n; i++) minimum.add(new EconomicCoverageFloor(in.readUTF(), in.readLong(), in.readLong(), in.readLong()));
        var sourceRequests = new ArrayList<SourceProductionRequest>();
        for (int i = 0, n = count(in, 256); i < n; i++) sourceRequests.add(SourceProductionRequestCodec.read(in));
        var materialProgramme = ProductionMaterialProgrammeCodec.optional(in);
        var supply = SupplyPlanCodec.read(in); var targets = quantities(in);
        var shortfalls = quantities(in); var chain = new ArrayList<io.farfrontier.palemirror.frontier.v3.model.supply.ProductionChainAllocation.PlannedProcess>();
        for (int i = 0, n = count(in, 256); i < n; i++) chain.add(new io.farfrontier.palemirror.frontier.v3.model.supply.ProductionChainAllocation.PlannedProcess(in.readUTF(), in.readUTF(), in.readLong(), quantities(in), quantities(in)));
        var allocations = new ArrayList<SettlementProductionPlan.Allocation>();
        for (int i = 0, n = count(in, 8192); i < n; i++) {
            var step = new SubjectId(in.readUTF()); boolean required = in.readBoolean(); var materials = quantities(in); var fuel = quantities(in); int batches = in.readInt();
            var operationMaterials = new TreeMap<String, Integer>();
            for (int j = 0, m = count(in, 256); j < m; j++) unique(operationMaterials, in.readUTF(), in.readInt());
            allocations.add(new SettlementProductionPlan.Allocation(step, required, materials, fuel, batches, operationMaterials));
        }
        return new SettlementProductionPlan(owner, sequence, stores, items, steps, shortfalls, chain, supply, targets, allocations, consumptions, minimum, sourceRequests, materialProgramme);
    }
    static void use(DataOutputStream out, EconomicResourceUse use) throws IOException {
        out.writeUTF(use.step().value()); ResidentAuthorityCodec.owner(out, use.producer());
        FungibleResourceStateCodec.writeResourceCustody(out, use.destination()); out.writeUTF(use.item());
    }
    static EconomicResourceUse use(DataInputStream in) throws IOException {
        return new EconomicResourceUse(new SubjectId(in.readUTF()), ResidentAuthorityCodec.owner(in), container(in), in.readUTF());
    }
    static void assignments(DataOutputStream out, ResourceAllocationState value) throws IOException {
        out.writeBoolean(value.plan().isPresent()); if (value.plan().isPresent()) plan(out, value.plan().orElseThrow());
        out.writeInt(value.remaining().size());
        for (var use : value.remaining().keySet().stream().sorted(Comparator.comparing(EconomicResourceUse::toString)).toList()) { use(out, use); out.writeLong(value.remaining().get(use)); }
        quantities(out, value.unassigned());
        quantities(out, value.householdConsumed());
        out.writeInt(value.shortfalls().size());
        for (var step : new TreeSet<>(value.shortfalls())) out.writeUTF(step.value());
        out.writeInt(value.consumptions().size());
        for (var entry : value.consumptions().entrySet().stream().sorted(Map.Entry.comparingByKey(Comparator.comparing(Object::toString))).toList()) {
            ResidentAuthorityCodec.owner(out, entry.getKey()); var receipt = entry.getValue();
            consumptionUse(out, receipt.use()); out.writeInt(receipt.loadedAccounts().size());
            for (var loaded : new TreeMap<>(receipt.loadedAccounts()).entrySet()) { out.writeUTF(loaded.getKey().value()); out.writeInt(loaded.getValue()); }
            out.writeInt(receipt.reservations().size());
            for (var ref : new TreeMap<>(receipt.reservations()).entrySet()) { out.writeUTF(ref.getKey().value()); out.writeUTF(ref.getValue().value()); }
            out.writeBoolean(receipt.pending().isPresent());
            if (receipt.pending().isPresent()) {
                var pending = receipt.pending().orElseThrow(); consumptionSlice(out, pending.slice());
                ActorExecutionStateCodec.writeId(out, pending.execution()); out.writeBoolean(pending.applied());
            }
        }
        ProductionMaterialProgrammeCodec.progress(out, value.materialProgress());
        out.writeLong(value.productionUse().day()); quantities(out, value.productionUse().current()); quantities(out, value.productionUse().dailyMilli());
    }
    /** @param recorded whether this store was saved after stations began to record what they use up */
    static ResourceAllocationState assignments(DataInputStream in, boolean recorded) throws IOException {
        var plan = in.readBoolean() ? Optional.of(plan(in)) : Optional.<SettlementProductionPlan>empty();
        var remaining = new HashMap<EconomicResourceUse, Long>(); for (int i = 0, n = count(in, 8192); i < n; i++) unique(remaining, use(in), in.readLong());
        var unassigned = quantities(in);
        var household = quantities(in);
        var shortfalls = new HashSet<SubjectId>();
        for (int i = 0, n = count(in, 4096); i < n; i++) if (!shortfalls.add(new SubjectId(in.readUTF()))) throw new IOException("duplicate stock shortfall");
        var receipts = new HashMap<CanonicalOwnerId, ResourceConsumptionReceipt>();
        for (int i = 0, n = count(in, 4096); i < n; i++) {
            var owner = ResidentAuthorityCodec.owner(in); var use = consumptionUse(in);
            var loaded = new HashMap<SubjectId, Integer>();
            for (int j = 0, m = count(in, 4096); j < m; j++) unique(loaded, new SubjectId(in.readUTF()), in.readInt());
            var refs = new HashMap<SubjectId, SubjectId>();
            for (int j = 0, m = count(in, 4096); j < m; j++) unique(refs, new SubjectId(in.readUTF()), new SubjectId(in.readUTF()));
            var pending = in.readBoolean() ? Optional.of(new ResourceConsumptionReceipt.Pending(consumptionSlice(in), ActorExecutionStateCodec.readId(in), in.readBoolean()))
                    : Optional.<ResourceConsumptionReceipt.Pending>empty();
            unique(receipts, owner, new ResourceConsumptionReceipt(use, loaded, refs, pending));
        }
        return new ResourceAllocationState(plan, remaining, unassigned, shortfalls, receipts, household, ProductionMaterialProgrammeCodec.progress(in, plan),
                recorded ? new ProductionUse(in.readLong(), quantities(in), quantities(in)) : ProductionUse.NONE);
    }
    static void consumptionUse(DataOutputStream out, ResourceConsumptionCommitment.Use value) throws IOException {
        out.writeUTF(value.id().value()); out.writeUTF(value.justification().value()); ResidentAuthorityCodec.owner(out, value.consumer());
    }
    static ResourceConsumptionCommitment.Use consumptionUse(DataInputStream in) throws IOException {
        return new ResourceConsumptionCommitment.Use(new SubjectId(in.readUTF()), new SubjectId(in.readUTF()), ResidentAuthorityCodec.owner(in));
    }
    static void consumption(DataOutputStream out, ResourceConsumptionCommitment value) throws IOException {
        consumptionUse(out, value.use()); out.writeUTF(value.item()); out.writeInt(value.quantity()); out.writeUTF(value.executionPurpose().name());
        out.writeInt(value.sources().size());
        for (var source : value.sources().stream().sorted(Comparator.comparing(Object::toString)).toList()) FungibleResourceStateCodec.writeResourceCustody(out, source);
    }
    static ResourceConsumptionCommitment consumption(DataInputStream in) throws IOException {
        var use = consumptionUse(in); var item = in.readUTF(); int quantity = in.readInt(); var purpose = ClaimPurpose.valueOf(in.readUTF());
        var sources = new HashSet<ResourceCustody.Container>();
        for (int i = 0, n = count(in, 4096); i < n; i++) if (!sources.add(container(in))) throw new IOException("duplicate consumer source");
        return new ResourceConsumptionCommitment(use.id(), use.justification(), use.consumer(), item, quantity, sources, purpose);
    }
    static void consumptionSlice(DataOutputStream out, ResourceConsumptionCommitment.Slice value) throws IOException {
        consumptionUse(out, value.use()); out.writeUTF(value.account().value()); out.writeUTF(value.reservation().value()); out.writeUTF(value.executionClaim().value());
        out.writeInt(value.lots().size()); for (var entry : new TreeMap<>(value.lots()).entrySet()) { out.writeUTF(entry.getKey().value()); out.writeInt(entry.getValue()); }
    }
    static ResourceConsumptionCommitment.Slice consumptionSlice(DataInputStream in) throws IOException {
        var use = consumptionUse(in); var account = new SubjectId(in.readUTF()); var reservation = new SubjectId(in.readUTF()); var execution = new SubjectId(in.readUTF());
        var lots = new HashMap<SubjectId, Integer>(); for (int i = 0, n = count(in, 64); i < n; i++) unique(lots, new SubjectId(in.readUTF()), in.readInt());
        return new ResourceConsumptionCommitment.Slice(use, account, reservation, execution, lots);
    }
    private static ResourceCustody.Container container(DataInputStream in) throws IOException {
        if (!(FungibleResourceStateCodec.readResourceCustody(in) instanceof ResourceCustody.Container value)) throw new IOException("economic endpoint must be a container");
        return value;
    }
    static void quantities(DataOutputStream out, Map<String, Long> values) throws IOException {
        out.writeInt(values.size()); for (var entry : new TreeMap<>(values).entrySet()) { out.writeUTF(entry.getKey()); out.writeLong(entry.getValue()); }
    }
    static Map<String, Long> quantities(DataInputStream in) throws IOException {
        var result = new TreeMap<String, Long>(); for (int i = 0, n = count(in, 256); i < n; i++) unique(result, in.readUTF(), in.readLong()); return result;
    }
    private static int count(DataInputStream in, int bound) throws IOException { return UnitGroupStateCodec.count(in, bound); }
    private static <K, V> void unique(Map<K, V> values, K key, V value) throws IOException { if (values.putIfAbsent(key, value) != null) throw new IOException("duplicate economic assignment key"); }
}
