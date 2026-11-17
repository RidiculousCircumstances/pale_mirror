package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.kernel.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.internal.frontier.v3.ownership.PersistentResourceStock;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import static io.farfrontier.palemirror.frontier.v3.model.ownership.ClinicalOwnerState.*;

/** Medical destination policy composes the existing stock cursor and resumable route preparation. */
final class FrontierV3OwnedClinicalPlanning {
    record Input(FrontierWorldState geometry, ClinicalOwnerState clinical, Map<SubjectId, ClinicalWorkReview.Person> people,
            Map<SubjectId, ActorActuationFacts> facts, SettlementEconomyState economy, PersistentResourceStock.Indexed stock, Map<SubjectId, ResourceStockGenesis.Source> sources) { }
    private record Result(Optional<Session> session) { }
    private static final class Plan {
        final Input input; final SubjectId patient, carer, id, account; final Map<SubjectId, Participant> participants = new HashMap<>();
        final SurfaceAnchor patientStation; final ResidentAuthorityChange.Acquire carerAdmission; final PedestrianPreparationWaitIndex.Key key;
        Optional<ActorContainerItemOrder> supply = Optional.empty(); Map<SubjectId, Integer> lots; KnownPedestrianRouteKnowledge knowledge;
        volatile FrontierWorldState geometry, latestGeometry;
        List<SurfaceAnchor> contacts; int contact;
        CompletableFuture<PedestrianRoutePlanning.Prepared<Optional<Result>>> future; boolean waiting;
        Plan(Input input, SubjectId patient, SubjectId carer) {
            this.input = input; geometry = input.geometry(); latestGeometry = geometry; this.patient = patient; this.carer = carer; id = input.clinical().nextSession();
            patientStation = input.people().get(patient).body().body().location().supportingSurface();
            carerAdmission = admit(input, carer, id, false);
            account = new SubjectId("custody:clinical-" + carer.value().replace(':', '-') + "-" + (input.clinical().sequence() + 1));
            key = new PedestrianPreparationWaitIndex.Key(new ScheduledExecutionOwner(ScheduledExecutionOwner.Kind.SETTLEMENT, input.clinical().owner().subject()),
                    new CommandId("clinical-contact:" + id.value().replace(':', '-') + "/" + carer.value().replace(':', '-') + "/" + patient.value().replace(':', '-')));
        }
        Optional<Result> advance(long tick) {
            var latest = latestGeometry;
            if (!KnownPedestrianRouteKnowledge.sameGeometryInputs(geometry, latest)) { geometry = latest; knowledge = null; }
            if (knowledge == null) {
                var passages = passages(input, carer, geometry); passages.addAll(PedestrianLocalDeparture.interiorPassages(geometry, input.clinical().owner().subject(), patientStation));
                knowledge = PedestrianLocalDeparture.forOwnedResident(geometry, input.people().get(carer).authority().profile().orElseThrow(), input.facts().get(carer), passages);
                contacts = StorageInteractionStations.potential(new BlockPosition(patientStation.x(), patientStation.y() + 1, patientStation.z()));
            }
            if (contact >= contacts.size()) return Optional.of(new Result(Optional.empty()));
            var station = contacts.get(contact);
            if (station.equals(patientStation) || station.manhattanDistance(patientStation) > 2 || !knowledge.surfacesAt(station.x(), station.z()).contains(station) || !knowledge.clearStation(station)) { contact++; return Optional.empty(); }
            var origin = supply.map(ActorContainerItemOrder::station).orElse(input.people().get(carer).body().body().location().supportingSurface());
            try { knowledge.plannedBetween(origin, station); }
            catch (KnownPedestrianNavigation.RouteUnavailable unavailable) { if (unavailable.status() == PedestrianRouteResult.Status.NO_PATH) contact++; return Optional.empty(); }
            participants.put(patient, new Participant(Role.PATIENT, admit(input, patient, id, true), patientStation, patientStation, Optional.empty()));
            var returning = input.people().get(carer).body().body().location().supportingSurface();
            participants.put(carer, new Participant(Role.CARER, carerAdmission, station, returning, Optional.empty()));
            var wound = input.clinical().wounds().get(patient); var rules = input.geometry().bootstrap().ruleset().clinical();
            return Optional.of(new Result(Optional.of(new Session(id, participants, patient, carer, Phase.ADMITTING, supply, selectedAccount(), lots, Optional.empty(),
                    WorkProgress.pending(rules.procedureTicks(input.people().get(carer).authority().profile().orElseThrow().capability(HumanCapability.MEDICINE)), tick), wound.harmRevision(), tick))));
        }
        SubjectId carriedAccount;
        SubjectId selectedAccount() { return carriedAccount == null ? account : carriedAccount; }
    }
    private final Runnable ready;
    private final FrontierV3OwnedSupplyPlanning supply;
    private Plan task;
    private int patientCursor, carerCursor;
    private long retryAfter;
    private String gate = "IDLE";
    private Object observedGeometry;
    private long geometryPublications;
    String gate() { return gate; }
    Map<String, Object> observation() { return Map.of("patient", task == null ? "" : task.patient.value(), "carer", task == null ? "" : task.carer.value(),
            "contactCursor", task == null ? -1 : task.contact, "geometryPublications", geometryPublications, "contactPending", task != null && task.future != null); }
    FrontierV3OwnedClinicalPlanning(Runnable ready) { this.ready = ready; supply = new FrontierV3OwnedSupplyPlanning(ready); }
    Optional<Session> advance(FrontierV3ResidentEnvironment environment, Input input, long tick) {
        if (observedGeometry != input.geometry().navigationGeometry()) { observedGeometry = input.geometry().navigationGeometry(); geometryPublications++; }
        if (task != null && !current(task, input)) { gate = "SELECTED_PAIR_CHANGED"; clear(); }
        if (tick < retryAfter) { gate = "WAITING_RETRY"; return Optional.empty(); }
        if (task == null) {
            var patients = input.clinical().wounds().values().stream().filter(wound -> wound.untreated() > 0 && input.people().get(wound.actor()).alive())
                    .sorted(Comparator.comparingLong(io.farfrontier.palemirror.frontier.v3.model.clinical.ClinicalWound::observedHealth).thenComparing(io.farfrontier.palemirror.frontier.v3.model.clinical.ClinicalWound::actor))
                    .map(io.farfrontier.palemirror.frontier.v3.model.clinical.ClinicalWound::actor).toList();
            var carers = input.people().entrySet().stream().filter(entry -> entry.getValue().alive() && input.economy().permissions().permits(ResidentWorkKind.MEDICAL, entry.getKey())
                    && entry.getValue().authority().current().isEmpty() && entry.getValue().authority().pending().isEmpty() && entry.getValue().authority().continuations().isEmpty()
                    && entry.getValue().body().travel().isEmpty() && input.facts().containsKey(entry.getKey())).map(Map.Entry::getKey).sorted().toList();
            if (patients.isEmpty() || carers.isEmpty() || patientCursor >= patients.size()) { gate = patients.isEmpty() ? "NO_PATIENT" : carers.isEmpty() ? "NO_AVAILABLE_MEDIC" : "ROUND_COMPLETE"; patientCursor = 0;
                    carerCursor = 0; retryAfter = tick + 40; return Optional.empty(); }
            if (carerCursor >= carers.size()) { patientCursor++; carerCursor = 0; return Optional.empty(); }
            var patient = patients.get(patientCursor); var carer = carers.get(carerCursor++); var person = input.people().get(patient);
            if (patient.equals(carer) || person.authority().pending().isPresent() || person.body().travel().isPresent()
                    || person.authority().current().filter(grant -> grant.request().activity().interruption() != ActorActivityCapability.Interruption.RETAIN_CONTINUATION).isPresent()) return Optional.empty();
            task = new Plan(input, patient, carer);
        }
        var plan = task;
        plan.latestGeometry = input.geometry();
        if (plan.lots == null) {
            var carried = ActorCarriedResources.accounts(input.stock().state().resources(), plan.carer).stream().filter(account -> account.claimQuantities().isEmpty())
                    .filter(account -> account.lotQuantities().keySet().stream().anyMatch(lot -> {
                        var value = input.stock().state().resources().lots().get(lot); return value.economicOwnerId().equals(input.clinical().owner().subject()) && value.itemKind().equals(input.geometry().bootstrap().ruleset().clinical().bandage());
                    })).sorted(Comparator.comparing(CustodyAccount::id)).findFirst();
            if (carried.isPresent()) {
                var account = carried.orElseThrow(); var lot = account.lotQuantities().keySet().stream().sorted().filter(id ->
                        input.stock().state().resources().lots().get(id).itemKind().equals(input.geometry().bootstrap().ruleset().clinical().bandage())).findFirst().orElseThrow();
                plan.carriedAccount = account.id(); plan.lots = Map.of(lot, 1);
            } else {
                var selected = supply.advance(environment, new FrontierV3OwnedSupplyPlanning.Input(plan.input.geometry(), input.clinical().owner().subject(), plan.carerAdmission.successor(), 1, 1,
                        plan.account, input.geometry().bootstrap().ruleset().clinical().bandage(), plan.input.facts().get(plan.carer), input.stock(), input.sources(),
                        current -> PedestrianLocalDeparture.forOwnedResident(current, plan.input.people().get(plan.carer).authority().profile().orElseThrow(),
                            plan.input.facts().get(plan.carer), passages(plan.input, plan.carer, current)),
                        1, 1, Set.of(), Optional.empty()), tick);
                gate = selected.gate();
                if (selected.selected().isEmpty()) { if (selected.gate().equals("NO_REACHABLE_STOCK_SOURCE") || selected.gate().equals("NO_STOCK_POCKET")) clear(); return Optional.empty(); }
                plan.supply = Optional.of(selected.selected().orElseThrow().order()); plan.lots = ((ActorContainerItemOrder.Portion.Fungible) plan.supply.orElseThrow().portion()).lotQuantities();
            }
        }
        gate = "CONTACT_ROUTE";
        if (plan.waiting && !FrontierV3ResidentNavigation.nativeReady(plan.key)
                && KnownPedestrianRouteKnowledge.sameGeometryInputs(plan.geometry, plan.latestGeometry)) { gate = "WAITING_CONTACT_GEOMETRY"; return Optional.empty(); }
        plan.waiting = false;
        if (plan.future != null) {
            if (!plan.future.isDone()) return Optional.empty(); var result = plan.future.join(); plan.future = null;
            if (result.observation().result().isPresent()) { var answer = result.observation().result().orElseThrow(); gate = answer.session().isPresent() ? "OFFERED" : "NO_CONTACT_ROUTE"; clear(); return answer.session(); }
            plan.waiting = true; FrontierV3ResidentNavigation.awaitNative(plan.key, result, ready); return Optional.empty();
        }
        var view = PedestrianRoutePlanning.readView(); var reads = FrontierV3ResidentNavigation.nativeReads(plan.key);
        environment.<PedestrianRoutePlanning.Prepared<Optional<Result>>>prepareOwnerSlices(plan.key.owner(), ScheduledExecutionUrgency.ORDINARY, () -> {
            var step = PedestrianRoutePlanning.prepare(view, reads, () -> FrontierWorldState.duringUnpublishedTransition(() -> ImmutablePlanningScope.within(() -> plan.advance(tick))));
            return step.observation().result().isPresent() || !step.observation().requests().isEmpty() ? Optional.of(step) : Optional.empty();
        }).ifPresent(future -> { plan.future = future; future.whenComplete((ignored, error) -> ready.run()); });
        return Optional.empty();
    }
    private static boolean current(Plan plan, Input actual) {
        // Native geometry observations advance while this preparation is waiting
        // for its own reads. They are not a new patient, carer or grant. Keep the
        // cursor; actual movement/contact is checked against current geometry.
        if (!actual.clinical().owner().equals(plan.input.clinical().owner()) || actual.clinical().session().isPresent()
                || actual.clinical().sequence() != plan.input.clinical().sequence()) return false;
        for (var actor : List.of(plan.patient, plan.carer)) {
            var before = plan.input.people().get(actor); var now = actual.people().get(actor);
            if (!before.authority().equals(now.authority()) || !before.body().body().location().supportingSurface().equals(now.body().body().location().supportingSurface()) || !now.alive()) return false;
        }
        var wound = actual.clinical().wounds().get(plan.patient);
        return wound != null && wound.harmRevision() == plan.input.clinical().wounds().get(plan.patient).harmRevision();
    }
    static List<KnownPedestrianRouteKnowledge.SettlementPassage> passages(Input input, SubjectId actor, FrontierWorldState current) {
        var result = new ArrayList<>(PedestrianLocalDeparture.interiorPassages(current, input.clinical().owner().subject(), input.people().get(actor).body().body().location().supportingSurface()));
        input.sources().values().stream().filter(value -> value.container().storage().isPresent()).forEach(value -> result.addAll(ShipmentEndpointComposition.passages(current, value.container().storage().orElseThrow().endpoint())));
        return result;
    }
    private static ResidentAuthorityChange.Acquire admit(Input input, SubjectId actor, SubjectId id, boolean patient) {
        var authority = input.people().get(actor).authority();
        return new ResidentAuthorityChange.Acquire(authority.owner(), new OwnerOperationId(input.clinical().owner(), OwnerOperationId.Kind.ACTIVITY_ACQUIRE,
                authority.acceptedSequences().getOrDefault(input.clinical().owner(), 0L) + 1), authority.generation(), authority.current().map(ResidentAuthorityState.Grant::execution),
                new ResidentAuthorityChange.Activity(ActorActivityKind.CLINICAL_CARE, id, ActorActivityCapability.Interruption.RETAIN_CONTINUATION),
                patient && authority.current().isPresent() ? ResidentAuthorityChange.Admission.SUSPEND : ResidentAuthorityChange.Admission.VACANT, Optional.empty());
    }
    void clear() { supply.clear(); var previous = task; task = null; if (previous != null) { if (previous.future != null) previous.future.cancel(false); FrontierV3ResidentNavigation.releaseNative(previous.key); } }
}
