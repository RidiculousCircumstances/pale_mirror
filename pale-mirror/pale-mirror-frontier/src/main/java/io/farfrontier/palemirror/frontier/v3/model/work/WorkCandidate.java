package io.farfrontier.palemirror.frontier.v3.model.work;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import java.util.*;

/** A resident who may take work now. Priorities come from the settlement's planner: a smaller number goes first
 * and a missing kind is forbidden. A resident at work declares its urgency and yields only to more urgent work. */
public record WorkCandidate(SubjectId resident, SurfaceAnchor at, Map<ResidentWorkKind, Integer> priorities,
                            Map<HumanCapability, Integer> skills, Optional<String> held, Optional<WorkOffer.Urgency> engaged,
                            double blocksPerTick) {
    public WorkCandidate {
        Objects.requireNonNull(resident);
        Objects.requireNonNull(at);
        priorities = Map.copyOf(priorities);
        skills = Map.copyOf(skills);
        Objects.requireNonNull(held);
        Objects.requireNonNull(engaged);
        if (!(blocksPerTick > 0)) throw new IllegalArgumentException("a worker needs a walking pace");
    }

    boolean able(WorkOffer offer) { return priorities.containsKey(offer.kind()) && skills.getOrDefault(offer.capability(), 0) > 0; }

    /** Walking time to the first portion, by way of the tool store when the needed tool is not in hand. */
    long approachTicks(WorkOffer offer) {
        var tool = offer.tool().filter(needed -> !held.equals(Optional.of(needed.kind())));
        long blocks = tool.map(needed -> Math.addExact(at.manhattanDistance(needed.store()), needed.store().manhattanDistance(offer.place())))
                .orElseGet(() -> at.manhattanDistance(offer.place()));
        return (long) Math.ceil(blocks / blocksPerTick);
    }
}
