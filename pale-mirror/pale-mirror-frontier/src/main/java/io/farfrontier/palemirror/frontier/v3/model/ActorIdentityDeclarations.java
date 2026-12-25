package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import java.util.Map;
import java.util.Set;

/** Validates declared identity against its authoritative producer roster; supplies no missing kind. */
final class ActorIdentityDeclarations {
    private record ProducerRoster(FrontierBootstrap bootstrap, Object spawned, Object people, Object assets,
                                  Set<SubjectId> bioforms, Set<SubjectId> residents, Set<SubjectId> animals,
                                  Set<SubjectId> expected) { }
    // One bounded immutable derived view. Position, nutrition and activity changes are not births.
    private static volatile ProducerRoster cached;
    private static final ImmutableRegistryView<SubjectId, ActorLocation, ActorKind> KINDS =
            new ImmutableRegistryView<>(SimulationCapacity.MAX_ACTORS, 4);
    static Map<SubjectId, ActorKind> declaredKinds(FrontierBootstrap bootstrap, Map<SubjectId, ActorLocation> actors) {
        if (ImmutableInvariantCheck.fullAudit()) return KINDS.project(bootstrap, actors, (before, after) -> false, (id, actor) -> checkedKind(id,actor));
        return KINDS.project(bootstrap, actors, (id, actor) -> checkedKind(id,actor));
    }
    private static ActorKind checkedKind(SubjectId actor,ActorLocation location) {
        if(location.departurePose().filter(pose->!pose.body().actorId().equals(actor)).isPresent())
            throw new IllegalArgumentException("departure pose has a foreign actor declaration");
        return location.kind();
    }
    private static final ImmutableGroupView<SubjectId, ActorKind, ActorKind> KIND_MEMBERS = new ImmutableGroupView<>();
    /** Read-only candidates from the actor's explicit kind; no type or owner is inferred. */
    static java.util.List<SubjectId> actorsOfKind(FrontierBootstrap bootstrap, Map<SubjectId, ActorLocation> actors, ActorKind kind) {
        return KIND_MEMBERS.keys(bootstrap, declaredKinds(bootstrap, actors), java.util.Set::of, kind);
    }
    private static final ImmutableRegistryView<SubjectId, ActorLocation, ActorLifeStatus> LIFE_STATUSES =
            new ImmutableRegistryView<>(SimulationCapacity.MAX_ACTORS, 4);
    static Map<SubjectId, ActorLifeStatus> lifeStatuses(FrontierBootstrap bootstrap, Map<SubjectId, ActorLocation> actors) {
        if (ImmutableInvariantCheck.fullAudit()) return LIFE_STATUSES.project(bootstrap, actors,
                (before, after) -> false, (id, actor) -> actor.condition().status());
        return LIFE_STATUSES.project(bootstrap, actors, (id, actor) -> actor.condition().status());
    }
    private static final ImmutableReferenceIndex.Source<Map<SubjectId, ActorKind>, SubjectId, ActorKind> EXECUTION_ACTORS =
            new ImmutableReferenceIndex.Source<>(kinds -> kinds, (before, after) -> (before == null) == (after == null));
    private static final ImmutableReferenceIndex<Map<SubjectId, ActorKind>, SubjectId,
            io.farfrontier.palemirror.frontier.v3.model.execution.ActorExecution> EXECUTION_REFERENCES = new ImmutableReferenceIndex<>(
            SimulationCapacity.MAX_ACTORS, 1, java.util.List.of(EXECUTION_ACTORS),
            (kinds, execution) -> java.util.List.of(EXECUTION_ACTORS.at(execution.actorId())), (kinds, actor, execution) -> {
                if (!kinds.containsKey(actor)) throw new IllegalArgumentException("execution names unknown actor");
            });
    static void validateExecutions(FrontierBootstrap bootstrap, Map<SubjectId, ActorLocation> actors,
            io.farfrontier.palemirror.frontier.v3.model.execution.ActorExecutionState executions) {
        var kinds = declaredKinds(bootstrap, actors);
        EXECUTION_REFERENCES.validate(bootstrap, executions.actors(), kinds);
    }
    private static final ImmutableInvariantCheck<Set<SubjectId>> CHECK = new ImmutableInvariantCheck<>();
    private ActorIdentityDeclarations() { }
    static Set<SubjectId> validate(FrontierBootstrap bootstrap, HiveColony hive, HumanPopulation people,
                                  Map<SubjectId, ActorLocation> actors,
                                  io.farfrontier.palemirror.frontier.v3.model.expedition.TransportFleet fleet) {
        var kinds = declaredKinds(bootstrap, actors);
        return CHECK.value(() -> validateCurrent(bootstrap, hive, people, kinds, fleet),
                bootstrap, hive.spawnedBioforms(), people.residents(), kinds, fleet.assets());
    }
    private static Set<SubjectId> validateCurrent(FrontierBootstrap bootstrap, HiveColony hive, HumanPopulation people,
                                  Map<SubjectId, ActorKind> kinds,
                                  io.farfrontier.palemirror.frontier.v3.model.expedition.TransportFleet fleet) {
        var roster = cached;
        if (roster == null || roster.bootstrap() != bootstrap || roster.spawned() != hive.spawnedBioforms()
                || roster.people() != people.residents() || roster.assets() != fleet.assets()) {
            var bioforms = FrontierWorldStateSupport.bioformIds(bootstrap);
            bioforms.addAll(hive.spawnedBioforms().keySet());
            var residents = people.residentIds();
            var animals = fleet.assets().keySet();
            var expected = new java.util.HashSet<>(bioforms); expected.addAll(residents); expected.addAll(animals);
            roster = new ProducerRoster(bootstrap, hive.spawnedBioforms(), people.residents(), fleet.assets(),
                    ImmutableLookupSet.copyOf(bioforms), ImmutableLookupSet.copyOf(residents), ImmutableLookupSet.copyOf(animals), ImmutableLookupSet.copyOf(expected));
            cached = roster;
        }
        var bioforms = roster.bioforms(); var residents = roster.residents(); var animals = roster.animals();
        var expected = roster.expected();
        if ((long) residents.size() + bioforms.size() + animals.size() != expected.size())
            throw new IllegalArgumentException("actor identity has competing producer declarations");
        if (!expected.equals(kinds.keySet()))
            throw new IllegalArgumentException("actor location index must own every and only canonical actor");
        for (var entry : kinds.entrySet()) {
            boolean declared = switch (entry.getValue()) {
                case RESIDENT -> residents.contains(entry.getKey());
                case BIOFORM -> bioforms.contains(entry.getKey());
                case PACK_ANIMAL -> animals.contains(entry.getKey());
            };
            if (!declared)
                throw new IllegalArgumentException("declared actor kind mismatches its exact producer roster");
        }
        return expected;
    }
}
