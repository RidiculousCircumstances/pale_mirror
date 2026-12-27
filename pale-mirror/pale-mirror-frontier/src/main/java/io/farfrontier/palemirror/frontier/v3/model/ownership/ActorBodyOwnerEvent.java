package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.FrontierPayload;
import io.farfrontier.palemirror.frontier.v3.model.ActorBodyState;
import io.farfrontier.palemirror.frontier.v3.model.WorldBounds;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import java.util.Objects;

/** Body-only canonical facts. Native operation witnesses remain with the physical executor. */
public record ActorBodyOwnerEvent(CanonicalOwnerId owner, java.util.UUID operation, long predecessorSequence, Change change) {
    public sealed interface Change permits Prepared, PreparationCancelled, Observed, TravelStarted, TravelCheckpointed, ColdRecovered, SeatExited, ColdSettled, GeographicPaused, GeographicLanded, GeographicApproached,
        GeographicInvalidated, GeographicContinued,WaterPaused,WaterResumed,WaterLanded,WaterRetreated { }
    public record WaterRetreated(ActorBodyTravel expected,long atTick) implements Change {
        public WaterRetreated {
            if(!(expected.journey() instanceof io.farfrontier.palemirror.frontier.v3.model.navigation.WaterJourney water)
                    ||expected.coldAuthority().isPresent()||water.physicalPoint().isEmpty()||water.targetShore().equals(water.crossing().entry())||atTick<water.departedAtTick())
                throw new IllegalArgumentException("water retreat needs its frozen forward traversal");
        }
    }
    public record WaterPaused(ActorBodyTravel expected,long atTick) implements Change {
        public WaterPaused {
            if(!(expected.journey() instanceof io.farfrontier.palemirror.frontier.v3.model.navigation.WaterJourney water)
                    ||expected.coldAuthority().isEmpty()||water.physicalPoint().isPresent()||atTick<water.departedAtTick())
                throw new IllegalArgumentException("water pause needs its active COLD clock");
        }
    }
    public record WaterResumed(ActorBodyTravel expected,ActorBodyTravel.Vacancy vacancy,long atTick) implements Change {
        public WaterResumed {
            Objects.requireNonNull(vacancy);
            if(!(expected.journey() instanceof io.farfrontier.palemirror.frontier.v3.model.navigation.WaterJourney water)
                    ||expected.coldAuthority().isPresent()||water.physicalPoint().isEmpty()||atTick<water.departedAtTick())
                throw new IllegalArgumentException("water resume needs its retained native point and new absence");
        }
    }
    /** Physical shore contact ends the transition, never the business activity. */
    public record WaterLanded(ActorBodyTravel expected,io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationContact contact,long atTick) implements Change {
        public WaterLanded {
            Objects.requireNonNull(contact);
            if(!(expected.journey() instanceof io.farfrontier.palemirror.frontier.v3.model.navigation.WaterJourney water)
                    ||!contact.support().equals(water.targetShore().support())||atTick<water.departedAtTick())
                throw new IllegalArgumentException("water landing needs its original confirmed shore");
        }
    }
    /** A geometry-confirmed local contact, independent of any work or destination arrival. */
    public record ColdSettled(ActorBodyTravel.Vacancy vacancy,
            io.farfrontier.palemirror.frontier.v3.model.BodyPosition from,
            io.farfrontier.palemirror.frontier.v3.model.SurfaceAnchor landing,
            java.util.Optional<io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationContact> contact) implements Change {
        public ColdSettled(ActorBodyTravel.Vacancy vacancy,io.farfrontier.palemirror.frontier.v3.model.BodyPosition from,
                io.farfrontier.palemirror.frontier.v3.model.SurfaceAnchor landing){this(vacancy,from,landing,java.util.Optional.empty());}
        public ColdSettled(ActorBodyTravel.Vacancy vacancy,io.farfrontier.palemirror.frontier.v3.model.BodyPosition from,
                io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationContact contact){this(vacancy,from,contact.support(),java.util.Optional.of(contact));}
        public ColdSettled {
            Objects.requireNonNull(vacancy); Objects.requireNonNull(from); Objects.requireNonNull(landing);Objects.requireNonNull(contact);
            // An exact contact keeps the body's own horizontal cell, or steps off into the one beside it when that has no floor to stand on.
            boolean beside = contact.map(value -> Math.abs((int) Math.floor(value.x()) - from.x()) <= 1 && Math.abs((int) Math.floor(value.z()) - from.z()) <= 1)
                    .orElseGet(() -> from.x() == landing.x() && from.z() == landing.z());
            if (!beside || from.equals(landing.standingBody())&&contact.isEmpty()
                    ||contact.filter(value->!value.support().equals(landing)).isPresent())
                throw new IllegalArgumentException("COLD settling must refine contact in the same column or step off beside it");
        }
    }
    public record SeatExited(ActorSeatExit contact) implements Change {
        public SeatExited { Objects.requireNonNull(contact); }
    }
    public record ColdRecovered(VitalityRecovery request, ActorBodyTravel.Vacancy vacancy) implements Change {
        public ColdRecovered { Objects.requireNonNull(request); Objects.requireNonNull(vacancy); }
    }
    public record TravelStarted(ActorBodyTravel travel) implements Change {
        public TravelStarted { Objects.requireNonNull(travel); }
    }
    /** A supported trajectory checkpoint, including before HOT admission or an activity handoff. */
    public record TravelCheckpointed(ActorBodyTravel expected, long atTick, int routeIndex) implements Change {
        public TravelCheckpointed {
            Objects.requireNonNull(expected);
            if (!(expected.journey() instanceof io.farfrontier.palemirror.frontier.v3.model.navigation.TimedKnownRoute journey)
                    || atTick < journey.departedAtTick() || routeIndex < 0 || routeIndex > journey.indexAt(atTick))
                throw new IllegalArgumentException("body checkpoint exceeds elapsed travel");
        }
    }
    /** Freeze the as-of point before interruption or physical contact resolution. */
    public record GeographicPaused(ActorBodyTravel expected, long atTick) implements Change {
        public GeographicPaused {
            Objects.requireNonNull(expected);
            if (!(expected.journey() instanceof io.farfrontier.palemirror.frontier.v3.model.navigation.GeographicJourney journey)
                    || journey.paused() || atTick < journey.departedAtTick())
                throw new IllegalArgumentException("geographic pause needs a running trajectory");
        }
    }
    /** Continue a virtual waypoint without claiming a native support or arrival. */
    public record GeographicContinued(ActorBodyTravel expected,
            io.farfrontier.palemirror.frontier.v3.model.navigation.GeographicJourney continuation) implements Change {
        public GeographicContinued {
            Objects.requireNonNull(expected); Objects.requireNonNull(continuation);
            if (!(expected.journey() instanceof io.farfrontier.palemirror.frontier.v3.model.navigation.GeographicJourney from)
                    || !from.paused() || from.trajectory().checkpointWork() != from.trajectory().corridor().totalCost()
                    || continuation.paused() || continuation.trajectory().checkpointWork() != 0
                    || continuation.departedAtTick() < from.departedAtTick() || continuation.trajectory().corridor().totalCost() <= 0
                    || continuation.authorityEpoch() != from.authorityEpoch()
                    || !from.order().equals(continuation.order())
                    || !from.trajectory().corridor().geography().equals(continuation.trajectory().corridor().geography())
                    || !from.pointAt(from.departedAtTick()).equals(continuation.trajectory().corridor().points().getFirst())
                    || !canAppend(expected, continuation.trajectory().corridor()))
                throw new IllegalArgumentException("geographic continuation lost its frozen endpoint, clock or movement identity");
        }
        public static boolean canAppend(ActorBodyTravel from,
                io.farfrontier.palemirror.frontier.v3.model.navigation.travel.TravelCorridor piece) {
            return from.journey() instanceof io.farfrontier.palemirror.frontier.v3.model.navigation.GeographicJourney journey
                    && (long) journey.trajectory().corridor().points().size() + piece.points().size() - 1
                        <= ActorBodyTravel.MAX_GEOGRAPHIC_HISTORY_POINTS;
        }
        public ActorBodyTravel continued() {
            var from = (io.farfrontier.palemirror.frontier.v3.model.navigation.GeographicJourney) expected.journey();
            var path = from.trajectory().corridor().followedBy(continuation.trajectory().corridor());
            var trajectory = new io.farfrontier.palemirror.frontier.v3.model.navigation.travel.TravelTrajectory(path,
                    continuation.departedAtTick(), from.trajectory().corridor().totalCost(), continuation.trajectory().workPerTick());
            return new ActorBodyTravel(expected.grant(), new io.farfrontier.palemirror.frontier.v3.model.navigation.GeographicJourney(
                    from.order(), trajectory, from.authorityEpoch(), false), expected.vacancy());
        }
    }
    /** Produced only after local geometry confirms support and clearance at the frozen horizontal point. */
    public record GeographicLanded(ActorBodyTravel expected,
            io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationContact contact) implements Change {
        public GeographicLanded {
            Objects.requireNonNull(expected); Objects.requireNonNull(contact);
            if (!(expected.journey() instanceof io.farfrontier.palemirror.frontier.v3.model.navigation.GeographicJourney journey) || !journey.paused())
                throw new IllegalArgumentException("geographic landing needs a paused trajectory");
            var point = journey.pointAt(journey.departedAtTick());
            if (Math.abs(point.x() - contact.x()) > 1e-7 || Math.abs(point.z() - contact.z()) > 1e-7)
                throw new IllegalArgumentException("local landing cannot relocate the retained horizontal pose");
        }
    }
    /** Retire an obsolete forecast policy without awarding travel or moving a physical contact. */
    public record GeographicInvalidated(ActorBodyTravel expected, String currentPolicy) implements Change {
        public GeographicInvalidated {
            Objects.requireNonNull(expected); Objects.requireNonNull(currentPolicy);
            if (!(expected.journey() instanceof io.farfrontier.palemirror.frontier.v3.model.navigation.GeographicJourney journey)
                    || currentPolicy.isBlank() || journey.trajectory().corridor().geography().equals(currentPolicy))
                throw new IllegalArgumentException("only a superseded geographic forecast can be invalidated");
        }
    }
    /** Resolve an unconfirmed forecast section into a real connected approach.
     * The entry is on the preceding corridor; an already observed HOT pose is
     * never shifted, nor does this transition award the activity's arrival. */
    public record GeographicApproached(ActorBodyTravel expected, double entryWork,
            io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationContact entry, ActorBodyTravel local) implements Change {
        public static final double MAX_BACKTRACK_WORK = 64;
        public GeographicApproached {
            Objects.requireNonNull(expected); Objects.requireNonNull(entry); Objects.requireNonNull(local);
            if (!(expected.journey() instanceof io.farfrontier.palemirror.frontier.v3.model.navigation.GeographicJourney from)
                    || !from.paused() || !Double.isFinite(entryWork) || entryWork < 0
                    || entryWork >= from.trajectory().checkpointWork()
                    || from.trajectory().checkpointWork() - entryWork > MAX_BACKTRACK_WORK
                    || !(local.journey() instanceof io.farfrontier.palemirror.frontier.v3.model.navigation.TimedKnownRoute route)
                    || !local.grant().equals(expected.grant()) || !local.vacancy().equals(expected.vacancy())
                    || route.route().size() < 2 || route.route().size() > 256
                    || !route.route().getFirst().equals(entry.support())
                    || route.departedAtTick() < from.departedAtTick()
                    || !io.farfrontier.palemirror.frontier.v3.model.navigation.ActorMovement.sameGoalIdentity(route.order(), from.order()))
                throw new IllegalArgumentException("forecast approach lost its bounded virtual section or activity");
            var point = from.trajectory().corridor().pointAt(entryWork);
            if (Math.abs(point.x() - entry.x()) > 1e-7 || Math.abs(point.z() - entry.z()) > 1e-7)
                throw new IllegalArgumentException("forecast entry must lie on the incoming corridor");
        }
    }

    public record Prepared(ActorBodyId body) implements Change {
        public Prepared { Objects.requireNonNull(body); }
    }
    /** Published by the common native body controller after proving no insertion was attempted. */
    public record PreparationCancelled(ActorBodyId body) implements Change {
        public PreparationCancelled { Objects.requireNonNull(body); }
    }
    public record Observed(FrontierPayload observation) implements Change {
        public Observed {
            Objects.requireNonNull(observation);
            if (!(observation instanceof ActorBodyPresent || observation instanceof ActorBodyInspected || observation instanceof ActorBodyDied || observation instanceof ActorBodyUnloaded))
                throw new IllegalArgumentException("unsupported body observation; it cannot settle a family's work or resources");
        }
    }
    public ActorBodyOwnerEvent {
        Objects.requireNonNull(owner); Objects.requireNonNull(operation); Objects.requireNonNull(change);
        if (predecessorSequence < 0 || predecessorSequence == Long.MAX_VALUE)
            throw new IllegalArgumentException("invalid body operation predecessor");
    }
    public ActorBodyState apply(ActorBodyState state, WorldBounds bounds) {
        if (!state.owner().equals(owner)) throw new IllegalArgumentException("body event belongs to a foreign canonical owner");
        if (change instanceof Prepared prepared) return state.prepare(prepared.body());
        if (change instanceof PreparationCancelled cancelled) return state.cancelPreparation(cancelled.body());
        if (!(change instanceof Observed observed)) throw new IllegalArgumentException("travel must be applied by the complete body owner");
        var observation = observed.observation();
        if (observation instanceof ActorBodyPresent present) return state.present(present, bounds);
        if (observation instanceof ActorBodyInspected inspected) return state.inspected(inspected, bounds);
        if (observation instanceof ActorBodyUnloaded unloaded) return state.unloaded(unloaded, bounds);
        return state.died((ActorBodyDied) observation, bounds);
    }
}
