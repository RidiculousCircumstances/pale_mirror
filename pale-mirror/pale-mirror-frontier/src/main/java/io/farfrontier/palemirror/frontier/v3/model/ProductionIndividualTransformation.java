package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.model.tooling.ToolCatalog;
import java.util.*;

/** Pure material decrement and exact result under a retained station boundary.
 * Current station permission, output vacancy and maintenance ownership belong to
 * their callers; this calculation neither publishes nor creates a resource owner. */
public final class ProductionIndividualTransformation {
    public record Result(FungibleResourceLedger resources,ExactItemStack item) {
        public Result {Objects.requireNonNull(resources);Objects.requireNonNull(item);}
    }
    public static Result apply(FungibleResourceLedger resources,ContainerRecord provider,
            ProductionOperation operation,ProductionStationRecipeBoundary boundary,ProductionRecipe recipe,ToolCatalog tools,boolean cold) {
        var station=provider.productionStation().orElseThrow(()->new IllegalArgumentException("individual transformation requires a declared station"));
        if(!operation.complete() || operation.transformed() || !station.id().equals(operation.stationId()) || !station.id().equals(boundary.stationId())
                || !provider.id().equals(boundary.containerId()) || !operation.id().equals(boundary.operationId())
                || !operation.recipeId().equals(recipe.id()) || cold!=(boundary.authorityEpoch()==0))
            throw new IllegalArgumentException("individual transformation lost its exact station, operation, recipe or execution location");
        ProductionOperationInputs.validateMaterials(resources,station,operation,recipe);
        var input=operation.inputCustody().materials().orElseThrow();
        var owner=resources.lots().get(input.lots().keySet().iterator().next()).economicOwnerId();
        var result=ProductionIndividualResult.resolve(recipe,tools,operation.outputId(),owner,
                new InventoryCustody.ContainerSlot(station.containerId(),station.outputSlot()),operation.inputCustody().maintenanceTarget());
        if(!boundary.exactAfter().equals(Optional.of(result)) || !boundary.exactBefore().equals(operation.inputCustody().maintenanceTarget()))
            throw new IllegalArgumentException("station individual result lost its exact pre/postimage");
        var remaining=cold?resources.destroy(input.accountId(),input.lots(),input.claims())
                :resources.destroyObserved(input.accountId(),boundary.authorityEpoch(),input.lots(),input.claims(),
                    ContainerResourceAccounts.observed(provider,station.custody(ActorContainerItemOrder.StationPort.INPUT),boundary.after()));
        return new Result(remaining,result);
    }
    private ProductionIndividualTransformation() { }
}
