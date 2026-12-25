package io.farfrontier.palemirror.frontier.v3.persistence;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.frontier.v3.model.supply.ProductionMaterialWitness;
import java.io.*;
import java.util.*;

/** Current finite material witness and stock acknowledgement grammar. */
final class ProductionMaterialProgrammeCodec {
    private ProductionMaterialProgrammeCodec() { }
    static void optional(DataOutputStream out, Optional<ProductionMaterialProgramme> value) throws IOException {
        out.writeBoolean(value.isPresent()); if (value.isPresent()) write(out, value.orElseThrow());
    }
    static Optional<ProductionMaterialProgramme> optional(DataInputStream in) throws IOException { return in.readBoolean() ? Optional.of(read(in)) : Optional.empty(); }
    private static void text(DataOutputStream out, Optional<String> value) throws IOException {
        out.writeBoolean(value.isPresent()); if (value.isPresent()) out.writeUTF(value.orElseThrow());
    }
    private static Optional<String> text(DataInputStream in) throws IOException { return in.readBoolean() ? Optional.of(in.readUTF()) : Optional.empty(); }
    private static int count(DataInputStream in, int max) throws IOException {
        int count = in.readInt(); if (count < 0 || count > max) throw new IOException("material witness bound"); return count;
    }
    private static void write(DataOutputStream out, ProductionMaterialProgramme value) throws IOException {
        ResidentAuthorityCodec.owner(out, value.stockOwner()); out.writeLong(value.capturedAtTick()); text(out, value.query());
        var witness = value.witness(); out.writeUTF(witness.invocation()); out.writeInt(witness.events().size());
        for (var event : witness.events()) {
            out.writeUTF(event.id()); out.writeUTF(event.process()); text(out, event.scope()); text(out, event.heatScope()); out.writeUTF(event.product());
            out.writeLong(event.batches()); out.writeLong(event.output()); out.writeInt(event.rank()); out.writeLong(event.startsAt()); out.writeLong(event.releasedAt());
            switch (value.producers().get(event.id())) {
                case ProductionMaterialProgramme.Source source -> {
                    out.writeByte(1); SourceProductionRequestCodec.use(out, source.use()); out.writeInt(source.continuations().size());
                    for (var use : source.continuations().stream().sorted(Comparator.comparing(Object::toString)).toList()) SourceProductionRequestCodec.use(out, use);
                }
                case ProductionMaterialProgramme.Station station -> {
                    out.writeByte(2); out.writeUTF(station.station().value()); out.writeUTF(station.recipe()); text(out, station.maintenanceTarget().map(SubjectId::value));
                    out.writeBoolean(station.continuing().isPresent());
                    if (station.continuing().isPresent()) {
                        var completion = station.continuing().orElseThrow(); ResidentAuthorityCodec.owner(out, completion.producer());
                        out.writeUTF(completion.recipe().value()); out.writeUTF(completion.output().value()); out.writeBoolean(completion.preparation().isPresent());
                        if (completion.preparation().isPresent()) ProductionStationOwnerCodec.supply(out, completion.preparation().orElseThrow());
                        text(out, completion.operation().map(id -> id.value().value()));
                        out.writeInt(completion.outputQuantity()); out.writeInt(completion.nextBatches()); SettlementProductionPlanCodec.quantities(out, completion.fuels());
                    }
                }
                case ProductionMaterialProgramme.Unbound unbound -> { out.writeByte(3); out.writeUTF(unbound.reason()); }
            }
        }
        out.writeInt(witness.supplies().size());
        for (var supply : witness.supplies()) {
            out.writeUTF(supply.origin().name()); out.writeUTF(supply.item()); out.writeLong(supply.capturedQuantity()); out.writeLong(supply.availableAt()); text(out, supply.event()); text(out, supply.scope());
        }
        out.writeInt(witness.requirements().size());
        for (var need : witness.requirements()) {
            out.writeUTF(need.use().name()); out.writeUTF(need.item()); out.writeLong(need.quantity()); out.writeLong(need.neededAt()); text(out, need.event()); text(out, need.scope());
        }
        out.writeInt(witness.transfers().size());
        for (var flow : witness.transfers()) { out.writeInt(flow.source()); out.writeInt(flow.consumer()); out.writeLong(flow.quantity()); }
        out.writeInt(witness.heat().size());
        for (var heat : witness.heat()) {
            text(out, heat.predecessor()); out.writeUTF(heat.consumer()); out.writeUTF(heat.scope()); out.writeLong(heat.sourceHeat()); out.writeLong(heat.quantity()); out.writeLong(heat.availableAt()); out.writeLong(heat.neededAt());
        }
    }
    private static ProductionMaterialProgramme read(DataInputStream in) throws IOException {
        var owner = ResidentAuthorityCodec.owner(in); long captured = in.readLong(); var query = text(in);
        var invocation = in.readUTF();
        var events = new ArrayList<ProductionMaterialWitness.Event>(); var producers = new HashMap<String, ProductionMaterialProgramme.Producer>();
        for (int i = 0, n = count(in, 512); i < n; i++) {
            var event = new ProductionMaterialWitness.Event(in.readUTF(), in.readUTF(), text(in), text(in), in.readUTF(), in.readLong(), in.readLong(), in.readInt(), in.readLong(), in.readLong());
            events.add(event);
            ProductionMaterialProgramme.Producer producer = switch (in.readUnsignedByte()) {
                case 1 -> {
                    var use = SourceProductionRequestCodec.use(in); var continuations = new HashSet<SourceProductionRequest.Use>();
                    for (int j = 0, m = count(in, 4096); j < m; j++) if (!continuations.add(SourceProductionRequestCodec.use(in))) throw new IOException("duplicate continued source");
                    yield new ProductionMaterialProgramme.Source(use, continuations);
                }
                case 2 -> {
                    var station = new SubjectId(in.readUTF()); var recipe = in.readUTF(); var target = text(in).map(SubjectId::new);
                    ProductionCompletion completion = null;
                    if (in.readBoolean()) {
                        var producerOwner = ResidentAuthorityCodec.owner(in); var recipeId = new ProductionRecipe.Id(in.readUTF()); var output = new SubjectId(in.readUTF());
                        var preparation = in.readBoolean() ? Optional.of(ProductionStationOwnerCodec.supply(in)) : Optional.<StationSupplyOrder>empty();
                        var operation = text(in).map(id -> new ProductionOperation.Id(new SubjectId(id)));
                        completion = new ProductionCompletion(producerOwner, recipeId, output, preparation, operation, in.readInt(), in.readInt(), SettlementProductionPlanCodec.quantities(in));
                    }
                    yield new ProductionMaterialProgramme.Station(station, recipe, target, Optional.ofNullable(completion));
                }
                case 3 -> new ProductionMaterialProgramme.Unbound(in.readUTF());
                default -> throw new IOException("unknown material producer");
            };
            if (producers.putIfAbsent(event.id(), producer) != null) throw new IOException("duplicate material event");
        }
        var supplies = new ArrayList<ProductionMaterialWitness.Supply>();
        for (int i = 0, n = count(in, 32768); i < n; i++) supplies.add(new ProductionMaterialWitness.Supply(ProductionMaterialWitness.Origin.valueOf(in.readUTF()), in.readUTF(), in.readLong(), in.readLong(), text(in), text(in)));
        var needs = new ArrayList<ProductionMaterialWitness.Requirement>();
        for (int i = 0, n = count(in, 32768); i < n; i++) needs.add(new ProductionMaterialWitness.Requirement(ProductionMaterialWitness.Use.valueOf(in.readUTF()), in.readUTF(), in.readLong(), in.readLong(), text(in), text(in)));
        var flows = new ArrayList<ProductionMaterialWitness.Transfer>();
        for (int i = 0, n = count(in, 32768); i < n; i++) flows.add(new ProductionMaterialWitness.Transfer(in.readInt(), in.readInt(), in.readLong()));
        var heat = new ArrayList<ProductionMaterialWitness.HeatTransfer>();
        for (int i = 0, n = count(in, 512); i < n; i++) heat.add(new ProductionMaterialWitness.HeatTransfer(text(in), in.readUTF(), in.readUTF(), in.readLong(), in.readLong(), in.readLong(), in.readLong()));
        return new ProductionMaterialProgramme(owner, captured, query, new ProductionMaterialWitness(invocation, events, supplies, needs, flows, heat), producers);
    }
    static void progress(DataOutputStream out, ProductionMaterialProgress value) throws IOException {
        out.writeBoolean(value.programme().isPresent()); out.writeBoolean(value.complete()); out.writeInt(value.orders().size());
        for (var order : value.orders().values().stream().sorted(Comparator.comparing(valueOrder -> valueOrder.output().value())).toList()) {
            ResidentAuthorityCodec.owner(out, order.producer()); out.writeUTF(order.recipe()); out.writeUTF(order.output().value()); out.writeLong(order.quantity());
        }
        out.writeInt(value.receipts().size());
        for (var receipt : new TreeMap<>(value.receipts()).values()) {
            out.writeUTF(receipt.identity()); ResidentAuthorityCodec.operation(out, receipt.effect()); out.writeUTF(receipt.item()); out.writeLong(receipt.quantity());
            out.writeBoolean(receipt.source().isPresent()); if (receipt.source().isPresent()) SourceProductionRequestCodec.use(out, receipt.source().orElseThrow());
            text(out, receipt.output().map(SubjectId::value)); SettlementProductionPlanCodec.quantities(out, receipt.materials());
        }
    }
    static ProductionMaterialProgress progress(DataInputStream in, Optional<SettlementProductionPlan> plan) throws IOException {
        boolean active = in.readBoolean(), complete = in.readBoolean();
        var orders = new HashMap<SubjectId, ProductionMaterialProgress.Order>();
        for (int i = 0, n = count(in, 4096); i < n; i++) {
            var order = new ProductionMaterialProgress.Order(ResidentAuthorityCodec.owner(in), in.readUTF(), new SubjectId(in.readUTF()), in.readLong());
            if (orders.putIfAbsent(order.output(), order) != null) throw new IOException("duplicate bound material output");
        }
        var receipts = new HashMap<String, ProductionMaterialProgress.Receipt>();
        for (int i = 0, n = count(in, 4096); i < n; i++) {
            var identity = in.readUTF(); var effect = ResidentAuthorityCodec.operation(in); var item = in.readUTF(); long quantity = in.readLong();
            var source = in.readBoolean() ? Optional.of(SourceProductionRequestCodec.use(in)) : Optional.<SourceProductionRequest.Use>empty();
            var receipt = new ProductionMaterialProgress.Receipt(identity, effect, item, quantity, source, text(in).map(SubjectId::new), SettlementProductionPlanCodec.quantities(in));
            if (receipts.putIfAbsent(identity, receipt) != null) throw new IOException("duplicate material effect");
        }
        if (active && plan.flatMap(SettlementProductionPlan::materialProgramme).isEmpty()) throw new IOException("material progress has no selected programme");
        return new ProductionMaterialProgress(active ? plan.flatMap(SettlementProductionPlan::materialProgramme) : Optional.empty(), orders, receipts, complete);
    }
}
