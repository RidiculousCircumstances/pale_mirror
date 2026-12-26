package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.forestry.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.frontier.v3.model.supply.*;
import io.farfrontier.palemirror.frontier.v3.model.tooling.ToolWorkRate;
import java.util.*;

/** A captured remainder of an admitted visit, not another job or stock promise.
 * Actual cargo and optional uncut output deliberately remain different facts. */
public record ForestrySupplyContinuation(BlockPosition position, Optional<Cut> cut,
        Optional<BlockPosition> receiver, long afterTicks, long busyWorkTicks, boolean carrying) {
    public record Cut(TreeId tree, int quantity, long remainingWorkTicks, SurfaceAnchor station, long afterTicks, int credited) {
        public Cut(TreeId tree, int quantity, long remainingWorkTicks, SurfaceAnchor station, long afterTicks) {
            this(tree, quantity, remainingWorkTicks, station, afterTicks, 0);
        }
    }
    /** Stock can publish a child before the forest acknowledges its source loss. */
    public static int credited(ResourceStockState stock, ForestryJob job) {
        if (job.phase() != ForestryJob.Phase.EFFECT || job.work().isEmpty()) return 0;
        var cargo = stock.resources().accounts().get(job.cargoAccount());
        return cargo != null && job.work().orElseThrow().execution().flatMap(ForestryJob.Execution::cargo)
                .filter(load -> cargo.lotQuantities().getOrDefault(load.part().id(), 0) >= load.part().quantity()).isPresent() ? 1 : 0;
    }
    public record Snapshot(Map<SubjectId, ForestrySupplyContinuation> visits,
            OwnedProductionDemand.TimedSupply deliveries, ProductionCommitments commitments) {
        public static final Snapshot EMPTY = new Snapshot(Map.of(), OwnedProductionDemand.TimedSupply.EMPTY, ProductionCommitments.NONE);
        public Snapshot { visits = Map.copyOf(visits); }
    }
    public static Snapshot capture(FrontierRuleset rules, ForestryOwnerState forest, ResourceStockState stock,
            List<ResidentProfile> people, List<ExactItemStack> tools, Map<SubjectId, ActorBodyOwnerState> bodies,
            Map<String, List<BlockPosition>> receivers, long tick) {
        var visits = new HashMap<SubjectId, ForestrySupplyContinuation>();
        var accounts = new HashSet<SubjectId>(); var arrivals = new TreeMap<String, List<SupplyPlanner.Arrival>>();
        var busy = new HashMap<SubjectId, ProductionCommitments.RetainedWork>();
        var calendar = SettlementDailySchedule.from(rules.residentLife());
        for (var job : forest.jobs().values()) {
            accounts.add(job.cargoAccount());
            var body = bodies.get(job.actor());
            if (body == null || body.body().location().condition().status() != ActorLifeStatus.ALIVE) continue;
            var pose = body.poseAt(tick);
            var from = pose instanceof ActorBodyPose.Supported supported ? supported.contact().support().support()
                    : new BlockPosition((int) Math.floor(pose.point().x()), (int) Math.floor(pose.point().y()) - 1, (int) Math.floor(pose.point().z()));
            var cargo = stock.resources().accounts().get(job.cargoAccount());
            var quantities = new TreeMap<String, Long>();
            if (cargo != null && cargo.custody().equals(new ResourceCustody.Actor(job.actor())))
                cargo.lotQuantities().keySet().stream().map(stock.resources().lots()::get).map(ResourceLot::itemKind).distinct()
                        .forEach(kind -> { long count = stock.resources().unclaimedQuantity(cargo.id(), forest.owner().subject(), kind);
                            if (count > 0) quantities.put(kind, count); });
            var work = job.work().orElse(null);
            var source = work == null ? null : forest.sources().get(work.felling().tree().id());
            var axe = tools.stream().filter(tool -> tool.id().equals(job.toolClaim().target().subject())
                    && tool.custody().equals(new InventoryCustody.Actor(job.actor()))).findFirst().orElse(null);
            var person = people.stream().filter(value -> value.id().equals(job.actor())).findFirst().orElse(null);
            boolean cutting = switch (job.phase()) { case TO_TREE, WORK, EFFECT, ACKNOWLEDGE, DRAIN -> true; default -> false; };
            var cut = Optional.<Cut>empty();
            if (cutting && work != null && source != null && axe != null && person != null
                    && source.surface().map(surface -> surface.loading().isEmpty()).orElse(true)
                    && rules.tools().serviceable(axe, rules.forestry().tool())
                    && work.felling().matchesProgress(source.tree(), work.applied(), rules.forestry())) {
                var definition = rules.workCatalog().require(work.felling().batch().effects().get(work.applied()).definition().before().kind(), WorkOperation.EXTRACT);
                int speed = ToolWorkRate.speedPermille(ResidentWorkStatistics.speedPermille(person, definition, rules.workCatalog()), rules.tools(), axe, rules.forestry().tool());
                long unpaid = work.progress().requiredMilliWork() - work.progress().completedAt(Math.max(tick, work.progress().evaluatedAtTick()));
                int credited = credited(stock, job);
                if (speed > 0) cut = Optional.of(new Cut(source.tree().declaration().id(), work.felling().batch().effects().size() - work.applied() - credited,
                        Math.ceilDiv(unpaid, speed), work.felling().batch().workStation(), 0, credited));
            }
            String kind = !quantities.isEmpty() ? quantities.firstKey() : source == null ? "" : rules.forestry().harvests().stream()
                    .filter(profile -> profile.species().equals(source.tree().declaration().species())).map(TreeHarvestProfile::outputItem).findFirst().orElse("");
            var contact = cut.map(value -> value.station().support()).orElse(from);
            var destinations = receivers.getOrDefault(kind, List.of());
            var receiver = job.delivery().map(ActorContainerItemOrder::station).map(SurfaceAnchor::support).filter(destinations::contains)
                    .or(() -> destinations.stream().min(Comparator.comparingLong(contact::manhattanDistance)));
            long until = tick;
            boolean depositFirst = !quantities.isEmpty() && (job.phase() == ForestryJob.Phase.DRAIN
                    || calendar.windowAt(tick) != SettlementDailySchedule.Window.WORK);
            var cuttingFrom = from;
            if (depositFirst && receiver.isPresent()) {
                until = Math.addExact(tick, Math.multiplyExact(from.manhattanDistance(receiver.orElseThrow()), rules.resourceHarvestColdTravelTicksPerEdge()));
                cuttingFrom = receiver.orElseThrow();
            }
            long cargoUntil = until;
            if (cut.isPresent()) {
                var current = cut.orElseThrow();
                long start = until;
                if (calendar.windowAt(start) != SettlementDailySchedule.Window.WORK) start = calendar.nextWindowBoundaryAfter(start);
                long approach = Math.multiplyExact(cuttingFrom.manhattanDistance(current.station().support()), rules.resourceHarvestColdTravelTicksPerEdge());
                until = calendar.workCompletionTick(start, Math.addExact(approach, current.remainingWorkTicks()));
                if (receiver.isPresent()) until = Math.addExact(until, Math.multiplyExact(contact.manhattanDistance(receiver.orElseThrow()), rules.resourceHarvestColdTravelTicksPerEdge()));
                cut = Optional.of(new Cut(current.tree(), current.quantity(), current.remainingWorkTicks(), current.station(), until - tick, current.credited()));
                if (!depositFirst) cargoUntil = until;
            } else if (!depositFirst && receiver.isPresent())
                cargoUntil = Math.addExact(tick, Math.multiplyExact(from.manhattanDistance(receiver.orElseThrow()), rules.resourceHarvestColdTravelTicksPerEdge()));
            long delay = cargoUntil - tick;
            long occupied = quantities.isEmpty() || receiver.isEmpty() ? 0 : calendar.workTicksBetween(tick, delay);
            visits.put(job.actor(), new ForestrySupplyContinuation(from, cut, receiver, delay, occupied, !quantities.isEmpty()));
            if (!quantities.isEmpty() && receiver.isPresent()) {
                quantities.forEach((item, count) -> { if (receivers.getOrDefault(item, List.of()).contains(receiver.orElseThrow()))
                    arrivals.computeIfAbsent(item, ignored -> new ArrayList<>()).add(new SupplyPlanner.Arrival(count, delay)); });
                busy.put(job.id(), new ProductionCommitments.RetainedWork(job.actor().value(), occupied,
                        delay > 0 ? List.of(new ProductionChainAllocation.Absence(0, delay)) : List.of()));
            }
        }
        var commitments = ProductionCommitments.NONE.withRetainedWork(busy);
        return new Snapshot(visits, new OwnedProductionDemand.TimedSupply(accounts, arrivals), commitments);
    }
}
