package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import java.util.*;

/** Finite fresh-world input shared by persistent owners and native source creation. */
record FrontierV3InitialResources(List<ExactEquipmentGenesis> equipment, List<ResourceStockGenesis> stock) {
    FrontierV3InitialResources { equipment = List.copyOf(equipment); stock = List.copyOf(stock); }
    static FrontierV3InitialResources from(FrontierBootstrap bootstrap, ExactInventory inventory) {
        var sources = InitialResourceDeclarations.from(bootstrap, inventory);
        return new FrontierV3InitialResources(sources.equipment(), sources.stock());
    }
}
