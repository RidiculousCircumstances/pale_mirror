package io.farfrontier.palemirror.frontier.v3.process;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.combat.CombatMethod;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import java.util.*;

/** One bounded appointment choice. Remaining vacancies retain the due review;
 * unsupported opportunity/food proofs stay with the explicit migration fallback. */
final class GuardAppointmentPreparation {
    record Result(FrontierBootstrap bootstrap, ResidentProfile resident, ActorPreparationInputs actor,
            ResidentWorkSelection.Preference preference, int staffingTarget, List<CombatMethod> methods,
            List<java.util.function.BiPredicate<FrontierWorldState, Set<SubjectId>>> sources,
            Optional<GuardDuty> duty, Set<SubjectId> wakeKeys) {
        Result {
            methods = List.copyOf(methods); sources = List.copyOf(sources); wakeKeys = Set.copyOf(wakeKeys);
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
                    && nourished(state, resident, now) && preference.current(state, now)
                    && methods.equals(GuardEquipment.vacancies(state, resident.settlementId(), staffingTarget))
                    && sources.stream().allMatch(source -> source.test(state, WorkEquipmentClaimComposition.reserved(state)));
        }
        boolean waiting() { return duty.isEmpty(); }
        long recheckAt(FrontierWorldState state, long now) {
            return Math.min(ResidentActivityCoordinator.nourishedWorkRecheckAt(state, resident.id(), now),
                    preference.recheckAt().orElse(Long.MAX_VALUE));
        }
    }
    private final FrontierWorldState snapshot;
    private final SubjectId home;
    private final long at;
    private final int staffingTarget;
    private boolean initialized, finished;
    private ResidentProfile resident;
    private ActorPreparationInputs actor;
    private ResidentWorkSelection.Preference preference;
    private List<CombatMethod> methods;
    private int method;
    private WorkEquipmentSelection.Search search;
    private final List<java.util.function.BiPredicate<FrontierWorldState, Set<SubjectId>>> prior = new ArrayList<>();
    private Result result;
    GuardAppointmentPreparation(FrontierWorldState snapshot, SubjectId home, long at, int staffingTarget) {
        this.snapshot = snapshot; this.home = home; this.at = at; this.staffingTarget = staffingTarget;
    }
    boolean advance() {
        if (finished) return true;
        result = null;
        if (!initialized) {
            initialized = true;
            var candidates = SettlementWorkforce.candidates(snapshot, home, ResidentWorkKind.GUARD, HumanCapability.SECURITY);
            if (candidates.isEmpty()) { finished = true; return true; }
            resident = candidates.getFirst();
            if (!ResidentWorkComposition.SELECTION.admissible(snapshot, resident, ResidentWorkKind.GUARD, HumanCapability.SECURITY, at)
                    || !nourished(snapshot, resident, at)) { finished = true; return true; }
            var read = ResidentWorkComposition.SELECTION.readPreference(snapshot, resident, ResidentWorkKind.GUARD, at);
            if (read.isEmpty() || !read.orElseThrow().preferred()) { finished = true; return true; }
            preference = read.orElseThrow(); actor = ActorPreparationInputs.capture(snapshot, resident.id());
            methods = GuardEquipment.vacancies(snapshot, home, staffingTarget);
        }
        if (method >= methods.size()) { finished = true; return true; }
        if (search == null) search = WorkEquipmentSelection.search(snapshot, home, resident.id(),
                GuardEquipment.requirements(methods.get(method)), WorkEquipmentClaimComposition.reserved(snapshot));
        if (!search.advance(8)) return false;
        var proofs = new ArrayList<>(prior); proofs.add(search.proof());
        var wake = new HashSet<>(search.wakeKeys()); wake.add(home); wake.add(resident.id());
        if (search.waiting()) {
            result = new Result(snapshot.bootstrap(), resident, actor, preference, staffingTarget, methods, proofs, Optional.empty(), wake);
            return true;
        }
        var selected = search.selection();
        if (selected.isPresent()) {
            var choice = selected.orElseThrow();
            var id = new SubjectId("guard-duty:" + resident.id().value().replace(':', '-'));
            var execution = snapshot.actorExecutions().next(resident.id(), ActorActivityKind.GUARD, id);
            var duty = new GuardDuty(id, home, execution, choice.item().id(), choice.source(), GuardDuty.Phase.EQUIPPING, 1, methods.get(method));
            result = new Result(snapshot.bootstrap(), resident, actor, preference, staffingTarget, methods, proofs, Optional.of(duty), wake);
            finished = true; return true;
        }
        prior.add(search.proof()); search = null; method++;
        if (method >= methods.size()) finished = true;
        return finished;
    }
    Optional<Result> result() { return Optional.ofNullable(result); }
    private static boolean nourished(FrontierWorldState state, ResidentProfile resident, long tick) {
        return ResidentActivityCoordinator.mayStartNourishedWork(state, resident.id(), tick);
    }
}
