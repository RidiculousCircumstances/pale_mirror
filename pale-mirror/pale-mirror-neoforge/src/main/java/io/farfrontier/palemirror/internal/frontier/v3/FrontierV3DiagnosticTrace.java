package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.PaleMirrorMod;
import io.farfrontier.palemirror.frontier.v3.api.CommandResult;
import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.BlockPosition;
import io.farfrontier.palemirror.frontier.v3.model.FrontierSceneBehaviors;
import io.farfrontier.palemirror.frontier.v3.model.MedicalTreatmentSceneCause;
import io.farfrontier.palemirror.frontier.v3.model.ProductionJob;
import io.farfrontier.palemirror.frontier.v3.model.SceneLease;
import io.farfrontier.palemirror.frontier.v3.model.SettlementAssaultSceneCause;
import net.minecraft.server.MinecraftServer;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/** Bounded, non-canonical evidence that joins one physical player action to its accepted v3 transaction. */
final class FrontierV3DiagnosticTrace {
    private static final int MAX_ENTRIES = 256;
    private static final Map<MinecraftServer, Deque<Entry>> ENTRIES = new IdentityHashMap<>();
    private static final Map<MinecraftServer, Map<String, String>> ALIASES = new IdentityHashMap<>();

    private FrontierV3DiagnosticTrace() { }

    /** Stable, bounded correlation for the one physical change at an exact canonical cell. */
    static String physicalDeltaCorrelation(BlockPosition position) {
        Objects.requireNonNull(position, "position");
        return "physical-delta:" + position.x() + "," + position.y() + "," + position.z();
    }

    /** One work-order trace, shared by its observed pickup and later physical cell placement. */
    static String routeConstructionCorrelation(SubjectId projectId) {
        Objects.requireNonNull(projectId, "route construction project");
        return "route-construction:" + projectId.value();
    }

    /** One retained in-place repair, shared by pickup and its same-cell physical receipt. */
    static String routeMaintenanceCorrelation(SubjectId maintenanceId) {
        Objects.requireNonNull(maintenanceId, "route maintenance operation");
        return "route-maintenance:" + maintenanceId.value();
    }

    /** One exact cargo crossing between the two roots of the distributed hive organism. */
    static String hiveNutrientCorrelation(SubjectId transferId) {
        Objects.requireNonNull(transferId, "hive nutrient transfer");
        return "hive-nutrient:" + transferId.value();
    }

    /** One exact depot stack's irreversible hand-off to its named defender. */
    static String defenderEquipmentCorrelation(SubjectId itemId) {
        Objects.requireNonNull(itemId, "defender equipment item");
        return "defender-equipment:" + itemId.value();
    }

    /** One exact owner-scoped human-equipment custody hand-off. */
    static String humanEquipmentCorrelation(SubjectId ownerId, SubjectId itemId) {
        Objects.requireNonNull(ownerId, "human equipment owner"); Objects.requireNonNull(itemId, "human equipment item");
        return "human-equipment:" + ownerId.value() + ":" + itemId.value();
    }

    static void record(MinecraftServer server, String correlation, String kind, SubjectId subject, CommandResult result) {
        record(server, correlation, kind, subject, result, Context.empty());
    }

    /** Records the bounded operation → lease → cargo/actor chain for one scene transition. */
    static void recordScene(MinecraftServer server, String kind, SceneLease lease, CommandResult result) {
        SceneTrace scene = sceneTrace(lease);
        record(server, scene.correlation(), kind, scene.subject(), result, scene.context());
    }

    /**
     * Binds a production trace to its exact conserved input rather than a schedule-dependent
     * job ordinal. The alias is evidence-only and resolves to the same single job correlation;
     * it never selects another job by settlement, recipe, or output kind.
     */
    static void recordProductionScene(MinecraftServer server, String kind, SceneLease lease, ProductionJob job, CommandResult result) {
        Objects.requireNonNull(job, "production trace job");
        SceneTrace scene = sceneTrace(lease);
        if (!scene.subject().equals(job.id())) throw new IllegalArgumentException("production trace lease does not own its job");
        ALIASES.computeIfAbsent(Objects.requireNonNull(server, "server"), unused -> new java.util.HashMap<>())
                .put(productionInputCorrelation(job.consumedItemId()), scene.correlation());
        record(server, scene.correlation(), kind, scene.subject(), result, scene.context());
    }

    /** One exact harvested/custodied input has at most one production-work diagnostic alias. */
    static String productionInputCorrelation(SubjectId inputItemId) {
        Objects.requireNonNull(inputItemId, "production trace input item");
        return "production-input:" + inputItemId.value();
    }

    /**
     * Resolves the one bounded diagnostic identity owned by a registered scene family.
     * This is deliberately typed rather than treating an unknown cause as logistics.
     */
    static SceneTrace sceneTrace(SceneLease lease) {
        Objects.requireNonNull(lease, "scene lease");
        if (FrontierSceneBehaviors.isSettlementAssault(lease)) {
            SettlementAssaultSceneCause assault = FrontierSceneBehaviors.settlementAssault(lease);
            return new SceneTrace("assault:" + assault.assaultId().value(), assault.assaultId(),
                    new Context(assault.assaultId().value(), lease.id().value(), "",
                            lease.members().stream().map(member -> member.actorId().value()).sorted().toList()));
        }
        if (FrontierSceneBehaviors.isEngineeringWorksite(lease)) {
            var engineering = FrontierSceneBehaviors.engineeringWorksite(lease);
            return new SceneTrace("engineering:" + engineering.projectId().value(), engineering.projectId(),
                    new Context("", lease.id().value(), "",
                            lease.members().stream().map(member -> member.actorId().value()).sorted().toList()));
        }
        if (FrontierSceneBehaviors.isMedicalTreatment(lease)) {
            MedicalTreatmentSceneCause medical = FrontierSceneBehaviors.medicalTreatment(lease);
            return new SceneTrace("medical:" + medical.operationId().value(), medical.operationId(),
                    new Context("", lease.id().value(), "",
                            lease.members().stream().map(member -> member.actorId().value()).sorted().toList()));
        }
        if (FrontierSceneBehaviors.isHouseholdBirth(lease)) {
            var birth = FrontierSceneBehaviors.householdBirth(lease);
            return new SceneTrace("household-birth:" + birth.jobId().value(), birth.jobId(),
                    new Context("", lease.id().value(), "",
                            lease.members().stream().map(member -> member.actorId().value()).sorted().toList()));
        }
        if (FrontierSceneBehaviors.isProvisionServing(lease)) {
            var serving = FrontierSceneBehaviors.provisionServing(lease);
            return new SceneTrace("provision-serving:" + serving.allocationId().value(), serving.settlementId(),
                    new Context("", lease.id().value(), "",
                            lease.members().stream().map(member -> member.actorId().value()).sorted().toList()));
        }
        if (FrontierSceneBehaviors.isResourceSiteHarvest(lease)) {
            var harvest = FrontierSceneBehaviors.resourceSiteHarvest(lease);
            return new SceneTrace("resource-site-harvest:" + harvest.jobId().value(), harvest.jobId(),
                    new Context("", lease.id().value(), "",
                            lease.members().stream().map(member -> member.actorId().value()).sorted().toList()));
        }
        if (FrontierSceneBehaviors.isProductionWork(lease)) {
            var production = FrontierSceneBehaviors.productionWork(lease);
            return new SceneTrace("production-work:" + production.jobId().value(), production.jobId(),
                    new Context("", lease.id().value(), "",
                            lease.members().stream().map(member -> member.actorId().value()).sorted().toList()));
        }
        if (FrontierSceneBehaviors.isServiceWork(lease)) {
            var service = FrontierSceneBehaviors.serviceWork(lease);
            return new SceneTrace("service-work:" + service.workId().value(), service.workId(),
                    new Context("", lease.id().value(), "",
                            lease.members().stream().map(member -> member.actorId().value()).sorted().toList()));
        }
        if (FrontierSceneBehaviors.isRoutePatrol(lease)) {
            var patrol = FrontierSceneBehaviors.routePatrol(lease);
            return new SceneTrace("route-patrol:" + patrol.taskId().value(), patrol.taskId(),
                    new Context("", lease.id().value(), "",
                            lease.members().stream().map(member -> member.actorId().value()).sorted().toList()));
        }
        var logistics = FrontierSceneBehaviors.logistics(lease);
        return new SceneTrace("operation:" + logistics.operationId().value(), logistics.operationId(),
                new Context(logistics.operationId().value(), lease.id().value(), logistics.cargoId().value(),
                        lease.members().stream().map(member -> member.actorId().value()).sorted().toList()));
    }

    /**
     * Records a physical perception fact without losing the carrier provenance that admitted it.
     * The observing Scout is deliberately appended to the bounded scene-member list: it may be
     * near the carrier without being a participant in the caravan scene.
     */
    static void recordScoutSighting(MinecraftServer server, String correlation, SceneLease lease, SubjectId scoutId, CommandResult result) {
        Objects.requireNonNull(lease, "scene lease"); Objects.requireNonNull(scoutId, "scout id");
        List<String> actors = java.util.stream.Stream.concat(lease.members().stream().map(member -> member.actorId().value()),
                        java.util.stream.Stream.of(scoutId.value())).distinct().sorted().toList();
        record(server, correlation, "hot_scout_operation_observed", scoutId, result,
                new Context(FrontierSceneBehaviors.logistics(lease).operationId().value(), lease.id().value(), FrontierSceneBehaviors.logistics(lease).cargoId().value(), actors));
    }

    private static void record(MinecraftServer server, String correlation, String kind, SubjectId subject, CommandResult result, Context context) {
        Objects.requireNonNull(server, "server"); Objects.requireNonNull(correlation, "correlation");
        Objects.requireNonNull(kind, "kind"); Objects.requireNonNull(subject, "subject"); Objects.requireNonNull(result, "result"); Objects.requireNonNull(context, "context");
        if (!(result instanceof CommandResult.Accepted accepted)) return;
        Deque<Entry> entries = ENTRIES.computeIfAbsent(server, unused -> new ArrayDeque<>());
        List<String> previous = entries.stream().filter(candidate -> candidate.correlation().equals(correlation)).map(Entry::kind).toList();
        List<String> lineage = java.util.stream.Stream.concat(previous.subList(Math.max(0, previous.size() - 7), previous.size()).stream(),
                java.util.stream.Stream.of(kind)).toList();
        Entry entry = new Entry(correlation, kind, subject.value(), accepted.commandId().value(), accepted.transactionId().value(), accepted.revision().value(), context, lineage);
        entries.removeIf(candidate -> candidate.commandId().equals(entry.commandId()));
        entries.addLast(entry);
        while (entries.size() > MAX_ENTRIES) entries.removeFirst();
        PaleMirrorMod.LOGGER.info("PMV3_TRACE correlation={} kind={} subject={} command={} transaction={} revision={} operation={} lease={} cargo={} actors={}",
                entry.correlation(), entry.kind(), entry.subject(), entry.commandId(), entry.transactionId(), entry.revision(),
                entry.context().operationId(), entry.context().leaseId(), entry.context().cargoId(), entry.context().actorIds());
    }

    static Optional<Entry> latest(MinecraftServer server, String correlation) {
        Objects.requireNonNull(server, "server"); Objects.requireNonNull(correlation, "correlation");
        Deque<Entry> entries = ENTRIES.get(server);
        if (entries == null) return Optional.empty();
        String resolved = ALIASES.getOrDefault(server, Map.of()).getOrDefault(correlation, correlation);
        for (Iterator<Entry> iterator = entries.descendingIterator(); iterator.hasNext();) {
            Entry entry = iterator.next();
            if (entry.correlation().equals(resolved) || entry.commandId().equals(resolved)) return Optional.of(entry);
        }
        return Optional.empty();
    }

    static void forget(MinecraftServer server) {
        MinecraftServer exact = Objects.requireNonNull(server, "server");
        ENTRIES.remove(exact); ALIASES.remove(exact);
    }

    record SceneTrace(String correlation, SubjectId subject, Context context) {
        SceneTrace {
            correlation = Objects.requireNonNull(correlation, "scene trace correlation");
            subject = Objects.requireNonNull(subject, "scene trace subject");
            context = Objects.requireNonNull(context, "scene trace context");
            if (correlation.isBlank()) throw new IllegalArgumentException("scene trace correlation must not be blank");
        }
    }

    record Entry(String correlation, String kind, String subject, String commandId, String transactionId, long revision, Context context, List<String> lineage) {
        Entry(String correlation, String kind, String subject, String commandId, String transactionId, long revision) {
            this(correlation, kind, subject, commandId, transactionId, revision, Context.empty(), List.of(kind));
        }
        Entry(String correlation, String kind, String subject, String commandId, String transactionId, long revision, Context context) {
            this(correlation, kind, subject, commandId, transactionId, revision, context, List.of(kind));
        }
        Entry {
            if (correlation.isBlank() || kind.isBlank() || subject.isBlank() || commandId.isBlank() || transactionId.isBlank()) {
                throw new IllegalArgumentException("diagnostic trace entry is invalid");
            }
            context = Objects.requireNonNull(context, "diagnostic trace context");
            lineage = List.copyOf(Objects.requireNonNull(lineage, "diagnostic trace lineage"));
            if (lineage.isEmpty() || lineage.size() > 8 || lineage.stream().anyMatch(String::isBlank)) throw new IllegalArgumentException("diagnostic trace lineage is invalid");
        }
    }

    /** Bounded noncanonical join keys only: never player UUIDs, coordinates or inventory. */
    record Context(String operationId, String leaseId, String cargoId, List<String> actorIds) {
        Context {
            operationId = Objects.requireNonNull(operationId, "trace operation"); leaseId = Objects.requireNonNull(leaseId, "trace lease");
            cargoId = Objects.requireNonNull(cargoId, "trace cargo"); actorIds = List.copyOf(Objects.requireNonNull(actorIds, "trace actors"));
            if (actorIds.size() > 32 || actorIds.stream().anyMatch(String::isBlank)
                    || (!operationId.isEmpty() && leaseId.isEmpty())) {
                throw new IllegalArgumentException("diagnostic trace context is invalid");
            }
        }
        static Context empty() { return new Context("", "", "", List.of()); }
    }
}
