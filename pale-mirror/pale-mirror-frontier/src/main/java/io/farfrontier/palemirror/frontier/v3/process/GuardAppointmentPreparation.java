package io.farfrontier.palemirror.frontier.v3.process;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.combat.CombatMethod;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.kernel.PreparationSliceBudget;
import java.util.*;

/** One bounded appointment choice. Remaining vacancies retain the due review;
 * unsupported work-family opportunities stay with the explicit migration fallback. */
final class GuardAppointmentPreparation {
    /** Ranking is prepared once. Publication checks local facts rather than
     * sorting the workforce or rediscovering higher-priority opportunities. */
    private record Candidates(List<ResidentProfile> ordered, Map<SubjectId, Integer> priorities) {
        static Candidates capture(FrontierWorldState state, SubjectId home) {
            var permissions = SettlementWorkPolicy.permissions(state, home);
            var priorities = new HashMap<SubjectId, Integer>();
            var ordered = new ArrayList<ResidentProfile>();
            for (var id : permissions.workers(ResidentWorkKind.GUARD)) {
                var profile = state.humanPopulation().resident(id);
                if (profile == null || !profile.settlementId().equals(home))
                    throw new IllegalArgumentException("guard authorization references a missing or foreign resident");
                ordered.add(profile); priorities.put(id, permissions.priority(ResidentWorkKind.GUARD, id));
            }
            ordered.sort(Comparator.comparingInt((ResidentProfile profile) -> priorities.get(profile.id()))
                    .thenComparing(Comparator.comparingInt((ResidentProfile profile) -> profile.capability(HumanCapability.SECURITY)).reversed())
                    .thenComparing(ResidentProfile::id));
            return new Candidates(List.copyOf(ordered), Map.copyOf(priorities));
        }
        boolean current(FrontierWorldState state, SubjectId home) {
            var permissions = SettlementWorkPolicy.permissions(state, home);
            return priorities.keySet().equals(permissions.workers(ResidentWorkKind.GUARD))
                    && ordered.stream().allMatch(profile -> profile.equals(state.humanPopulation().resident(profile.id()))
                        && priorities.get(profile.id()) == permissions.priority(ResidentWorkKind.GUARD, profile.id()));
        }
    }
    private record EquipmentRefusal(ResidentProfile resident, ActorPreparationInputs actor,
            ResidentWorkSelection.Preference preference, ResidentActivityCoordinator.OrdinaryWorkRead admission,
            List<CombatMethod> methods, List<java.util.function.BiPredicate<FrontierWorldState, Set<SubjectId>>> sources,
            Set<SubjectId> wakeKeys) {
        EquipmentRefusal { methods = List.copyOf(methods); sources = List.copyOf(sources); wakeKeys = Set.copyOf(wakeKeys); }
        boolean current(FrontierWorldState state, int target, long now) {
            return resident.equals(state.humanPopulation().resident(resident.id()))
                    && actor.equals(ActorPreparationInputs.capture(state, resident.id()))
                    && ResidentWorkComposition.SELECTION.admissible(state, resident, ResidentWorkKind.GUARD, HumanCapability.SECURITY, now)
                    && admission.current(state, now) && preference.current(state, now)
                    && methods.equals(GuardEquipment.vacancies(state, resident.settlementId(), target))
                    && sources.stream().allMatch(proof -> proof.test(state, WorkEquipmentClaimComposition.reserved(state)));
        }
        long recheckAt() { return Math.min(admission.recheckAt(), preference.recheckAt().orElse(Long.MAX_VALUE)); }
    }
    record Absence(FrontierBootstrap bootstrap, SubjectId home, Candidates candidates, List<ResidentProfile> unavailable,
            List<ResidentWorkSelection.Preference> preferredElsewhere, List<ResidentActivityCoordinator.OrdinaryWorkRead> selfCare,
            List<EquipmentRefusal> equipmentRefusals, int staffingTarget, long at, long recheckAt) {
        Absence {
            unavailable = List.copyOf(unavailable); preferredElsewhere = List.copyOf(preferredElsewhere); selfCare = List.copyOf(selfCare);
            equipmentRefusals = List.copyOf(equipmentRefusals);
        }
        boolean current(FrontierWorldState state, long now) {
            return state.bootstrap() == bootstrap && now >= at && now < recheckAt
                    && refusalsCurrent(state, home, candidates, unavailable, preferredElsewhere, selfCare, now)
                    && equipmentRefusals.stream().allMatch(proof -> proof.current(state, staffingTarget, now));
        }
    }
    private static boolean refusalsCurrent(FrontierWorldState state, SubjectId home, Candidates candidates,
            List<ResidentProfile> unavailable, List<ResidentWorkSelection.Preference> preferredElsewhere,
            List<ResidentActivityCoordinator.OrdinaryWorkRead> selfCare, long now) {
        return candidates.current(state, home)
                && unavailable.stream().allMatch(profile -> !ResidentWorkComposition.SELECTION.admissible(state, profile,
                    ResidentWorkKind.GUARD, HumanCapability.SECURITY, now))
                && preferredElsewhere.stream().allMatch(proof -> proof.current(state, now))
                && selfCare.stream().allMatch(proof -> proof.current(state, now));
    }
    record Result(FrontierBootstrap bootstrap, ResidentProfile resident, ActorPreparationInputs actor,
            ResidentWorkSelection.Preference preference, int staffingTarget, List<CombatMethod> methods,
            List<java.util.function.BiPredicate<FrontierWorldState, Set<SubjectId>>> sources,
            Candidates candidates, List<ResidentProfile> unavailable, List<ResidentWorkSelection.Preference> preferredElsewhere,
            ResidentActivityCoordinator.OrdinaryWorkRead admission, List<ResidentActivityCoordinator.OrdinaryWorkRead> selfCare,
            List<EquipmentRefusal> equipmentRefusals, Optional<GuardDuty> duty, Set<SubjectId> wakeKeys) {
        Result {
            methods = List.copyOf(methods); sources = List.copyOf(sources); wakeKeys = Set.copyOf(wakeKeys);
            unavailable = List.copyOf(unavailable); preferredElsewhere = List.copyOf(preferredElsewhere);
            selfCare = List.copyOf(selfCare);
            equipmentRefusals = List.copyOf(equipmentRefusals);
            if (staffingTarget < 0 || staffingTarget > GuardEquipment.staffingLimit(bootstrap.ruleset()))
                throw new IllegalArgumentException("invalid prepared guard staffing target");
            if (!actor.actorId().equals(resident.id()) || !preference.residentId().equals(resident.id())
                    || preference.requested() != ResidentWorkKind.GUARD || !preference.preferred())
                throw new IllegalArgumentException("guard appointment lost its declared resident, preference or method");
            if (duty.isPresent()) {
                var value = duty.orElseThrow();
                if (!value.execution().actorId().equals(resident.id()) || !value.home().equals(resident.settlementId())
                        || !methods.contains(value.method()))
                    throw new IllegalArgumentException("guard appointment lost its declared duty method or worker");
            }
        }
        boolean current(FrontierWorldState state, long now) {
            return state.bootstrap() == bootstrap && resident.equals(state.humanPopulation().resident(resident.id()))
                    && actor.equals(ActorPreparationInputs.capture(state, resident.id()))
                    && ResidentWorkComposition.SELECTION.admissible(state, resident, ResidentWorkKind.GUARD, HumanCapability.SECURITY, now)
                    && admission.current(state, now) && preference.current(state, now)
                    && refusalsCurrent(state, resident.settlementId(), candidates, unavailable, preferredElsewhere, selfCare, now)
                    && equipmentRefusals.stream().allMatch(proof -> proof.current(state, staffingTarget, now))
                    && methods.equals(GuardEquipment.vacancies(state, resident.settlementId(), staffingTarget))
                    && sources.stream().allMatch(source -> source.test(state, WorkEquipmentClaimComposition.reserved(state)));
        }
        boolean waiting() { return duty.isEmpty(); }
        long recheckAt(FrontierWorldState state, long now) {
            return Math.min(equipmentRefusals.stream().mapToLong(EquipmentRefusal::recheckAt).min().orElse(Long.MAX_VALUE),
                    Math.min(Math.min(admission.recheckAt(), selfCare.stream().mapToLong(ResidentActivityCoordinator.OrdinaryWorkRead::recheckAt).min().orElse(Long.MAX_VALUE)),
                    Math.min(preference.recheckAt().orElse(Long.MAX_VALUE), preferredElsewhere.stream()
                        .flatMap(proof -> proof.recheckAt().stream()).min(Long::compareTo).orElse(Long.MAX_VALUE))));
        }
    }
    private final FrontierWorldState snapshot;
    private final SubjectId home;
    private final long at;
    private final int staffingTarget;
    private boolean finished;
    private Candidates candidates;
    private int candidate;
    private final List<ResidentProfile> unavailable = new ArrayList<>();
    private final List<ResidentWorkSelection.Preference> preferredElsewhere = new ArrayList<>();
    private final List<ResidentActivityCoordinator.OrdinaryWorkRead> selfCare = new ArrayList<>();
    private final List<EquipmentRefusal> equipmentRefusals = new ArrayList<>();
    private final Set<SubjectId> equipmentWakeKeys = new HashSet<>();
    private ResidentProfile resident;
    private ActorPreparationInputs actor;
    private ResidentWorkSelection.Preference preference;
    private ResidentActivityCoordinator.OrdinaryWorkRead admission;
    private ResidentProfile assessing;
    private ResidentActivityCoordinator.OrdinaryWorkRead proposedAdmission;
    private ResidentWorkSelection.PreferencePreparation choosing;
    private List<CombatMethod> methods;
    private int method;
    private WorkEquipmentSelection.Search search;
    private final List<java.util.function.BiPredicate<FrontierWorldState, Set<SubjectId>>> prior = new ArrayList<>();
    private Result result;
    private Absence absence;
    GuardAppointmentPreparation(FrontierWorldState snapshot, SubjectId home, long at, int staffingTarget) {
        this.snapshot = snapshot; this.home = home; this.at = at; this.staffingTarget = staffingTarget;
    }
    boolean advance() {
        if (finished) return true;
        result = null;
        if (candidates == null) candidates = Candidates.capture(snapshot, home);
        if (resident == null) {
            var budget = PreparationSliceBudget.bounded(8);
            while (candidate < candidates.ordered().size()) {
                if (choosing == null) {
                    if (!budget.tryAcquire()) return false;
                    assessing = candidates.ordered().get(candidate);
                    if (!ResidentWorkComposition.SELECTION.admissible(snapshot, assessing, ResidentWorkKind.GUARD, HumanCapability.SECURITY, at)) {
                        unavailable.add(assessing); candidate++; continue;
                    }
                    proposedAdmission = ResidentActivityCoordinator.readOrdinaryWork(snapshot, assessing, at);
                    if (!proposedAdmission.allowed()) { selfCare.add(proposedAdmission); candidate++; continue; }
                    choosing = ResidentWorkComposition.SELECTION.preparePreference(snapshot, assessing, ResidentWorkKind.GUARD, at);
                    return false;
                }
                if (!choosing.advance(budget)) return false;
                var read = choosing.result();
                if (read.isEmpty()) { finished = true; return true; }
                if (!read.orElseThrow().preferred()) { preferredElsewhere.add(read.orElseThrow()); choosing = null; candidate++; continue; }
                resident = assessing; preference = read.orElseThrow(); admission = proposedAdmission; actor = ActorPreparationInputs.capture(snapshot, resident.id());
                methods = GuardEquipment.vacancies(snapshot, home, staffingTarget);
                return false;
            }
            if (candidate >= candidates.ordered().size()) {
                finished = true;
                long boundary = Math.min(snapshot.humanPopulation().schedule(home).nextWindowBoundaryAfter(at),
                        Math.min(preferredElsewhere.stream().flatMap(proof -> proof.recheckAt().stream()).min(Long::compareTo).orElse(Long.MAX_VALUE),
                            selfCare.stream().mapToLong(ResidentActivityCoordinator.OrdinaryWorkRead::recheckAt).min().orElse(Long.MAX_VALUE)));
                boundary = Math.min(boundary, equipmentRefusals.stream().mapToLong(EquipmentRefusal::recheckAt).min().orElse(Long.MAX_VALUE));
                absence = new Absence(snapshot.bootstrap(), home, candidates, unavailable, preferredElsewhere, selfCare,
                        equipmentRefusals, staffingTarget, at, boundary);
            }
            return finished;
        }
        if (method >= methods.size()) { refuseEquipment(); return false; }
        if (search == null) search = WorkEquipmentSelection.search(snapshot, home, resident.id(),
                GuardEquipment.requirements(methods.get(method)), WorkEquipmentClaimComposition.reserved(snapshot));
        if (!search.advance(8)) return false;
        equipmentWakeKeys.addAll(search.wakeKeys());
        var proofs = new ArrayList<>(prior); proofs.add(search.proof());
        var wake = new HashSet<>(search.wakeKeys()); wake.add(home); wake.add(resident.id());
        candidates.ordered().forEach(profile -> wake.add(profile.id()));
        unavailable.forEach(profile -> wake.add(profile.id()));
        preferredElsewhere.forEach(proof -> wake.add(proof.residentId()));
        wake.addAll(admission.wakeKeys()); selfCare.forEach(proof -> wake.addAll(proof.wakeKeys()));
        equipmentRefusals.forEach(proof -> wake.addAll(proof.wakeKeys()));
        if (search.waiting()) {
            result = new Result(snapshot.bootstrap(), resident, actor, preference, staffingTarget, methods, proofs,
                    candidates, unavailable, preferredElsewhere, admission, selfCare, equipmentRefusals, Optional.empty(), wake);
            return true;
        }
        var selected = search.selection();
        if (selected.isPresent()) {
            var choice = selected.orElseThrow();
            var id = new SubjectId("guard-duty:" + resident.id().value().replace(':', '-'));
            var execution = snapshot.actorExecutions().next(resident.id(), ActorActivityKind.GUARD, id);
            var duty = new GuardDuty(id, home, execution, choice.item().id(), choice.source(), GuardDuty.Phase.EQUIPPING, 1, methods.get(method));
            result = new Result(snapshot.bootstrap(), resident, actor, preference, staffingTarget, methods, proofs,
                    candidates, unavailable, preferredElsewhere, admission, selfCare, equipmentRefusals, Optional.of(duty), wake);
            finished = true; return true;
        }
        prior.add(search.proof()); search = null; method++;
        if (method >= methods.size()) refuseEquipment();
        return false;
    }
    /** Completed no-path alternatives belong to this candidate. Keep their
     * proofs before trying the next worker; never turn exhaustion into an exact
     * main-thread rerun of the whole appointment search. */
    private void refuseEquipment() {
        equipmentRefusals.add(new EquipmentRefusal(resident, actor, preference, admission, methods, prior, equipmentWakeKeys));
        resident = null; actor = null; preference = null; admission = null; choosing = null;
        methods = null; method = 0; search = null; prior.clear(); equipmentWakeKeys.clear(); candidate++;
    }
    Optional<Result> result() { return Optional.ofNullable(result); }
    Optional<Absence> absence() { return Optional.ofNullable(absence); }
}
