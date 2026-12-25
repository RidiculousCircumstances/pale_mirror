package io.farfrontier.palemirror.frontier.v3.model.tooling;

import io.farfrontier.palemirror.frontier.v3.model.ItemCondition;
import java.util.Map;

/** Data-only provider profile. Neither inventory, work selection nor manufacturing authority. */
public record ToolDefinition(String itemKind, Map<String, Integer> abilities, int durability, int speedPermille,
                             int maintenanceReserve, Map<String, Integer> makeshiftSpeeds) {
    public ToolDefinition(String itemKind, Map<String, Integer> abilities, int durability, int speedPermille, int maintenanceReserve) {
        this(itemKind, abilities, durability, speedPermille, maintenanceReserve, Map.of());
    }
    public ToolDefinition {
        requireKey(itemKind); abilities = Map.copyOf(abilities); makeshiftSpeeds = Map.copyOf(makeshiftSpeeds);
        if (!abilities.keySet().containsAll(makeshiftSpeeds.keySet())
                || makeshiftSpeeds.values().stream().anyMatch(speed -> speed < 1 || speed > 100_000))
            throw new IllegalArgumentException("makeshift equipment speed requires a declared ability");
        if (abilities.isEmpty() || abilities.size() > 64 || durability < 1 || speedPermille < 1 || speedPermille > 100_000
                || maintenanceReserve < 1 || maintenanceReserve >= durability)
            throw new IllegalArgumentException("invalid bounded equipment definition");
        abilities.forEach((ability, grade) -> {
            requireKey(ability);
            if (grade < 0) throw new IllegalArgumentException("negative equipment grade");
        });
    }
    public boolean supports(ToolRequirement requirement) {
        return abilities.getOrDefault(requirement.ability(), -1) >= requirement.minimumGrade();
    }
    /** Work outside the tool's own trade keeps its declared slower rate. */
    public int speedPermille(String ability) { return makeshiftSpeeds.getOrDefault(ability, speedPermille); }
    public boolean makeshift(ToolRequirement requirement) { return makeshiftSpeeds.containsKey(requirement.ability()); }
    public ItemCondition pristine() { return new ItemCondition(durability, 0); }
    /** Usable whole-operation wear after the maintenance reserve, irrespective of custody. */
    public int usableWear(ItemCondition condition, int wearPerOperation) {
        if (wearPerOperation < 1) throw new IllegalArgumentException("operation wear must be positive");
        int remaining = Math.max(0, condition.remaining() - maintenanceReserve);
        return remaining - remaining % wearPerOperation;
    }
    public String canonicalText() {
        return itemKind + ":" + durability + ":" + speedPermille + ":" + maintenanceReserve + ":" + abilities.entrySet().stream()
                .sorted(Map.Entry.comparingByKey()).map(entry -> entry.getKey() + "=" + entry.getValue())
                .collect(java.util.stream.Collectors.joining(","))
                + (makeshiftSpeeds.isEmpty() ? "" : ":makeshift=" + makeshiftSpeeds.entrySet().stream()
                    .sorted(Map.Entry.comparingByKey()).map(entry -> entry.getKey() + "=" + entry.getValue())
                    .collect(java.util.stream.Collectors.joining(",")));
    }
    static void requireKey(String value) {
        if (value == null || !value.matches("[a-z][a-z0-9_-]{0,31}:[a-z0-9][a-z0-9_./-]{0,127}"))
            throw new IllegalArgumentException("equipment requires a namespaced identity");
    }
}
