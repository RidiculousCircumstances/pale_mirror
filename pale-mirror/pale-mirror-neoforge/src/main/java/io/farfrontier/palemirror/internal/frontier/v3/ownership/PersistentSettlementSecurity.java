package io.farfrontier.palemirror.internal.frontier.v3.ownership;

import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.tooling.ToolCatalog;
import io.farfrontier.palemirror.frontier.v3.persistence.GuardRecruitmentCodec;
import java.time.Duration;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletionStage;
import org.apache.pekko.actor.typed.ActorRef;
import org.apache.pekko.actor.typed.Behavior;
import org.apache.pekko.actor.typed.SupervisorStrategy;
import org.apache.pekko.actor.typed.javadsl.ActorContext;
import org.apache.pekko.actor.typed.javadsl.AskPattern;
import org.apache.pekko.actor.typed.javadsl.Behaviors;
import org.apache.pekko.pattern.Patterns;
import org.apache.pekko.persistence.typed.*;
import org.apache.pekko.persistence.typed.javadsl.*;

/** Security's durable recruitment chain; item and resident owners advance independently of an economic round. */
public final class PersistentSettlementSecurity extends EventSourcedBehavior<PersistentSettlementSecurity.Command, GuardRecruitmentEvent, GuardRecruitmentState> {
    public sealed interface Command permits OwnerStop, Consider,Read,PeerBarrier,RegisterEquipment,EquipmentReply, ResidentReply, PeerUnavailable, PrepareEquipment, EquipmentChanged,
            TransferReply, TransferUnavailable, ResumeEquipment, ResidentChanged, RetirementLoanReply, RetirementAuthorityReply, RetirementUnavailable, ObserveNative, Sightings, SelectMission, RetireDead,
            RetireStoredDead, StoredDeathLoanReply, StoredDeathUnavailable, EconomyChanged, AuthorityPublished, RecallReadUnavailable, PlanServiceExit, ServiceExitObserved, ServiceExitColdObserved,
            SelectPatrol, SelectInvestigation, SelectResponses, SelectColdResponse,StockChanged,StockReply,StockUnavailable,ResumeStockRead,
            SelectSupply,PrepareSupply,CancelSupply,BeginStockRelease,ReviewRecall,PrepareReturnDisposal,ReturnDisposalReply,ReturnDisposalUnavailable,
            ContinueGuardAuthority,GuardAuthorityRead,GuardAuthorityReply, RoutePatrolUpdate { }
    public record RoutePatrolUpdate(GuardRecruitmentEvent.Route event,
            Map<SubjectId, io.farfrontier.palemirror.frontier.v3.model.execution.ActorActuationFacts> bodies, ActorRef<Receipt> reply) implements Command {
        public RoutePatrolUpdate { Objects.requireNonNull(event); bodies = Map.copyOf(bodies); Objects.requireNonNull(reply); }
    }
    private record ContinueGuardAuthority(UUID lifetime, SubjectId duty) implements Command { }
    private record GuardAuthorityRead(UUID lifetime, SubjectId duty, PersistentResidentAuthority.Projection projection, Throwable failure) implements Command { }
    private record GuardAuthorityReply(UUID lifetime, SubjectId duty, Object request, Throwable failure) implements Command { }
    public record SelectSupply(GuardRecruitmentEvent.SupplySelected selected,io.farfrontier.palemirror.frontier.v3.model.execution.ActorActuationFacts body,ActorRef<Receipt> reply) implements Command {
        public SelectSupply {Objects.requireNonNull(selected);Objects.requireNonNull(body);Objects.requireNonNull(reply);}
    }
    public record PrepareSupply(CanonicalOwnerId target,SubjectId duty,long dutyRevision,ResourceStockChange.Borrow access,
            io.farfrontier.palemirror.frontier.v3.model.ActorItemTransferStep step,ActorRef<Receipt> reply) implements Command {
        public PrepareSupply {Objects.requireNonNull(target);Objects.requireNonNull(duty);Objects.requireNonNull(access);Objects.requireNonNull(step);Objects.requireNonNull(reply);}
    }
    public record CancelSupply(GuardRecruitmentEvent.SupplyCancelled cancelled,ActorRef<Receipt> reply) implements Command {
        public CancelSupply {Objects.requireNonNull(cancelled);Objects.requireNonNull(reply);}
    }
    private record BeginStockRelease(UUID lifetime,SubjectId duty,Optional<ResidentDeathNotice> death) implements Command { }
    private record ReviewRecall(UUID lifetime) implements Command { }
    public record StockChanged(ResourceStockState state,java.util.Set<CanonicalOwnerId> clients) implements Command {
        public StockChanged {Objects.requireNonNull(state);clients=java.util.Set.copyOf(clients);}
    }
    private record ResumeStockRead(UUID lifetime,ResourceStockState state,java.util.List<CanonicalOwnerId> clients,int offset) implements Command { }
    private record StockReply(UUID lifetime,SubjectId duty,ResourceStockChange expected,PersistentResourceStock.Receipt receipt) implements Command { }
    private record StockUnavailable(UUID lifetime,SubjectId duty,ResourceStockChange expected,Throwable failure) implements Command { }
    public record PlanServiceExit(GuardRecruitmentEvent.ServiceExitPlanned event, ActorRef<Receipt> replyTo) implements Command { }
    public record ServiceExitObserved(GuardRecruitmentEvent.ServiceExitCleared event,
            io.farfrontier.palemirror.frontier.v3.model.execution.ActorActuationId actuation,
            io.farfrontier.palemirror.frontier.v3.model.execution.ActorActuationFacts facts, ActorRef<Receipt> replyTo) implements Command { }
    public record ServiceExitColdObserved(GuardRecruitmentEvent.ServiceExitCleared event, ActorBodyOwnerState body,
            ActorBodyTravel.Vacancy vacancy, ResidentAuthorityState authority, ActorRef<Receipt> replyTo) implements Command { }
    public record RetireStoredDead(SubjectId duty, long dutyRevision, ResidentDeathNotice death, ExactEquipmentState equipment, ActorRef<Receipt> replyTo) implements Command {
        public RetireStoredDead { Objects.requireNonNull(duty); Objects.requireNonNull(death); Objects.requireNonNull(equipment); Objects.requireNonNull(replyTo); }
    }
    private record StoredDeathLoanReply(UUID lifetime, SubjectId duty, GuardRecruitmentState.StoredDeath expected, PersistentExactEquipment.Receipt receipt) implements Command { }
    private record StoredDeathUnavailable(UUID lifetime, SubjectId duty, GuardRecruitmentState.StoredDeath expected, Throwable failure) implements Command { }
    public record RetireDead(GuardRecruitmentEvent.Died fact, ActorRef<Receipt> replyTo) implements Command {
        public RetireDead { Objects.requireNonNull(fact); Objects.requireNonNull(replyTo); }
    }
    public record ObserveNative(GuardRecruitmentState.NativeFact fact, ActorRef<Receipt> replyTo) implements Command {
        public ObserveNative { Objects.requireNonNull(fact); Objects.requireNonNull(replyTo); }
    }
    public record Sightings(java.util.List<GuardRecruitmentEvent.Sighted> facts, ActorRef<Receipt> replyTo) implements Command {
        public Sightings {
            facts = java.util.List.copyOf(facts); Objects.requireNonNull(replyTo);
            if (facts.isEmpty() || facts.size() > io.farfrontier.palemirror.frontier.v3.model.security.SecurityState.MAX_CONTACTS_PER_HOME)
                throw new IllegalArgumentException("sighting batch exceeds one bounded observer frame");
            var first = facts.getFirst();
            if (facts.stream().map(GuardRecruitmentEvent.Sighted::target).distinct().count() != facts.size()
                    || facts.stream().anyMatch(fact -> !fact.observer().equals(first.observer()) || fact.tick() != first.tick()))
                throw new IllegalArgumentException("sightings require one observer frame without duplicate targets");
        }
    }
    public record SelectPatrol(GuardRecruitmentEvent.MissionChanged selected,
            io.farfrontier.palemirror.frontier.v3.model.execution.ActorActuationFacts body, boolean arrived, boolean blocked,
            Optional<io.farfrontier.palemirror.frontier.v3.model.security.ProtectedTarget> target, long watchTicks, ActorRef<Receipt> replyTo) implements Command { }
    public record SelectInvestigation(GuardRecruitmentEvent.MissionChanged selected,
            io.farfrontier.palemirror.frontier.v3.model.execution.ActorActuationFacts body, boolean arrived, long observationRevision,
            Optional<io.farfrontier.palemirror.frontier.v3.model.security.SecurityState.Contact> sighting,
            io.farfrontier.palemirror.frontier.v3.model.security.SecurityRules policy, boolean exhausted, long approachTravelTicks, ActorRef<Receipt> replyTo) implements Command { }
    public record SelectColdResponse(GuardRecruitmentEvent.MissionChanged selected, ActorBodyOwnerState body, ActorBodyTravel.Vacancy vacancy,
            ResidentAuthorityState authority, ExactEquipmentState equipment, long observationRevision,
            io.farfrontier.palemirror.frontier.v3.model.security.SecurityState.Contact sighting, io.farfrontier.palemirror.frontier.v3.model.security.SecurityRules policy, long approachTravelTicks, ActorRef<Receipt> replyTo) implements Command { }
    public record SelectResponses(io.farfrontier.palemirror.frontier.v3.model.security.SecurityAllocation allocation,
            Map<SubjectId, io.farfrontier.palemirror.frontier.v3.model.execution.ActorActuationFacts> observed,
            Map<SubjectId, io.farfrontier.palemirror.frontier.v3.model.execution.ActorActuationFacts> current,
            Map<SubjectId, ExactEquipmentState> equipment, long tick, ActorRef<Receipt> replyTo) implements Command {
        public SelectResponses { observed = Map.copyOf(observed); current = Map.copyOf(current); equipment = Map.copyOf(equipment); }
    }
    public record SelectMission(GuardRecruitmentEvent.MissionChanged selected, Optional<io.farfrontier.palemirror.frontier.v3.model.security.SecurityState.Contact> sighting,
            Optional<io.farfrontier.palemirror.frontier.v3.model.security.SecurityState.Response> expectedResponse,
            io.farfrontier.palemirror.frontier.v3.model.security.SecurityRules policy, long atTick, ActorRef<Receipt> replyTo) implements Command {
        public SelectMission { Objects.requireNonNull(selected); Objects.requireNonNull(replyTo); }
    }
    public record Consider(GuardRecruitmentOffer offer, ActorRef<Receipt> replyTo) implements Command {
        public Consider { Objects.requireNonNull(offer); Objects.requireNonNull(replyTo); }
    }
    public record PrepareReturnDisposal(SubjectId duty,long dutyRevision,EquipmentActorDrop.Prepared request,ActorRef<Receipt> replyTo) implements Command {
        public PrepareReturnDisposal {Objects.requireNonNull(duty);Objects.requireNonNull(request);Objects.requireNonNull(replyTo);}
    }
    private record ReturnDisposalReply(UUID lifetime,SubjectId duty,EquipmentActorDrop.Prepared expected,PersistentExactEquipment.Receipt receipt) implements Command { }
    private record ReturnDisposalUnavailable(UUID lifetime,SubjectId duty,EquipmentActorDrop.Prepared expected,Throwable failure) implements Command { }
    public record PrepareEquipment(GuardEquipmentVisit visit, ActorRef<Receipt> replyTo) implements Command {
        public PrepareEquipment { Objects.requireNonNull(visit); Objects.requireNonNull(replyTo); }
    }
    public record RegisterEquipment(ExactEquipmentOwnerRecord.Initialized declaration,ActorRef<PersistentExactEquipment.Command> actor,
            PersistentExactEquipment.Projection current) implements Command { }
    public record EquipmentChanged(PersistentExactEquipment.Projection projection) implements Command {
        public EquipmentChanged { Objects.requireNonNull(projection); }
    }
    public record EconomyChanged(PersistentSettlementEconomy.Projection projection) implements Command { public EconomyChanged { Objects.requireNonNull(projection); } }
    public record AuthorityPublished(PersistentResidentAuthority.Projection projection) implements Command { public AuthorityPublished { Objects.requireNonNull(projection); } }
    private record RecallReadUnavailable(UUID lifetime, CanonicalOwnerId resource, Throwable failure) implements Command { }
    public record ResidentChanged(SubjectId duty, PersistentResidentAuthority.Projection projection) implements Command {
        public ResidentChanged { Objects.requireNonNull(duty); Objects.requireNonNull(projection); }
    }
    private record RetirementLoanReply(UUID lifetime, SubjectId duty, GuardRecruitmentState.ReleaseOrigin origin, GuardRecruitmentState.Retirement expected, PersistentExactEquipment.Receipt receipt) implements Command { }
    private record RetirementAuthorityReply(UUID lifetime, SubjectId duty, GuardRecruitmentState.ReleaseOrigin origin, GuardRecruitmentState.Retirement expected, PersistentResidentAuthority.Receipt receipt) implements Command { }
    private record RetirementUnavailable(UUID lifetime, SubjectId duty, GuardRecruitmentState.ReleaseOrigin origin, GuardRecruitmentState.Retirement expected, Throwable cause) implements Command { }
    private record TransferReply(UUID lifetime, ExactEquipmentChange.Transfer expected, PersistentExactEquipment.Receipt receipt) implements Command { }
    private record TransferUnavailable(UUID lifetime, ExactEquipmentChange.Transfer expected, Throwable cause) implements Command { }
    private record ResumeEquipment(UUID lifetime, java.util.List<SubjectId> duties, int offset) implements Command { }
    /** Ordered acknowledgement of previously delivered read-model updates. */
    public record PeerBarrier(java.util.List<Command> expected, ActorRef<PeerRead> replyTo) implements Command {
        public PeerBarrier { expected = java.util.List.copyOf(expected); if (expected.size() > 16) throw new IllegalArgumentException("oversized peer batch"); }
    }
    public record PeerRead(UUID lifetime, boolean accepted, int equipment, int authorities, long stockRevision) { }
    public record Read(ActorRef<Receipt> replyTo) implements Command { public Read { Objects.requireNonNull(replyTo); } }
    private record EquipmentReply(UUID lifetime, GuardRecruitmentState.Pending expected, PersistentExactEquipment.Receipt receipt) implements Command { }
    private record ResidentReply(UUID lifetime, GuardRecruitmentState.Pending expected, PersistentResidentAuthority.Receipt receipt) implements Command { }
    private record PeerUnavailable(UUID lifetime, GuardRecruitmentState.Pending expected, Throwable cause) implements Command { }
    public enum Status { CURRENT, PENDING, APPOINTED, REFUSED, EQUIPMENT_CLOSED }
    public record Receipt(Status status, GuardRecruitmentState state) { }
    public record Projection(long sequence, GuardRecruitmentState state) { }
    /** Deployment supplies peers under their explicit canonical identity; no ID prefixes or global state lookup. */
    public record StockPeer(CanonicalOwnerId owner,ActorRef<PersistentResourceStock.Command> actor,
            Map<SubjectId,ResourceStockGenesis.Source> sources,int maximumLoad) {
        public StockPeer {
            Objects.requireNonNull(owner);Objects.requireNonNull(actor);sources=Map.copyOf(sources);
            if(owner.kind()!=CanonicalOwnerId.Kind.RESOURCE_CUSTODY || maximumLoad<1 || maximumLoad>64)throw new IllegalArgumentException("guard stock peer role or load policy");
        }
    }
    public record Peers(Map<CanonicalOwnerId, ActorRef<PersistentResidentAuthority.Command>> residents,
            Map<CanonicalOwnerId, ActorRef<PersistentExactEquipment.Command>> equipment,Optional<StockPeer> stock) {
        public Peers(Map<CanonicalOwnerId,ActorRef<PersistentResidentAuthority.Command>> residents,Map<CanonicalOwnerId,ActorRef<PersistentExactEquipment.Command>> equipment){this(residents,equipment,Optional.empty());}
        public Peers {
            residents = Map.copyOf(residents); equipment = Map.copyOf(equipment);
            Objects.requireNonNull(stock);
            if (residents.keySet().stream().anyMatch(id -> id.kind() != CanonicalOwnerId.Kind.ACTOR_EXECUTION)
                    || equipment.keySet().stream().anyMatch(id -> id.kind() != CanonicalOwnerId.Kind.EXACT_CUSTODY))
                throw new IllegalArgumentException("guard peer registry has a foreign canonical role");
        }
    }
    /** Transport settings change availability, never turn a timeout into a domain refusal. */
    public record PeerSettings(Duration requestTimeout, int retries, Duration retryDelay) {
        public PeerSettings {
            Objects.requireNonNull(requestTimeout); Objects.requireNonNull(retryDelay);
            if (requestTimeout.isNegative() || requestTimeout.isZero() || requestTimeout.compareTo(Duration.ofSeconds(60)) > 0
                    || retries < 0 || retries > 8 || retryDelay.isNegative() || retryDelay.compareTo(Duration.ofSeconds(5)) > 0)
                throw new IllegalArgumentException("guard peer transport bound");
        }
    }
    private final ActorContext<Command> context;
    private final GuardRecruitmentState initial;
    private final ToolCatalog tools;
    private final GuardRecruitmentRules rules;
    private final Peers peers;
    private final PeerSettings settings;
    private final ActorRef<Projection> publications;
    private final UUID lifetime = UUID.randomUUID();
    private SettlementEconomyState economicRead;
    private ResourceStockState stockRead;
    private final java.util.Map<CanonicalOwnerId, Long> stockClientNotifications = new java.util.HashMap<>();
    private final java.util.Map<SubjectId,ResourceStockChange> stockRequests=new java.util.HashMap<>();
    private final java.util.Map<CanonicalOwnerId,ActorRef<PersistentExactEquipment.Command>> equipmentAddresses;
    private final java.util.Map<CanonicalOwnerId, PersistentExactEquipment.Projection> equipmentReads = new java.util.HashMap<>();
    private final java.util.Map<CanonicalOwnerId, Long> authorityPublications = new java.util.HashMap<>();
    private final java.util.Map<SubjectId, PersistentResidentAuthority.Projection> guardAuthorities = new java.util.HashMap<>();
    private final java.util.Map<SubjectId, Object> guardAuthoritySending = new java.util.HashMap<>();
    private final java.util.Set<SubjectId> guardAuthorityScheduled = new java.util.HashSet<>();

    public static Behavior<Command> create(UUID incarnation, GuardRecruitmentState initial, ToolCatalog tools, GuardRecruitmentRules rules,
            Peers peers, PeerSettings settings, ActorRef<Projection> publications) {
        Objects.requireNonNull(incarnation); Objects.requireNonNull(initial); Objects.requireNonNull(tools); Objects.requireNonNull(rules);
        Objects.requireNonNull(peers); Objects.requireNonNull(settings); Objects.requireNonNull(publications);
        if (initial.revision() != 0 || initial.pending().isPresent() || !initial.appointments().isEmpty() || initial.lastSettled().isPresent()
                || initial.lastOperationSequence() != 0 || initial.acceptedOfferSequence() != 0
                || peers.residents().keySet().stream().anyMatch(id -> !id.world().equals(initial.owner().world()))
                || peers.equipment().keySet().stream().anyMatch(id -> !id.world().equals(initial.owner().world())))
            throw new IllegalArgumentException("security owner requires its exact fresh bootstrap and local peers");
        if(peers.stock().filter(value->!value.owner().world().equals(initial.owner().world()) || !value.owner().subject().equals(initial.owner().subject())).isPresent())
            throw new IllegalArgumentException("guard stock peer belongs to another settlement/world");
        // Address-only cache belongs to this one actor lifetime/supervision scope.
        // A database restart must not forget peers registered since its first birth.
        var equipmentAddresses=new java.util.HashMap<>(peers.equipment());
        return Behaviors.supervise(Behaviors.<Command>setup(context ->
                new PersistentSettlementSecurity(context,incarnation,initial,tools,rules,peers,settings,publications,equipmentAddresses)))
                .onFailure(SupervisorStrategy.restartWithBackoff(Duration.ofMillis(200), Duration.ofSeconds(5), 0.2));
    }
    private PersistentSettlementSecurity(ActorContext<Command> context, UUID incarnation, GuardRecruitmentState initial, ToolCatalog tools,
            GuardRecruitmentRules rules,Peers peers,PeerSettings settings,ActorRef<Projection> publications,
            java.util.Map<CanonicalOwnerId,ActorRef<PersistentExactEquipment.Command>> equipmentAddresses) {
        super(OwnerPersistenceIds.id(incarnation, initial.owner(), OwnerPersistenceIds.Record.SECURITY),
                SupervisorStrategy.restartWithBackoff(Duration.ofMillis(200), Duration.ofSeconds(5), 0.2));
        this.context = context; this.initial = initial; this.tools = tools; this.rules = rules; this.peers = peers;this.equipmentAddresses=equipmentAddresses; this.settings = settings; this.publications = publications;
    }
    @Override public GuardRecruitmentState emptyState() { return initial; }
    @Override public CommandHandler<Command, GuardRecruitmentEvent, GuardRecruitmentState> commandHandler() {
        return newCommandHandlerBuilder().forAnyState()
                .onCommand(OwnerStop.class, (state, command) -> Effect().stop()).onCommand(Consider.class, this::consider)
                .onCommand(RoutePatrolUpdate.class, (state, command) -> {
                    var authorities = new java.util.LinkedHashMap<SubjectId, ResidentAuthorityState>();
                    guardAuthorities.values().forEach(value -> authorities.put(value.state().owner().subject(), value.state()));
                    var items = new java.util.LinkedHashMap<SubjectId, ExactEquipmentState>();
                    equipmentReads.values().forEach(value -> items.put(value.state().owner().subject(), value.state()));
                    var permission = new GuardGroupPatrolPermission(state, command.event(), command.bodies(), authorities, items);
                    return rules.admitsGroupPatrol(permission) ? observe(state, command.event(), command.reply())
                            : Effect().reply(command.reply(), new Receipt(Status.REFUSED, state));
                })
                .onCommand(StockChanged.class,(state,command)-> {
                    acceptStock(command.state());
                    command.clients().forEach(client -> stockClientNotifications.merge(client, command.state().revision(), Math::max));
                    if(!command.clients().isEmpty())context.getSelf().tell(new ResumeStockRead(lifetime,command.state(),java.util.List.copyOf(command.clients()),0));
                    return Effect().none();
                })
                .onCommand(ResumeStockRead.class,(state,command)-> {
                    if(!lifetime.equals(command.lifetime()))return Effect().none();
                    int index=command.offset();
                    // Persist at most one transition in this message; retain the
                    // exact remaining clients instead of a full roster rescan.
                    while(index<command.clients().size()) {
                        var client=command.clients().get(index++);
                        if(index<command.clients().size())context.getSelf().tell(new ResumeStockRead(lifetime,command.state(),command.clients(),index));
                        return stockProgress(state,client);
                    }
                    return Effect().none();
                })
                .onCommand(StockReply.class,this::stockReply)
                .onCommand(StockUnavailable.class,(state,command)-> {
                    if(!lifetime.equals(command.lifetime()))return Effect().none();
                    stockRequests.remove(command.duty(),command.expected());
                    if(currentStock(state,command.lifetime(),command.duty(),command.expected()))throw new IllegalStateException("guard stock peer unavailable; exact durable request remains retained",command.failure());
                    return Effect().none();
                })
                .onCommand(SelectSupply.class,this::selectSupply)
                .onCommand(PrepareSupply.class,this::prepareSupply)
                .onCommand(CancelSupply.class,(state,command)->stockEvent(state,command.cancelled(),command.reply()))
                .onCommand(BeginStockRelease.class,(state,command)-> {
                    if(!lifetime.equals(command.lifetime()))return Effect().none();
                    var current=state.appointments().get(command.duty());
                    if(current==null || current.stock().filter(stock->stock.phase()==GuardStockService.Phase.ACTIVE).isEmpty())return Effect().none();
                    var stock=current.stock().orElseThrow();
                    var release=new ResourceStockChange.Release(stock.access().target(),new OwnerOperationId(state.owner(),OwnerOperationId.Kind.RESOURCE_RELEASE,Math.incrementExact(state.lastOperationSequence())),stock.access());
                    return persistStock(new GuardRecruitmentEvent.StockReleaseOpened(command.duty(),release,command.death()));
                })
                .onCommand(ReviewRecall.class,(state,command)->lifetime.equals(command.lifetime())?recall(state):Effect().none())
                .onCommand(Read.class, (state, command) -> Effect().reply(command.replyTo(), new Receipt(Status.CURRENT, state)))
                .onCommand(PeerBarrier.class, (state, command) -> Effect().reply(command.replyTo(),
                        new PeerRead(lifetime, command.expected().stream().allMatch(this::peerReceived), equipmentReads.size(), authorityPublications.size(), stockRead == null ? -1 : stockRead.revision())))
                .onCommand(RetireStoredDead.class, this::retireStoredDead)
                .onCommand(StoredDeathLoanReply.class, this::storedDeathLoan)
                .onCommand(StoredDeathUnavailable.class, (state, command) -> {
                    if (!currentStoredDeath(state, command.lifetime(), command.duty(), command.expected())) return Effect().none();
                    throw new IllegalStateException("stored death loan owner unavailable; retained exact release will resume", command.failure());
                }).onCommand(RetireDead.class, (state, command) -> {
                    if (!peers.residents().containsKey(command.fact().death().target()) || !equipmentAddresses.containsKey(command.fact().equipment().target()))
                        return Effect().reply(command.replyTo(), new Receipt(Status.REFUSED, state));
                    if (!state.appointments().containsKey(command.fact().duty())) return Effect().reply(command.replyTo(), new Receipt(Status.CURRENT, state));
                    GuardRecruitmentState.Appointment current;
                    try {current=state.deadAppointment(command.fact().duty(),command.fact().death(),command.fact().equipment());}
                    catch(IllegalArgumentException wrongDeath){return Effect().reply(command.replyTo(),new Receipt(Status.REFUSED,state));}
                    if(current.stock().filter(stock->!stock.closed()).isPresent())return stockBeforeDeath(state,current,command.fact().death(),command.replyTo());
                    return observe(state, command.fact(), command.replyTo());
                }).onCommand(ObserveNative.class, (state, command) -> {
                    var observation = command.fact();
                    if (state.lastNative().filter(value -> value.id().equals(observation.id())).isPresent())
                        return Effect().reply(command.replyTo(), new Receipt(state.lastNative().equals(Optional.of(observation)) ? Status.CURRENT : Status.REFUSED, state));
                    if (observation.fact() instanceof io.farfrontier.palemirror.frontier.v3.model.security.SecurityEvent.Incident incident
                            && !peers.residents().containsKey(new CanonicalOwnerId(state.owner().world(), CanonicalOwnerId.Kind.ACTOR_EXECUTION, incident.victim().actorId())))
                        return Effect().reply(command.replyTo(), new Receipt(Status.REFUSED, state));
                    return observe(state, new GuardRecruitmentEvent.NativeObserved(observation), command.replyTo());
                }).onCommand(Sightings.class, this::sightings)
                .onCommand(SelectPatrol.class, (state, command) -> {
                    var permission = new GuardPatrolPermission(state, command.selected(), command.body(), command.arrived(), command.blocked(), command.target(), command.watchTicks());
                    return rules.admitsPatrol(permission) ? observe(state, command.selected(), command.replyTo())
                            : Effect().reply(command.replyTo(), new Receipt(Status.REFUSED, state));
                })
                .onCommand(SelectInvestigation.class, (state, command) -> {
                    var permission = new GuardInvestigationPermission(state, command.selected(), command.body(), command.arrived(),
                            command.observationRevision(), command.sighting(), command.policy(), command.exhausted(), command.approachTravelTicks());
                    return rules.admitsInvestigation(permission) ? observe(state, command.selected(), command.replyTo())
                            : Effect().reply(command.replyTo(), new Receipt(Status.REFUSED, state));
                })
                .onCommand(SelectColdResponse.class, (state, command) -> {
                    var permission = new GuardColdResponsePermission(state, command.selected(), command.body(), command.vacancy(), command.authority(),
                            command.equipment(), command.observationRevision(), command.sighting(), command.policy(), command.approachTravelTicks());
                    return rules.admitsColdResponse(permission) ? observe(state, command.selected(), command.replyTo())
                            : Effect().reply(command.replyTo(), new Receipt(Status.REFUSED, state));
                })
                .onCommand(SelectResponses.class, (state, command) -> {
                    if (economicRead == null || !rules.admitsResponseReview(new GuardResponseReviewPermission(state, command.allocation(),
                            command.observed(), command.current(), command.equipment(), economicRead.permissions(), command.tick())))
                        return Effect().reply(command.replyTo(), new Receipt(Status.REFUSED, state));
                    var allocation = command.allocation(); var policy = allocation.inputs().rules();
                    var event = new GuardRecruitmentEvent.ResponsesAllocated(allocation.responsesAt(command.tick()),
                            allocation.inputs().knowledge().observationRevision(), command.tick(), policy.investigationTicks(), policy.harmMemoryTicks());
                    var next = event.apply(state);
                    return next.security().equals(state.security()) ? Effect().reply(command.replyTo(), new Receipt(Status.CURRENT, state))
                            : observe(state, event, command.replyTo());
                })
                .onCommand(SelectMission.class, (state, command) -> rules.admitsIntercept(new GuardInterceptPermission(state, command.selected(),
                        command.sighting(), command.expectedResponse(), command.policy(), command.atTick()))
                            ? observe(state, command.selected(), command.replyTo()) : Effect().reply(command.replyTo(), new Receipt(Status.REFUSED, state)))
                .onCommand(PrepareReturnDisposal.class,this::prepareReturnDisposal)
                .onCommand(ReturnDisposalReply.class,this::returnDisposalReply)
                .onCommand(ReturnDisposalUnavailable.class,(state,command)-> {
                    if(!currentDisposal(state,command.lifetime(),command.duty(),command.expected()))return Effect().none();
                    throw new IllegalStateException("return disposal peer unavailable; preparation retained",command.failure());
                })
                .onCommand(PrepareEquipment.class, this::prepareEquipment)
                .onCommand(RegisterEquipment.class,(state,command)-> {
                    var declared=command.declaration();var owner=declared.initial().owner();
                    if(!owner.world().equals(state.owner().world()) || !declared.initial().lastItem().economicOwnerId().equals(state.owner().subject())
                            || !declared.initial().permittedUses().getOrDefault(state.owner(),java.util.Set.of()).contains(io.farfrontier.palemirror.frontier.v3.model.execution.ActorActivityKind.GUARD)
                            || !command.current().state().owner().equals(owner))throw new IllegalArgumentException("dynamic equipment peer belongs to another declared home or permission");
                    var prior=equipmentAddresses.putIfAbsent(owner,command.actor());
                    if(prior!=null && !prior.equals(command.actor()))throw new IllegalArgumentException("equipment owner address changed without recovery");
                    return equipmentChanged(state,command.current());
                })
                .onCommand(EquipmentChanged.class, (state, command) -> equipmentChanged(state, command.projection()))
                .onCommand(ResidentChanged.class, this::residentChanged)
                .onCommand(EconomyChanged.class, this::economyChanged)
                .onCommand(AuthorityPublished.class, this::authorityPublished)
                .onCommand(ContinueGuardAuthority.class, (state, command) -> {
                    if (!lifetime.equals(command.lifetime())) return Effect().none();
                    guardAuthorityScheduled.remove(command.duty());
                    if (!state.appointments().containsKey(command.duty())) return Effect().none();
                    var authority = guardAuthorities.get(command.duty());
                    if (authority == null) { readGuardAuthority(state, command.duty()); return Effect().none(); }
                    return residentChanged(state, new ResidentChanged(command.duty(), authority));
                })
                .onCommand(GuardAuthorityRead.class, (state, command) -> {
                    if (!lifetime.equals(command.lifetime())) return Effect().none();
                    guardAuthoritySending.remove(command.duty(), PersistentResidentAuthority.ReadProjection.class);
                    if (command.failure() != null) { retryGuardAuthority(command.duty()); return Effect().none(); }
                    return residentChanged(state, new ResidentChanged(command.duty(), command.projection()));
                })
                .onCommand(GuardAuthorityReply.class, (state, command) -> {
                    if (!lifetime.equals(command.lifetime()) || !guardAuthoritySending.remove(command.duty(), command.request())) return Effect().none();
                    if (command.failure() != null) retryGuardAuthority(command.duty());
                    else readGuardAuthority(state, command.duty());
                    return Effect().none();
                })
                .onCommand(PlanServiceExit.class, (state, command) -> {
                    GuardRecruitmentState next;
                    try { next = command.event().apply(state); }
                    catch (IllegalArgumentException stale) { return Effect().reply(command.replyTo(), new Receipt(Status.REFUSED, state)); }
                    return Effect().persist(command.event()).thenRun(this::publish).thenReply(command.replyTo(), updated -> new Receipt(Status.PENDING, updated));
                })
                .onCommand(ServiceExitObserved.class, (state, command) -> {
                    try {
                        command.facts().require(command.actuation());
                        if (!command.actuation().execution().equals(command.event().execution())
                                || !command.facts().location().supportingSurface().equals(command.event().observed()))
                            return Effect().reply(command.replyTo(), new Receipt(Status.REFUSED, state));
                        command.event().apply(state);
                    } catch (IllegalArgumentException stale) { return Effect().reply(command.replyTo(), new Receipt(Status.REFUSED, state)); }
                    return Effect().persist(command.event()).thenRun(updated -> {
                        publish(updated); requestRetirement(command.event().duty(), GuardRecruitmentState.ReleaseOrigin.RETURNED_ITEM,
                                updated.appointments().get(command.event().duty()).retirement().orElseThrow());
                    }).thenReply(command.replyTo(), updated -> new Receipt(Status.PENDING, updated));
                })
                .onCommand(ServiceExitColdObserved.class, (state, command) -> {
                    try {
                        command.vacancy().require(command.body().body());
                        if (!command.body().body().owner().equals(new CanonicalOwnerId(state.owner().world(), CanonicalOwnerId.Kind.PHYSICAL_EXECUTION, command.event().execution().actorId()))
                                || !command.authority().owner().equals(command.event().expected().activity().target())
                                || !command.authority().permitsActuation(command.event().execution()) || command.body().travel().isPresent()
                                || !command.body().body().location().supportingSurface().equals(command.event().observed()))
                            return Effect().reply(command.replyTo(), new Receipt(Status.REFUSED, state));
                        command.event().apply(state);
                    } catch (IllegalArgumentException stale) { return Effect().reply(command.replyTo(), new Receipt(Status.REFUSED, state)); }
                    return Effect().persist(command.event()).thenRun(updated -> {
                        publish(updated); requestRetirement(command.event().duty(), GuardRecruitmentState.ReleaseOrigin.RETURNED_ITEM,
                                updated.appointments().get(command.event().duty()).retirement().orElseThrow());
                    }).thenReply(command.replyTo(), updated -> new Receipt(Status.PENDING, updated));
                })
                .onCommand(RecallReadUnavailable.class, (state, command) -> {
                    if (!lifetime.equals(command.lifetime())) return Effect().none();
                    throw new IllegalStateException("recall resource read unavailable; recovery retains exact release", command.failure());
                })
                .onCommand(RetirementLoanReply.class, this::retirementLoan)
                .onCommand(RetirementAuthorityReply.class, (state, command) -> {
                    if (!currentRetirement(state, command.lifetime(), command.duty(), command.origin(), command.expected())) return Effect().none();
                    return retirementAuthority(state, command.duty(), command.origin(), command.expected(), command.receipt().state(), false);
                })
                .onCommand(RetirementUnavailable.class, (state, command) -> {
                    if (!currentRetirement(state, command.lifetime(), command.duty(), command.origin(), command.expected())) return Effect().none();
                    throw new IllegalStateException("guard release peer unavailable; exact releases remain retained", command.cause());
                })
                .onCommand(TransferReply.class, this::transferReply)
                .onCommand(TransferUnavailable.class, (state, failure) -> {
                    if (!currentTransfer(state, failure.lifetime(), failure.expected())) return Effect().none();
                    throw new IllegalStateException("guard equipment peer unavailable; exact transfer remains retained", failure.cause());
                })
                .onCommand(ResumeEquipment.class, (state, command) -> {
                    if (!lifetime.equals(command.lifetime())) return Effect().none();
                    int end = Math.min(command.duties().size(), command.offset() + 16);
                    for (int index = command.offset(); index < end; index++) {
                        var duty = command.duties().get(index); var appointment = state.appointments().get(duty);
                        if (appointment != null) {
                            readGuardAuthority(state, duty);
                            resumeStock(state,duty);
                            readEquipment(appointment.equipmentOwner());
                            appointment.storedRecall().ifPresent(waiting -> requestRetirement(duty, GuardRecruitmentState.ReleaseOrigin.UNISSUED_STOCK, waiting.release()));
                            appointment.returnDisposal().ifPresent(disposal->requestDisposal(duty,disposal.request()));
                            appointment.equipmentTransfer().ifPresent(attempt -> requestTransfer(attempt.request()));
                            appointment.retirement().ifPresent(waiting -> requestRetirement(duty, GuardRecruitmentState.ReleaseOrigin.RETURNED_ITEM, waiting));
                            appointment.storedDeath().ifPresent(waiting -> requestStoredDeath(duty, waiting));
                        }
                    }
                    if (end < command.duties().size()) context.getSelf().tell(new ResumeEquipment(lifetime, command.duties(), end));
                    return Effect().none();
                })
                .onCommand(EquipmentReply.class, this::equipment)
                .onCommand(ResidentReply.class, this::resident)
                .onCommand(PeerUnavailable.class, (state, failure) -> {
                    if (!current(state, failure.lifetime(), failure.expected())) return Effect().none();
                    // The durable business intention remains pending. Pekko supervises
                    // recovery/backoff and retries the same operation, not a new offer.
                    throw new IllegalStateException("guard peer unavailable; retained intent will resume", failure.cause());
                }).build();
    }
    private Effect<GuardRecruitmentEvent,GuardRecruitmentState> stockBeforeDeath(GuardRecruitmentState state,GuardRecruitmentState.Appointment current,ResidentDeathNotice death,ActorRef<Receipt> reply) {
        var stock=current.stock().orElseThrow();var duty=current.duty().id();
        if(stock.phase()==GuardStockService.Phase.ACTIVE) {
            var release=new ResourceStockChange.Release(stock.access().target(),new OwnerOperationId(state.owner(),OwnerOperationId.Kind.RESOURCE_RELEASE,Math.incrementExact(state.lastOperationSequence())),stock.access());
            return Effect().persist(new GuardRecruitmentEvent.StockReleaseOpened(duty,release,Optional.of(death)))
                    .thenRun(next->{publish(next);resumeStock(next,duty);}).thenReply(reply,next->new Receipt(Status.PENDING,next));
        }
        return Effect().none().thenRun(next->resumeStock(next,duty)).thenReply(reply,next->new Receipt(Status.PENDING,next));
    }
    private void acceptStock(ResourceStockState next) {
        if(peers.stock().filter(peer->peer.owner().equals(next.owner())).isEmpty())throw new IllegalArgumentException("foreign guard stock publication");
        if(stockRead!=null && stockRead.revision()>next.revision())return;
        if(stockRead!=null && stockRead.revision()==next.revision() && !stockRead.equals(next))throw new IllegalStateException("conflicting stock publications");
        stockRead=next;
    }
    private Effect<GuardRecruitmentEvent,GuardRecruitmentState> selectSupply(GuardRecruitmentState state,SelectSupply command) {
        var current=state.appointments().get(command.selected().duty());var peer=peers.stock().orElse(null);
        var weapon=current==null?null:equipmentReads.get(current.equipmentOwner());
        if(current==null || peer==null || stockRead==null || weapon==null)return Effect().reply(command.reply(),new Receipt(Status.REFUSED,state));
        var permission=new GuardSupplyPermission(state,command.selected(),stockRead,weapon.state(),command.body(),peer.sources(),peer.maximumLoad());
        return rules.admitsSupply(permission)?stockEvent(state,command.selected(),command.reply()):Effect().reply(command.reply(),new Receipt(Status.REFUSED,state));
    }
    private Effect<GuardRecruitmentEvent,GuardRecruitmentState> stockEvent(GuardRecruitmentState state,GuardRecruitmentEvent.Stock event,ActorRef<Receipt> reply) {
        try {event.apply(state);}
        catch(IllegalArgumentException stale){return Effect().reply(reply,new Receipt(Status.REFUSED,state));}
        return Effect().persist(event).thenRun(next->{publish(next);resumeStock(next,event.duty());}).thenReply(reply,next->new Receipt(Status.CURRENT,next));
    }
    private Effect<GuardRecruitmentEvent,GuardRecruitmentState> prepareSupply(GuardRecruitmentState state,PrepareSupply command) {
        var current=state.appointments().get(command.duty());
        if(!state.owner().equals(command.target()) || current==null || current.stock().filter(stock->stock.access().equals(command.access()) && stock.supply().isPresent()).isEmpty()
                || state.lastOperationSequence()==Long.MAX_VALUE)return Effect().reply(command.reply(),new Receipt(Status.REFUSED,state));
        // The actual role owner allocates its own durable operation number.
        // Other guards' progress cannot stale a proposed global counter.
        ResourceStockChange.Transfer request;
        try {
            request=new ResourceStockChange.Transfer(command.access().target(),new OwnerOperationId(state.owner(),OwnerOperationId.Kind.RESOURCE_TRANSFER,state.lastOperationSequence()+1),
                    command.access(),command.step().observation().actuation(),current.stock().orElseThrow().supply().orElseThrow().order(),command.step());
        }catch(IllegalArgumentException stale){return Effect().reply(command.reply(),new Receipt(Status.REFUSED,state));}
        return stockEvent(state,new GuardRecruitmentEvent.SupplyPrepared(command.duty(),command.dutyRevision(),request),command.reply());
    }
    private boolean currentStock(GuardRecruitmentState state,UUID sourceLifetime,SubjectId duty,ResourceStockChange request) {
        var appointment=state.appointments().get(duty);
        if(!lifetime.equals(sourceLifetime) || appointment==null || appointment.stock().isEmpty())return false;
        var stock=appointment.stock().orElseThrow();
        return switch(request) {
            case ResourceStockChange.Borrow value -> stock.phase()==GuardStockService.Phase.ACQUIRING && stock.access().equals(value);
            case ResourceStockChange.Release value -> stock.phase()==GuardStockService.Phase.RELEASING && stock.release().equals(Optional.of(value));
            case ResourceStockChange.Transfer value -> stock.transfer().equals(Optional.of(value));
            default -> false;
        };
    }
    private Effect<GuardRecruitmentEvent,GuardRecruitmentState> stockReply(GuardRecruitmentState state,StockReply command) {
        if(!lifetime.equals(command.lifetime()))return Effect().none();
        stockRequests.remove(command.duty(),command.expected());
        if(!currentStock(state,command.lifetime(),command.duty(),command.expected()))return Effect().none();
        acceptStock(command.receipt().state());
        if(command.receipt().status()==PersistentResourceStock.Status.REFUSED && !stockRead.accepted(command.expected())) {
            GuardRecruitmentEvent.Stock refused=switch(command.expected()) {
                case ResourceStockChange.Borrow value -> new GuardRecruitmentEvent.StockAccessObserved(command.duty(),value,false);
                case ResourceStockChange.Transfer value -> new GuardRecruitmentEvent.SupplyRefused(command.duty(),value);
                case ResourceStockChange.Release ignored -> null; // An admitted native effect may still own this client footprint.
                default -> throw new IllegalArgumentException("guard stock reply has an undeclared operation role");
            };
            if(refused!=null)return persistStock(refused);
        }
        return stockProgress(state,switch(command.expected()) {
            case ResourceStockChange.Borrow borrow -> borrow.client();
            case ResourceStockChange.Release release -> release.access().client();
            case ResourceStockChange.Transfer transfer -> transfer.access().client();
            default -> throw new IllegalArgumentException("undeclared guard stock reply role");
        });
    }
    private Effect<GuardRecruitmentEvent,GuardRecruitmentState> persistStock(GuardRecruitmentEvent.Stock event) {
        return Effect().persist(event).thenRun(next->{
            publish(next);resumeStock(next,event.duty());
            if(event instanceof GuardRecruitmentEvent.StockAccessObserved || event instanceof GuardRecruitmentEvent.StockReleaseObserved)context.getSelf().tell(new ReviewRecall(lifetime));
        });
    }
    private Effect<GuardRecruitmentEvent,GuardRecruitmentState> stockProgress(GuardRecruitmentState state,CanonicalOwnerId client) {
        if(stockRead==null || client.kind()!=CanonicalOwnerId.Kind.COMBAT || !client.world().equals(state.owner().world()))return Effect().none();
        var appointment=state.appointments().get(client.subject());
        if(appointment==null || appointment.stock().isEmpty())return Effect().none();
        var stock=appointment.stock().orElseThrow();
        if(!stock.access().client().equals(client) || !stock.access().target().equals(stockRead.owner()))return Effect().none();
        if(stock.phase()==GuardStockService.Phase.ACQUIRING && stock.access().equals(stockRead.access().get(client)))
            return persistStock(new GuardRecruitmentEvent.StockAccessObserved(appointment.duty().id(),stock.access(),true));
        if(stock.transfer().isPresent()) {
            var closed=stockRead.closed().get(client);
            if(closed!=null && closed.observed().request().equals(stock.transfer().orElseThrow()))
                return persistStock(new GuardRecruitmentEvent.SupplySettled(appointment.duty().id(),closed));
        }
        if(stock.phase()==GuardStockService.Phase.RELEASING && stockRead.accepted(stock.release().orElseThrow()) && stock.transfer().isEmpty())
            return persistStock(new GuardRecruitmentEvent.StockReleaseObserved(appointment.duty().id(),stock.release().orElseThrow()));
        if(stock.phase()==GuardStockService.Phase.RELEASING && stock.access().equals(stockRead.access().get(client)) && !stockRead.pending().containsKey(client))resumeStock(state,appointment.duty().id());
        return Effect().none();
    }
    private void resumeStock(GuardRecruitmentState state,SubjectId duty) {
        var appointment=state.appointments().get(duty);if(appointment==null || appointment.stock().isEmpty())return;
        var stock=appointment.stock().orElseThrow();
        if(stock.phase()==GuardStockService.Phase.ACQUIRING){requestStock(duty,stock.access(),false);return;}
        stock.transfer().ifPresent(request->requestStock(duty,request,false));
        if(stock.phase()==GuardStockService.Phase.ACTIVE && appointment.duty().phase()==io.farfrontier.palemirror.frontier.v3.model.GuardDuty.Phase.RETURNING)
            context.getSelf().tell(new BeginStockRelease(lifetime,duty,Optional.empty()));
        if(stock.phase()==GuardStockService.Phase.RELEASING) {
            var release=stock.release().orElseThrow();
            if(stockRead==null){requestStock(duty,release,true);return;}
            if(stockRead.accepted(release))context.getSelf().tell(new ResumeStockRead(lifetime,stockRead,java.util.List.of(stock.access().client()),0));
            else if(stock.access().equals(stockRead.access().get(stock.access().client())) && !stockRead.pending().containsKey(stock.access().client()))requestStock(duty,release,false);
            else if(!stockRead.pending().containsKey(stock.access().client()))context.getLog().warn("guard stock release conflict duty={} expected={} actualAccess={} sourceRevision={}",
                    duty,release,stockRead.access().get(stock.access().client()),stockRead.revision());
        }
    }
    private void requestStock(SubjectId duty,ResourceStockChange expected,boolean readOnly) {
        if(expected.equals(stockRequests.get(duty)))return;
        var peer=peers.stock().filter(value->value.owner().equals(expected.target())).orElseThrow(()->new IllegalStateException("guard has no declared stock peer"));
        stockRequests.put(duty,expected);var requestLifetime=lifetime;
        Callable<CompletionStage<PersistentResourceStock.Receipt>> send=()->AskPattern.ask(peer.actor(),
                reply->readOnly?new PersistentResourceStock.Read(reply):new PersistentResourceStock.Change(expected,reply),settings.requestTimeout(),context.getSystem().scheduler());
        context.pipeToSelf(Patterns.retry(send,settings.retries(),settings.retryDelay(),context.getSystem()),(receipt,failure)->failure==null
                ?new StockReply(requestLifetime,duty,expected,receipt):new StockUnavailable(requestLifetime,duty,expected,failure));
    }
    private Effect<GuardRecruitmentEvent, GuardRecruitmentState> sightings(GuardRecruitmentState state, Sightings command) {
        if (state.revision() > Long.MAX_VALUE - command.facts().size()
                || state.security().observationRevision() > Long.MAX_VALUE - command.facts().size())
            return Effect().reply(command.replyTo(), new Receipt(Status.REFUSED, state));
        var next = state;
        try { for (var fact : command.facts()) next = fact.apply(next); }
        catch (IllegalArgumentException stale) { return Effect().reply(command.replyTo(), new Receipt(Status.REFUSED, state)); }
        return Effect().persist(new java.util.ArrayList<GuardRecruitmentEvent>(command.facts())).thenRun(this::publish)
                .thenReply(command.replyTo(), updated -> new Receipt(Status.CURRENT, updated));
    }
    private Effect<GuardRecruitmentEvent, GuardRecruitmentState> observe(GuardRecruitmentState state, GuardRecruitmentEvent event, ActorRef<Receipt> reply) {
        try { event.apply(state); }
        catch (IllegalArgumentException refused) { return Effect().reply(reply, new Receipt(Status.REFUSED, state)); }
        return Effect().persist(event).thenRun(next -> {
            publish(next);
            // A response may have kept a worn weapon on duty. Reconsider the
            // existing return once security changes; no polling or new borrower.
            if (maintenanceNeeded(next)) context.getSelf().tell(new ReviewRecall(lifetime));
        }).thenReply(reply, next -> new Receipt(Status.CURRENT, next));
    }
    private Effect<GuardRecruitmentEvent, GuardRecruitmentState> retireStoredDead(GuardRecruitmentState state, RetireStoredDead command) {
        var appointment = state.appointments().get(command.duty()); var item = command.equipment();
        if (!peers.residents().containsKey(command.death().target()) || !equipmentAddresses.containsKey(item.owner()))
            return Effect().reply(command.replyTo(), new Receipt(Status.REFUSED, state));
        if (appointment == null) return Effect().reply(command.replyTo(), new Receipt(Status.CURRENT, state));
        if (appointment.storedDeath().isPresent() || appointment.retirement().isPresent() || appointment.storedRecall().isPresent()) return Effect().reply(command.replyTo(), new Receipt(Status.PENDING, state));
        if (appointment.duty().revision() != command.dutyRevision() || appointment.equipmentTransfer().isPresent()
                || !appointment.duty().execution().actorId().equals(command.death().body().actorId())
                || !item.owner().equals(appointment.equipmentOwner()) || item.transfer().isPresent() || item.combatPending() || item.death().pending().isPresent()
                || !item.bodyCustodyReleased(command.death().body().actorId())
                || item.reservation().filter(loan -> !loan.operation().equals(appointment.reservation())).isPresent())
            return Effect().reply(command.replyTo(), new Receipt(Status.REFUSED, state));
        if(appointment.stock().filter(stock->!stock.closed()).isPresent())return stockBeforeDeath(state,appointment,command.death(),command.replyTo());
        var release = new ExactEquipmentChange.Release(appointment.equipmentOwner(), new OwnerOperationId(state.owner(), OwnerOperationId.Kind.EQUIPMENT_RELEASE,
                Math.incrementExact(state.lastOperationSequence())), appointment.reservation());
        var waiting = new GuardRecruitmentState.StoredDeath(command.death(), release);
        return Effect().persist(new GuardRecruitmentEvent.StoredDeathOpened(command.duty(), command.dutyRevision(), waiting))
                .thenRun(next -> { publish(next); requestStoredDeath(command.duty(), waiting); })
                .thenReply(command.replyTo(), next -> new Receipt(Status.PENDING, next));
    }
    private boolean currentStoredDeath(GuardRecruitmentState state, UUID responseLifetime, SubjectId duty, GuardRecruitmentState.StoredDeath expected) {
        var appointment = state.appointments().get(duty);
        return lifetime.equals(responseLifetime) && appointment != null && appointment.storedDeath().equals(Optional.of(expected));
    }
    private Effect<GuardRecruitmentEvent, GuardRecruitmentState> storedDeathLoan(GuardRecruitmentState state, StoredDeathLoanReply command) {
        if (!currentStoredDeath(state, command.lifetime(), command.duty(), command.expected())) return Effect().none();
        var receipt = command.receipt(); var release = command.expected().loan();
        if (!receipt.state().owner().equals(release.target())
                || receipt.status() != PersistentExactEquipment.Status.COMPLETED && receipt.status() != PersistentExactEquipment.Status.NO_CURRENT_CLAIM
                || receipt.state().reservation().filter(loan -> loan.operation().equals(release.reservation())).isPresent())
            throw new IllegalStateException("stored death requires the actual resource owner's exact absent-claim receipt");
        return Effect().persist(new GuardRecruitmentEvent.StoredDeathFinished(command.duty(), command.expected())).thenRun(this::publish);
    }
    private void requestStoredDeath(SubjectId duty, GuardRecruitmentState.StoredDeath waiting) {
        var responseLifetime = lifetime;
        Callable<CompletionStage<PersistentExactEquipment.Receipt>> send = () -> AskPattern.ask(equipmentAddresses.get(waiting.loan().target()),
                reply -> new PersistentExactEquipment.Change(waiting.loan(), reply), settings.requestTimeout(), context.getSystem().scheduler());
        context.pipeToSelf(Patterns.retry(send, settings.retries(), settings.retryDelay(), context.getSystem()), (receipt, failure) -> failure == null
                ? new StoredDeathLoanReply(responseLifetime, duty, waiting, receipt) : new StoredDeathUnavailable(responseLifetime, duty, waiting, failure));
    }
    private Effect<GuardRecruitmentEvent, GuardRecruitmentState> consider(GuardRecruitmentState state, Consider command) {
        var offer = command.offer();
        if (state.pending().filter(pending -> pending.offer().equals(offer)).isPresent())
            return Effect().reply(command.replyTo(), new Receipt(Status.PENDING, state));
        if (state.lastSettled().filter(settled -> settled.offer().equals(offer)).isPresent())
            return Effect().reply(command.replyTo(), new Receipt(state.lastSettled().orElseThrow().appointed() ? Status.APPOINTED : Status.REFUSED, state));
        if (!peers.residents().containsKey(offer.residentAuthority()) || !equipmentAddresses.containsKey(offer.equipmentOwner())
                || !offer.stockOwner().equals(offer.method()==io.farfrontier.palemirror.frontier.v3.model.combat.CombatMethod.CROSSBOW?peers.stock().map(StockPeer::owner):Optional.empty())
                || !rules.admits(state, tools, offer))
            return Effect().reply(command.replyTo(), new Receipt(Status.REFUSED, state));
        return Effect().persist(new GuardRecruitmentEvent.Opened(offer)).thenRun(this::publishAndResume)
                .thenReply(command.replyTo(), next -> new Receipt(Status.PENDING, next));
    }
    private Effect<GuardRecruitmentEvent, GuardRecruitmentState> prepareEquipment(GuardRecruitmentState state, PrepareEquipment command) {
        var visit = command.visit(); var appointment = state.appointments().get(visit.duty());
        if (!visit.target().equals(state.owner()) || appointment == null) return Effect().reply(command.replyTo(), new Receipt(Status.REFUSED, state));
        if (appointment.equipmentTransfer().filter(attempt -> GuardEquipmentVisit.of(attempt).equals(visit)).isPresent())
            return Effect().reply(command.replyTo(), new Receipt(Status.PENDING, state));
        if (appointment.lastEquipment().filter(done -> GuardEquipmentVisit.of(done.attempt()).equals(visit)).isPresent())
            return Effect().reply(command.replyTo(), new Receipt(appointment.lastEquipment().orElseThrow().result() == GuardRecruitmentState.EquipmentResult.REFUSED
                    ? Status.REFUSED : Status.EQUIPMENT_CLOSED, state));
        if (!equipmentAddresses.containsKey(visit.equipmentOwner()) || !rules.admits(state, visit))
            return Effect().reply(command.replyTo(), new Receipt(Status.REFUSED, state));
        ExactEquipmentChange.Transfer request;
        try { request = visit.prepare(appointment.duty(), Math.incrementExact(state.lastOperationSequence())); }
        catch (IllegalArgumentException malformed) { return Effect().reply(command.replyTo(), new Receipt(Status.REFUSED, state)); }
        return Effect().persist(new GuardRecruitmentEvent.EquipmentOpened(visit.dutyRevision(), request))
                .thenRun(next -> { publish(next); requestTransfer(request); })
                .thenReply(command.replyTo(), next -> new Receipt(Status.PENDING, next));
    }
    private boolean currentTransfer(GuardRecruitmentState state, UUID responseLifetime, ExactEquipmentChange.Transfer request) {
        return lifetime.equals(responseLifetime) && currentTransfer(state, request);
    }
    static boolean currentTransfer(GuardRecruitmentState state, ExactEquipmentChange.Transfer request) {
        // Equipment publications are shared home facts. Interpret guard executions
        // only for this security owner's own retained transfer, never farming
        // or another client's equipment operation.
        if (!state.owner().equals(request.operation().producer())) return false;
        var duty = request.actuation().execution().activityOwnerId();
        var appointment = state.appointments().get(duty);
        return appointment != null && appointment.equipmentTransfer().filter(attempt -> attempt.request().equals(request)).isPresent();
    }
    private Effect<GuardRecruitmentEvent,GuardRecruitmentState> prepareReturnDisposal(GuardRecruitmentState state,PrepareReturnDisposal command) {
        var appointment=state.appointments().get(command.duty());
        if(appointment!=null && appointment.returnDisposal().filter(value->value.request().equals(command.request())).isPresent())
            return Effect().reply(command.replyTo(),new Receipt(Status.PENDING,state));
        var read=equipmentReads.get(command.request().target());
        if(!equipmentAddresses.containsKey(command.request().target()) || read==null || !command.request().matches(read.state()))
            return Effect().reply(command.replyTo(),new Receipt(Status.REFUSED,state));
        var event=new GuardRecruitmentEvent.ReturnDisposalOpened(command.duty(),command.dutyRevision(),command.request());
        try{event.apply(state);}catch(IllegalArgumentException stale){return Effect().reply(command.replyTo(),new Receipt(Status.REFUSED,state));}
        return Effect().persist(event).thenRun(next->{publish(next);requestDisposal(command.duty(),command.request());})
                .thenReply(command.replyTo(),next->new Receipt(Status.PENDING,next));
    }
    private boolean currentDisposal(GuardRecruitmentState state,UUID responseLifetime,SubjectId duty,EquipmentActorDrop.Prepared expected) {
        var appointment=state.appointments().get(duty);
        return lifetime.equals(responseLifetime) && appointment!=null && appointment.returnDisposal().filter(value->value.request().equals(expected)).isPresent();
    }
    private void requestDisposal(SubjectId duty,EquipmentActorDrop.Prepared request) {
        var operationLifetime=lifetime;
        Callable<CompletionStage<PersistentExactEquipment.Receipt>> send=()->AskPattern.ask(equipmentAddresses.get(request.target()),
                reply->new PersistentExactEquipment.Change(request,reply),settings.requestTimeout(),context.getSystem().scheduler());
        context.pipeToSelf(Patterns.retry(send,settings.retries(),settings.retryDelay(),context.getSystem()),(receipt,failure)->failure==null
                ?new ReturnDisposalReply(operationLifetime,duty,request,receipt):new ReturnDisposalUnavailable(operationLifetime,duty,request,failure));
    }
    private Effect<GuardRecruitmentEvent,GuardRecruitmentState> returnDisposalReply(GuardRecruitmentState state,ReturnDisposalReply command) {
        if(!currentDisposal(state,command.lifetime(),command.duty(),command.expected()))return Effect().none();
        var receipt=command.receipt();var request=command.expected();
        if(!receipt.state().owner().equals(request.target()))throw new IllegalStateException("foreign return disposal owner reply");
        var closed=receipt.state().actorDrop().lastClosed().filter(value->value.observed().request().equals(request));
        if(closed.isPresent())return settleDisposal(command.duty(),request,closed);
        if(receipt.status()==PersistentExactEquipment.Status.COMPLETED && receipt.state().actorDrop().pending().filter(value->value.request().equals(request)).isPresent())return Effect().none();
        if(receipt.status()==PersistentExactEquipment.Status.REJECTED && receipt.state().acceptedSequences().getOrDefault(state.owner(),0L)<request.operation().sequence())
            return settleDisposal(command.duty(),request,Optional.empty());
        throw new IllegalStateException("return disposal reply proves neither exact preparation nor refusal");
    }
    private Effect<GuardRecruitmentEvent,GuardRecruitmentState> settleDisposal(SubjectId duty,EquipmentActorDrop.Prepared request,Optional<EquipmentActorDrop.Closed> closed) {
        return Effect().persist(new GuardRecruitmentEvent.ReturnDisposalFinished(duty,request,closed)).thenRun(next->{
            publish(next);next.appointments().get(duty).storedRecall().ifPresent(waiting->requestRetirement(duty,GuardRecruitmentState.ReleaseOrigin.UNISSUED_STOCK,waiting.release()));
        });
    }
    private Effect<GuardRecruitmentEvent, GuardRecruitmentState> transferReply(GuardRecruitmentState state, TransferReply command) {
        if (!currentTransfer(state, command.lifetime(), command.expected())) return Effect().none();
        var receipt = command.receipt(); var request = command.expected();
        if (!receipt.state().owner().equals(request.target())) throw new IllegalStateException("equipment transfer replied for another item owner");
        var settled = receipt.state().lastClosedTransfer().filter(value -> value.observed().transfer().equals(request));
        if (settled.isPresent()) return settleEquipment(settled.orElseThrow());
        if (receipt.status() == PersistentExactEquipment.Status.COMPLETED
                && receipt.state().transfer().filter(value -> value.request().equals(request)).isPresent()) return Effect().none();
        if (receipt.status() == PersistentExactEquipment.Status.REJECTED
                && receipt.state().acceptedSequences().getOrDefault(state.owner(), 0L) < request.operation().sequence())
            return Effect().persist(new GuardRecruitmentEvent.EquipmentRefused(request)).thenRun(this::publish);
        throw new IllegalStateException("equipment reply does not prove this exact transfer, refusal or closure");
    }
    private Effect<GuardRecruitmentEvent, GuardRecruitmentState> equipmentChanged(GuardRecruitmentState state, PersistentExactEquipment.Projection projection) {
        if (projection.sequence() != projection.state().revision() || !equipmentAddresses.containsKey(projection.state().owner()))
            throw new IllegalArgumentException("invalid equipment projection revision or peer");
        var prior = equipmentReads.get(projection.state().owner());
        if (prior != null && projection.sequence() < prior.sequence()) return Effect().none();
        if (prior != null && projection.sequence() == prior.sequence() && !projection.equals(prior)) throw new IllegalStateException("conflicting equipment publications");
        equipmentReads.put(projection.state().owner(), projection);
        var disposed=projection.state().actorDrop().lastClosed().orElse(null);
        if(disposed!=null) {
            var request=disposed.observed().request();var duty=request.actuation().execution().activityOwnerId();
            if(currentDisposal(state,lifetime,duty,request))return settleDisposal(duty,request,Optional.of(disposed));
        }
        // The receipt stays with the item, so a restart between its change and ours finds it again here.
        var handled = projection.state().coldUse().last().orElse(null);
        if (handled != null) {
            var duty = handled.request().activity().execution().activityOwnerId();
            if (state.coldHandover(duty, handled)) return Effect().persist(new GuardRecruitmentEvent.ColdHandled(duty, handled)).thenRun(next -> {
                publish(next);
                next.appointments().get(duty).storedRecall().ifPresent(waiting -> requestRetirement(duty, GuardRecruitmentState.ReleaseOrigin.UNISSUED_STOCK, waiting.release()));
            });
        }
        var closed = projection.state().lastClosedTransfer().orElse(null);
        if (closed == null || !closed.target().equals(projection.state().owner())
                || !(closed.observed().transfer() instanceof ExactEquipmentChange.Transfer transfer && currentTransfer(state, lifetime, transfer))) return recall(state);
        return settleEquipment(closed);
    }
    private Effect<GuardRecruitmentEvent, GuardRecruitmentState> economyChanged(GuardRecruitmentState state, EconomyChanged command) {
        var projection = command.projection(); var policy = projection.state();
        if (projection.sequence() != policy.revision() || !policy.owner().equals(new CanonicalOwnerId(
                state.owner().world(), CanonicalOwnerId.Kind.SETTLEMENT_ECONOMY, state.owner().subject())))
            throw new IllegalArgumentException("recall received a foreign economic publication");
        if (economicRead != null && policy.revision() < economicRead.revision()) return Effect().none();
        if (economicRead != null && policy.revision() == economicRead.revision() && !policy.equals(economicRead))
            throw new IllegalStateException("conflicting economic publications");
        economicRead = policy; return recall(state);
    }
    private Effect<GuardRecruitmentEvent, GuardRecruitmentState> recall(GuardRecruitmentState state) {
        if (economicRead == null) return Effect().none();
        if (state.appointments().values().stream().noneMatch(value->value.stock().filter(stock->stock.phase()==GuardStockService.Phase.REFUSED).isPresent()
                    || Optional.ofNullable(equipmentReads.get(value.equipmentOwner())).map(PersistentExactEquipment.Projection::state).filter(ExactEquipmentState::storedSourceLost).isPresent())
                && !maintenanceNeeded(state)
                && state.appointments().size() <= Math.min(state.policy().staffingLimit(), economicRead.guardTarget())
                && state.appointments().values().stream().allMatch(value -> economicRead.permissions().permits(
                    io.farfrontier.palemirror.frontier.v3.model.ResidentWorkKind.GUARD, value.duty().execution().actorId()))) return Effect().none();
        for (var appointment : state.appointments().values().stream().sorted(java.util.Comparator.comparing(value -> value.duty().id())).toList()) {
            var item = Optional.ofNullable(equipmentReads.get(appointment.equipmentOwner())).map(PersistentExactEquipment.Projection::state);
            var purpose = rules.recall(new GuardRecruitmentRules.RecallInput(state, economicRead, appointment, item), tools);
            if (purpose.isEmpty()) continue;
            var duty = appointment.duty();
            if (purpose.orElseThrow() == GuardRecruitmentRules.RecallPurpose.RETURN_ISSUED)
                return Effect().persist(new GuardRecruitmentEvent.ReturnSelected(economicRead.owner(), economicRead.revision(), duty.id(), duty.revision())).thenRun(next->{publish(next);resumeStock(next,duty.id());});
            if(appointment.stock().filter(stock->!stock.closed()).isPresent()) {
                if(appointment.stock().orElseThrow().phase()==GuardStockService.Phase.ACTIVE)context.getSelf().tell(new BeginStockRelease(lifetime,duty.id(),Optional.empty()));
                else resumeStock(state,duty.id());
                return Effect().none();
            }
            var loan = new ExactEquipmentChange.Release(appointment.equipmentOwner(), new OwnerOperationId(state.owner(), OwnerOperationId.Kind.EQUIPMENT_RELEASE,
                    state.lastOperationSequence() + 1), appointment.reservation());
            var activity = new ResidentAuthorityChange.Release(new CanonicalOwnerId(state.owner().world(), CanonicalOwnerId.Kind.ACTOR_EXECUTION, duty.execution().actorId()),
                    new OwnerOperationId(state.owner(), OwnerOperationId.Kind.ACTIVITY_RELEASE, state.lastOperationSequence() + 2), duty.execution().generation(), duty.execution());
            var waiting = new GuardRecruitmentState.StoredRecall(new GuardRecruitmentState.Retirement(loan, activity, GuardRecruitmentState.RetirementPhase.RELEASING_LOAN));
            return Effect().persist(new GuardRecruitmentEvent.StoredRecallOpened(economicRead.owner(), economicRead.revision(), duty.id(), duty.revision(), waiting))
                    .thenRun(next -> { publish(next); requestRetirement(duty.id(), GuardRecruitmentState.ReleaseOrigin.UNISSUED_STOCK, waiting.release()); });
        }
        return Effect().none();
    }
    private boolean maintenanceNeeded(GuardRecruitmentState state) {
        return state.appointments().values().stream().anyMatch(appointment -> GuardRecruitmentRules.maintenanceRequired(appointment,
                Optional.ofNullable(equipmentReads.get(appointment.equipmentOwner())).map(PersistentExactEquipment.Projection::state), tools));
    }
    private void readEquipment(CanonicalOwnerId resource) {
        var operationLifetime = lifetime;
        Callable<CompletionStage<PersistentExactEquipment.Receipt>> send = () -> AskPattern.ask(equipmentAddresses.get(resource),
                PersistentExactEquipment.Read::new, settings.requestTimeout(), context.getSystem().scheduler());
        context.pipeToSelf(Patterns.retry(send, settings.retries(), settings.retryDelay(), context.getSystem()), (receipt, failure) -> failure == null
                ? new EquipmentChanged(new PersistentExactEquipment.Projection(receipt.state().revision(), receipt.state()))
                : new RecallReadUnavailable(operationLifetime, resource, failure));
    }
    private Effect<GuardRecruitmentEvent, GuardRecruitmentState> settleEquipment(ExactEquipmentChange.Closed closed) {
        var duty = closed.observed().transfer().execution().activityOwnerId();
        return Effect().persist(new GuardRecruitmentEvent.EquipmentSettled(closed)).thenRun(next -> {
            publish(next); next.appointments().get(duty).retirement().ifPresent(waiting -> requestRetirement(duty, GuardRecruitmentState.ReleaseOrigin.RETURNED_ITEM, waiting));
        });
    }
    private Optional<GuardRecruitmentState.Retirement> release(GuardRecruitmentState state, SubjectId duty, GuardRecruitmentState.ReleaseOrigin origin) {
        var appointment = state.appointments().get(duty);
        if (appointment == null) return Optional.empty();
        return switch (origin) {
            case RETURNED_ITEM -> appointment.retirement();
            case UNISSUED_STOCK -> appointment.storedRecall().map(GuardRecruitmentState.StoredRecall::release);
        };
    }
    private boolean currentRetirement(GuardRecruitmentState state, UUID responseLifetime, SubjectId duty,
            GuardRecruitmentState.ReleaseOrigin origin, GuardRecruitmentState.Retirement expected) {
        return lifetime.equals(responseLifetime) && release(state, duty, origin).equals(Optional.of(expected));
    }
    private Effect<GuardRecruitmentEvent, GuardRecruitmentState> retirementLoan(GuardRecruitmentState state, RetirementLoanReply command) {
        if (!currentRetirement(state, command.lifetime(), command.duty(), command.origin(), command.expected())) return Effect().none();
        var waiting = command.expected(); var receipt = command.receipt();
        if (waiting.phase() != GuardRecruitmentState.RetirementPhase.RELEASING_LOAN || !receipt.state().owner().equals(waiting.loan().target())
                || receipt.status() != PersistentExactEquipment.Status.COMPLETED && receipt.status() != PersistentExactEquipment.Status.NO_CURRENT_CLAIM
                || receipt.state().reservation().filter(claim -> claim.operation().equals(waiting.loan().reservation())).isPresent())
            throw new IllegalStateException("guard retirement lacks its exact released equipment claim");
        return advanceRetirement(command.duty(), command.origin(), waiting, command.origin() == GuardRecruitmentState.ReleaseOrigin.RETURNED_ITEM
                ? GuardRecruitmentState.RetirementPhase.CLEARING_SERVICE : GuardRecruitmentState.RetirementPhase.RELEASING_ACTIVITY);
    }
    private Effect<GuardRecruitmentEvent, GuardRecruitmentState> authorityPublished(GuardRecruitmentState state, AuthorityPublished command) {
        var projection = command.projection();
        if (projection.sequence() < 0 || !peers.residents().containsKey(projection.state().owner()))
            throw new IllegalArgumentException("guard publication lost its declared resident authority");
        authorityPublications.merge(projection.state().owner(), projection.sequence(), Math::max);
        var appointments = state.appointments().values().stream()
                .filter(value -> value.duty().execution().actorId().equals(projection.state().owner().subject())).toList();
        if (appointments.size() > 1) throw new IllegalStateException("resident publication has competing guard roles");
        return appointments.isEmpty() ? Effect().none() : residentChanged(state, new ResidentChanged(appointments.getFirst().duty().id(), projection));
    }
    private Effect<GuardRecruitmentEvent, GuardRecruitmentState> residentChanged(GuardRecruitmentState state, ResidentChanged command) {
        var appointment = state.appointments().get(command.duty()); if (appointment == null) return Effect().none();
        var authority = command.projection().state(); var duty = appointment.duty();
        if (!authority.owner().equals(new CanonicalOwnerId(state.owner().world(), CanonicalOwnerId.Kind.ACTOR_EXECUTION, duty.execution().actorId())))
            throw new IllegalArgumentException("guard handoff received another resident authority");
        var previous = guardAuthorities.get(command.duty());
        if (previous != null && previous.sequence() > command.projection().sequence()) return Effect().none();
        if (previous != null && previous.sequence() == command.projection().sequence() && !previous.equals(command.projection()))
            throw new IllegalStateException("conflicting guard authority publications");
        guardAuthorities.put(command.duty(), command.projection());
        if (appointment.retirement().isPresent()) return retirementAuthority(state, command.duty(), GuardRecruitmentState.ReleaseOrigin.RETURNED_ITEM,
                appointment.retirement().orElseThrow(), command.projection().state(), true);
        if (appointment.storedRecall().isPresent()) return retirementAuthority(state, command.duty(), GuardRecruitmentState.ReleaseOrigin.UNISSUED_STOCK,
                appointment.storedRecall().orElseThrow().release(), command.projection().state(), true);
        if (!authority.alive() || appointment.storedDeath().isPresent() || appointment.returnDisposal().isPresent()) return Effect().none();
        var resumed = authority.current().filter(grant -> grant.controller().equals(state.owner())
                && grant.request().admission() == ResidentAuthorityChange.Admission.RESUME
                && grant.request().continuation().equals(Optional.of(duty.execution())));
        if (resumed.isPresent()) return Effect().persist(new GuardRecruitmentEvent.Resumed(duty.id(), resumed.orElseThrow()))
                .thenRun(next -> { publish(next); resumeStock(next, duty.id()); });
        var waiting = authority.pending().orElse(null);
        if (waiting != null) {
            boolean predecessor = authority.current().filter(grant -> grant.controller().equals(state.owner()) && grant.execution().equals(duty.execution())).isPresent();
            boolean resuming = waiting.change() instanceof ResidentAuthorityChange.Acquire acquire
                    && acquire.admission() == ResidentAuthorityChange.Admission.RESUME
                    && acquire.continuation().equals(Optional.of(duty.execution()));
            if (!predecessor && !resuming) return Effect().none();
            if (appointment.stock().filter(stock -> stock.phase() == GuardStockService.Phase.ACTIVE).isPresent()
                    && waiting.change() instanceof ResidentAuthorityChange.Acquire acquire && acquire.admission() == ResidentAuthorityChange.Admission.SUSPEND)
                return Effect().persist(new GuardRecruitmentEvent.SuspendedStock(duty.id(), acquire)).thenRun(next -> {
                    publish(next); resumeStock(next, duty.id()); retryGuardAuthority(duty.id());
                });
            if (appointment.equipmentTransfer().isPresent() || appointment.stock().filter(stock -> !stock.closed()).isPresent()) {
                retryGuardAuthority(duty.id()); return Effect().none();
            }
            if (predecessor && !waiting.activityReady()) sendGuardAuthority(state, duty.id(), new ResidentAuthorityChange.Checkpoint(
                    waiting.change(), ResidentAuthorityChange.Party.ACTIVITY, state.owner()));
            else if (resuming && !waiting.resumeReady()) sendGuardAuthority(state, duty.id(), new ResidentAuthorityChange.Checkpoint(
                    waiting.change(), ResidentAuthorityChange.Party.RESUMING_ACTIVITY, state.owner()));
        } else if (authority.current().isEmpty() && !authority.continuations().isEmpty()) {
            var retained = authority.continuations().getFirst();
            if (retained.controller().equals(state.owner()) && retained.execution().equals(duty.execution()))
                sendGuardAuthority(state, duty.id(), new ResidentAuthorityChange.Acquire(authority.owner(), new OwnerOperationId(state.owner(),
                        OwnerOperationId.Kind.ACTIVITY_RESUME, Math.incrementExact(authority.acceptedSequences().get(state.owner()))), authority.generation(),
                        Optional.empty(), retained.request().activity(), ResidentAuthorityChange.Admission.RESUME, Optional.of(retained.execution())));
        }
        return Effect().none();
    }
    private void retryGuardAuthority(SubjectId duty) {
        if (guardAuthorityScheduled.add(duty)) context.scheduleOnce(Duration.ofMillis(200), context.getSelf(), new ContinueGuardAuthority(lifetime, duty));
    }
    private void readGuardAuthority(GuardRecruitmentState state, SubjectId duty) {
        var appointment = state.appointments().get(duty);
        if (appointment == null || guardAuthoritySending.containsKey(duty)) return;
        var target = new CanonicalOwnerId(state.owner().world(), CanonicalOwnerId.Kind.ACTOR_EXECUTION, appointment.duty().execution().actorId());
        guardAuthoritySending.put(duty, PersistentResidentAuthority.ReadProjection.class);
        context.pipeToSelf(AskPattern.<PersistentResidentAuthority.Command, PersistentResidentAuthority.Projection>ask(peers.residents().get(target),
                PersistentResidentAuthority.ReadProjection::new, settings.requestTimeout(), context.getSystem().scheduler()),
                (projection, failure) -> new GuardAuthorityRead(lifetime, duty, projection, failure));
    }
    private void sendGuardAuthority(GuardRecruitmentState state, SubjectId duty, Object request) {
        if (guardAuthoritySending.containsKey(duty)) { retryGuardAuthority(duty); return; }
        var target = request instanceof ResidentAuthorityChange.Checkpoint checkpoint ? checkpoint.change().target() : ((ResidentAuthorityChange) request).target();
        guardAuthoritySending.put(duty, request);
        context.pipeToSelf(AskPattern.<PersistentResidentAuthority.Command, PersistentResidentAuthority.Receipt>ask(peers.residents().get(target),
                reply -> request instanceof ResidentAuthorityChange.Checkpoint checkpoint ? new PersistentResidentAuthority.Checkpoint(checkpoint, reply)
                        : new PersistentResidentAuthority.Change((ResidentAuthorityChange) request, reply), settings.requestTimeout(), context.getSystem().scheduler()),
                (receipt, failure) -> new GuardAuthorityReply(lifetime, duty, request, failure));
    }
    private Effect<GuardRecruitmentEvent, GuardRecruitmentState> retirementAuthority(GuardRecruitmentState state, SubjectId duty,
            GuardRecruitmentState.ReleaseOrigin origin, GuardRecruitmentState.Retirement waiting, ResidentAuthorityState authority, boolean fromPublication) {
        if (!authority.owner().equals(waiting.activity().target())) throw new IllegalArgumentException("guard release received another resident's authority");
        if (waiting.phase() == GuardRecruitmentState.RetirementPhase.RELEASING_LOAN) return Effect().none();
        boolean retained = authority.current().stream().anyMatch(grant -> grant.execution().equals(waiting.activity().execution()))
                || authority.continuations().stream().anyMatch(grant -> grant.execution().equals(waiting.activity().execution()));
        boolean released = authority.acceptedSequences().getOrDefault(state.owner(), 0L) == waiting.activity().operation().sequence()
                && !retained && authority.pending().filter(pending -> pending.change().equals(waiting.activity())).isEmpty();
        if (!authority.alive() || released) {
            GuardRecruitmentEvent event = switch (origin) {
                case RETURNED_ITEM -> new GuardRecruitmentEvent.Retired(duty, waiting);
                case UNISSUED_STOCK -> new GuardRecruitmentEvent.StoredRecallRetired(duty, new GuardRecruitmentState.StoredRecall(waiting));
            };
            return Effect().persist(event).thenRun(this::publish);
        }
        var pending = authority.pending().filter(value -> value.change().equals(waiting.activity()));
        if (pending.isPresent()) {
            if (waiting.phase() == GuardRecruitmentState.RetirementPhase.RELEASING_ACTIVITY)
                return advanceRetirement(duty, origin, waiting, GuardRecruitmentState.RetirementPhase.CHECKPOINTING);
            if (waiting.phase() == GuardRecruitmentState.RetirementPhase.CHECKPOINTING && pending.orElseThrow().activityReady())
                return advanceRetirement(duty, origin, waiting, GuardRecruitmentState.RetirementPhase.WAITING_PHYSICAL);
        } else if (fromPublication && waiting.phase() == GuardRecruitmentState.RetirementPhase.RELEASING_ACTIVITY && authority.permitsActuation(waiting.activity().execution()))
            return Effect().none().thenRun(ignored -> requestRetirement(duty, origin, waiting));
        return Effect().none();
    }
    private Effect<GuardRecruitmentEvent, GuardRecruitmentState> advanceRetirement(SubjectId duty, GuardRecruitmentState.ReleaseOrigin origin,
            GuardRecruitmentState.Retirement expected, GuardRecruitmentState.RetirementPhase phase) {
        GuardRecruitmentEvent event = switch (origin) {
            case RETURNED_ITEM -> new GuardRecruitmentEvent.RetirementAdvanced(duty, expected, phase);
            case UNISSUED_STOCK -> new GuardRecruitmentEvent.StoredRecallAdvanced(duty, new GuardRecruitmentState.StoredRecall(expected), phase);
        };
        return Effect().persist(event).thenRun(next -> { publish(next); requestRetirement(duty, origin, release(next, duty, origin).orElseThrow()); });
    }
    private void requestRetirement(SubjectId duty, GuardRecruitmentState.ReleaseOrigin origin, GuardRecruitmentState.Retirement waiting) {
        var operationLifetime = lifetime;
        if (waiting.phase() == GuardRecruitmentState.RetirementPhase.RELEASING_LOAN) {
            Callable<CompletionStage<PersistentExactEquipment.Receipt>> send = () -> AskPattern.ask(equipmentAddresses.get(waiting.loan().target()),
                    reply -> new PersistentExactEquipment.Change(waiting.loan(), reply), settings.requestTimeout(), context.getSystem().scheduler());
            context.pipeToSelf(Patterns.retry(send, settings.retries(), settings.retryDelay(), context.getSystem()), (receipt, failure) -> failure == null
                    ? new RetirementLoanReply(operationLifetime, duty, origin, waiting, receipt) : new RetirementUnavailable(operationLifetime, duty, origin, waiting, failure));
        } else if (waiting.phase() != GuardRecruitmentState.RetirementPhase.WAITING_PHYSICAL && waiting.phase() != GuardRecruitmentState.RetirementPhase.CLEARING_SERVICE) {
            Callable<CompletionStage<PersistentResidentAuthority.Receipt>> send = () -> AskPattern.ask(peers.residents().get(waiting.activity().target()),
                    reply -> waiting.phase() == GuardRecruitmentState.RetirementPhase.RELEASING_ACTIVITY
                        ? new PersistentResidentAuthority.Change(waiting.activity(), reply)
                        : new PersistentResidentAuthority.Checkpoint(new ResidentAuthorityChange.Checkpoint(waiting.activity(), ResidentAuthorityChange.Party.ACTIVITY, initial.owner()), reply),
                    settings.requestTimeout(), context.getSystem().scheduler());
            context.pipeToSelf(Patterns.retry(send, settings.retries(), settings.retryDelay(), context.getSystem()), (receipt, failure) -> failure == null
                    ? new RetirementAuthorityReply(operationLifetime, duty, origin, waiting, receipt) : new RetirementUnavailable(operationLifetime, duty, origin, waiting, failure));
        } else {
            context.pipeToSelf(AskPattern.<PersistentResidentAuthority.Command, PersistentResidentAuthority.Receipt>ask(peers.residents().get(waiting.activity().target()),
                    PersistentResidentAuthority.Read::new, settings.requestTimeout(), context.getSystem().scheduler()), (receipt, failure) -> failure == null
                    ? new RetirementAuthorityReply(operationLifetime, duty, origin, waiting, receipt) : new RetirementUnavailable(operationLifetime, duty, origin, waiting, failure));
        }
    }
    private void requestTransfer(ExactEquipmentChange.Transfer request) {
        var operationLifetime = lifetime;
        Callable<CompletionStage<PersistentExactEquipment.Receipt>> send = () -> AskPattern.ask(equipmentAddresses.get(request.target()),
                reply -> new PersistentExactEquipment.Change(request, reply), settings.requestTimeout(), context.getSystem().scheduler());
        context.pipeToSelf(Patterns.retry(send, settings.retries(), settings.retryDelay(), context.getSystem()), (receipt, failure) ->
                failure == null ? new TransferReply(operationLifetime, request, receipt) : new TransferUnavailable(operationLifetime, request, failure));
    }
    private boolean current(GuardRecruitmentState state, UUID responseLifetime, GuardRecruitmentState.Pending expected) {
        return lifetime.equals(responseLifetime) && state.pending().equals(Optional.of(expected));
    }
    private Effect<GuardRecruitmentEvent, GuardRecruitmentState> equipment(GuardRecruitmentState state, EquipmentReply command) {
        if (!current(state, command.lifetime(), command.expected())) return Effect().none();
        var attempt = command.expected(); var result = command.receipt();
        if (!result.state().owner().equals(attempt.offer().equipmentOwner())) throw new IllegalStateException("equipment peer replied for another canonical owner");
        GuardRecruitmentEvent event;
        if (attempt.phase() == GuardRecruitmentState.Phase.RESERVING) {
            if (result.status() == PersistentExactEquipment.Status.COMPLETED && result.state().reservation().equals(Optional.of(attempt.reserve())))
                event = new GuardRecruitmentEvent.Reserved(attempt.offer().operation());
            else if (result.status() == PersistentExactEquipment.Status.REJECTED) event = new GuardRecruitmentEvent.Rejected(attempt.offer().operation());
            else throw new IllegalStateException("equipment reply does not establish the exact reservation outcome");
        } else if (attempt.phase() == GuardRecruitmentState.Phase.RELEASING) {
            if ((result.status() != PersistentExactEquipment.Status.COMPLETED && result.status() != PersistentExactEquipment.Status.NO_CURRENT_CLAIM)
                    || result.state().reservation().filter(claim -> claim.operation().equals(attempt.reserve().operation())).isPresent())
                throw new IllegalStateException("equipment release lacks its exact absent claim");
            event = new GuardRecruitmentEvent.Released(attempt.offer().operation());
        } else throw new IllegalStateException("equipment result reached a resident acquisition step");
        return Effect().persist(event).thenRun(this::publishAndResume);
    }
    private Effect<GuardRecruitmentEvent, GuardRecruitmentState> resident(GuardRecruitmentState state, ResidentReply command) {
        if (!current(state, command.lifetime(), command.expected())) return Effect().none();
        var attempt = command.expected(); var result = command.receipt();
        if (attempt.phase() != GuardRecruitmentState.Phase.ACQUIRING || !result.state().owner().equals(attempt.acquire().target()))
            throw new IllegalStateException("resident result lost its exact target and acquisition step");
        if (result.status() == PersistentResidentAuthority.Status.PENDING) throw new IllegalStateException("vacant guard acquisition unexpectedly remains pending");
        var retained = java.util.stream.Stream.concat(result.state().current().stream(), result.state().continuations().stream())
                .filter(grant -> grant.request().equals(attempt.acquire())).findFirst();
        GuardRecruitmentEvent event;
        if (retained.isPresent()) event = new GuardRecruitmentEvent.Appointed(attempt.offer().operation(), retained.orElseThrow().execution());
        else if (result.status() == PersistentResidentAuthority.Status.REJECTED || result.status() == PersistentResidentAuthority.Status.DEAD
                || result.state().acceptedSequences().getOrDefault(state.owner(), 0L) >= attempt.acquire().operation().sequence())
            event = new GuardRecruitmentEvent.Compensating(attempt.offer().operation());
        else throw new IllegalStateException("resident reply does not establish acquisition or refusal");
        return Effect().persist(event).thenRun(next -> {
            publishAndResume(next);
            if (event instanceof GuardRecruitmentEvent.Appointed) {
                // Acquisition can publish before Appointed exists; that early
                // notification has no duty to address. Read after admission so
                // current guard consumers do not wait for an unrelated handoff.
                readGuardAuthority(next, attempt.offer().duty());
                resumeStock(next, attempt.offer().duty());
                // Staffing may have changed while reservation/acquisition was in flight.
                // Recheck the retained current policy after the appointment exists.
                if (economicRead != null) context.getSelf().tell(new EconomyChanged(
                        new PersistentSettlementEconomy.Projection(economicRead.revision(), economicRead)));
            }
        });
    }
    private void publish(GuardRecruitmentState state) {
        guardAuthorities.keySet().retainAll(state.appointments().keySet());
        guardAuthoritySending.keySet().retainAll(state.appointments().keySet());
        if (lastSequenceNumber(context) != state.revision()) throw new IllegalStateException("security journal diverged from its canonical revision");
        publications.tell(new Projection(state.revision(), state));
    }
    private void publishAndResume(GuardRecruitmentState state) { publish(state); state.pending().ifPresent(this::request); }
    private boolean peerReceived(Command expected) {
        if (expected instanceof EquipmentChanged item) {
            var current = equipmentReads.get(item.projection().state().owner());
            return current != null && current.sequence() >= item.projection().sequence();
        }
        if (expected instanceof RegisterEquipment item) {
            var owner = item.current().state().owner(); var current = equipmentReads.get(owner);
            return item.actor().equals(equipmentAddresses.get(owner)) && current != null && current.sequence() >= item.current().sequence();
        }
        if (expected instanceof AuthorityPublished person) {
            return authorityPublications.getOrDefault(person.projection().state().owner(), -1L) >= person.projection().sequence();
        }
        if (expected instanceof StockChanged stock) return stockRead != null && stockRead.revision() >= stock.state().revision()
                && stock.clients().stream().allMatch(client -> stockClientNotifications.getOrDefault(client, -1L) >= stock.state().revision());
        if (expected instanceof EconomyChanged economy) return economicRead != null && economicRead.revision() >= economy.projection().sequence();
        return false;
    }
    private void recovered(GuardRecruitmentState state) {
        publishAndResume(state);
        var waiting = state.appointments().keySet().stream().toList();
        if (!waiting.isEmpty()) context.getSelf().tell(new ResumeEquipment(lifetime, waiting, 0));
    }
    private void request(GuardRecruitmentState.Pending attempt) {
        var operationLifetime = lifetime;
        if (attempt.phase() == GuardRecruitmentState.Phase.ACQUIRING) {
            Callable<CompletionStage<PersistentResidentAuthority.Receipt>> send = () -> AskPattern.ask(peers.residents().get(attempt.acquire().target()),
                    reply -> new PersistentResidentAuthority.Change(attempt.acquire(), reply), settings.requestTimeout(), context.getSystem().scheduler());
            context.pipeToSelf(Patterns.retry(send, settings.retries(), settings.retryDelay(), context.getSystem()), (receipt, failure) ->
                    failure == null ? new ResidentReply(operationLifetime, attempt, receipt) : new PeerUnavailable(operationLifetime, attempt, failure));
        } else {
            ExactEquipmentChange change = attempt.phase() == GuardRecruitmentState.Phase.RESERVING ? attempt.reserve() : attempt.release();
            Callable<CompletionStage<PersistentExactEquipment.Receipt>> send = () -> AskPattern.ask(equipmentAddresses.get(change.target()),
                    reply -> new PersistentExactEquipment.Change(change, reply), settings.requestTimeout(), context.getSystem().scheduler());
            context.pipeToSelf(Patterns.retry(send, settings.retries(), settings.retryDelay(), context.getSystem()), (receipt, failure) ->
                    failure == null ? new EquipmentReply(operationLifetime, attempt, receipt) : new PeerUnavailable(operationLifetime, attempt, failure));
        }
    }
    @Override public EventHandler<GuardRecruitmentState, GuardRecruitmentEvent> eventHandler() {
        return newEventHandlerBuilder().forAnyState().onAnyEvent((state, event) -> event.apply(state));
    }
    @Override public SignalHandler<GuardRecruitmentState> signalHandler() {
        return newSignalHandlerBuilder().onSignal(RecoveryCompleted.instance(), this::recovered).build();
    }
    @Override public Optional<Integer> stashCapacity() { return Optional.of(128); }
    @Override public RetentionCriteria retentionCriteria() { return OwnerJournalRetention.every(64); }
    @Override public EventAdapter<GuardRecruitmentEvent, byte[]> eventAdapter() {
        return new EventAdapter<>() {
            @Override public byte[] toJournal(GuardRecruitmentEvent event) { return GuardRecruitmentCodec.event(event); }
            @Override public String manifest(GuardRecruitmentEvent event) { return ""; }
            @Override public EventSeq<GuardRecruitmentEvent> fromJournal(byte[] bytes, String manifest) {
                if (!manifest.isEmpty()) throw new IllegalArgumentException("unsupported security event manifest");
                return EventSeq.single(GuardRecruitmentCodec.event(bytes));
            }
        };
    }
    @Override public SnapshotAdapter<GuardRecruitmentState> snapshotAdapter() {
        return new SnapshotAdapter<>() {
            @Override public Object toJournal(GuardRecruitmentState state) { return GuardRecruitmentCodec.snapshot(state); }
            @Override public GuardRecruitmentState fromJournal(Object bytes) {
                if (!(bytes instanceof byte[] data)) throw new IllegalArgumentException("unsupported security snapshot representation");
                var state = GuardRecruitmentCodec.snapshot(data);
                if (!state.owner().equals(initial.owner()) || !state.policy().equals(initial.policy())) throw new IllegalArgumentException("security snapshot has a foreign owner/policy");
                return state;
            }
        };
    }
}
