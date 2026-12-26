package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.kernel.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.extraction.ExtractionSite;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import java.util.*;

/** Same candidate set, priority, physical contact and retreat checks in COLD and native hosts. */
public final class MiningWorkSelection {
    private MiningWorkSelection() { }

    public record Person(ResidentAuthorityState authority, ActorBodyOwnerState body, ActorActuationFacts facts, boolean hot, Optional<OwnedWorkEffect.ColdResult> cold) { }
    public record Tool(ExactEquipmentState state, EquipmentContainerMove.Source storage, EquipmentContainerMove.Storage returning, boolean hot, boolean cold) { }
    public record Input(FrontierWorldState geometry, ExtractionOwnerState mines, SettlementEconomyState economy, List<Person> people, List<Tool> tools,
            ResourceStockState stock, List<ContainerRecord> stores, SettlementActivityState household,
            Set<Contact> rejected, long tick) { }
    public record Result(Optional<MiningJob> job) { }
    public record Contact(SubjectId actor, SurfaceAnchor origin, SurfaceAnchor station) { }
    public static class Preparation {
        protected final Input input;
        volatile FrontierWorldState latestGeometry;
        FrontierWorldState geometry;
        protected List<Person> people;
        protected List<OwnedMiningWork.Candidate> faces;
        final Map<SubjectId, Tool> toolsById = new HashMap<>();
        protected List<Tool> faceTools;
        MiningProductionRequests.Selection selection;
        protected Map<String, Long> missing = Map.of();
        KnownPedestrianRouteKnowledge knowledge;
        protected int person, tool, face;
        protected String traceGate = "FILTERING", routeReason = "";
        protected String traceSource = "";
        protected int traceBlocked = -1, traceSaved = -1;
        protected boolean traceCold;
        protected long traceProjectWork, traceTargetCell;
        protected boolean tracing() { return false; }
        public Input capture() { return input; }
        public String reason() { return traceGate; }
        public void geometry(FrontierWorldState current) { latestGeometry = current; }
        public Preparation(Input input) {
            this.input = input; geometry = input.geometry(); latestGeometry = geometry;
            input.tools().forEach(tool -> toolsById.put(tool.state().owner().subject(), tool));
        }
        public Optional<Result> advance() {
            var rules = input.geometry().bootstrap().ruleset(); var home = input.mines().owner().subject();
            if (!KnownPedestrianRouteKnowledge.sameGeometryInputs(geometry, latestGeometry)) { geometry = latestGeometry; knowledge = null; }
            if (people == null) {
                people = input.people().stream().filter(value -> OwnedMiningWork.eligible(rules, input.mines(), input.economy(),
                        input.household(), value.authority(), value.hot() || value.cold().isPresent(), input.tick())).sorted(Comparator.comparing(value -> value.authority().owner().subject())).toList();
                if (people.isEmpty() || input.mines().jobs().size() >= rules.labour().entries().get(ResidentWorkKind.EXTRACTION).targetWorkers())
                    return Optional.of(new Result(Optional.empty()));
                if (!people.isEmpty()) missing = input.economy().production().map(SettlementProductionPlan::shortfalls).orElse(Map.of());
                selection = new MiningProductionRequests.Selection(input.stock(), input.mines());
                return Optional.empty();
            }
            if (faces == null) {
                var ordered = selection.advance();
                if (ordered.isEmpty()) { traceGate = "PROJECT_ORDERING"; return Optional.empty(); }
                faces = ordered.orElseThrow();
            }
            if (person >= people.size() || faces.isEmpty() || input.mines().jobs().size() >= rules.labour().entries().get(ResidentWorkKind.EXTRACTION).targetWorkers()) return Optional.of(new Result(Optional.empty()));
            if (face >= faces.size()) { PedestrianRoutePlanning.retireCompletedReadPhase(); person++; tool = 0; face = 0; faceTools = null; knowledge = null; return Optional.empty(); }
            var selected = faces.get(face);
            if (faceTools == null) faceTools = selection.quotedTools(selected).stream().map(toolsById::get).filter(Objects::nonNull).toList();
            if (tool >= faceTools.size()) { traceGate = "QUOTED_TOOLS_EXHAUSTED"; nextFace(); return Optional.empty(); }
            var worker = people.get(person); var source = faceTools.get(tool); var item = source.state();
            if (tracing()) {
                traceSource = selected.source().deposit().site().id().value(); var surface = selected.source().surface().orElse(null);
                traceProjectWork = selected.projectWorkTicks(); traceTargetCell = selected.targetCell();
                traceCold = surface != null && surface.cold(); traceBlocked = surface == null ? -1 : surface.blocked().size(); traceSaved = surface == null ? -1 : surface.saved().size();
            }
            // Planning selects a known destination, not the effect executor.
            if (!selected.source().surface().map(value -> value.permitsCold(selected.source().deposit())
                    || !value.cold() && value.loading().isEmpty()).orElse(worker.hot())) {
                traceGate = "SOURCE_UNAVAILABLE"; nextFace(); return Optional.empty();
            }
            if (!(source.hot() || source.cold()) || item.retired() || item.nativePending() || item.reservation().isPresent()
                    || !(item.item().custody() instanceof InventoryCustody.ContainerSlot slot) || !slot.containerId().equals(source.storage().container().id())
                    || !rules.tools().serviceable(item.item(), selected.cell().definition().toolRequirement())) { traceGate = "TOOL_UNAVAILABLE"; rejectTool(); return Optional.empty(); }
            var sourceUse = selection.bind(worker.authority().profile().orElseThrow(), item.item(), rules,
                    selected.source().deposit().site().id(), selected.cell().id(), selected.targetCell());
            if (sourceUse.isEmpty()) { traceGate = "SOURCE_NOT_ADMITTED"; rejectTool(); return Optional.empty(); }
            var declared = EquipmentSourceAccess.pickup(source.storage(), item.item(), input.geometry().bootstrap());
            if (declared.isEmpty()) { traceGate = "TOOL_SOURCE_UNAVAILABLE"; rejectTool(); return Optional.empty(); }
            var endpoint = declared.orElseThrow(); var returnEndpoint = source.returning().container().storage().orElseThrow().endpoint();
            var returnSlot = slot.containerId().equals(returnEndpoint.containerId()) ? slot : new InventoryCustody.ContainerSlot(returnEndpoint.containerId(), 0);
            if (knowledge == null) {
                var passages = new ArrayList<>(PedestrianLocalDeparture.interiorPassages(geometry, home, worker.body().body().location().supportingSurface()));
                passages.addAll(ShipmentEndpointComposition.passages(geometry, endpoint));
                knowledge = PedestrianLocalDeparture.forOwnedResident(geometry, worker.authority().profile().orElseThrow(), worker.facts(), passages);
            }
            var from = worker.body().body().location().supportingSurface();
            var contacts = EquipmentSourceAccess.pickupContacts(source.storage(), endpoint).stream().filter(knowledge::clearStation)
                    .filter(point -> !input.rejected().contains(new Contact(worker.authority().owner().subject(), from, point))).toList();
            if (contacts.isEmpty()) { traceGate = "NO_TOOL_CONTACT"; rejectTool(); return Optional.empty(); }
            try {
                var route = KnownPedestrianNavigation.approach(knowledge.localPlaceRequest(home, from, contacts, PedestrianRouteExtent.COMPLETE));
                endpoint = endpoint.withStation(route.destination().orElseThrow());
            } catch (KnownPedestrianNavigation.RouteUnavailable wait) { refused("TO_TOOL", wait); return Optional.empty(); }
            var station = selected.cell().workstation();
            if (input.rejected().contains(new Contact(worker.authority().owner().subject(), endpoint.station(), station))) {
                traceGate = "FACE_CONTACT_REFUSED"; nextFace(); return Optional.empty();
            }
            try { reach(knowledge, endpoint.station(), station); }
            catch (KnownPedestrianNavigation.RouteUnavailable wait) { refused("MINE_ACCESS", wait); return Optional.empty(); }
            // The retained job cuts one block. If the familiar return route
            // used it as a step, ask for an actual surviving route. A way that
            // continues over water is only proved up to its shore.
            var removedSupport = new SurfaceAnchor(selected.cell().source());
            try {
                var retreat = reach(knowledge, station, endpoint.station());
                if (retreat.waterCrossing().isPresent() || retreat.route().contains(removedSupport)) {
                    retreat = reach(knowledge.withTaskExclusions(Set.of(removedSupport)), station, endpoint.station());
                    if (retreat.route().contains(removedSupport)) {
                        traceGate = "RETURN_APPROACH_DEPENDS_ON_CUT"; rejectTool(); return Optional.empty();
                    }
                }
            }
            catch (KnownPedestrianNavigation.RouteUnavailable wait) { refused("MINE_RETURN", wait); return Optional.empty(); }
            var proposal = OwnedMiningWork.proposal(rules, input.mines(), worker.authority(), item, selected, sourceUse.orElseThrow(),
                    endpoint, returnEndpoint, returnSlot, from, input.tick());
            traceGate = "WORKER_AND_FACE_SELECTED";
            return Optional.of(new Result(Optional.of(proposal)));
        }
        /** Miners cross water like every other resident: a proved shore handoff is a usable way. */
        private PedestrianRouteResult reach(KnownPedestrianRouteKnowledge map, SurfaceAnchor start, SurfaceAnchor goal) {
            return KnownPedestrianNavigation.approach(map.localPlaceRequest(input.mines().owner().subject(), start, List.of(goal), PedestrianRouteExtent.COMPLETE));
        }
        private void nextFace() { PedestrianRoutePlanning.retireCompletedReadPhase(); face++; tool = 0; faceTools = null; knowledge = null; }
        private void rejectTool() { PedestrianRoutePlanning.retireCompletedReadPhase(); tool++; knowledge = null; }
        private void refused(String leg, KnownPedestrianNavigation.RouteUnavailable wait) {
            traceGate = leg + "_" + wait.status() + (wait.awaitable() ? "_WAIT" : "_TERMINAL");
            routeReason = Objects.toString(wait.getMessage(), ""); if (routeReason.length() > 256) routeReason = routeReason.substring(0, 256);
            if (!wait.awaitable()) rejectTool();
        }
    }

}
