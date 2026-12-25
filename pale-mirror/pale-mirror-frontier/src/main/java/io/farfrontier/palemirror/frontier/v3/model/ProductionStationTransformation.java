package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import java.util.*;

/** Machine-owned recipe boundary. The completion port is injected by composition, not inferred from an order. */
public final class ProductionStationTransformation {
    private static final ImmutableInputView<java.util.Set<SubjectId>> PENDING_CONTAINERS = new ImmutableInputView<>();
    public static Optional<ProductionStationRecipeBoundary> next(FrontierWorldState state, SubjectId stationId) {
        var machine = state.productionStations().require(stationId);
        var record = ProductionStationEnergy.record(state, stationId); var spec = record.productionStation().orElseThrow();
        var operation = machine.operation().orElse(null);
        if (operation == null || !operation.complete() || operation.transformed() || machine.pendingFuel().isPresent()
                || machine.pendingRecipe().isPresent() || operation.inputCustody().materials().isEmpty()
                || ContainerPhysicalAuthorityComposition.pending(state, record.id())
                || ReferenceContainerCustody.blocksCanonicalUse(state, record.id())) return Optional.empty();
        if (!ProductionStationRecipe.portVacant(state, spec, ActorContainerItemOrder.StationPort.OUTPUT)) return Optional.empty();
        var input = operation.inputCustody().materials().orElseThrow();
        var recipe = state.bootstrap().ruleset().production().require(operation.recipeId());
        ProductionOperationInputs.validate(state.inventory(), spec, operation, recipe);
        var ledger = state.inventory().fungibleResources();
        boolean hot = ReferenceContainerCustody.hasLiveCustody(state, record.id());
        if (hot && !ReferenceContainerCustody.hasOperationalCustody(state, record.id())) return Optional.empty();
        long epoch = 0;
        var before = new ArrayList<FungiblePhysicalObservation.Stack>(); var after = new ArrayList<FungiblePhysicalObservation.Stack>();
        if (hot) {
            if (!FungibleResourceCustodySupport.hasCurrentPhysicalPortion(state, input.accountId(), input.lots()))
                return Optional.empty();
            var image = ProductionStationMaterialImage.of(ledger, spec, input);
            epoch = image.epoch(); before.addAll(image.before()); after.addAll(image.remaining());
            if (recipe.outcome() instanceof ProductionRecipeOutcome.Fungible)
                after.add(new FungiblePhysicalObservation.Stack(new PhysicalStackAddress.ContainerSlot(
                        new InventoryCustody.ContainerSlot(record.id(), spec.outputSlot())), recipe.product().itemKind(), operation.outputQuantity()));
        }
        var owner = ledger.lots().get(input.lots().keySet().iterator().next()).economicOwnerId();
        var exact = recipe.outcome() instanceof ProductionRecipeOutcome.Fungible ? Optional.<ExactItemStack>empty()
                : Optional.of(ProductionIndividualResult.resolve(recipe, state.bootstrap().ruleset().tools(), operation.outputId(), owner,
                    new InventoryCustody.ContainerSlot(record.id(), spec.outputSlot()), operation.inputCustody().maintenanceTarget()));
        return Optional.of(new ProductionStationRecipeBoundary(stationId, record.id(), operation.id(), machine.revision(), epoch,
                before, after, operation.inputCustody().maintenanceTarget(), exact));
    }
    public static boolean pendingForContainer(FrontierWorldState state, SubjectId container) {
        return PENDING_CONTAINERS.get(List.of(state.productionStations().machines()), () -> {
            var containers = new HashSet<SubjectId>();
            state.productionStations().machines().values().forEach(machine ->
                    machine.pendingRecipe().ifPresent(boundary -> containers.add(boundary.containerId())));
            return Set.copyOf(containers);
        }).contains(container);
    }
    public static FrontierWorldState apply(FrontierWorldState state, SubjectId subject, ProductionStationRecipeChanged event,
                                          ProductionOperationCompletionPort completion) {
        var boundary = event.boundary(); var machine = state.productionStations().require(subject);
        if (!subject.equals(boundary.stationId()) || machine.revision() != boundary.machineRevision()
                || !machine.operation().map(ProductionOperation::id).equals(Optional.of(boundary.operationId()))
                || !ProductionStationEnergy.record(state, subject).id().equals(boundary.containerId()))
            throw new IllegalArgumentException("station recipe receipt has stale instance, operation or revision");
        if (event.stage() == ProductionStationRecipeChanged.Stage.HOT_PREPARED) {
            if (!next(state, subject).equals(Optional.of(boundary))) throw new IllegalArgumentException("station recipe preparation lost its exact preimage");
            return state.withChanges(FrontierWorldStateUpdate.begin().productionStations(state.productionStations().with(machine.prepareRecipe(boundary))));
        }
        var operation = machine.operation().orElseThrow();
        var input = operation.inputCustody().materials().orElseThrow();
        var recipe = state.bootstrap().ruleset().production().require(operation.recipeId());
        var ledger = state.inventory().fungibleResources();
        var owner = ledger.lots().get(input.lots().keySet().iterator().next()).economicOwnerId();
        var station = ProductionStationEnergy.record(state, subject).productionStation().orElseThrow();
        ExactInventory inventory;
        ExactItemStack independentResult=null;
        boolean cold = event.stage() == ProductionStationRecipeChanged.Stage.COLD_COMPLETED;
        if (cold) {
            if (!next(state, subject).equals(Optional.of(boundary))) throw new IllegalArgumentException("station COLD recipe lost exclusive current input");
        } else {
            if (!machine.pendingRecipe().equals(Optional.of(boundary)) || event.observed().size() != boundary.after().size()
                    || !new HashSet<>(event.observed()).equals(new HashSet<>(boundary.after()))
                    || !event.observedExact().equals(boundary.exactAfter()))
                throw new IllegalArgumentException("station physical recipe lacks its exact retained postimage");
            boundary.validate(state.inventory(), station, operation, state.bootstrap().ruleset().production(), state.bootstrap().ruleset().tools());
        }
        if (!(recipe.outcome() instanceof ProductionRecipeOutcome.Fungible)) {
            ProductionOperationInputs.validate(state.inventory(),station,operation,recipe);
            var transformed=ProductionIndividualTransformation.apply(state.inventory().fungibleResources(),ProductionStationEnergy.record(state,subject),
                    operation,boundary,recipe,state.bootstrap().ruleset().tools(),cold);
            var result=transformed.item();
            if(!state.inventory().slotVacant((InventoryCustody.ContainerSlot)result.custody())
                    || recipe.outcome() instanceof ProductionRecipeOutcome.Individual && state.inventory().items().containsKey(result.id()))
                throw new IllegalArgumentException("station individual result lost its vacant output or unique identity");
            inventory=state.inventory().withFungibleResources(transformed.resources());
            if(boundary.exactBefore().isPresent())inventory=inventory.withoutItem(boundary.exactBefore().orElseThrow().id());
            if(recipe.outcome() instanceof ProductionRecipeOutcome.Individual && machine.outputAuthority() instanceof ProductionOutputAuthority.Independent)
                independentResult=result;
            else inventory=inventory.store(result);
        } else {
        var output = new ResourceLot(operation.outputId(), owner, recipe.product().itemKind(), operation.outputQuantity(),
                "recipe:" + recipe.id().value(), input.lots().keySet().stream().sorted().toList());
        if (event.stage() == ProductionStationRecipeChanged.Stage.COLD_COMPLETED) {
            inventory = ProductionStationRecipe.transformCold(state, station, operation.recipeId(), input.accountId(), input.lots(), input.claims(), output);
        } else {
            inventory = ProductionStationRecipe.transformObserved(state, station, operation.recipeId(), input.accountId(), boundary.authorityEpoch(),
                    input.lots(), input.claims(), output, event.observed());
        }
        }
        inventory = ProductionStationProcessing.reserveOutput(inventory, operation, recipe.outcome(), boundary.authorityEpoch());
        var finished = machine.completeRecipe(operation);
        if(independentResult!=null) {
            var source=ProductionStationEnergy.record(state,subject).declaration();
            var lease=cold?Optional.<PhysicalCustodyLease>empty():Optional.ofNullable(state.replicaCustody().custodyByScope().get(ReferenceContainerCustody.scopeId(source.id())));
            var creation=new io.farfrontier.palemirror.frontier.v3.model.ownership.ManufacturedEquipmentOrigin(
                    (ProductionOutputAuthority.Independent)machine.outputAuthority(),finished.operation().orElseThrow(),event,source,state.inventory().surfaces().get(source.id()),lease);
            if(!creation.item().equals(independentResult))throw new IllegalArgumentException("station birth request substituted the calculated exact result");
            inventory=inventory.delegateSlot(IndependentContainerSlot.manufactured(creation));
            finished=finished.retainOutput(creation);
        }
        if (!(operation.initiator() instanceof ProductionOperation.OrderInitiator)) finished = finished.release(operation.id());
        return state.withChanges(FrontierWorldStateUpdate.begin().inventory(inventory)
                .productionStations(state.productionStations().with(finished)).merge(completion.completed(state, operation)));
    }
    private ProductionStationTransformation() { }
}
