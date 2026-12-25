package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorActivityKind;
import java.util.*;

/** Local fungible custody. Independent clients sleep with their own retained operation;
 * an unrelated account change neither revokes their permission nor creates a global revision fence.
 */
public record ResourceStockState(CanonicalOwnerId owner,long revision,FungibleResourceLedger resources,ResourceStockSources sources,
        Map<CanonicalOwnerId,Set<ActorActivityKind>> controllers,
        Map<CanonicalOwnerId,ResourceStockChange.Borrow> access,Map<CanonicalOwnerId,Long> accessSequences,
        Map<Requester,Long> operationSequences,Map<CanonicalOwnerId,Pending> pending,
        Map<CanonicalOwnerId,ResourceStockChange.Closed> closed,Map<CanonicalOwnerId,ResourceStockChange.Unattempted> unattempted,
        Map<CanonicalOwnerId,ResourceStockColdChange> cold, Map<CanonicalOwnerId,StationStockCold> stationUses, ResourceStockNativeState nativeEffects, Map<CanonicalOwnerId, ResourceExtractionAccrued> extractions, ResourceCargoState cargo,
        Map<SubjectId, io.farfrontier.palemirror.frontier.v3.model.expedition.TransportAsset> mobile, ResourceAllocationState allocations) {
    public ResourceStockState(CanonicalOwnerId owner, long revision, FungibleResourceLedger resources, ResourceStockSources sources,
            Map<CanonicalOwnerId,Set<ActorActivityKind>> controllers, Map<CanonicalOwnerId,ResourceStockChange.Borrow> access, Map<CanonicalOwnerId,Long> accessSequences,
            Map<Requester,Long> operationSequences, Map<CanonicalOwnerId,Pending> pending, Map<CanonicalOwnerId,ResourceStockChange.Closed> closed,
            Map<CanonicalOwnerId,ResourceStockChange.Unattempted> unattempted, Map<CanonicalOwnerId,ResourceStockColdChange> cold,
            Map<CanonicalOwnerId,StationStockCold> stationUses, ResourceStockNativeState nativeEffects, Map<CanonicalOwnerId,ResourceExtractionAccrued> extractions, ResourceCargoState cargo,
            Map<SubjectId, io.farfrontier.palemirror.frontier.v3.model.expedition.TransportAsset> mobile) {
        this(owner, revision, resources, sources, controllers, access, accessSequences, operationSequences, pending, closed, unattempted, cold, stationUses, nativeEffects, extractions, cargo, mobile, ResourceAllocationState.fresh());
    }
    public ResourceStockState(CanonicalOwnerId owner, long revision, FungibleResourceLedger resources, ResourceStockSources sources,
            Map<CanonicalOwnerId,Set<ActorActivityKind>> controllers, Map<CanonicalOwnerId,ResourceStockChange.Borrow> access, Map<CanonicalOwnerId,Long> accessSequences,
            Map<Requester,Long> operationSequences, Map<CanonicalOwnerId,Pending> pending, Map<CanonicalOwnerId,ResourceStockChange.Closed> closed,
            Map<CanonicalOwnerId,ResourceStockChange.Unattempted> unattempted, Map<CanonicalOwnerId,ResourceStockColdChange> cold,
            Map<CanonicalOwnerId,StationStockCold> stationUses, ResourceStockNativeState nativeEffects, Map<CanonicalOwnerId,ResourceExtractionAccrued> extractions, ResourceCargoState cargo) {
        this(owner, revision, resources, sources, controllers, access, accessSequences, operationSequences, pending, closed, unattempted, cold, stationUses, nativeEffects, extractions, cargo, Map.of());
    }
    public record Requester(CanonicalOwnerId client,OwnerOperationId.Kind kind) {
        public Requester {
            Objects.requireNonNull(client);Objects.requireNonNull(kind);
            if(kind!=OwnerOperationId.Kind.RESOURCE_TRANSFER && kind!=OwnerOperationId.Kind.RESOURCE_CONSUME && kind!=OwnerOperationId.Kind.RESOURCE_EXTRACTION_ACCRUED)
                throw new IllegalArgumentException("resource sequence has no declared use kind");
        }
        static Requester of(ResourceStockChange.Prepared request){return new Requester(request.access().client(),request.operation().kind());}
    }
    public record Pending(ResourceStockChange.Prepared request,Optional<ResourceStockChange.Observed> observed) {
        public Pending {
            Objects.requireNonNull(request);Objects.requireNonNull(observed);
            if(observed.filter(value->!value.request().equals(request)).isPresent())throw new IllegalArgumentException("foreign stock outcome");
        }
        public boolean accepts(ResourceStockChange.Observed value) {
            return value.request().equals(request) && (observed.isEmpty() || observed.equals(Optional.of(value))
                    || observed.filter(prior->prior.outcome()==ResourceStockChange.Outcome.AMBIGUOUS
                        && prior.operation().equals(value.operation()) && prior.nativeTicket().equals(value.nativeTicket())
                        && prior.nativeFingerprint().equals(value.nativeFingerprint())).isPresent());
        }
    }
    public ResourceStockState {
        Objects.requireNonNull(allocations);
        mobile = Map.copyOf(mobile);
        if (mobile.size() > SimulationCapacity.MAX_SETTLEMENTS || mobile.entrySet().stream()
                .anyMatch(entry -> !entry.getKey().equals(entry.getValue().containerId()) || entry.getValue().missionId().isPresent()))
            throw new IllegalArgumentException("stock mobile presentation declarations are invalid");
        var mobileDeclarations = mobile;
        Objects.requireNonNull(cargo);
        extractions = Map.copyOf(extractions);
        if (extractions.size() > SimulationCapacity.MAX_RESIDENTS) throw new IllegalArgumentException("extraction receipt bound");
        for (var entry : extractions.entrySet()) if (!entry.getKey().equals(entry.getValue().operation().producer()) || !entry.getValue().target().equals(owner)
                || operationSequences.getOrDefault(new Requester(entry.getKey(), OwnerOperationId.Kind.RESOURCE_EXTRACTION_ACCRUED), 0L) < entry.getValue().operation().sequence())
            throw new IllegalArgumentException("extraction adoption lost its bounded client/owner sequence");
        Objects.requireNonNull(owner);Objects.requireNonNull(resources);Objects.requireNonNull(nativeEffects);Objects.requireNonNull(sources);
        if (sources.containers().values().stream().anyMatch(source -> !source.owner().equals(owner))
                || resources.accounts().values().stream().anyMatch(account -> account.custody() instanceof ResourceCustody.Container container
                    && !sources.containers().containsKey(container.containerId()) && !mobileDeclarations.containsKey(container.containerId())))
            throw new IllegalArgumentException("stock account lacks its explicit local source presentation");
        controllers=controllers.entrySet().stream().collect(java.util.stream.Collectors.toUnmodifiableMap(Map.Entry::getKey,entry->Set.copyOf(entry.getValue())));
        access=Map.copyOf(access);accessSequences=Map.copyOf(accessSequences);operationSequences=Map.copyOf(operationSequences);
        pending=Map.copyOf(pending);closed=Map.copyOf(closed);unattempted=Map.copyOf(unattempted);cold=Map.copyOf(cold); stationUses=Map.copyOf(stationUses);
        if(owner.kind()!=CanonicalOwnerId.Kind.RESOURCE_CUSTODY || revision<0 || controllers.isEmpty() || controllers.size()>8
                || access.size()>SimulationCapacity.MAX_RESIDENTS || accessSequences.size()>SimulationCapacity.MAX_RESIDENTS
                || operationSequences.size()>3*SimulationCapacity.MAX_RESIDENTS || pending.size()>SimulationCapacity.MAX_RESIDENTS || closed.size()>SimulationCapacity.MAX_RESIDENTS
                || unattempted.size()>SimulationCapacity.MAX_RESIDENTS || cold.size()>SimulationCapacity.MAX_RESIDENTS || stationUses.size()>4096)
            throw new IllegalArgumentException("invalid bounded local resource owner");
        for(var controller:controllers.entrySet())if(!controller.getKey().world().equals(owner.world())
                || !controller.getKey().subject().equals(owner.subject()) || controller.getValue().isEmpty()
                || controller.getKey().kind()!=CanonicalOwnerId.Kind.SETTLEMENT_SECURITY && controller.getKey().kind()!=CanonicalOwnerId.Kind.SETTLEMENT_ACTIVITY && controller.getKey().kind()!=CanonicalOwnerId.Kind.CULTIVATION
                        && controller.getKey().kind()!=CanonicalOwnerId.Kind.FORESTRY
                        && controller.getKey().kind() != CanonicalOwnerId.Kind.EXTRACTION
                        && controller.getKey().kind() != CanonicalOwnerId.Kind.CLINICAL && controller.getKey().kind() != CanonicalOwnerId.Kind.LOGISTICS
                        && controller.getKey().kind() != CanonicalOwnerId.Kind.TRANSPORT)
            throw new IllegalArgumentException("resource access controller belongs to another economic scope");
        for (var binding : resources.bindings().values()) {
            var account = resources.accounts().get(binding.accountId());
            if (account.custody() instanceof ResourceCustody.Container container && Optional.ofNullable(sources.containers().get(container.containerId()))
                    .filter(s -> s.phase() == ResourceStockSource.Phase.NEVER_WRITTEN || s.phase() == ResourceStockSource.Phase.DETACHED).isPresent())
                throw new IllegalArgumentException("COLD source still retains physical quantity bindings");
        }
        var loans=access;var sequences=operationSequences;
        for(var entry:access.entrySet())if(!entry.getKey().equals(entry.getValue().client()) || !entry.getValue().target().equals(owner)
                || accessSequences.getOrDefault(entry.getKey(),0L)!=entry.getValue().operation().sequence())
            throw new IllegalArgumentException("stock access lost its exact current client");
        for(var entry:pending.entrySet()) {
            var request=entry.getValue().request();
            if(!entry.getKey().equals(request.access().client()) || !request.target().equals(owner)
                    || !request.access().equals(loans.get(entry.getKey()))
                    || sequences.getOrDefault(Requester.of(request),0L)!=request.operation().sequence())
                throw new IllegalArgumentException("stock effect lost its exact access/sequence");
        }
        for(var entry:closed.entrySet())if(!entry.getKey().equals(entry.getValue().observed().request().access().client())
                || !owner.equals(entry.getValue().target()) || operationSequences.getOrDefault(Requester.of(entry.getValue().observed().request()),0L)<entry.getValue().observed().request().operation().sequence())
            throw new IllegalArgumentException("stock terminal receipt is foreign or from the future");
        for (var entry : unattempted.entrySet()) if (!entry.getKey().equals(entry.getValue().request().access().client()) || !owner.equals(entry.getValue().target())
                || operationSequences.getOrDefault(Requester.of(entry.getValue().request()), 0L) < entry.getValue().operation().sequence())
            throw new IllegalArgumentException("unused interaction lost its admitted intention");
        for (var entry : cold.entrySet()) if (!entry.getKey().equals(entry.getValue().access().client()) || !entry.getValue().target().equals(owner)
                || operationSequences.getOrDefault(new Requester(entry.getKey(), entry.getValue().operation().kind()), 0L) < entry.getValue().operation().sequence())
            throw new IllegalArgumentException("COLD stock receipt lost its current owner or admitted sequence");
        for (var entry : stationUses.entrySet()) if (!entry.getKey().equals(entry.getValue().use().producer()) || !entry.getValue().target().equals(owner))
            throw new IllegalArgumentException("station stock receipt has a foreign producer or target");
        if(accessSequences.values().stream().anyMatch(value->value<1) || operationSequences.values().stream().anyMatch(value->value<1))
            throw new IllegalArgumentException("stock operation sequence must be positive");
        for(var retained:nativeEffects.pending().values())if(!retained.request().target().equals(owner)
                || pending.values().stream().anyMatch(p->!Collections.disjoint(p.request().accounts(),retained.request().effect().accounts())))
            throw new IllegalArgumentException("native resource continuation is foreign or competes with a borrowed effect");
        if(nativeEffects.closed().values().stream().anyMatch(value->!value.target().equals(owner)))
            throw new IllegalArgumentException("native resource closed reply has a foreign owner");
    }
    public static ResourceStockState fresh(CanonicalOwnerId owner,FungibleResourceLedger resources,Map<CanonicalOwnerId,Set<ActorActivityKind>> controllers,ResourceStockSources sources) {
        return fresh(owner, resources, controllers, sources, Map.of());
    }
    public static ResourceStockState fresh(CanonicalOwnerId owner,FungibleResourceLedger resources,Map<CanonicalOwnerId,Set<ActorActivityKind>> controllers,ResourceStockSources sources,
            Map<SubjectId, io.farfrontier.palemirror.frontier.v3.model.expedition.TransportAsset> mobile) {
        return new ResourceStockState(owner,0,resources,sources,controllers,Map.of(),Map.of(),Map.of(),Map.of(),Map.of(),Map.of(),Map.of(),Map.of(),ResourceStockNativeState.fresh(),Map.of(),ResourceCargoState.fresh(),mobile);
    }
    public boolean accepted(ResourceStockChange change) {
        if(!owner.equals(change.target()))return false;
        return switch(change) {
            case ResourceAllocationChanged value -> allocations.plan().equals(Optional.of(value.plan()));
            case ResourceStockOperatorWithdrawal ignored -> false;
            case ResourceStockChange.LayoutObserved value -> value.layout().expected().equals(resources.accounts().get(value.layout().expected().id()))
                    && FungiblePhysicalObservation.matchesCurrentLayout(resources,value.layout().expected().id(),value.layout().source().epoch(),value.layout().observed());
            case ResourceStockChange.Borrow value -> value.equals(access.get(value.client()));
            case ResourceCargoChange value -> cargo.accepted(value);
            case ResourceStockChange.Release value -> !access.containsKey(value.access().client())
                    && accessSequences.getOrDefault(value.access().client(),0L)==value.operation().sequence();
            case ResourceStockChange.Prepared value -> Optional.ofNullable(pending.get(value.access().client())).filter(entry->entry.request().equals(value)).isPresent()
                    || Optional.ofNullable(closed.get(value.access().client())).filter(entry->entry.observed().request().equals(value)).isPresent()
                    || Optional.ofNullable(unattempted.get(value.access().client())).filter(entry->entry.request().equals(value)).isPresent();
            case ResourceStockChange.Observed value -> Optional.ofNullable(pending.get(value.request().access().client())).flatMap(Pending::observed).filter(value::equals).isPresent()
                    || Optional.ofNullable(closed.get(value.request().access().client())).filter(entry->entry.observed().equals(value)).isPresent();
            case ResourceStockChange.Unattempted value -> value.equals(unattempted.get(value.request().access().client()));
            case ResourceStockChange.Closed value -> value.equals(closed.get(value.observed().request().access().client()));
            case ResourceStockColdChange value -> value.equals(cold.get(value.access().client()));
            case ResourceStockSourceChange value -> sources.accepted(value);
            case StationStockCold value -> value.equals(stationUses.get(value.use().producer()));
            case ResourceExtractionAccrued value -> value.equals(extractions.get(value.operation().producer()));
            case ResourceStockNativeChange value -> nativeEffects.accepted(value);
        };
    }
    public ResourceStockState apply(ResourceStockChange change) {
        if(accepted(change))return this;
        if(!owner.equals(change.target()))throw new IllegalArgumentException("foreign resource stock command");
        var nextAllocations = allocations;
        var nextCargo = cargo; var nextExtractions = extractions; var nextResources=resources;var nextAccess=access;var nextAccessSequences=accessSequences;
        var nextSources = sources;var nextCold=cold; var nextStationUses=stationUses;
        var nextSequences=operationSequences;var nextPending=pending;var nextClosed=closed;var nextUnattempted=unattempted;var nextNative=nativeEffects;
        switch(change) {
            case ResourceAllocationChanged value -> {
                var assigned = ResourceConsumptionClaims.reconcile(owner, resources, allocations, value.plan(), sources, this::consumptionBusy, true);
                nextResources = assigned.resources();
                nextAllocations = assigned.allocations().admit(this, value.plan(), nextResources);
            }
            case ResourceStockOperatorWithdrawal value -> nextResources = value.apply(this);
            case ResourceStockChange.LayoutObserved value -> {
                if (value.layout().source() instanceof ResourceStockLayout.Attached attached
                        && Optional.ofNullable(mobile.get(attached.custody().containerId())).filter(asset -> asset.actorId().equals(attached.carrier().body().actorId())
                            && asset.stackSlots() == attached.slots()).isEmpty()) throw new IllegalArgumentException("attached layout lacks its declared mobile producer");
                if(value.operation().sequence()!=revision+1 || (!(value.layout().source() instanceof ResourceStockLayout.Attached)
                        && !hotContainers(Set.of(value.layout().expected().id()))) || !nativeEffects.available(Set.of(value.layout().expected().id()))
                        || pending.values().stream().anyMatch(entry->entry.request().accounts().contains(value.layout().expected().id())))
                    throw new IllegalArgumentException("resource observation conflicts with an admitted native effect");
                nextResources=value.layout().apply(resources);
            }
            case ResourceCargoChange value -> {
                if (value instanceof ResourceCargoChange.Admit admitted && admitted.role() == ResourceCargoChange.Role.SOURCE)
                    nextAllocations = allocations.spend(admitted.permit().claim().itemKind(), admitted.permit().claim().quantity(), Optional.empty());
                var applied = cargo.apply(this, value); nextCargo = applied.cargo(); nextResources = applied.resources();
            }
            case ResourceStockChange.Borrow value -> {
                if(!(controllers.getOrDefault(value.operation().producer(),Set.of()).contains(value.activity().execution().activityKind()) || cargo.permits(value))
                        || access.containsKey(value.client()) || value.operation().sequence()<=accessSequences.getOrDefault(value.client(),0L))
                    throw new IllegalArgumentException("resource access is foreign, stale or still retained");
                if (value.consumption().isPresent()) {
                    var assigned = ResourceConsumptionClaims.borrow(owner, resources, allocations, value, value.consumption().orElseThrow());
                    nextResources = assigned.resources(); nextAllocations = assigned.allocations();
                }
                nextAccess=ImmutableLookupMap.withEntry(access,value.client(),value);
                nextAccessSequences=ImmutableLookupMap.withEntry(accessSequences,value.client(),value.operation().sequence());
            }
            case ResourceStockChange.Release value -> {
                if(!value.access().equals(access.get(value.access().client())) || pending.containsKey(value.access().client()))
                    throw new IllegalArgumentException("resource access cannot be released before its outstanding physical effect");
                var released = ResourceConsumptionClaims.released(resources, allocations, value.access());
                nextResources = released.resources(); nextAllocations = released.allocations();
                nextAccess=ImmutableLookupMap.withoutEntry(access,value.access().client());
                nextAccessSequences=ImmutableLookupMap.withEntry(accessSequences,value.access().client(),value.operation().sequence());
            }
            case ResourceStockChange.Prepared value -> {
                if(!value.access().equals(access.get(value.access().client())) || pending.containsKey(value.access().client())
                        || operationSequences.getOrDefault(Requester.of(value),0L)>=value.operation().sequence()
                        || !available(value))
                    throw new IllegalArgumentException("resource preparation has stale access/sequence or competing accounts/slot");
                if (value instanceof ResourceStockChange.Transfer transfer && !finiteCargo(transfer.access(), transfer.order()))
                    throw new IllegalArgumentException("resource transfer exceeds its finite cargo permission");
                if (value instanceof ResourceStockSourceTransfer transfer && !finiteCargo(transfer.access(), transfer.order()))
                    throw new IllegalArgumentException("native source transfer exceeds its finite cargo permission");
                requirePreimage(value);
                var order = ResourceAllocationState.transfer(value);
                if (order != null) nextAllocations = allocations.spend(this, value.access(), order);
                nextSequences=ImmutableLookupMap.withEntry(operationSequences,Requester.of(value),value.operation().sequence());
                nextPending=ImmutableLookupMap.withEntry(pending,value.access().client(),new Pending(value,Optional.empty()));
            }
            case ResourceStockChange.Observed value -> {
                var retained=pending.get(value.request().access().client());
                if(retained==null || !retained.accepts(value))throw new IllegalArgumentException("resource outcome changed its request, native identity or resolved result");
                if(value.outcome()==ResourceStockChange.Outcome.APPLIED) {
                    if (value.request() instanceof ResourceStockChange.Consume meal)
                        nextAllocations = nextAllocations.consumedByHousehold(meal.access(), resources, meal.lots());
                    nextResources=applyObserved(value);
                    var order = ResourceAllocationState.transfer(value.request());
                    if (order != null) {
                        var loaded = ResourceConsumptionClaims.loaded(nextResources, nextAllocations, value.request().access(), order);
                        nextResources = loaded.resources(); nextAllocations = loaded.allocations();
                    }
                }
                nextPending=ImmutableLookupMap.withEntry(pending,value.request().access().client(),new Pending(retained.request(),Optional.of(value)));
            }
            case ResourceStockChange.Closed value -> {
                var client=value.observed().request().access().client();var retained=pending.get(client);
                if(retained==null || !retained.observed().equals(Optional.of(value.observed())))throw new IllegalArgumentException("resource closure precedes its exact durable outcome");
                nextPending=ImmutableLookupMap.withoutEntry(pending,client);nextClosed=ImmutableLookupMap.withEntry(closed,client,value);
            }
            case ResourceStockChange.Unattempted value -> {
                var client = value.request().access().client(); var retained = pending.get(client);
                if (retained == null || !retained.request().equals(value.request()) || retained.observed().isPresent())
                    throw new IllegalArgumentException("unused interaction has an attempted outcome or another preparation");
                nextPending = ImmutableLookupMap.withoutEntry(pending, client); nextUnattempted = ImmutableLookupMap.withEntry(unattempted, client, value);
            }
            case ResourceStockColdChange value -> {
                if (value instanceof ResourceStockColdChange.Transfer transfer)
                    nextAllocations = allocations.spend(this, transfer.access(), transfer.order());
                if (value instanceof ResourceStockColdChange.MobileTransfer transfer && !transfer.asset().equals(mobile.get(transfer.asset().containerId())))
                    throw new IllegalArgumentException("mobile COLD transfer lacks the exact declared finite asset");
                if (value instanceof ResourceStockColdChange.Transfer transfer && !finiteCargo(transfer.access(), transfer.order()))
                    throw new IllegalArgumentException("cold transfer exceeds its finite cargo permission");
                var requester = new Requester(value.access().client(), value.operation().kind());
                if (!value.access().equals(access.get(value.access().client())) || pending.containsKey(value.access().client())
                        || operationSequences.getOrDefault(requester, 0L) >= value.operation().sequence() || !nativeEffects.available(value.accounts())
                        || pending.values().stream().anyMatch(prior -> !Collections.disjoint(prior.request().accounts(), value.accounts())
                            || slot(prior.request()).equals(new ActorSlot(value.actor().id(), value.slot()))))
                    throw new IllegalArgumentException("COLD stock consequence has stale access, sequence or competing effects");
                nextResources = value.apply(resources, sources);
                if (value instanceof ResourceStockColdChange.Consume meal)
                    nextAllocations = nextAllocations.consumedByHousehold(meal.access(), resources, meal.lots());
                if (value instanceof ResourceStockColdChange.Transfer transfer) {
                    var loaded = ResourceConsumptionClaims.loaded(nextResources, nextAllocations, transfer.access(), transfer.order());
                    nextResources = loaded.resources(); nextAllocations = loaded.allocations();
                }
                nextSequences = ImmutableLookupMap.withEntry(operationSequences, requester, value.operation().sequence());
                nextCold = ImmutableLookupMap.withEntry(cold, value.access().client(), value);
            }
            case StationStockCold value -> {
                allocations.require(value.use());
                var prior = stationUses.get(value.use().producer());
                if (!value.source().equals(sources.containers().get(value.source().container()))
                        || prior != null && prior.operation().sequence() >= value.operation().sequence()
                        || !nativeEffects.available(value.use().accounts())
                        || pending.values().stream().anyMatch(loan -> !Collections.disjoint(loan.request().accounts(), value.use().accounts())))
                    throw new IllegalArgumentException("COLD station consequence has a stale source, sequence or competing effect");
                nextResources = value.use().apply(owner, resources);
                nextAllocations = nextAllocations.produced(value.operation(), value.use(), resources);
                nextStationUses = ImmutableLookupMap.withEntry(stationUses, value.use().producer(), value);
            }
            case ResourceStockSourceChange value -> {
                var changed = sources.apply(this, value); nextSources = changed.sources(); nextResources = changed.resources();
            }
            case ResourceExtractionAccrued value -> {
                if (!value.current(this)) throw new IllegalArgumentException("extraction accrual lost its exact loan or carried predecessor");
                nextResources = value.apply(resources);
                nextAllocations = nextAllocations.extracted(value);
                nextExtractions = ImmutableLookupMap.withEntry(extractions, value.operation().producer(), value);
                nextSequences = ImmutableLookupMap.withEntry(operationSequences, new Requester(value.operation().producer(), value.operation().kind()), value.operation().sequence());
            }
            case ResourceStockNativeChange value -> {
                if(value instanceof ResourceStockNativeChange.Prepared prepared) {
                    if (prepared.effect() instanceof StationStockNative station) allocations.require(station.use());
                    boolean sourceAvailable = prepared.effect() instanceof ResourceStockNativeEffect.AttachedCorpseDrop drop
                            ? drop.asset().equals(mobile.get(drop.asset().containerId())) : prepared.effect().containers().stream().allMatch(sources::hot);
                    if(!sourceAvailable || pending.values().stream().anyMatch(p->!Collections.disjoint(p.request().accounts(),prepared.effect().accounts())))
                        throw new IllegalArgumentException("native resource effect competes with an admitted borrower");
                    // Validate conservation before issuing native permission. This is
                    // a pure preview, not publication of an unobserved consequence.
                    prepared.effect().apply(owner,resources);
                }
                nextNative=nativeEffects.apply(value);
                if(value instanceof ResourceStockNativeChange.Observed observed && observed.outcome()==ResourceStockChange.Outcome.APPLIED) {
                    nextResources=observed.request().effect().apply(owner,resources);
                    if (observed.request().effect() instanceof StationStockNative station)
                        nextAllocations = nextAllocations.produced(observed.request().operation(), station.use(), resources);
                }
            }
        }
        var successor = new ResourceStockState(owner,Math.incrementExact(revision),nextResources,nextSources,controllers,nextAccess,nextAccessSequences,nextSequences,nextPending,nextClosed,nextUnattempted,nextCold,nextStationUses,nextNative,
                nextExtractions,nextCargo,mobile,nextAllocations);
        if (nextAllocations.plan().isEmpty()) return successor;
        var reconciled = ResourceConsumptionClaims.reconcile(owner, nextResources, nextAllocations,
                nextAllocations.plan().orElseThrow(), nextSources, successor::consumptionBusy, false);
        if (reconciled.resources() == nextResources && reconciled.allocations() == nextAllocations) return successor;
        return new ResourceStockState(owner, successor.revision(), reconciled.resources(), nextSources, controllers, nextAccess,
                nextAccessSequences, nextSequences, nextPending, nextClosed, nextUnattempted, nextCold, nextStationUses,
                nextNative, nextExtractions, nextCargo, mobile, reconciled.allocations());
    }
    private boolean consumptionBusy(SubjectId account) {
        if (!nativeEffects.available(Set.of(account)) || pending.values().stream().anyMatch(value -> value.request().accounts().contains(account))) return true;
        var retained = resources.accounts().get(account);
        return retained != null && retained.custody() instanceof ResourceCustody.Container container
                && Optional.ofNullable(sources.containers().get(container.containerId())).filter(ResourceStockSource::available).isEmpty();
    }
    public long sequence(ResourceStockChange.Prepared request){return operationSequences.getOrDefault(Requester.of(request),0L);}
    public ResourceStockNativeChange.Prepared prepareNative(UUID intentId,ResourceStockNativeEffect effect,String fingerprint,long expectedAdmission) {
        var retained=nativeEffects.intention(intentId);
        if(retained.isPresent()) {
            var request=retained.orElseThrow();
            if(!request.effect().equals(effect) || !request.fingerprint().equals(fingerprint))throw new IllegalArgumentException("native proposal changed under its retained identity");
            return request;
        }
        if(nativeEffects.admitted()==Long.MAX_VALUE || expectedAdmission!=nativeEffects.admitted())
            throw new IllegalArgumentException("native proposal has a stale admission basis");
        return new ResourceStockNativeChange.Prepared(owner,new OwnerOperationId(owner,OwnerOperationId.Kind.RESOURCE_NATIVE_PREPARE,nativeEffects.admitted()+1),effect,intentId,fingerprint);
    }
    public boolean available(ResourceStockChange.Prepared request) {
        if(request instanceof ResourceStockSourceTransfer transfer && (!transfer.source().equals(sources.containers().get(transfer.source().container()))
                || !sources.hot(transfer.source().container())))return false;
        return (!(request instanceof ResourceStockChange.Transfer transfer) || !(transfer.order() instanceof ActorContainerItemOrder order)
                    || transfer.mobile().isPresent() || sources.hot(order.containerEndpoint().containerId()))
                && hotAccounts(request) && nativeEffects.available(request.accounts()) && pending.values().stream().noneMatch(prior->overlaps(prior.request(),request));
    }
    private boolean hotAccounts(ResourceStockChange.Prepared request) {
        if (request instanceof ResourceStockChange.Transfer transfer && transfer.mobile().isPresent()) {
            var source = transfer.mobile().orElseThrow(); var portion = (ActorContainerItemOrder.Portion.Fungible) transfer.order().portion();
            var account = resources.accounts().get(portion.sourceAccountId()); var bindings = resources.bindingsAtAccount(portion.sourceAccountId());
            return source.declared(this) && account != null && account.custody().equals(source.source().custody()) && account.claimQuantities().isEmpty()
                    && !bindings.isEmpty() && bindings.stream().allMatch(binding -> binding.authorityEpoch() == source.source().epoch());
        }
        if (!(request instanceof ResourceStockChange.Transfer transfer) || !(transfer.order() instanceof ActorContainerItemOrder order)
                || !(order.actorSlot() instanceof ActorItemSlot.AttachedStorage attached)) return hotContainers(request.accounts());
        // The station keeps its fixed lease. The other compartment is fenced
        // by this order's exact live actor epoch, not by a fabricated building lease.
        return request.accounts().stream().map(resources.accounts()::get).filter(Objects::nonNull).allMatch(account -> {
            if (!account.custody().equals(new ResourceCustody.Container(attached.containerId()))) return hotContainers(Set.of(account.id()));
            var asset = mobile.get(attached.containerId()); var bindings = resources.bindingsAtAccount(account.id());
            return asset != null && asset.actorId().equals(transfer.actuation().body().actorId())
                    && (account.lotQuantities().isEmpty() || !bindings.isEmpty())
                    && bindings.stream().allMatch(binding -> binding.authorityEpoch() == transfer.actuation().body().physicalEpoch());
        });
    }
    public boolean hotContainers(Set<SubjectId> accounts) {
        return accounts.stream().map(resources.accounts()::get).filter(Objects::nonNull)
                .allMatch(account -> !(account.custody() instanceof ResourceCustody.Container container) || sources.hot(container.containerId()));
    }
    private boolean finiteCargo(ResourceStockChange.Borrow access, ActorResourceItemOrder order) {
        boolean required = access.client().kind() == CanonicalOwnerId.Kind.TRADE;
        if (access.client().kind() == CanonicalOwnerId.Kind.TRANSPORT) {
            required = !access.client().subject().equals(owner.subject());
            if (order.portion() instanceof ActorContainerItemOrder.Portion.Fungible portion)
                required |= portion.claimId().map(resources.claims()::get).filter(claim -> claim.purpose() == ClaimPurpose.GOODS_TRADE).isPresent();
        }
        return !required || cargo.permits(access, order);
    }
    private void requirePreimage(ResourceStockChange.Prepared request) {
        switch(request) {
            case ResourceStockSourceTransfer value -> value.requirePreimage(resources);
            case ResourceStockChange.Transfer value -> {
                value.order().requireSourceEvidence(resources);
                if(!MaterialSourceSelection.select(resources,value.order()).equals(value.step().source()))throw new IllegalArgumentException("resource transfer source changed before admission");
            }
            case ResourceStockChange.Consume value -> {
                var account=resources.accounts().get(value.binding().accountId());
                if(account==null || !account.custody().equals(new ResourceCustody.Actor(value.actuation().body().actorId()))
                        || !account.claimQuantities().isEmpty() || !value.binding().equals(resources.bindings().get(value.binding().id()))
                        || value.lots().keySet().stream().anyMatch(id->!resources.lots().get(id).economicOwnerId().equals(owner.subject())))
                    throw new IllegalArgumentException("resource consumption lost its owned unclaimed binding");
            }
        }
    }
    private FungibleResourceLedger applyObserved(ResourceStockChange.Observed value) {
        return switch(value.request()) {
            case ResourceStockSourceTransfer transfer -> {
                boolean taking=transfer.order().direction()==ActorContainerItemOrder.Direction.TAKE;
                if(!(taking?value.destination():value.source()).isEmpty())throw new IllegalArgumentException("absent actor cannot have an observed native pocket");
                yield transfer.apply(resources,taking?value.source():value.destination());
            }
            case ResourceStockChange.Transfer transfer -> resources.transferActorOrderObservedStacks(transfer.order(),transfer.step().sourceEpoch(),transfer.step().destinationEpoch(),value.source(),value.destination());
            case ResourceStockChange.Consume consume -> {
                if(!value.destination().isEmpty() || !value.source().equals(consume.remaining()))throw new IllegalArgumentException("resource consumption did not witness its exact declared portion");
                yield resources.consumeUnclaimedObserved(consume.binding().accountId(),consume.binding().authorityEpoch(),consume.lots(),value.source());
            }
        };
    }
    private record ActorSlot(SubjectId actor,ActorItemSlot slot) { }
    private static ActorSlot slot(ResourceStockChange.Prepared request) {
        return switch(request) {
            case ResourceStockSourceTransfer value -> new ActorSlot(value.order().actorId(),value.order().actorSlot());
            case ResourceStockChange.Transfer value -> new ActorSlot(value.order().actorId(),value.order().actorSlot());
            case ResourceStockChange.Consume value -> new ActorSlot(value.actuation().body().actorId(),switch(value.binding().address()) {
                case PhysicalStackAddress.ActorPocket pocket -> new ActorItemSlot.Pocket(pocket.slot());
                case PhysicalStackAddress.ActorHand hand -> new ActorItemSlot.Hand(hand.hand());
                default -> throw new IllegalArgumentException("consumption has no personal stack address");
            });
        };
    }
    private static boolean overlaps(ResourceStockChange.Prepared left,ResourceStockChange.Prepared right) {
        return !Collections.disjoint(left.accounts(),right.accounts()) || slot(left).equals(slot(right));
    }
}
