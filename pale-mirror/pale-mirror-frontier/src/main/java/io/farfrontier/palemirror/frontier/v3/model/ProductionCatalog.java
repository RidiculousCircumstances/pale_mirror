package io.farfrontier.palemirror.frontier.v3.model;

import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/** Ruleset-pinned recipe and fuel properties. No inventories, jobs or machine state.
 * Kindling is a poor fuel that may only fire the making of a better one; empty where any fire takes any fuel. */
public record ProductionCatalog(List<ProductionRecipe> recipes, List<Fuel> fuels, List<ProductionEquipment> equipment,
                                List<AutomaticPolicy> automaticPolicies, List<StockPolicy> stockPolicies, Set<String> kindling) {
    public ProductionCatalog(List<ProductionRecipe> recipes, List<Fuel> fuels, List<ProductionEquipment> equipment,
            List<AutomaticPolicy> automaticPolicies, List<StockPolicy> stockPolicies) {
        this(recipes, fuels, equipment, automaticPolicies, stockPolicies, Set.of());
    }
    /** Institution authorizes a recipe; zero reserve means only actual planned demand. */
    public record StockPolicy(ProductionRecipe.Id recipeId, int outputReserve, int maximumBatches) {
        public StockPolicy {
            Objects.requireNonNull(recipeId);
            if (outputReserve < 0 || outputReserve > 4096 || maximumBatches < 1 || maximumBatches > 64)
                throw new IllegalArgumentException("invalid attended stock policy");
        }
    }
    public ProductionCatalog(List<ProductionRecipe> recipes, List<Fuel> fuels, List<ProductionEquipment> equipment,
            List<AutomaticPolicy> automaticPolicies) { this(recipes, fuels, equipment, automaticPolicies, List.of()); }
    /** Institution authorizes a recipe and bounded output reserve; equipment alone never implies an order. */
    public record AutomaticPolicy(ProductionRecipe.Id recipeId, int outputReserve, int maximumBatches) {
        public AutomaticPolicy {
            Objects.requireNonNull(recipeId);
            if (outputReserve < 0 || outputReserve > 4096 || maximumBatches < 1 || maximumBatches > 64)
                throw new IllegalArgumentException("invalid automatic production policy");
        }
    }
    public ProductionCatalog(List<ProductionRecipe> recipes, List<Fuel> fuels, List<ProductionEquipment> equipment) {
        this(recipes, fuels, equipment, List.of());
    }
    public record Fuel(String itemKind, long burnTicks) {
        public Fuel {
            ProductionRecipe.requireItemKey(itemKind);
            if (burnTicks < 1 || burnTicks > 1_000_000_000L)
                throw new IllegalArgumentException("invalid fuel combustion duration");
        }
    }
    public ProductionCatalog {
        recipes = List.copyOf(Objects.requireNonNull(recipes));
        fuels = List.copyOf(Objects.requireNonNull(fuels));
        equipment = List.copyOf(Objects.requireNonNull(equipment));
        automaticPolicies = List.copyOf(Objects.requireNonNull(automaticPolicies));
        stockPolicies = List.copyOf(Objects.requireNonNull(stockPolicies));
        kindling = Set.copyOf(Objects.requireNonNull(kindling));
        if (!fuels.stream().map(Fuel::itemKind).collect(java.util.stream.Collectors.toSet()).containsAll(kindling))
            throw new IllegalArgumentException("kindling is not a declared fuel");
        if (stockPolicies.size() > 256 || stockPolicies.stream().map(StockPolicy::recipeId).distinct().count() != stockPolicies.size())
            throw new IllegalArgumentException("duplicate attended stock policy");
        for (var policy : stockPolicies) if (recipes.stream().filter(recipe -> recipe.id().equals(policy.recipeId()))
                .noneMatch(recipe -> recipe.processingMode() == ProductionRecipe.ProcessingMode.ATTENDED && recipe.outcome() instanceof ProductionRecipeOutcome.Fungible))
            throw new IllegalArgumentException("attended stock mandate lacks compatible recipe");
        if (recipes.isEmpty() || recipes.size() > 256 || fuels.size() > 256
                || recipes.stream().map(ProductionRecipe::id).distinct().count() != recipes.size()
                || fuels.stream().map(Fuel::itemKind).distinct().count() != fuels.size()
                || equipment.isEmpty() || equipment.size() > 256
                || equipment.stream().map(ProductionEquipment::id).distinct().count() != equipment.size())
            throw new IllegalArgumentException("invalid closed production catalog");
        if (automaticPolicies.size() > 256 || automaticPolicies.stream().map(AutomaticPolicy::recipeId).distinct().count() != automaticPolicies.size())
            throw new IllegalArgumentException("duplicate automatic production policy");
        for (var policy : automaticPolicies) {
            var recipe = recipes.stream().filter(value -> value.id().equals(policy.recipeId())).findFirst().orElseThrow();
            if (recipe.processingMode() != ProductionRecipe.ProcessingMode.AUTOMATIC)
                throw new IllegalArgumentException("automatic policy requires automatic equipment processing");
        }
    }
    public ProductionRecipe require(ProductionRecipe.Id id) {
        Objects.requireNonNull(id, "declared recipe identity");
        return recipes.stream().filter(recipe -> recipe.id().equals(id)).findFirst().orElseThrow(
                () -> new IllegalArgumentException("unregistered production recipe " + id.value()));
    }
    /** Fuels a recipe may be planned and supplied with. A fuel is never burned to make itself:
     * the plan would need its own product first. Kindling fires only the making of fuel. */
    public List<Fuel> fuelsFor(ProductionRecipe recipe) { return fuelsFor(recipe, Set.of()); }
    /** The same with the kindling a plan admitted under this recipe because waiting for better fuel would cost more. */
    public List<Fuel> fuelsFor(ProductionRecipe recipe, Set<String> admitted) {
        return fuels.stream().filter(fuel -> !fuel.itemKind().equals(recipe.product().itemKind()) && fires(recipe, fuel.itemKind(), admitted)).toList();
    }
    public boolean fires(ProductionRecipe recipe, String fuel, Set<String> admitted) {
        return !kindling.contains(fuel) || admitted.contains(fuel) || fuels.stream().anyMatch(value -> value.itemKind().equals(recipe.product().itemKind()));
    }
    /** Weighs the labour behind each unit of heat: a fuel is kindling where the same material, made into another fuel
     * first, warms for less work. Reads the least labour a material can cost, work at its source without any walk; a
     * longer walk only widens the difference, because the better use needs less of the material. */
    public ProductionCatalog weighingFuelByLabour(WorkCatalog work) {
        var simple = recipes.stream().filter(recipe -> recipe.outcome() instanceof ProductionRecipeOutcome.Fungible && recipe.ingredients().size() == 1).toList();
        var poor = new java.util.HashSet<String>();
        for (var fuel : fuels) {
            var raw = work.find(fuel.itemKind(), WorkOperation.EXTRACT);
            // Labour and heat of one unit of the raw material, burned in this form.
            var forms = new java.util.ArrayList<Form>();
            if (raw.isPresent()) forms.add(new Form(fuel.itemKind(), raw.orElseThrow().workUnits(), fuel.burnTicks()));
            else for (var recipe : simple) if (!recipe.requiresCombustion() && recipe.product().itemKind().equals(fuel.itemKind()))
                for (var item : recipe.ingredients().getFirst().acceptedItems()) work.find(item, WorkOperation.EXTRACT).ifPresent(source ->
                        forms.add(new Form(item, source.workUnits() + made(work, recipe), fuel.burnTicks() * recipe.product().quantity() / recipe.ingredients().getFirst().quantity())));
            if (!forms.isEmpty() && forms.stream().allMatch(form -> simple.stream().filter(recipe -> recipe.ingredients().getFirst().acceptedItems().contains(form.raw()))
                    .anyMatch(recipe -> fuels.stream().filter(better -> !better.equals(fuel) && better.itemKind().equals(recipe.product().itemKind())).anyMatch(better -> {
                        long labour = work.require(form.raw(), WorkOperation.EXTRACT).workUnits() + made(work, recipe);
                        long heat = better.burnTicks() * recipe.product().quantity() / recipe.ingredients().getFirst().quantity();
                        return Math.multiplyExact(labour, form.heat()) < Math.multiplyExact(form.labour(), heat);
                    })))) poor.add(fuel.itemKind());
        }
        return new ProductionCatalog(recipes, fuels, equipment, automaticPolicies, stockPolicies, poor);
    }
    private record Form(String raw, long labour, long heat) { }
    private static long made(WorkCatalog work, ProductionRecipe recipe) {
        return Math.ceilDiv(work.require(recipe.product().itemKind(), WorkOperation.PRODUCE).workUnits(), recipe.ingredients().getFirst().quantity());
    }
    public Fuel requireFuel(String kind) {
        return fuels.stream().filter(fuel -> fuel.itemKind().equals(kind)).findFirst().orElseThrow(
                () -> new IllegalArgumentException("unregistered production fuel " + kind));
    }
    /** Heat one unit of a raw material brings to a furnace: burned as it is where the catalogue allows that,
     * otherwise through the best fuel a single recipe makes of it alone. */
    public long requireHeat(String kind) {
        var direct = fuels.stream().filter(fuel -> fuel.itemKind().equals(kind)).mapToLong(Fuel::burnTicks).findFirst();
        if (direct.isPresent()) return direct.getAsLong();
        return recipes.stream().filter(recipe -> recipe.outcome() instanceof ProductionRecipeOutcome.Fungible && recipe.ingredients().size() == 1
                        && recipe.ingredients().getFirst().acceptedItems().contains(kind))
                .mapToLong(recipe -> fuels.stream().filter(fuel -> fuel.itemKind().equals(recipe.product().itemKind())).mapToLong(Fuel::burnTicks).findFirst().orElse(0)
                        * recipe.product().quantity() / recipe.ingredients().getFirst().quantity())
                .max().stream().filter(heat -> heat > 0).findFirst().orElseThrow(() -> new IllegalArgumentException("material brings no declared heat " + kind));
    }
    /** Sawing or splitting adds no heat: what a bench makes of one fuel without fire together burns no longer than that fuel. */
    public ProductionCatalog conservingFuelHeat() {
        var conserved = fuels.stream().map(fuel -> {
            var raw = recipes.stream().filter(recipe -> !recipe.requiresCombustion() && recipe.outcome() instanceof ProductionRecipeOutcome.Fungible
                            && recipe.product().itemKind().equals(fuel.itemKind()) && recipe.ingredients().size() == 1)
                    .flatMapToLong(recipe -> fuels.stream().filter(source -> recipe.ingredients().getFirst().acceptedItems().contains(source.itemKind()))
                            .mapToLong(source -> Math.max(1, source.burnTicks() * recipe.ingredients().getFirst().quantity() / recipe.product().quantity())))
                    .max();
            return raw.isPresent() && raw.getAsLong() < fuel.burnTicks() ? new Fuel(fuel.itemKind(), raw.getAsLong()) : fuel;
        }).toList();
        return new ProductionCatalog(recipes, conserved, equipment, automaticPolicies, stockPolicies);
    }
    public ProductionEquipment requireEquipment(ProductionEquipment.Id id) {
        return equipment.stream().filter(value -> value.id().equals(id)).findFirst().orElseThrow(
                () -> new IllegalArgumentException("unregistered production equipment " + id.value()));
    }
    /** Recipe compatibility belongs to the catalogue, independent of demand planning. */
    public boolean supports(ProductionStationSpec station, ProductionRecipe recipe) {
        var equipment = requireEquipment(station.equipmentType());
        return station.capability() == recipe.capability() && equipment.capabilities().contains(recipe.capability())
                && equipment.processingModes().contains(recipe.processingMode());
    }
    public String canonicalText() {
        return recipes.stream().sorted(Comparator.comparing(recipe -> recipe.id().value()))
                .map(ProductionRecipe::canonicalText).collect(java.util.stream.Collectors.joining(";"))
                + "|" + fuels.stream().sorted(Comparator.comparing(Fuel::itemKind))
                .map(fuel -> fuel.itemKind() + ":" + fuel.burnTicks()).collect(java.util.stream.Collectors.joining(";"))
                + "|" + equipment.stream().sorted(Comparator.comparing(value -> value.id().value()))
                .map(ProductionEquipment::canonicalText).collect(java.util.stream.Collectors.joining(";"))
                + (automaticPolicies.isEmpty() ? "" : "|automatic:" + automaticPolicies.stream()
                    .sorted(Comparator.comparing(policy -> policy.recipeId().value()))
                    .map(policy -> policy.recipeId().value() + ":" + policy.outputReserve() + ":" + policy.maximumBatches())
                    .collect(java.util.stream.Collectors.joining(";")))
                + "|stock:" + stockPolicies.stream().sorted(Comparator.comparing(policy -> policy.recipeId().value()))
                    .map(policy -> policy.recipeId().value() + ":" + policy.outputReserve() + ":" + policy.maximumBatches())
                    .collect(java.util.stream.Collectors.joining(";"))
                + (kindling.isEmpty() ? "" : "|kindlingByLabour:" + kindling.stream().sorted().collect(java.util.stream.Collectors.joining(";")));
    }
    /** Exact old balance for installed historical selectors; new heated profiles are explicit. */
    public static ProductionCatalog initial() {
        return new ProductionCatalog(List.of(new ProductionRecipe(BakeryRecipes.BREAD,
                ProductionStationSpec.Capability.BAKING,
                new ProductionRecipe.Ingredient(Set.of("minecraft:wheat"), 1),
                new ProductionRecipe.Product("minecraft:bread", 1), false,
                ProductionRecipe.ProcessingMode.ATTENDED)), List.of(), List.of(ProductionEquipment.bench()));
    }
    public static ProductionCatalog fuelledGraybox() {
        return new ProductionCatalog(List.of(new ProductionRecipe(BakeryRecipes.BREAD,
                ProductionStationSpec.Capability.BAKING, new ProductionRecipe.Ingredient(Set.of("minecraft:wheat"), 3),
                new ProductionRecipe.Product("minecraft:bread", 1), true, ProductionRecipe.ProcessingMode.ATTENDED)),
                List.of(new Fuel("minecraft:coal", 1600)), List.of(ProductionEquipment.bench()));
    }
}
